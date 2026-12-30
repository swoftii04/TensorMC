#include "sdl3/AndroidSdl3.h"
#include "core/AdpfHint.h"

#include <EGL/egl.h>
#include <algorithm>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdarg>
#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <deque>
#include <dlfcn.h>
#include <mutex>
#include <string>
#include <unistd.h>
#include <unordered_map>
#include <vector>

#define SDL_EXPORT __attribute__((visibility("default")))

namespace {

constexpr uint64_t kSdlWindowOpenGl = 0x0000000000000002ULL;
constexpr uint64_t kSdlWindowHidden = 0x0000000000000008ULL;

constexpr uint32_t kSdlPixelFormatRgba8888 = 0x16462004u;

constexpr uint32_t kSdlEventQuit = 0x100u;
constexpr uint32_t kSdlEventWindowResized = 0x206u;
constexpr uint32_t kSdlEventWindowPixelSizeChanged = 0x207u;
constexpr uint32_t kSdlEventWindowFocusGained = 0x20Eu;
constexpr uint32_t kSdlEventWindowFocusLost = 0x20Fu;
constexpr uint32_t kSdlEventWindowCloseRequested = 0x210u;
constexpr uint32_t kSdlEventKeyDown = 0x300u;
constexpr uint32_t kSdlEventKeyUp = 0x301u;
constexpr uint32_t kSdlEventTextInput = 0x303u;
constexpr uint32_t kSdlEventMouseMotion = 0x400u;
constexpr uint32_t kSdlEventMouseButtonDown = 0x401u;
constexpr uint32_t kSdlEventMouseButtonUp = 0x402u;
constexpr uint32_t kSdlEventMouseWheel = 0x403u;

struct SdlRect {
    int32_t x;
    int32_t y;
    int32_t w;
    int32_t h;
};

struct SdlDisplayMode {
    uint32_t displayID;
    uint32_t format;
    int32_t w;
    int32_t h;
    float pixel_density;
    float refresh_rate;
    int32_t refresh_rate_numerator;
    int32_t refresh_rate_denominator;
    void* internal;
};

struct SdlPixelFormatDetails {
    uint32_t format;
    uint8_t bits_per_pixel;
    uint8_t bytes_per_pixel;
    uint8_t padding[2];
    uint32_t Rmask;
    uint32_t Gmask;
    uint32_t Bmask;
    uint32_t Amask;
    uint8_t Rbits;
    uint8_t Gbits;
    uint8_t Bbits;
    uint8_t Abits;
    uint8_t Rshift;
    uint8_t Gshift;
    uint8_t Bshift;
    uint8_t Ashift;
};

struct SdlWindowEvent {
    uint32_t type;
    uint32_t reserved;
    uint64_t timestamp;
    uint32_t windowID;
    int32_t data1;
    int32_t data2;
};

struct SdlKeyboardEvent {
    uint32_t type;
    uint32_t reserved;
    uint64_t timestamp;
    uint32_t windowID;
    uint32_t which;
    int32_t scancode;
    uint32_t key;
    uint16_t mod;
    uint16_t raw;
    bool down;
    bool repeat;
};

struct SdlTextInputEvent {
    uint32_t type;
    uint32_t reserved;
    uint64_t timestamp;
    uint32_t windowID;
    const char* text;
};

struct SdlMouseMotionEvent {
    uint32_t type;
    uint32_t reserved;
    uint64_t timestamp;
    uint32_t windowID;
    uint32_t which;
    uint32_t state;
    float x;
    float y;
    float xrel;
    float yrel;
};

struct SdlMouseButtonEvent {
    uint32_t type;
    uint32_t reserved;
    uint64_t timestamp;
    uint32_t windowID;
    uint32_t which;
    uint8_t button;
    bool down;
    uint8_t clicks;
    uint8_t padding;
    float x;
    float y;
};

struct SdlMouseWheelEvent {
    uint32_t type;
    uint32_t reserved;
    uint64_t timestamp;
    uint32_t windowID;
    uint32_t which;
    float x;
    float y;
    uint32_t direction;
    float mouse_x;
    float mouse_y;
    int32_t integer_x;
    int32_t integer_y;
};

union SdlEvent {
    uint32_t type;
    SdlWindowEvent window;
    SdlKeyboardEvent key;
    SdlTextInputEvent text;
    SdlMouseMotionEvent motion;
    SdlMouseButtonEvent button;
    SdlMouseWheelEvent wheel;
    uint8_t padding[128];
};

static_assert(sizeof(SdlEvent) == 128, "SDL_Event size mismatch");

struct VkAndroidSurfaceCreateInfoKHR {
    uint32_t sType;
    const void* pNext;
    uint32_t flags;
    ANativeWindow* window;
};

using VkProc = void (*)();
using VkGetInstanceProcAddrFn = VkProc (*)(void*, const char*);
using VkCreateAndroidSurfaceKhrFn = int32_t (*)(void*, const VkAndroidSurfaceCreateInfoKHR*, const void*, uint64_t*);
using VkDestroySurfaceKhrFn = void (*)(void*, uint64_t, const void*);

struct SdlEglApi {
    void* glHandle = nullptr;
    void* eglHandle = nullptr;
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLConfig config = nullptr;
    EGLDisplay (*getDisplay)(EGLNativeDisplayType) = nullptr;
    EGLBoolean (*initialize)(EGLDisplay, EGLint*, EGLint*) = nullptr;
    EGLBoolean (*chooseConfig)(EGLDisplay, const EGLint*, EGLConfig*, EGLint, EGLint*) = nullptr;
    EGLSurface (*createWindowSurface)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*) = nullptr;
    EGLSurface (*createPbufferSurface)(EGLDisplay, EGLConfig, const EGLint*) = nullptr;
    EGLBoolean (*destroySurface)(EGLDisplay, EGLSurface) = nullptr;
    EGLContext (*createContext)(EGLDisplay, EGLConfig, EGLContext, const EGLint*) = nullptr;
    EGLBoolean (*destroyContext)(EGLDisplay, EGLContext) = nullptr;
    EGLBoolean (*makeCurrent)(EGLDisplay, EGLSurface, EGLSurface, EGLContext) = nullptr;
    EGLBoolean (*swapBuffers)(EGLDisplay, EGLSurface) = nullptr;
    EGLBoolean (*swapInterval)(EGLDisplay, EGLint) = nullptr;
    EGLBoolean (*bindAPI)(EGLenum) = nullptr;
    EGLint (*getError)() = nullptr;
    void* (*getProcAddress)(const char*) = nullptr;

    bool load() {
        if (eglHandle && display != EGL_NO_DISPLAY && config) return true;
        const char* libName = getenv("ANDROIDMC_GL_LIB");
        if (!libName || !libName[0]) libName = "libmobileglues.so";
        if (!glHandle) {
            glHandle = dlopen(libName, RTLD_NOW | RTLD_GLOBAL);
            if (!glHandle) {
                const char* nativeDir = getenv("ANDROIDMC_NATIVE_LIB_DIR");
                if (nativeDir && nativeDir[0]) {
                    std::string full = std::string(nativeDir) + "/" + libName;
                    glHandle = dlopen(full.c_str(), RTLD_NOW | RTLD_GLOBAL);
                }
            }
        }
        if (glHandle && dlsym(glHandle, "eglGetDisplay")) {
            eglHandle = glHandle;
        } else if (!eglHandle) {
            eglHandle = dlopen("libEGL.so", RTLD_NOW | RTLD_GLOBAL);
            if (!glHandle) glHandle = eglHandle;
        }
        if (!eglHandle) return false;

        auto sym = [&](const char* name) -> void* {
            void* p = dlsym(eglHandle, name);
            if (!p && glHandle && glHandle != eglHandle) p = dlsym(glHandle, name);
            if (!p) p = dlsym(RTLD_DEFAULT, name);
            return p;
        };
        getDisplay = reinterpret_cast<decltype(getDisplay)>(sym("eglGetDisplay"));
        initialize = reinterpret_cast<decltype(initialize)>(sym("eglInitialize"));
        chooseConfig = reinterpret_cast<decltype(chooseConfig)>(sym("eglChooseConfig"));
        createWindowSurface = reinterpret_cast<decltype(createWindowSurface)>(sym("eglCreateWindowSurface"));
        createPbufferSurface = reinterpret_cast<decltype(createPbufferSurface)>(sym("eglCreatePbufferSurface"));
        destroySurface = reinterpret_cast<decltype(destroySurface)>(sym("eglDestroySurface"));
        createContext = reinterpret_cast<decltype(createContext)>(sym("eglCreateContext"));
        destroyContext = reinterpret_cast<decltype(destroyContext)>(sym("eglDestroyContext"));
        makeCurrent = reinterpret_cast<decltype(makeCurrent)>(sym("eglMakeCurrent"));
        swapBuffers = reinterpret_cast<decltype(swapBuffers)>(sym("eglSwapBuffers"));
        swapInterval = reinterpret_cast<decltype(swapInterval)>(sym("eglSwapInterval"));
        bindAPI = reinterpret_cast<decltype(bindAPI)>(sym("eglBindAPI"));
        getError = reinterpret_cast<decltype(getError)>(sym("eglGetError"));
        getProcAddress = reinterpret_cast<decltype(getProcAddress)>(sym("eglGetProcAddress"));
        if (!getDisplay || !initialize || !chooseConfig || !createWindowSurface || !createContext || !makeCurrent || !swapBuffers) {
            return false;
        }

        if (display == EGL_NO_DISPLAY) {
            display = getDisplay(EGL_DEFAULT_DISPLAY);
            if (display == EGL_NO_DISPLAY) return false;
            EGLint maj = 0, min = 0;
            if (!initialize(display, &maj, &min)) {
                display = EGL_NO_DISPLAY;
                return false;
            }
            if (bindAPI) bindAPI(EGL_OPENGL_ES_API);
        }
        if (!config) {
            const EGLint attribs[] = {
                EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
                EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL_RED_SIZE, 8,
                EGL_GREEN_SIZE, 8,
                EGL_BLUE_SIZE, 8,
                EGL_ALPHA_SIZE, 8,
                EGL_DEPTH_SIZE, 24,
                EGL_STENCIL_SIZE, 8,
                EGL_NONE
            };
            EGLint numCfg = 0;
            if (!chooseConfig(display, attribs, &config, 1, &numCfg) || numCfg < 1) {
                const EGLint fallback[] = {
                    EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                    EGL_RED_SIZE, 8,
                    EGL_GREEN_SIZE, 8,
                    EGL_BLUE_SIZE, 8,
                    EGL_DEPTH_SIZE, 16,
                    EGL_NONE
                };
                if (!chooseConfig(display, fallback, &config, 1, &numCfg) || numCfg < 1) {
                    return false;
                }
            }
        }
        return true;
    }
};

struct SdlSurface {
    uint32_t flags;
    uint32_t format;
    int32_t w;
    int32_t h;
    int32_t pitch;
    void* pixels;
    int32_t refcount;
    void* reserved;
};

struct SdlPropertyValue {
    int type = 0;
    void* ptr = nullptr;
    std::string str;
    int64_t num = 0;
    float flt = 0.0f;
    bool bln = false;
};

struct SdlPropertyGroup {
    std::unordered_map<std::string, SdlPropertyValue> entries;
};

struct SdlWindowState {
    uint32_t id = 1;
    uint64_t flags = 0;
    bool hidden = false;
    bool relativeMouse = false;
    bool mouseGrab = false;
    bool keyboardGrab = false;
    bool closing = false;
    int32_t width = 1280;
    int32_t height = 720;
    int32_t minWidth = 0;
    int32_t minHeight = 0;
    int32_t maxWidth = 0;
    int32_t maxHeight = 0;
    float opacity = 1.0f;
    uint32_t propsId = 0;
    std::string title = "Minecraft";
    EGLSurface surface = EGL_NO_SURFACE;
    EGLContext context = EGL_NO_CONTEXT;
    ANativeWindow* boundWindow = nullptr;
};

struct QueuedSdlEvent {
    SdlEvent ev{};
    std::string text;
};

struct SdlGlobal {
    std::mutex mutex;
    std::condition_variable surfaceCv;
    SdlEglApi egl;
    void* vkHandle = nullptr;
    VkGetInstanceProcAddrFn vkGetInstanceProcAddr = nullptr;
    ANativeWindow* nativeWindow = nullptr;
    std::atomic<SdlWindowState*> activeWindow{nullptr};
    std::vector<SdlWindowState*> windows;
    SdlWindowState* currentGlWindow = nullptr;
    EGLContext currentGlContext = EGL_NO_CONTEXT;
    std::atomic<bool> surfaceLost{false};
    bool surfaceDetached = true;
    std::atomic<bool> surfaceNeedsRebind{false};
    std::atomic<bool> focused{true};
    std::atomic<int> swapInterval{1};
    uint32_t initFlags = 0;
    uint32_t nextWindowId = 1;
    uint32_t nextPropId = 2;
    uint32_t nextUserEvent = 0x8000u;
    int logPriority = 3;
    void* logOutputFn = nullptr;
    void* logOutputUserdata = nullptr;
    bool cursorVisible = true;
    bool screenSaverEnabled = false;
    bool textInputActive = false;
    void* currentCursor = reinterpret_cast<void*>(1);
    uint64_t randState = 0x9E3779B97F4A7C15ULL;
    std::unordered_map<uint32_t, SdlPropertyGroup> properties;
    std::unordered_map<std::string, std::string> hints;
    std::unordered_map<std::string, std::string> appMeta;
    std::chrono::steady_clock::time_point startTime = std::chrono::steady_clock::now();
    SdlDisplayMode displayMode{1, kSdlPixelFormatRgba8888, 1280, 720, 1.0f, 60.0f, 60, 1, nullptr};
    SdlPixelFormatDetails pixelFmt{
        kSdlPixelFormatRgba8888, 32, 4, {0, 0},
        0xFF000000u, 0x00FF0000u, 0x0000FF00u, 0x000000FFu,
        8, 8, 8, 8, 24, 16, 8, 0
    };
    int glAttrs[32]{};
    float cursorX = 0.0f;
    float cursorY = 0.0f;
    float relCursorX = 0.0f;
    float relCursorY = 0.0f;
    uint32_t mouseButtonMask = 0;
    uint16_t keyMods = 0;
    bool keyState[512]{};
    std::string clipboard;
    AmcSdlClipboardGetFn clipboardGetFn = nullptr;
    AmcSdlClipboardSetFn clipboardSetFn = nullptr;
    std::string primarySelection;
    std::string lastError;
    std::atomic<bool> hasPendingEvents{false};
    std::deque<QueuedSdlEvent> events;
    char textPool[8][16]{};
    int textPoolIdx = 0;
};

SdlGlobal& sg() {
    static auto* inst = new SdlGlobal();
    return *inst;
}

void pushSdlEventLocked(QueuedSdlEvent q) {
    if (q.ev.type == kSdlEventMouseMotion &&
        !sg().events.empty() &&
        sg().events.back().ev.type == kSdlEventMouseMotion &&
        sg().events.back().ev.motion.windowID == q.ev.motion.windowID &&
        sg().events.back().ev.motion.state == q.ev.motion.state) {
        auto& prev = sg().events.back().ev.motion;
        prev.timestamp = q.ev.motion.timestamp;
        prev.x = q.ev.motion.x;
        prev.y = q.ev.motion.y;
        prev.xrel += q.ev.motion.xrel;
        prev.yrel += q.ev.motion.yrel;
    } else {
        sg().events.push_back(std::move(q));
    }
    sg().hasPendingEvents.store(true, std::memory_order_release);
}

uint64_t nowNs() {
    auto diff = std::chrono::steady_clock::now() - sg().startTime;
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(diff).count());
}

ANativeWindow* resolveNativeWindowLocked() {
    if (sg().nativeWindow) return sg().nativeWindow;
    const char* envPtr = getenv("ANDROIDMC_SURFACE_PTR");
    if (envPtr && envPtr[0]) {
        uintptr_t addr = std::strtoull(envPtr, nullptr, 0);
        if (addr != 0) return reinterpret_cast<ANativeWindow*>(addr);
    }
    return nullptr;
}

int glfwKeyToSdlScancode(int key) {
    if (key >= 65 && key <= 90) return 4 + (key - 65);
    if (key >= 49 && key <= 57) return 30 + (key - 49);
    if (key == 48) return 39;
    if (key >= 290 && key <= 301) return 58 + (key - 290);
    switch (key) {
        case 257: return 40;
        case 256: return 41;
        case 259: return 42;
        case 258: return 43;
        case 32: return 44;
        case 45: return 45;
        case 61: return 46;
        case 91: return 47;
        case 93: return 48;
        case 92: return 49;
        case 59: return 51;
        case 39: return 52;
        case 96: return 53;
        case 44: return 54;
        case 46: return 55;
        case 47: return 56;
        case 280: return 57;
        case 260: return 73;
        case 268: return 74;
        case 266: return 75;
        case 261: return 76;
        case 269: return 77;
        case 267: return 78;
        case 262: return 79;
        case 263: return 80;
        case 264: return 81;
        case 265: return 82;
        case 341: return 224;
        case 340: return 225;
        case 342: return 226;
        case 343: return 227;
        case 345: return 228;
        case 344: return 229;
        case 346: return 230;
        case 347: return 231;
        default: return 0;
    }
}

uint32_t glfwKeyToSdlKeycode(int key, int scancode) {
    if (key >= 65 && key <= 90) return static_cast<uint32_t>('a' + (key - 65));
    if (key >= 32 && key <= 126) return static_cast<uint32_t>(key);
    switch (key) {
        case 257: return 13u;
        case 256: return 27u;
        case 259: return 8u;
        case 258: return 9u;
        case 261: return 127u;
        default: return scancode > 0 ? (0x40000000u | static_cast<uint32_t>(scancode)) : 0u;
    }
}

uint16_t glfwModsToSdlMods(int mods) {
    uint16_t out = 0;
    if (mods & 1) out |= 0x0001u;
    if (mods & 2) out |= 0x0040u;
    if (mods & 4) out |= 0x0100u;
    if (mods & 8) out |= 0x0400u;
    return out;
}

uint8_t glfwBtnToSdlBtn(int button) {
    if (button == 0) return 1;
    if (button == 1) return 3;
    if (button == 2) return 2;
    return static_cast<uint8_t>(button + 1);
}

std::string encodeUtf8(unsigned int cp) {
    std::string s;
    if (cp < 0x80u) {
        s.push_back(static_cast<char>(cp));
    } else if (cp < 0x800u) {
        s.push_back(static_cast<char>(0xC0u | (cp >> 6)));
        s.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
    } else if (cp < 0x10000u) {
        s.push_back(static_cast<char>(0xE0u | (cp >> 12)));
        s.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
        s.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
    } else if (cp <= 0x10FFFFu) {
        s.push_back(static_cast<char>(0xF0u | (cp >> 18)));
        s.push_back(static_cast<char>(0x80u | ((cp >> 12) & 0x3Fu)));
        s.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
        s.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
    }
    return s;
}

bool ensureWindowEglSurface(SdlWindowState* win) {
    if (!win) return false;
    if (!sg().egl.load()) return false;
    if (win->surface != EGL_NO_SURFACE) return true;
    if (win->hidden) {
        if (!sg().egl.createPbufferSurface) return false;
        const EGLint pbufAttribs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
        win->surface = sg().egl.createPbufferSurface(sg().egl.display, sg().egl.config, pbufAttribs);
        return win->surface != EGL_NO_SURFACE;
    }
    ANativeWindow* nw = nullptr;
    {
        std::unique_lock<std::mutex> lock(sg().mutex);
        nw = resolveNativeWindowLocked();
        if (!nw) {
            sg().surfaceCv.wait_for(lock, std::chrono::seconds(5), [] {
                return resolveNativeWindowLocked() != nullptr;
            });
            nw = resolveNativeWindowLocked();
        }
        if (nw) ANativeWindow_acquire(nw);
    }
    if (!nw) return false;
    EGLSurface surf = sg().egl.createWindowSurface(sg().egl.display, sg().egl.config, nw, nullptr);
    if (surf == EGL_NO_SURFACE) {
        ANativeWindow_release(nw);
        return false;
    }
    int w = ANativeWindow_getWidth(nw);
    int h = ANativeWindow_getHeight(nw);
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (win->boundWindow) ANativeWindow_release(win->boundWindow);
    win->boundWindow = nw;
    win->surface = surf;
    if (w > 0 && h > 0) {
        win->width = w;
        win->height = h;
        sg().displayMode.w = w;
        sg().displayMode.h = h;
    }
    sg().surfaceLost = false;
    sg().surfaceDetached = false;
    sg().surfaceNeedsRebind = false;
    return true;
}

bool syncSdlSurfaceOnRenderThread(SdlWindowState* win) {
    if (!win || win->hidden || sg().egl.display == EGL_NO_DISPLAY || win->context == EGL_NO_CONTEXT) return false;
    while (true) {
        EGLSurface oldSurf = EGL_NO_SURFACE;
        ANativeWindow* oldNw = nullptr;
        bool needDetach = false;
        {
            std::unique_lock<std::mutex> lock(sg().mutex);
            if ((sg().surfaceLost || sg().surfaceNeedsRebind) && win->surface != EGL_NO_SURFACE) {
                oldSurf = win->surface;
                oldNw = win->boundWindow;
                win->surface = EGL_NO_SURFACE;
                win->boundWindow = nullptr;
                needDetach = true;
            }
        }
        if (needDetach) {
            sg().egl.makeCurrent(sg().egl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (oldSurf != EGL_NO_SURFACE && sg().egl.destroySurface) {
                sg().egl.destroySurface(sg().egl.display, oldSurf);
            }
            if (oldNw) ANativeWindow_release(oldNw);
            std::lock_guard<std::mutex> lock(sg().mutex);
            if (sg().surfaceLost) {
                sg().surfaceDetached = true;
                sg().surfaceCv.notify_all();
            }
        }

        ANativeWindow* targetNw = nullptr;
        int swapInt = 1;
        {
            std::unique_lock<std::mutex> lock(sg().mutex);
            while ((sg().surfaceLost || !sg().nativeWindow) && !win->closing) {
                if (!sg().surfaceDetached) {
                    sg().surfaceDetached = true;
                    sg().surfaceCv.notify_all();
                }
                sg().surfaceCv.wait(lock);
            }
            if (win->closing) return false;
            if (win->surface != EGL_NO_SURFACE && !sg().surfaceNeedsRebind && win->boundWindow == sg().nativeWindow) {
                return true;
            }
            targetNw = sg().nativeWindow;
            if (!targetNw) continue;
            ANativeWindow_acquire(targetNw);
            swapInt = sg().swapInterval;
        }

        EGLSurface newSurf = sg().egl.createWindowSurface(sg().egl.display, sg().egl.config, targetNw, nullptr);
        if (newSurf == EGL_NO_SURFACE) {
            ANativeWindow_release(targetNw);
            usleep(16000);
            continue;
        }
        if (!sg().egl.makeCurrent(sg().egl.display, newSurf, newSurf, win->context)) {
            if (sg().egl.destroySurface) sg().egl.destroySurface(sg().egl.display, newSurf);
            ANativeWindow_release(targetNw);
            usleep(16000);
            continue;
        }
        const char* uncappedEnv = getenv("ANDROIDMC_UNCAPPED_FPS");
        int effSwapInt = (uncappedEnv && uncappedEnv[0] == '1') ? 0 : swapInt;
        if (sg().egl.swapInterval) sg().egl.swapInterval(sg().egl.display, effSwapInt);

        int w = ANativeWindow_getWidth(targetNw);
        int h = ANativeWindow_getHeight(targetNw);
        bool superseded = false;
        {
            std::lock_guard<std::mutex> lock(sg().mutex);
            if (sg().surfaceLost || sg().nativeWindow != targetNw || win->closing) {
                superseded = true;
            } else {
                win->surface = newSurf;
                win->boundWindow = targetNw;
                sg().surfaceNeedsRebind = false;
                sg().surfaceDetached = false;
                if (w > 0 && h > 0) {
                    win->width = w;
                    win->height = h;
                    sg().displayMode.w = w;
                    sg().displayMode.h = h;
                    QueuedSdlEvent q;
                    q.ev.window = {kSdlEventWindowResized, 0, nowNs(), win->id, w, h};
                    pushSdlEventLocked(q);
                    q.ev.window.type = kSdlEventWindowPixelSizeChanged;
                    pushSdlEventLocked(q);
                }
            }
        }
        if (superseded) {
            sg().egl.makeCurrent(sg().egl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (sg().egl.destroySurface) sg().egl.destroySurface(sg().egl.display, newSurf);
            ANativeWindow_release(targetNw);
            continue;
        }
        return true;
    }
}

}

extern "C" {

SDL_EXPORT void amc_sdl_set_native_window(ANativeWindow* window) {
    std::unique_lock<std::mutex> lock(sg().mutex);
    auto* activeWin = sg().activeWindow.load(std::memory_order_acquire);
    if (window) {
        if (sg().nativeWindow == window && !sg().surfaceLost) return;
        if (sg().nativeWindow) {
            ANativeWindow_release(sg().nativeWindow);
            sg().nativeWindow = nullptr;
        }
        ANativeWindow_acquire(window);
        sg().nativeWindow = window;
        sg().surfaceLost = false;
        sg().surfaceNeedsRebind = (activeWin != nullptr && !activeWin->hidden);
        int w = ANativeWindow_getWidth(window);
        int h = ANativeWindow_getHeight(window);
        if (w > 0 && h > 0) {
            sg().displayMode.w = w;
            sg().displayMode.h = h;
            if (activeWin) {
                activeWin->width = w;
                activeWin->height = h;
                QueuedSdlEvent q;
                q.ev.window = {kSdlEventWindowResized, 0, nowNs(), activeWin->id, w, h};
                pushSdlEventLocked(q);
                q.ev.window.type = kSdlEventWindowPixelSizeChanged;
                pushSdlEventLocked(q);
            }
        }
        sg().surfaceCv.notify_all();
    } else {
        if (sg().nativeWindow) {
            ANativeWindow_release(sg().nativeWindow);
            sg().nativeWindow = nullptr;
        }
        sg().surfaceLost = true;
        sg().surfaceNeedsRebind = false;
        bool hasActiveSurface = (activeWin != nullptr && !activeWin->hidden && activeWin->surface != EGL_NO_SURFACE);
        sg().surfaceDetached = !hasActiveSurface;
        sg().surfaceCv.notify_all();
        if (hasActiveSurface) {
            sg().surfaceCv.wait_for(lock, std::chrono::milliseconds(1500), [] {
                auto* aw = sg().activeWindow.load(std::memory_order_acquire);
                return sg().surfaceDetached || !aw || aw->closing;
            });
        }
    }
}

SDL_EXPORT void amc_sdl_set_focus(int focused) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    sg().focused = (focused != 0);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    QueuedSdlEvent q;
    q.ev.window = {
        focused ? kSdlEventWindowFocusGained : kSdlEventWindowFocusLost,
        0, nowNs(), win->id, 0, 0
    };
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_resize(int width, int height) {
    if (width <= 0 || height <= 0) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().displayMode.w = width;
    sg().displayMode.h = height;
    if (auto* win = sg().activeWindow.load(std::memory_order_acquire)) {
        win->width = width;
        win->height = height;
        QueuedSdlEvent q;
        q.ev.window = {kSdlEventWindowResized, 0, nowNs(), win->id, width, height};
        pushSdlEventLocked(q);
        q.ev.window.type = kSdlEventWindowPixelSizeChanged;
        pushSdlEventLocked(q);
    }
}

SDL_EXPORT void amc_sdl_set_refresh_rate(int hz) {
    int clamped = (hz < 30) ? 30 : ((hz > 240) ? 240 : hz);
    {
        std::lock_guard<std::mutex> lock(sg().mutex);
        sg().displayMode.refresh_rate = static_cast<float>(clamped);
        sg().displayMode.refresh_rate_numerator = clamped;
        sg().displayMode.refresh_rate_denominator = 1;
    }
    amc::adpf::setTargetRefreshRate(clamped);
}

SDL_EXPORT void amc_sdl_push_cursor_norm(double nx, double ny) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    float x = static_cast<float>(nx * static_cast<double>(win->width));
    float y = static_cast<float>(ny * static_cast<double>(win->height));
    float xrel = x - sg().cursorX;
    float yrel = y - sg().cursorY;
    sg().cursorX = x;
    sg().cursorY = y;
    QueuedSdlEvent q;
    q.ev.motion = {kSdlEventMouseMotion, 0, nowNs(), win->id, 0, sg().mouseButtonMask, x, y, xrel, yrel};
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_push_cursor_delta(double dx, double dy) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().cursorX += static_cast<float>(dx);
    sg().cursorY += static_cast<float>(dy);
    sg().relCursorX += static_cast<float>(dx);
    sg().relCursorY += static_cast<float>(dy);
    QueuedSdlEvent q;
    q.ev.motion = {
        kSdlEventMouseMotion, 0, nowNs(), win->id, 0, sg().mouseButtonMask,
        sg().cursorX, sg().cursorY, static_cast<float>(dx), static_cast<float>(dy)
    };
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_push_cursor_pos(double x, double y) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    float fx = static_cast<float>(x);
    float fy = static_cast<float>(y);
    float xrel = fx - sg().cursorX;
    float yrel = fy - sg().cursorY;
    sg().cursorX = fx;
    sg().cursorY = fy;
    QueuedSdlEvent q;
    q.ev.motion = {kSdlEventMouseMotion, 0, nowNs(), win->id, 0, sg().mouseButtonMask, fx, fy, xrel, yrel};
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_push_mouse_button(int button, int action, int) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    uint8_t sdlBtn = glfwBtnToSdlBtn(button);
    bool down = (action != 0);
    uint32_t bit = (sdlBtn >= 1 && sdlBtn <= 31) ? (1u << (sdlBtn - 1)) : 0u;
    if (down) sg().mouseButtonMask |= bit;
    else sg().mouseButtonMask &= ~bit;
    QueuedSdlEvent q;
    q.ev.button = {
        down ? kSdlEventMouseButtonDown : kSdlEventMouseButtonUp,
        0, nowNs(), win->id, 0, sdlBtn, down, 1, 0, sg().cursorX, sg().cursorY
    };
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_push_scroll(double xoffset, double yoffset) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    QueuedSdlEvent q;
    q.ev.wheel = {
        kSdlEventMouseWheel, 0, nowNs(), win->id, 0,
        static_cast<float>(xoffset), static_cast<float>(yoffset), 0u,
        sg().cursorX, sg().cursorY,
        static_cast<int32_t>(xoffset), static_cast<int32_t>(yoffset)
    };
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_push_key(int glfwKey, int, int action, int mods) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    int sc = glfwKeyToSdlScancode(glfwKey);
    uint32_t kc = glfwKeyToSdlKeycode(glfwKey, sc);
    bool down = (action != 0);
    if (sc >= 0 && sc < 512) sg().keyState[sc] = down;
    sg().keyMods = glfwModsToSdlMods(mods);
    QueuedSdlEvent q;
    q.ev.key = {
        down ? kSdlEventKeyDown : kSdlEventKeyUp,
        0, nowNs(), win->id, 1u, sc, kc, sg().keyMods,
        static_cast<uint16_t>(sc), down, action == 2
    };
    pushSdlEventLocked(q);
}

SDL_EXPORT void amc_sdl_push_char(unsigned int codepoint) {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (!win || codepoint == 0) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    QueuedSdlEvent q;
    q.text = encodeUtf8(codepoint);
    q.ev.text = {kSdlEventTextInput, 0, nowNs(), win->id, nullptr};
    pushSdlEventLocked(std::move(q));
}

SDL_EXPORT int amc_sdl_is_cursor_grabbed() {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    return (win && win->relativeMouse) ? 1 : 0;
}

SDL_EXPORT void amc_sdl_request_close() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (auto* win = sg().activeWindow.load(std::memory_order_acquire)) {
        win->closing = true;
        QueuedSdlEvent q;
        q.ev.window = {kSdlEventWindowCloseRequested, 0, nowNs(), win->id, 0, 0};
        pushSdlEventLocked(q);
        q.ev.type = kSdlEventQuit;
        pushSdlEventLocked(q);
    }
    sg().surfaceCv.notify_all();
}

SDL_EXPORT void amc_sdl_set_clipboard_callbacks(AmcSdlClipboardGetFn getFn, AmcSdlClipboardSetFn setFn) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().clipboardGetFn = getFn;
    sg().clipboardSetFn = setFn;
}

SDL_EXPORT bool SDL_Init(uint32_t flags) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().initFlags |= flags;
    sg().startTime = std::chrono::steady_clock::now();
    if (ANativeWindow* nw = resolveNativeWindowLocked()) {
        int w = ANativeWindow_getWidth(nw);
        int h = ANativeWindow_getHeight(nw);
        if (w > 0 && h > 0) {
            sg().displayMode.w = w;
            sg().displayMode.h = h;
        }
    }
    return true;
}

SDL_EXPORT bool SDL_InitSubSystem(uint32_t flags) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().initFlags |= flags;
    return true;
}
SDL_EXPORT void SDL_QuitSubSystem(uint32_t flags) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().initFlags &= ~flags;
}
SDL_EXPORT void SDL_Quit() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().initFlags = 0;
}
SDL_EXPORT uint32_t SDL_WasInit(uint32_t flags) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    return flags ? (sg().initFlags & flags) : sg().initFlags;
}
SDL_EXPORT bool SDL_IsMainThread() { return true; }
SDL_EXPORT bool SDL_RunOnMainThread(void (*callback)(void*), void* userdata, bool) {
    if (callback) callback(userdata);
    return true;
}
SDL_EXPORT bool SDL_SetAppMetadata(const char* name, const char* version, const char* id) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (name) sg().appMeta["SDL.app.metadata.name"] = name;
    if (version) sg().appMeta["SDL.app.metadata.version"] = version;
    if (id) sg().appMeta["SDL.app.metadata.identifier"] = id;
    return true;
}
SDL_EXPORT bool SDL_SetAppMetadataProperty(const char* name, const char* value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (value) sg().appMeta[name] = value;
    else sg().appMeta.erase(name);
    return true;
}
SDL_EXPORT const char* SDL_GetAppMetadataProperty(const char* name) {
    if (!name) return nullptr;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().appMeta.find(name);
    return it != sg().appMeta.end() ? it->second.c_str() : nullptr;
}
SDL_EXPORT bool SDL_SetHint(const char* name, const char* value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (value) sg().hints[name] = value;
    else sg().hints.erase(name);
    return true;
}
SDL_EXPORT bool SDL_SetHintWithPriority(const char* name, const char* value, int) {
    return SDL_SetHint(name, value);
}
SDL_EXPORT bool SDL_ResetHint(const char* name) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().hints.erase(name);
    return true;
}
SDL_EXPORT void SDL_ResetHints() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().hints.clear();
}
SDL_EXPORT const char* SDL_GetHint(const char* name) {
    if (!name) return nullptr;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().hints.find(name);
    return it != sg().hints.end() ? it->second.c_str() : nullptr;
}
SDL_EXPORT bool SDL_GetHintBoolean(const char* name, bool defaultValue) {
    const char* v = SDL_GetHint(name);
    if (!v || !v[0]) return defaultValue;
    return v[0] != '0' && v[0] != 'f' && v[0] != 'F';
}
SDL_EXPORT bool SDL_AddHintCallback(const char*, void*, void*) { return true; }
SDL_EXPORT void SDL_RemoveHintCallback(const char*, void*, void*) {}
SDL_EXPORT int SDL_GetVersion() { return 3002000; }
SDL_EXPORT const char* SDL_GetRevision() { return "AndroidMC-SDL3"; }
SDL_EXPORT const char* SDL_GetPlatform() { return "Linux"; }
SDL_EXPORT int SDL_GetNumVideoDrivers() { return 1; }
SDL_EXPORT const char* SDL_GetVideoDriver(int index) { return index == 0 ? "x11" : nullptr; }
SDL_EXPORT const char* SDL_GetCurrentVideoDriver() { return "x11"; }
SDL_EXPORT int SDL_GetSystemTheme() { return 2; }
SDL_EXPORT const char* SDL_GetError() { return sg().lastError.c_str(); }
SDL_EXPORT bool SDL_ClearError() { sg().lastError.clear(); return true; }
SDL_EXPORT bool SDL_SetErrorV(const char* fmt, va_list ap) {
    if (!fmt) return false;
    char buf[512];
    std::vsnprintf(buf, sizeof(buf), fmt, ap);
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().lastError = buf;
    return false;
}
SDL_EXPORT bool SDL_SetError(const char* fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    bool rc = SDL_SetErrorV(fmt, ap);
    va_end(ap);
    return rc;
}
SDL_EXPORT bool SDL_OutOfMemory() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().lastError = "Out of memory";
    return false;
}
SDL_EXPORT void SDL_SetLogOutputFunction(void* fn, void* userdata) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().logOutputFn = fn;
    sg().logOutputUserdata = userdata;
}
SDL_EXPORT void SDL_GetLogOutputFunction(void** fn, void** userdata) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (fn) *fn = sg().logOutputFn;
    if (userdata) *userdata = sg().logOutputUserdata;
}
SDL_EXPORT void* SDL_GetDefaultLogOutputFunction() { return nullptr; }
SDL_EXPORT void SDL_SetLogPriorities(int priority) { sg().logPriority = priority; }
SDL_EXPORT void SDL_SetLogPriority(int, int priority) { sg().logPriority = priority; }
SDL_EXPORT int SDL_GetLogPriority(int) { return sg().logPriority; }
SDL_EXPORT void SDL_ResetLogPriorities() { sg().logPriority = 3; }
SDL_EXPORT bool SDL_SetLogPriorityPrefix(int, const char*) { return true; }
SDL_EXPORT void SDL_LogMessageV(int, int, const char*, va_list) {}
SDL_EXPORT void SDL_LogMessage(int, int, const char*, ...) {}
SDL_EXPORT void SDL_Log(const char*, ...) {}
SDL_EXPORT void SDL_LogTrace(int, const char*, ...) {}
SDL_EXPORT void SDL_LogVerbose(int, const char*, ...) {}
SDL_EXPORT void SDL_LogDebug(int, const char*, ...) {}
SDL_EXPORT void SDL_LogInfo(int, const char*, ...) {}
SDL_EXPORT void SDL_LogWarn(int, const char*, ...) {}
SDL_EXPORT void SDL_LogError(int, const char*, ...) {}
SDL_EXPORT void SDL_LogCritical(int, const char*, ...) {}
SDL_EXPORT void* SDL_malloc(size_t size) { return std::malloc(size); }
SDL_EXPORT void* SDL_calloc(size_t nmemb, size_t size) { return std::calloc(nmemb, size); }
SDL_EXPORT void* SDL_realloc(void* mem, size_t size) { return std::realloc(mem, size); }
SDL_EXPORT void SDL_free(void* mem) { std::free(mem); }
SDL_EXPORT void* SDL_aligned_alloc(size_t alignment, size_t size) {
    if (alignment < sizeof(void*)) alignment = sizeof(void*);
    void* ptr = nullptr;
    if (posix_memalign(&ptr, alignment, size) != 0) return nullptr;
    return ptr;
}
SDL_EXPORT void SDL_aligned_free(void* mem) { std::free(mem); }
SDL_EXPORT void SDL_GetOriginalMemoryFunctions(void** m, void** c, void** r, void** f) {
    if (m) *m = reinterpret_cast<void*>(&std::malloc);
    if (c) *c = reinterpret_cast<void*>(&std::calloc);
    if (r) *r = reinterpret_cast<void*>(&std::realloc);
    if (f) *f = reinterpret_cast<void*>(&std::free);
}
SDL_EXPORT void SDL_GetMemoryFunctions(void** m, void** c, void** r, void** f) {
    SDL_GetOriginalMemoryFunctions(m, c, r, f);
}
SDL_EXPORT bool SDL_SetMemoryFunctions(void*, void*, void*, void*) { return true; }
SDL_EXPORT int SDL_GetNumAllocations() { return 0; }
SDL_EXPORT int SDL_memcmp(const void* s1, const void* s2, size_t len) { return std::memcmp(s1, s2, len); }
SDL_EXPORT void* SDL_memset4(void* dst, uint32_t val, size_t dwords) {
    auto* p = static_cast<uint32_t*>(dst);
    for (size_t i = 0; i < dwords; ++i) p[i] = val;
    return dst;
}
SDL_EXPORT void SDL_qsort(void* base, size_t nmemb, size_t size, int (*cmp)(const void*, const void*)) {
    if (base && cmp) std::qsort(base, nmemb, size, cmp);
}
SDL_EXPORT void SDL_qsort_r(void*, size_t, size_t, void*, void*) {}
SDL_EXPORT void* SDL_bsearch(const void* key, const void* base, size_t nmemb, size_t size, int (*cmp)(const void*, const void*)) {
    return (key && base && cmp) ? std::bsearch(key, base, nmemb, size, cmp) : nullptr;
}
SDL_EXPORT void* SDL_bsearch_r(const void*, const void*, size_t, size_t, void*, void*) { return nullptr; }
SDL_EXPORT uint16_t SDL_crc16(uint16_t crc, const void*, size_t) { return crc; }
SDL_EXPORT uint32_t SDL_crc32(uint32_t crc, const void*, size_t) { return crc; }
SDL_EXPORT uint32_t SDL_murmur3_32(const void*, size_t, uint32_t seed) { return seed; }
SDL_EXPORT void SDL_srand(uint64_t seed) { sg().randState = seed ? seed : 1ULL; }
SDL_EXPORT uint32_t SDL_rand_bits_r(uint64_t* state) {
    uint64_t x = state ? *state : sg().randState;
    x ^= x << 13;
    x ^= x >> 7;
    x ^= x << 17;
    if (state) *state = x;
    else sg().randState = x;
    return static_cast<uint32_t>(x);
}
SDL_EXPORT uint32_t SDL_rand_bits() { return SDL_rand_bits_r(&sg().randState); }
SDL_EXPORT int32_t SDL_rand_r(uint64_t* state, int32_t n) {
    return n > 0 ? static_cast<int32_t>(SDL_rand_bits_r(state) % static_cast<uint32_t>(n)) : 0;
}
SDL_EXPORT int32_t SDL_rand(int32_t n) { return SDL_rand_r(&sg().randState, n); }
SDL_EXPORT float SDL_randf_r(uint64_t* state) {
    return static_cast<float>(SDL_rand_bits_r(state) & 0xFFFFFFu) / 16777216.0f;
}
SDL_EXPORT float SDL_randf() { return SDL_randf_r(&sg().randState); }
SDL_EXPORT void* SDL_GetEnvironment() { return reinterpret_cast<void*>(1); }
SDL_EXPORT void* SDL_CreateEnvironment(bool) { return reinterpret_cast<void*>(1); }
SDL_EXPORT void SDL_DestroyEnvironment(void*) {}
SDL_EXPORT const char* SDL_GetEnvironmentVariable(void*, const char* name) { return name ? getenv(name) : nullptr; }
SDL_EXPORT char** SDL_GetEnvironmentVariables(void*) {
    auto** arr = static_cast<char**>(std::calloc(1, sizeof(char*)));
    return arr;
}
SDL_EXPORT bool SDL_SetEnvironmentVariable(void*, const char* name, const char* value, bool overwrite) {
    return (name && value) ? (setenv(name, value, overwrite ? 1 : 0) == 0) : false;
}
SDL_EXPORT bool SDL_UnsetEnvironmentVariable(void*, const char* name) {
    return name ? (unsetenv(name) == 0) : false;
}
SDL_EXPORT const char* SDL_getenv(const char* name) { return name ? getenv(name) : nullptr; }
SDL_EXPORT const char* SDL_getenv_unsafe(const char* name) { return name ? getenv(name) : nullptr; }
SDL_EXPORT int SDL_setenv_unsafe(const char* name, const char* value, int overwrite) {
    return (name && value) ? setenv(name, value, overwrite) : -1;
}
SDL_EXPORT int SDL_unsetenv_unsafe(const char* name) { return name ? unsetenv(name) : -1; }
SDL_EXPORT uint64_t SDL_GetTicks() { return nowNs() / 1000000ULL; }
SDL_EXPORT uint64_t SDL_GetTicksNS() { return nowNs(); }
SDL_EXPORT uint64_t SDL_GetPerformanceCounter() { return nowNs(); }
SDL_EXPORT uint64_t SDL_GetPerformanceFrequency() { return 1000000000ULL; }
SDL_EXPORT void SDL_Delay(uint32_t ms) {
    struct timespec ts{static_cast<time_t>(ms / 1000u), static_cast<long>((ms % 1000u) * 1000000L)};
    nanosleep(&ts, nullptr);
}
SDL_EXPORT void SDL_DelayNS(uint64_t ns) {
    struct timespec ts{static_cast<time_t>(ns / 1000000000ULL), static_cast<long>(ns % 1000000000ULL)};
    nanosleep(&ts, nullptr);
}
SDL_EXPORT void SDL_DelayPrecise(uint64_t ns) { SDL_DelayNS(ns); }
SDL_EXPORT uint32_t SDL_AddTimer(uint32_t, void*, void*) { return 0u; }
SDL_EXPORT uint32_t SDL_AddTimerNS(uint64_t, void*, void*) { return 0u; }
SDL_EXPORT bool SDL_RemoveTimer(uint32_t) { return false; }
SDL_EXPORT bool SDL_OpenURL(const char*) { return false; }

SDL_EXPORT uint32_t* SDL_GetDisplays(int* count) {
    auto* arr = static_cast<uint32_t*>(std::malloc(sizeof(uint32_t) * 2));
    if (arr) {
        arr[0] = 1;
        arr[1] = 0;
    }
    if (count) *count = arr ? 1 : 0;
    return arr;
}

SDL_EXPORT uint32_t SDL_GetPrimaryDisplay() { return 1; }
SDL_EXPORT uint32_t SDL_GetDisplayProperties(uint32_t) { return 1u; }
SDL_EXPORT const char* SDL_GetDisplayName(uint32_t) { return "Android Display"; }
SDL_EXPORT float SDL_GetDisplayContentScale(uint32_t) { return 1.0f; }
SDL_EXPORT int SDL_GetNaturalDisplayOrientation(uint32_t) { return 1; }
SDL_EXPORT int SDL_GetCurrentDisplayOrientation(uint32_t) { return 1; }
SDL_EXPORT uint32_t SDL_GetDisplayForPoint(const void*) { return 1u; }
SDL_EXPORT uint32_t SDL_GetDisplayForRect(const void*) { return 1u; }

SDL_EXPORT const SdlDisplayMode* SDL_GetDesktopDisplayMode(uint32_t) {
    return &sg().displayMode;
}

SDL_EXPORT const SdlDisplayMode* SDL_GetCurrentDisplayMode(uint32_t) {
    return &sg().displayMode;
}

SDL_EXPORT bool SDL_GetClosestFullscreenDisplayMode(uint32_t, int, int, float, bool, SdlDisplayMode* closest) {
    if (closest) *closest = sg().displayMode;
    return true;
}

SDL_EXPORT bool SDL_GetDisplayBounds(uint32_t, SdlRect* rect) {
    if (rect) {
        rect->x = 0;
        rect->y = 0;
        rect->w = sg().displayMode.w;
        rect->h = sg().displayMode.h;
    }
    return true;
}

SDL_EXPORT bool SDL_GetDisplayUsableBounds(uint32_t displayID, SdlRect* rect) {
    return SDL_GetDisplayBounds(displayID, rect);
}

SDL_EXPORT SdlDisplayMode** SDL_GetFullscreenDisplayModes(uint32_t, int* count) {
    auto** arr = static_cast<SdlDisplayMode**>(std::malloc(sizeof(SdlDisplayMode*) * 2));
    if (arr) {
        arr[0] = &sg().displayMode;
        arr[1] = nullptr;
    }
    if (count) *count = arr ? 1 : 0;
    return arr;
}

SDL_EXPORT const SdlPixelFormatDetails* SDL_GetPixelFormatDetails(uint32_t) {
    return &sg().pixelFmt;
}
SDL_EXPORT const char* SDL_GetPixelFormatName(uint32_t) { return "SDL_PIXELFORMAT_RGBA8888"; }
SDL_EXPORT bool SDL_GetMasksForPixelFormat(uint32_t, int* bpp, uint32_t* r, uint32_t* g, uint32_t* b, uint32_t* a) {
    if (bpp) *bpp = 32;
    if (r) *r = 0xFF000000u;
    if (g) *g = 0x00FF0000u;
    if (b) *b = 0x0000FF00u;
    if (a) *a = 0x000000FFu;
    return true;
}
SDL_EXPORT uint32_t SDL_GetPixelFormatForMasks(int, uint32_t, uint32_t, uint32_t, uint32_t) {
    return kSdlPixelFormatRgba8888;
}
SDL_EXPORT void* SDL_CreatePalette(int) { return nullptr; }
SDL_EXPORT bool SDL_SetPaletteColors(void*, const void*, int, int) { return true; }
SDL_EXPORT void SDL_DestroyPalette(void*) {}
SDL_EXPORT uint32_t SDL_MapRGB(const SdlPixelFormatDetails*, const void*, uint8_t r, uint8_t g, uint8_t b) {
    return (static_cast<uint32_t>(r) << 24) | (static_cast<uint32_t>(g) << 16) | (static_cast<uint32_t>(b) << 8) | 0xFFu;
}
SDL_EXPORT uint32_t SDL_MapRGBA(const SdlPixelFormatDetails*, const void*, uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
    return (static_cast<uint32_t>(r) << 24) | (static_cast<uint32_t>(g) << 16) | (static_cast<uint32_t>(b) << 8) | static_cast<uint32_t>(a);
}
SDL_EXPORT void SDL_GetRGB(uint32_t pixel, const SdlPixelFormatDetails*, const void*, uint8_t* r, uint8_t* g, uint8_t* b) {
    if (r) *r = static_cast<uint8_t>((pixel >> 24) & 0xFFu);
    if (g) *g = static_cast<uint8_t>((pixel >> 16) & 0xFFu);
    if (b) *b = static_cast<uint8_t>((pixel >> 8) & 0xFFu);
}
SDL_EXPORT void SDL_GetRGBA(uint32_t pixel, const SdlPixelFormatDetails*, const void*, uint8_t* r, uint8_t* g, uint8_t* b, uint8_t* a) {
    SDL_GetRGB(pixel, nullptr, nullptr, r, g, b);
    if (a) *a = static_cast<uint8_t>(pixel & 0xFFu);
}

SDL_EXPORT void* SDL_CreateWindow(const char* title, int w, int h, uint64_t flags) {
    auto* win = new SdlWindowState();
    win->flags = flags;
    win->hidden = (flags & kSdlWindowHidden) != 0;
    win->title = title ? title : "Minecraft";
    {
        std::lock_guard<std::mutex> lock(sg().mutex);
        win->id = sg().nextWindowId++;
        win->propsId = sg().nextPropId++;
        sg().windows.push_back(win);
        if (win->hidden && (flags & kSdlWindowOpenGl) != 0) {
            win->width = w > 0 ? w : 480;
            win->height = h > 0 ? h : 480;
        } else {
            ANativeWindow* nw = resolveNativeWindowLocked();
            int nwW = nw ? ANativeWindow_getWidth(nw) : sg().displayMode.w;
            int nwH = nw ? ANativeWindow_getHeight(nw) : sg().displayMode.h;
            win->width = nwW > 0 ? nwW : (w > 0 ? w : 1280);
            win->height = nwH > 0 ? nwH : (h > 0 ? h : 720);
            sg().displayMode.w = win->width;
            sg().displayMode.h = win->height;
            sg().activeWindow.store(win, std::memory_order_release);
        }
    }
    if ((flags & kSdlWindowOpenGl) != 0) {
        ensureWindowEglSurface(win);
    }
    if (!win->hidden) {
        std::printf("[SDL3] Created window %p (%dx%d, flags=0x%llx)\n",
                    static_cast<void*>(win), win->width, win->height,
                    static_cast<unsigned long long>(flags));
        std::fflush(stdout);
    }
    return win;
}

SDL_EXPORT void* SDL_CreatePopupWindow(void*, int, int, int w, int h, uint64_t flags) {
    return SDL_CreateWindow("", w, h, flags);
}

SDL_EXPORT void SDL_DestroyWindow(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (!win) return;
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (win->surface != EGL_NO_SURFACE && sg().egl.display != EGL_NO_DISPLAY) {
        if (sg().currentGlWindow == win && sg().egl.makeCurrent) {
            sg().egl.makeCurrent(sg().egl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            sg().currentGlWindow = nullptr;
            sg().currentGlContext = EGL_NO_CONTEXT;
        }
        if (sg().egl.destroySurface) {
            sg().egl.destroySurface(sg().egl.display, win->surface);
        }
        win->surface = EGL_NO_SURFACE;
    }
    if (win->boundWindow) {
        ANativeWindow_release(win->boundWindow);
        win->boundWindow = nullptr;
    }
    auto it = std::find(sg().windows.begin(), sg().windows.end(), win);
    if (it != sg().windows.end()) sg().windows.erase(it);
    if (sg().activeWindow.load(std::memory_order_acquire) == win) {
        sg().activeWindow.store(nullptr, std::memory_order_release);
        sg().surfaceDetached = true;
        sg().surfaceCv.notify_all();
    }
    delete win;
}

SDL_EXPORT bool SDL_ShowWindow(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (!win) return false;
    if (win->hidden) {
        win->hidden = false;
        if (win->surface != EGL_NO_SURFACE && sg().egl.destroySurface && sg().egl.display != EGL_NO_DISPLAY) {
            sg().egl.destroySurface(sg().egl.display, win->surface);
            win->surface = EGL_NO_SURFACE;
        }
        {
            std::lock_guard<std::mutex> lock(sg().mutex);
            ANativeWindow* nw = resolveNativeWindowLocked();
            int nwW = nw ? ANativeWindow_getWidth(nw) : sg().displayMode.w;
            int nwH = nw ? ANativeWindow_getHeight(nw) : sg().displayMode.h;
            if (nwW > 0 && nwH > 0) {
                win->width = nwW;
                win->height = nwH;
                sg().displayMode.w = nwW;
                sg().displayMode.h = nwH;
            }
            sg().activeWindow.store(win, std::memory_order_release);
            QueuedSdlEvent q;
            q.ev.window = {kSdlEventWindowResized, 0, nowNs(), win->id, win->width, win->height};
            pushSdlEventLocked(q);
            q.ev.window.type = kSdlEventWindowPixelSizeChanged;
            pushSdlEventLocked(q);
        }
        if ((win->flags & kSdlWindowOpenGl) != 0) {
            ensureWindowEglSurface(win);
        }
    }
    return true;
}

SDL_EXPORT bool SDL_HideWindow(void*) { return true; }
SDL_EXPORT bool SDL_SyncWindow(void*) { return true; }
SDL_EXPORT bool SDL_SetWindowTitle(void* handle, const char* title) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win && title) win->title = title;
    return true;
}
SDL_EXPORT const char* SDL_GetWindowTitle(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win ? win->title.c_str() : "";
}
SDL_EXPORT bool SDL_SetWindowIcon(void*, void*) { return true; }
SDL_EXPORT bool SDL_SetWindowSize(void*, int, int) { return true; }
SDL_EXPORT bool SDL_SetWindowMaximumSize(void* handle, int w, int h) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win) { win->maxWidth = w; win->maxHeight = h; }
    return true;
}
SDL_EXPORT bool SDL_GetWindowMaximumSize(void* handle, int* w, int* h) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (w) *w = win ? win->maxWidth : 0;
    if (h) *h = win ? win->maxHeight : 0;
    return true;
}
SDL_EXPORT bool SDL_SetWindowMinimumSize(void* handle, int w, int h) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win) { win->minWidth = w; win->minHeight = h; }
    return true;
}
SDL_EXPORT bool SDL_GetWindowMinimumSize(void* handle, int* w, int* h) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (w) *w = win ? win->minWidth : 0;
    if (h) *h = win ? win->minHeight : 0;
    return true;
}
SDL_EXPORT bool SDL_SetWindowPosition(void*, int, int) { return true; }
SDL_EXPORT bool SDL_SetWindowResizable(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowBordered(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowAlwaysOnTop(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowAspectRatio(void*, float, float) { return true; }
SDL_EXPORT bool SDL_GetWindowAspectRatio(void*, float* minA, float* maxA) {
    if (minA) *minA = 0.0f;
    if (maxA) *maxA = 0.0f;
    return true;
}
SDL_EXPORT bool SDL_GetWindowBordersSize(void*, int* t, int* l, int* b, int* r) {
    if (t) *t = 0;
    if (l) *l = 0;
    if (b) *b = 0;
    if (r) *r = 0;
    return true;
}
SDL_EXPORT bool SDL_SetWindowFullscreen(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowFullscreenMode(void*, const SdlDisplayMode*) { return true; }
SDL_EXPORT bool SDL_SetWindowParent(void*, void*) { return true; }
SDL_EXPORT void* SDL_GetWindowParent(void*) { return nullptr; }
SDL_EXPORT bool SDL_SetWindowModal(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowFocusable(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowFillDocument(void*, bool) { return true; }
SDL_EXPORT bool SDL_SetWindowOpacity(void* handle, float opacity) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win) win->opacity = opacity;
    return true;
}
SDL_EXPORT float SDL_GetWindowOpacity(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win ? win->opacity : 1.0f;
}
SDL_EXPORT bool SDL_SetWindowMouseGrab(void* handle, bool grabbed) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win) win->mouseGrab = grabbed;
    return true;
}
SDL_EXPORT bool SDL_GetWindowMouseGrab(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win && win->mouseGrab;
}
SDL_EXPORT bool SDL_SetWindowKeyboardGrab(void* handle, bool grabbed) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win) win->keyboardGrab = grabbed;
    return true;
}
SDL_EXPORT bool SDL_GetWindowKeyboardGrab(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win && win->keyboardGrab;
}
SDL_EXPORT void* SDL_GetGrabbedWindow() {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    return (win && (win->mouseGrab || win->keyboardGrab)) ? win : nullptr;
}
SDL_EXPORT bool SDL_SetWindowMouseRect(void*, const SdlRect*) { return true; }
SDL_EXPORT const SdlRect* SDL_GetWindowMouseRect(void*) { return nullptr; }
SDL_EXPORT bool SDL_SetWindowHitTest(void*, void*, void*) { return true; }
SDL_EXPORT bool SDL_SetWindowShape(void*, void*) { return true; }
SDL_EXPORT bool SDL_FlashWindow(void*, int) { return true; }
SDL_EXPORT bool SDL_SetWindowProgressState(void*, int) { return true; }
SDL_EXPORT int SDL_GetWindowProgressState(void*) { return 0; }
SDL_EXPORT bool SDL_SetWindowProgressValue(void*, float) { return true; }
SDL_EXPORT float SDL_GetWindowProgressValue(void*) { return 0.0f; }
SDL_EXPORT bool SDL_ShowWindowSystemMenu(void*, int, int) { return true; }
SDL_EXPORT void* SDL_GetWindowICCProfile(void*, size_t* size) {
    if (size) *size = 0;
    return nullptr;
}
SDL_EXPORT bool SDL_GetWindowSafeArea(void* handle, SdlRect* rect) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (rect) {
        rect->x = 0;
        rect->y = 0;
        rect->w = win ? win->width : sg().displayMode.w;
        rect->h = win ? win->height : sg().displayMode.h;
    }
    return true;
}
SDL_EXPORT bool SDL_WindowHasSurface(void*) { return false; }
SDL_EXPORT void* SDL_GetWindowSurface(void*) { return nullptr; }
SDL_EXPORT bool SDL_SetWindowSurfaceVSync(void*, int) { return true; }
SDL_EXPORT bool SDL_GetWindowSurfaceVSync(void*, int* vsync) {
    if (vsync) *vsync = 0;
    return true;
}
SDL_EXPORT bool SDL_UpdateWindowSurface(void*) { return true; }
SDL_EXPORT bool SDL_UpdateWindowSurfaceRects(void*, const SdlRect*, int) { return true; }
SDL_EXPORT bool SDL_DestroyWindowSurface(void*) { return true; }
SDL_EXPORT bool SDL_ScreenSaverEnabled() { return sg().screenSaverEnabled; }
SDL_EXPORT bool SDL_EnableScreenSaver() { sg().screenSaverEnabled = true; return true; }
SDL_EXPORT bool SDL_DisableScreenSaver() { sg().screenSaverEnabled = false; return true; }
SDL_EXPORT bool SDL_RaiseWindow(void*) { return true; }
SDL_EXPORT bool SDL_RestoreWindow(void*) { return true; }
SDL_EXPORT bool SDL_MaximizeWindow(void*) { return true; }
SDL_EXPORT bool SDL_MinimizeWindow(void*) { return true; }

SDL_EXPORT uint32_t SDL_GetWindowID(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win ? win->id : 0u;
}
SDL_EXPORT void* SDL_GetWindowFromID(uint32_t id) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    for (auto* w : sg().windows) {
        if (w->id == id) return w;
    }
    return nullptr;
}
SDL_EXPORT void** SDL_GetWindows(int* count) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    size_t n = sg().windows.size();
    auto** arr = static_cast<void**>(std::malloc(sizeof(void*) * (n + 1)));
    if (arr) {
        for (size_t i = 0; i < n; ++i) arr[i] = sg().windows[i];
        arr[n] = nullptr;
    }
    if (count) *count = arr ? static_cast<int>(n) : 0;
    return arr;
}
SDL_EXPORT uint32_t SDL_GetWindowPixelFormat(void*) { return kSdlPixelFormatRgba8888; }
SDL_EXPORT uint64_t SDL_GetWindowFlags(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win ? win->flags : 0ULL;
}
SDL_EXPORT uint32_t SDL_GetDisplayForWindow(void*) { return 1u; }
SDL_EXPORT const SdlDisplayMode* SDL_GetWindowFullscreenMode(void*) { return nullptr; }
SDL_EXPORT float SDL_GetWindowPixelDensity(void*) { return 1.0f; }
SDL_EXPORT float SDL_GetWindowDisplayScale(void*) { return 1.0f; }

SDL_EXPORT bool SDL_GetWindowPosition(void*, int* x, int* y) {
    if (x) *x = 0;
    if (y) *y = 0;
    return true;
}

SDL_EXPORT bool SDL_GetWindowSize(void* handle, int* w, int* h) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (w) *w = win ? win->width : sg().displayMode.w;
    if (h) *h = win ? win->height : sg().displayMode.h;
    return true;
}

SDL_EXPORT bool SDL_GetWindowSizeInPixels(void* handle, int* w, int* h) {
    return SDL_GetWindowSize(handle, w, h);
}

SDL_EXPORT uint32_t SDL_GetGlobalProperties() { return 1u; }
SDL_EXPORT uint32_t SDL_CreateProperties() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    uint32_t id = sg().nextPropId++;
    sg().properties[id] = SdlPropertyGroup{};
    return id;
}
SDL_EXPORT void SDL_DestroyProperties(uint32_t props) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().properties.erase(props);
}
SDL_EXPORT bool SDL_CopyProperties(uint32_t src, uint32_t dst) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(src);
    if (it == sg().properties.end()) return false;
    auto& target = sg().properties[dst];
    for (const auto& kv : it->second.entries) target.entries[kv.first] = kv.second;
    return true;
}
SDL_EXPORT bool SDL_LockProperties(uint32_t) { return true; }
SDL_EXPORT void SDL_UnlockProperties(uint32_t) {}
SDL_EXPORT bool SDL_HasProperty(uint32_t props, const char* name) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    return it != sg().properties.end() && it->second.entries.count(name) > 0;
}
SDL_EXPORT int SDL_GetPropertyType(uint32_t props, const char* name) {
    if (!name) return 0;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it == sg().properties.end()) return 0;
    auto vit = it->second.entries.find(name);
    return vit != it->second.entries.end() ? vit->second.type : 0;
}
SDL_EXPORT bool SDL_ClearProperty(uint32_t props, const char* name) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it != sg().properties.end()) it->second.entries.erase(name);
    return true;
}
SDL_EXPORT bool SDL_EnumerateProperties(uint32_t props, void (*cb)(void*, uint32_t, const char*), void* userdata) {
    if (!cb) return true;
    std::vector<std::string> keys;
    {
        std::lock_guard<std::mutex> lock(sg().mutex);
        auto it = sg().properties.find(props);
        if (it != sg().properties.end()) {
            for (const auto& kv : it->second.entries) keys.push_back(kv.first);
        }
    }
    for (const auto& k : keys) cb(userdata, props, k.c_str());
    return true;
}
SDL_EXPORT bool SDL_SetPointerProperty(uint32_t props, const char* name, void* value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto& e = sg().properties[props].entries[name];
    e.type = 1;
    e.ptr = value;
    return true;
}
SDL_EXPORT bool SDL_SetPointerPropertyWithCleanup(uint32_t props, const char* name, void* value, void*, void*) {
    return SDL_SetPointerProperty(props, name, value);
}
SDL_EXPORT bool SDL_SetStringProperty(uint32_t props, const char* name, const char* value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto& e = sg().properties[props].entries[name];
    e.type = 2;
    e.str = value ? value : "";
    return true;
}
SDL_EXPORT bool SDL_SetNumberProperty(uint32_t props, const char* name, int64_t value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto& e = sg().properties[props].entries[name];
    e.type = 3;
    e.num = value;
    return true;
}
SDL_EXPORT bool SDL_SetFloatProperty(uint32_t props, const char* name, float value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto& e = sg().properties[props].entries[name];
    e.type = 4;
    e.flt = value;
    return true;
}
SDL_EXPORT bool SDL_SetBooleanProperty(uint32_t props, const char* name, bool value) {
    if (!name) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto& e = sg().properties[props].entries[name];
    e.type = 5;
    e.bln = value;
    return true;
}
SDL_EXPORT uint32_t SDL_GetWindowProperties(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win ? win->propsId : 1u;
}
SDL_EXPORT void* SDL_GetPointerProperty(uint32_t props, const char* name, void* defaultValue) {
    if (!name) return defaultValue;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it == sg().properties.end()) return defaultValue;
    auto vit = it->second.entries.find(name);
    return (vit != it->second.entries.end() && vit->second.type == 1) ? vit->second.ptr : defaultValue;
}
SDL_EXPORT const char* SDL_GetStringProperty(uint32_t props, const char* name, const char* defaultValue) {
    if (!name) return defaultValue;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it == sg().properties.end()) return defaultValue;
    auto vit = it->second.entries.find(name);
    return (vit != it->second.entries.end() && vit->second.type == 2) ? vit->second.str.c_str() : defaultValue;
}
SDL_EXPORT int64_t SDL_GetNumberProperty(uint32_t props, const char* name, int64_t defaultValue) {
    if (!name) return defaultValue;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it == sg().properties.end()) return defaultValue;
    auto vit = it->second.entries.find(name);
    return (vit != it->second.entries.end() && vit->second.type == 3) ? vit->second.num : defaultValue;
}
SDL_EXPORT float SDL_GetFloatProperty(uint32_t props, const char* name, float defaultValue) {
    if (!name) return defaultValue;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it == sg().properties.end()) return defaultValue;
    auto vit = it->second.entries.find(name);
    return (vit != it->second.entries.end() && vit->second.type == 4) ? vit->second.flt : defaultValue;
}
SDL_EXPORT bool SDL_GetBooleanProperty(uint32_t props, const char* name, bool defaultValue) {
    if (!name) return defaultValue;
    std::lock_guard<std::mutex> lock(sg().mutex);
    auto it = sg().properties.find(props);
    if (it == sg().properties.end()) return defaultValue;
    auto vit = it->second.entries.find(name);
    return (vit != it->second.entries.end() && vit->second.type == 5) ? vit->second.bln : defaultValue;
}

SDL_EXPORT void* SDL_CreateWindowWithProperties(uint32_t props) {
    const char* title = SDL_GetStringProperty(props, "SDL.window.create.title", "Minecraft");
    int w = static_cast<int>(SDL_GetNumberProperty(props, "SDL.window.create.width", 1280));
    int h = static_cast<int>(SDL_GetNumberProperty(props, "SDL.window.create.height", 720));
    uint64_t flags = static_cast<uint64_t>(SDL_GetNumberProperty(props, "SDL.window.create.flags", 0));
    if (SDL_GetBooleanProperty(props, "SDL.window.create.opengl", false)) flags |= kSdlWindowOpenGl;
    if (SDL_GetBooleanProperty(props, "SDL.window.create.hidden", false)) flags |= kSdlWindowHidden;
    return SDL_CreateWindow(title, w, h, flags);
}

SDL_EXPORT bool SDL_GL_LoadLibrary(const char*) {
    return sg().egl.load();
}

SDL_EXPORT void SDL_GL_UnloadLibrary() {}

SDL_EXPORT bool SDL_GL_SetAttribute(int attr, int value) {
    if (attr >= 0 && attr < 32) sg().glAttrs[attr] = value;
    return true;
}

SDL_EXPORT bool SDL_GL_GetAttribute(int attr, int* value) {
    if (value) {
        if (attr >= 0 && attr < 32 && sg().glAttrs[attr] != 0) *value = sg().glAttrs[attr];
        else if (attr == 6) *value = 24;
        else if (attr == 7) *value = 8;
        else *value = 0;
    }
    return true;
}

SDL_EXPORT void SDL_GL_ResetAttributes() {
    std::memset(sg().glAttrs, 0, sizeof(sg().glAttrs));
}

SDL_EXPORT void* SDL_GL_CreateContext(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (!win || !sg().egl.load()) return nullptr;
    if (!ensureWindowEglSurface(win)) return nullptr;
    const EGLint ctxAttribs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    EGLContext ctx = sg().egl.createContext(sg().egl.display, sg().egl.config, EGL_NO_CONTEXT, ctxAttribs);
    if (ctx == EGL_NO_CONTEXT) return nullptr;
    if (!sg().egl.makeCurrent(sg().egl.display, win->surface, win->surface, ctx)) {
        if (sg().egl.destroyContext) sg().egl.destroyContext(sg().egl.display, ctx);
        return nullptr;
    }
    win->context = ctx;
    sg().currentGlWindow = win;
    sg().currentGlContext = ctx;
    const char* uncappedEnv = getenv("ANDROIDMC_UNCAPPED_FPS");
    if (uncappedEnv && uncappedEnv[0] == '1') {
        sg().swapInterval = 0;
        if (sg().egl.swapInterval) sg().egl.swapInterval(sg().egl.display, 0);
    }
    return ctx;
}

SDL_EXPORT bool SDL_GL_DestroyContext(void* ctx) {
    if (!ctx || sg().egl.display == EGL_NO_DISPLAY) return true;
    if (sg().currentGlContext == static_cast<EGLContext>(ctx)) {
        if (sg().egl.makeCurrent) sg().egl.makeCurrent(sg().egl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        sg().currentGlWindow = nullptr;
        sg().currentGlContext = EGL_NO_CONTEXT;
    }
    if (sg().egl.destroyContext) sg().egl.destroyContext(sg().egl.display, static_cast<EGLContext>(ctx));
    return true;
}

SDL_EXPORT bool SDL_GL_MakeCurrent(void* handle, void* ctx) {
    if (!sg().egl.load()) return false;
    if (!handle || !ctx) {
        sg().currentGlWindow = nullptr;
        sg().currentGlContext = EGL_NO_CONTEXT;
        return sg().egl.makeCurrent(sg().egl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT) == EGL_TRUE;
    }
    auto* win = static_cast<SdlWindowState*>(handle);
    win->context = static_cast<EGLContext>(ctx);
    if (!win->hidden && (sg().surfaceLost || sg().surfaceNeedsRebind || win->surface == EGL_NO_SURFACE)) {
        if (win->surface == EGL_NO_SURFACE && !sg().surfaceLost) {
            if (!ensureWindowEglSurface(win)) return false;
        } else {
            bool ok = syncSdlSurfaceOnRenderThread(win);
            if (ok) {
                sg().currentGlWindow = win;
                sg().currentGlContext = win->context;
            }
            return ok;
        }
    } else if (win->surface == EGL_NO_SURFACE) {
        if (!ensureWindowEglSurface(win)) return false;
    }
    bool ok = sg().egl.makeCurrent(sg().egl.display, win->surface, win->surface, win->context) == EGL_TRUE;
    if (ok) {
        sg().currentGlWindow = win;
        sg().currentGlContext = win->context;
    }
    return ok;
}

SDL_EXPORT void* SDL_GL_GetCurrentWindow() { return sg().currentGlWindow; }
SDL_EXPORT void* SDL_GL_GetCurrentContext() { return sg().currentGlContext; }

SDL_EXPORT void* SDL_EGL_GetCurrentDisplay() { return sg().egl.display; }
SDL_EXPORT void* SDL_EGL_GetCurrentConfig() { return sg().egl.config; }
SDL_EXPORT void* SDL_EGL_GetWindowSurface(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win ? win->surface : EGL_NO_SURFACE;
}
SDL_EXPORT void* SDL_EGL_GetProcAddress(const char* proc) {
    return (proc && sg().egl.getProcAddress) ? sg().egl.getProcAddress(proc) : nullptr;
}
SDL_EXPORT void SDL_EGL_SetAttributeCallbacks(void*, void*, void*, void*) {}

SDL_EXPORT bool SDL_GL_SetSwapInterval(int interval) {
    int eff = amc::adpf::desiredSwapInterval(interval);
    sg().swapInterval = eff;
    if (sg().egl.display != EGL_NO_DISPLAY && sg().egl.swapInterval) {
        sg().egl.swapInterval(sg().egl.display, eff);
    }
    return true;
}

SDL_EXPORT bool SDL_GL_GetSwapInterval(int* interval) {
    if (interval) *interval = sg().swapInterval.load();
    return true;
}

SDL_EXPORT bool SDL_GL_SwapWindow(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (!win || sg().egl.display == EGL_NO_DISPLAY) return false;
    if (!win->hidden && (sg().surfaceLost || sg().surfaceNeedsRebind || win->surface == EGL_NO_SURFACE)) {
        if (!syncSdlSurfaceOnRenderThread(win)) return true;
    }
    if (win->surface != EGL_NO_SURFACE) {
        if (amc::adpf::swapIntervalDirty().exchange(false, std::memory_order_acq_rel)) {
            int eff = amc::adpf::desiredSwapInterval(sg().swapInterval.load());
            if (sg().egl.swapInterval) sg().egl.swapInterval(sg().egl.display, eff);
        }
        amc::adpf::endFrameWork();
        if (!sg().egl.swapBuffers(sg().egl.display, win->surface)) {
            EGLint err = sg().egl.getError ? sg().egl.getError() : EGL_SUCCESS;
            if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
                std::lock_guard<std::mutex> lock(sg().mutex);
                sg().surfaceNeedsRebind = true;
            }
        }
        amc::adpf::paceFrame();
        amc::adpf::beginFrameWork();
    }
    return true;
}

SDL_EXPORT void* SDL_GL_GetProcAddress(const char* proc) {
    if (!proc) return nullptr;
    if (sg().egl.glHandle) {
        void* p = dlsym(sg().egl.glHandle, proc);
        if (p) return p;
    }
    if (sg().egl.getProcAddress) {
        void* p = sg().egl.getProcAddress(proc);
        if (p) return p;
    }
    return dlsym(RTLD_DEFAULT, proc);
}

SDL_EXPORT bool SDL_GL_ExtensionSupported(const char*) { return true; }

SDL_EXPORT bool SDL_Vulkan_LoadLibrary(const char* path) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (!sg().vkHandle) {
        sg().vkHandle = dlopen((path && path[0]) ? path : "libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        if (!sg().vkHandle) sg().vkHandle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (!sg().vkHandle) {
        sg().lastError = "Failed to load libvulkan.so";
        return false;
    }
    sg().vkGetInstanceProcAddr = reinterpret_cast<VkGetInstanceProcAddrFn>(
        dlsym(sg().vkHandle, "vkGetInstanceProcAddr"));
    return sg().vkGetInstanceProcAddr != nullptr;
}

SDL_EXPORT void SDL_Vulkan_UnloadLibrary() {}

SDL_EXPORT void* SDL_Vulkan_GetVkGetInstanceProcAddr() {
    if (!sg().vkGetInstanceProcAddr) SDL_Vulkan_LoadLibrary(nullptr);
    return reinterpret_cast<void*>(sg().vkGetInstanceProcAddr);
}

SDL_EXPORT const char* const* SDL_Vulkan_GetInstanceExtensions(uint32_t* count) {
    static const char* kExts[2] = {"VK_KHR_surface", "VK_KHR_android_surface"};
    if (count) *count = 2;
    return kExts;
}

SDL_EXPORT bool SDL_Vulkan_GetPresentationSupport(void*, void*, uint32_t) {
    return true;
}

SDL_EXPORT bool SDL_Vulkan_CreateSurface(void* window, void* instance, const void* allocator, uint64_t* surface) {
    if (!instance || !surface) return false;
    if (!sg().vkGetInstanceProcAddr && !SDL_Vulkan_LoadLibrary(nullptr)) return false;
    auto createFn = reinterpret_cast<VkCreateAndroidSurfaceKhrFn>(
        sg().vkGetInstanceProcAddr(instance, "vkCreateAndroidSurfaceKHR"));
    if (!createFn) {
        sg().lastError = "vkCreateAndroidSurfaceKHR unavailable";
        return false;
    }
    ANativeWindow* nw = nullptr;
    {
        std::unique_lock<std::mutex> lock(sg().mutex);
        nw = resolveNativeWindowLocked();
        if (!nw) {
            sg().surfaceCv.wait_for(lock, std::chrono::seconds(5), [] {
                return resolveNativeWindowLocked() != nullptr;
            });
            nw = resolveNativeWindowLocked();
        }
        if (nw) ANativeWindow_acquire(nw);
    }
    if (!nw) {
        sg().lastError = "ANativeWindow unavailable for Vulkan surface";
        return false;
    }
    VkAndroidSurfaceCreateInfoKHR ci{};
    ci.sType = 1000008000u;
    ci.pNext = nullptr;
    ci.flags = 0;
    ci.window = nw;
    int32_t rc = createFn(instance, &ci, allocator, surface);
    if (auto* win = static_cast<SdlWindowState*>(window)) {
        std::lock_guard<std::mutex> lock(sg().mutex);
        if (win->boundWindow) ANativeWindow_release(win->boundWindow);
        win->boundWindow = nw;
    } else {
        ANativeWindow_release(nw);
    }
    return rc == 0;
}

SDL_EXPORT void SDL_Vulkan_DestroySurface(void* instance, uint64_t surface, const void* allocator) {
    if (!instance || !surface || !sg().vkGetInstanceProcAddr) return;
    auto destroyFn = reinterpret_cast<VkDestroySurfaceKhrFn>(
        sg().vkGetInstanceProcAddr(instance, "vkDestroySurfaceKHR"));
    if (destroyFn) destroyFn(instance, surface, allocator);
}

SDL_EXPORT void SDL_PumpEvents() {
    auto* win = sg().activeWindow.load(std::memory_order_acquire);
    if (win && !win->hidden && (win->flags & kSdlWindowOpenGl) != 0) {
        if (sg().surfaceLost || sg().surfaceNeedsRebind || win->surface == EGL_NO_SURFACE) {
            syncSdlSurfaceOnRenderThread(win);
        }
    }
}

SDL_EXPORT bool SDL_PollEvent(SdlEvent* out) {
    if (!sg().hasPendingEvents.load(std::memory_order_acquire)) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (sg().events.empty()) {
        sg().hasPendingEvents.store(false, std::memory_order_release);
        return false;
    }
    QueuedSdlEvent q = std::move(sg().events.front());
    sg().events.pop_front();
    if (sg().events.empty()) {
        sg().hasPendingEvents.store(false, std::memory_order_release);
    }
    if (out) {
        *out = q.ev;
        if (q.ev.type == kSdlEventTextInput) {
            char* slot = sg().textPool[sg().textPoolIdx++ & 7];
            size_t n = std::min(q.text.size(), size_t{15});
            std::memcpy(slot, q.text.data(), n);
            slot[n] = '\0';
            out->text.text = slot;
        }
    }
    return true;
}

SDL_EXPORT void SDL_FlushEvents(uint32_t minType, uint32_t maxType) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    for (auto it = sg().events.begin(); it != sg().events.end();) {
        if (it->ev.type >= minType && it->ev.type <= maxType) it = sg().events.erase(it);
        else ++it;
    }
    sg().hasPendingEvents.store(!sg().events.empty(), std::memory_order_release);
}
SDL_EXPORT void SDL_FlushEvent(uint32_t type) { SDL_FlushEvents(type, type); }
SDL_EXPORT bool SDL_HasEvents(uint32_t minType, uint32_t maxType) {
    if (!sg().hasPendingEvents.load(std::memory_order_acquire)) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    for (const auto& q : sg().events) {
        if (q.ev.type >= minType && q.ev.type <= maxType) return true;
    }
    return false;
}
SDL_EXPORT bool SDL_HasEvent(uint32_t type) { return SDL_HasEvents(type, type); }
SDL_EXPORT bool SDL_PushEvent(SdlEvent* ev) {
    if (!ev) return false;
    std::lock_guard<std::mutex> lock(sg().mutex);
    QueuedSdlEvent q;
    q.ev = *ev;
    pushSdlEventLocked(std::move(q));
    return true;
}
SDL_EXPORT int SDL_PeepEvents(SdlEvent* events, int numevents, int action, uint32_t minType, uint32_t maxType) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (action == 0) {
        int added = 0;
        for (int i = 0; i < numevents && events; ++i) {
            QueuedSdlEvent q;
            q.ev = events[i];
            pushSdlEventLocked(std::move(q));
            ++added;
        }
        return added;
    }
    int count = 0;
    for (auto it = sg().events.begin(); it != sg().events.end() && count < numevents;) {
        if (it->ev.type >= minType && it->ev.type <= maxType) {
            if (events) events[count] = it->ev;
            ++count;
            if (action == 2) it = sg().events.erase(it);
            else ++it;
        } else {
            ++it;
        }
    }
    sg().hasPendingEvents.store(!sg().events.empty(), std::memory_order_release);
    return count;
}
SDL_EXPORT bool SDL_WaitEvent(SdlEvent* ev) {
    if (SDL_PollEvent(ev)) return true;
    SDL_Delay(1);
    return SDL_PollEvent(ev);
}
SDL_EXPORT bool SDL_WaitEventTimeout(SdlEvent* ev, int32_t timeoutMs) {
    if (SDL_PollEvent(ev)) return true;
    if (timeoutMs > 0) SDL_Delay(static_cast<uint32_t>(std::min(timeoutMs, 16)));
    return SDL_PollEvent(ev);
}
SDL_EXPORT void* SDL_GetWindowFromEvent(const SdlEvent* ev) {
    if (!ev) return nullptr;
    uint32_t t = ev->type;
    if ((t >= 0x200u && t < 0x500u)) {
        void* w = SDL_GetWindowFromID(ev->window.windowID);
        if (w) return w;
    }
    return sg().activeWindow.load(std::memory_order_acquire);
}
SDL_EXPORT void SDL_SetEventFilter(void*, void*) {}
SDL_EXPORT bool SDL_GetEventFilter(void** filter, void** userdata) {
    if (filter) *filter = nullptr;
    if (userdata) *userdata = nullptr;
    return false;
}
SDL_EXPORT bool SDL_AddEventWatch(void*, void*) { return true; }
SDL_EXPORT void SDL_RemoveEventWatch(void*, void*) {}
SDL_EXPORT void SDL_FilterEvents(void*, void*) {}
SDL_EXPORT void SDL_SetEventEnabled(uint32_t, bool) {}
SDL_EXPORT bool SDL_EventEnabled(uint32_t) { return true; }
SDL_EXPORT uint32_t SDL_RegisterEvents(int numevents) {
    if (numevents <= 0) return 0xFFFFFFFFu;
    std::lock_guard<std::mutex> lock(sg().mutex);
    uint32_t base = sg().nextUserEvent;
    sg().nextUserEvent += static_cast<uint32_t>(numevents);
    return base;
}
SDL_EXPORT int SDL_GetEventDescription(const SdlEvent*, char* buf, int buflen) {
    if (buf && buflen > 0) buf[0] = '\0';
    return 0;
}

SDL_EXPORT bool SDL_HasKeyboard() { return true; }
SDL_EXPORT uint32_t* SDL_GetKeyboards(int* count) {
    auto* arr = static_cast<uint32_t*>(std::malloc(sizeof(uint32_t) * 2));
    if (arr) { arr[0] = 1u; arr[1] = 0u; }
    if (count) *count = arr ? 1 : 0;
    return arr;
}
SDL_EXPORT const char* SDL_GetKeyboardNameForID(uint32_t) { return "Android Keyboard"; }
SDL_EXPORT void* SDL_GetKeyboardFocus() { return sg().activeWindow.load(std::memory_order_acquire); }
SDL_EXPORT const bool* SDL_GetKeyboardState(int* numkeys) {
    if (numkeys) *numkeys = 512;
    return sg().keyState;
}
SDL_EXPORT void SDL_ResetKeyboard() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    std::memset(sg().keyState, 0, sizeof(sg().keyState));
    sg().keyMods = 0;
}
SDL_EXPORT uint16_t SDL_GetModState() { return sg().keyMods; }
SDL_EXPORT void SDL_SetModState(uint16_t modstate) { sg().keyMods = modstate; }
SDL_EXPORT bool SDL_StartTextInput(void*) { sg().textInputActive = true; return true; }
SDL_EXPORT bool SDL_StartTextInputWithProperties(void*, uint32_t) { sg().textInputActive = true; return true; }
SDL_EXPORT bool SDL_StopTextInput(void*) { sg().textInputActive = false; return true; }
SDL_EXPORT bool SDL_TextInputActive(void*) { return sg().textInputActive; }
SDL_EXPORT bool SDL_ClearComposition(void*) { return true; }
SDL_EXPORT bool SDL_SetTextInputArea(void*, const SdlRect*, int) { return true; }
SDL_EXPORT bool SDL_GetTextInputArea(void*, SdlRect* rect, int* cursor) {
    if (rect) *rect = {0, 0, 0, 0};
    if (cursor) *cursor = 0;
    return true;
}
SDL_EXPORT bool SDL_HasScreenKeyboardSupport() { return true; }
SDL_EXPORT bool SDL_ScreenKeyboardShown(void*) { return false; }
SDL_EXPORT const char* SDL_GetKeyName(uint32_t) { return ""; }
SDL_EXPORT const char* SDL_GetScancodeName(int) { return ""; }
SDL_EXPORT bool SDL_SetScancodeName(int, const char*) { return true; }
SDL_EXPORT int SDL_GetScancodeFromName(const char*) { return 0; }
SDL_EXPORT uint32_t SDL_GetKeyFromName(const char*) { return 0u; }
SDL_EXPORT uint32_t SDL_GetKeyFromScancode(int scancode, uint16_t, bool) {
    if (scancode >= 4 && scancode <= 29) return static_cast<uint32_t>('a' + (scancode - 4));
    if (scancode >= 30 && scancode <= 38) return static_cast<uint32_t>('1' + (scancode - 30));
    switch (scancode) {
        case 39: return '0';
        case 40: return 13u;
        case 41: return 27u;
        case 42: return 8u;
        case 43: return 9u;
        case 44: return ' ';
        case 45: return '-';
        case 46: return '=';
        case 47: return '[';
        case 48: return ']';
        case 49: return '\\';
        case 51: return ';';
        case 52: return '\'';
        case 53: return '`';
        case 54: return ',';
        case 55: return '.';
        case 56: return '/';
        case 76: return 127u;
        default: return scancode > 0 ? (0x40000000u | static_cast<uint32_t>(scancode)) : 0u;
    }
}
SDL_EXPORT int SDL_GetScancodeFromKey(uint32_t key, uint16_t*) {
    if (key >= 'a' && key <= 'z') return 4 + static_cast<int>(key - 'a');
    if (key >= '1' && key <= '9') return 30 + static_cast<int>(key - '1');
    switch (key) {
        case '0': return 39;
        case 13u: return 40;
        case 27u: return 41;
        case 8u: return 42;
        case 9u: return 43;
        case ' ': return 44;
        case '-': return 45;
        case '=': return 46;
        case '[': return 47;
        case ']': return 48;
        case '\\': return 49;
        case ';': return 51;
        case '\'': return 52;
        case '`': return 53;
        case ',': return 54;
        case '.': return 55;
        case '/': return 56;
        case 127u: return 76;
        default: break;
    }
    if (key & 0x40000000u) return static_cast<int>(key & ~0x40000000u);
    return 0;
}

SDL_EXPORT bool SDL_HasMouse() { return true; }
SDL_EXPORT uint32_t* SDL_GetMice(int* count) {
    auto* arr = static_cast<uint32_t*>(std::malloc(sizeof(uint32_t) * 2));
    if (arr) { arr[0] = 1u; arr[1] = 0u; }
    if (count) *count = arr ? 1 : 0;
    return arr;
}
SDL_EXPORT const char* SDL_GetMouseNameForID(uint32_t) { return "Android Touch"; }
SDL_EXPORT void* SDL_GetMouseFocus() { return sg().activeWindow.load(std::memory_order_acquire); }
SDL_EXPORT bool SDL_SetWindowRelativeMouseMode(void* handle, bool enabled) {
    auto* win = static_cast<SdlWindowState*>(handle);
    if (win) win->relativeMouse = enabled;
    return true;
}
SDL_EXPORT bool SDL_GetWindowRelativeMouseMode(void* handle) {
    auto* win = static_cast<SdlWindowState*>(handle);
    return win && win->relativeMouse;
}
SDL_EXPORT bool SDL_SetRelativeMouseTransform(void*, void*) { return true; }
SDL_EXPORT bool SDL_CaptureMouse(bool) { return true; }
SDL_EXPORT void SDL_WarpMouseInWindow(void*, float x, float y) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().cursorX = x;
    sg().cursorY = y;
}
SDL_EXPORT bool SDL_WarpMouseGlobal(float x, float y) {
    SDL_WarpMouseInWindow(nullptr, x, y);
    return true;
}
SDL_EXPORT uint32_t SDL_GetMouseState(float* x, float* y) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (x) *x = sg().cursorX;
    if (y) *y = sg().cursorY;
    return sg().mouseButtonMask;
}
SDL_EXPORT uint32_t SDL_GetGlobalMouseState(float* x, float* y) {
    return SDL_GetMouseState(x, y);
}
SDL_EXPORT uint32_t SDL_GetRelativeMouseState(float* x, float* y) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    if (x) *x = sg().relCursorX;
    if (y) *y = sg().relCursorY;
    sg().relCursorX = 0.0f;
    sg().relCursorY = 0.0f;
    return sg().mouseButtonMask;
}
SDL_EXPORT void* SDL_CreateCursor(const uint8_t*, const uint8_t*, int, int, int, int) { return reinterpret_cast<void*>(1); }
SDL_EXPORT void* SDL_CreateColorCursor(void*, int, int) { return reinterpret_cast<void*>(1); }
SDL_EXPORT void* SDL_CreateAnimatedCursor(const void*, int, int, int) { return reinterpret_cast<void*>(1); }
SDL_EXPORT void* SDL_CreateSystemCursor(int) { return reinterpret_cast<void*>(1); }
SDL_EXPORT void* SDL_GetDefaultCursor() { return reinterpret_cast<void*>(1); }
SDL_EXPORT void* SDL_GetCursor() { return sg().currentCursor; }
SDL_EXPORT bool SDL_SetCursor(void* cursor) { sg().currentCursor = cursor; return true; }
SDL_EXPORT void SDL_DestroyCursor(void*) {}
SDL_EXPORT bool SDL_ShowCursor() { sg().cursorVisible = true; return true; }
SDL_EXPORT bool SDL_HideCursor() { sg().cursorVisible = false; return true; }
SDL_EXPORT bool SDL_CursorVisible() { return sg().cursorVisible; }

SDL_EXPORT char* SDL_GetClipboardText() {
    AmcSdlClipboardGetFn getFn = nullptr;
    {
        std::lock_guard<std::mutex> lock(sg().mutex);
        getFn = sg().clipboardGetFn;
    }
    if (getFn) {
        char buf[8192];
        buf[0] = '\0';
        getFn(buf, sizeof(buf));
        std::lock_guard<std::mutex> lock(sg().mutex);
        sg().clipboard = buf;
    }
    std::lock_guard<std::mutex> lock(sg().mutex);
    size_t len = sg().clipboard.size();
    char* copy = static_cast<char*>(std::malloc(len + 1));
    if (copy) {
        std::memcpy(copy, sg().clipboard.data(), len);
        copy[len] = '\0';
    }
    return copy;
}

SDL_EXPORT bool SDL_SetClipboardText(const char* text) {
    AmcSdlClipboardSetFn setFn = nullptr;
    std::string copy = text ? text : "";
    {
        std::lock_guard<std::mutex> lock(sg().mutex);
        sg().clipboard = copy;
        setFn = sg().clipboardSetFn;
    }
    if (setFn) setFn(copy.c_str());
    return true;
}

SDL_EXPORT bool SDL_HasClipboardText() {
    AmcSdlClipboardGetFn getFn = nullptr;
    {
        std::lock_guard<std::mutex> lock(sg().mutex);
        getFn = sg().clipboardGetFn;
    }
    if (getFn) {
        char buf[8192];
        buf[0] = '\0';
        getFn(buf, sizeof(buf));
        std::lock_guard<std::mutex> lock(sg().mutex);
        sg().clipboard = buf;
    }
    std::lock_guard<std::mutex> lock(sg().mutex);
    return !sg().clipboard.empty();
}

SDL_EXPORT bool SDL_SetPrimarySelectionText(const char* text) {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().primarySelection = text ? text : "";
    return true;
}
SDL_EXPORT char* SDL_GetPrimarySelectionText() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    size_t len = sg().primarySelection.size();
    char* copy = static_cast<char*>(std::malloc(len + 1));
    if (copy) {
        std::memcpy(copy, sg().primarySelection.data(), len);
        copy[len] = '\0';
    }
    return copy;
}
SDL_EXPORT bool SDL_HasPrimarySelectionText() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    return !sg().primarySelection.empty();
}
SDL_EXPORT bool SDL_SetClipboardData(void*, void*, void*, const char* const*, size_t) { return true; }
SDL_EXPORT bool SDL_ClearClipboardData() {
    std::lock_guard<std::mutex> lock(sg().mutex);
    sg().clipboard.clear();
    return true;
}
SDL_EXPORT void* SDL_GetClipboardData(const char*, size_t* size) {
    if (size) *size = 0;
    return nullptr;
}
SDL_EXPORT bool SDL_HasClipboardData(const char*) { return false; }
SDL_EXPORT char** SDL_GetClipboardMimeTypes(size_t* num) {
    if (num) *num = 0;
    return static_cast<char**>(std::calloc(1, sizeof(char*)));
}

SDL_EXPORT SdlSurface* SDL_CreateSurface(int width, int height, uint32_t format) {
    auto* s = new SdlSurface{};
    s->flags = 0;
    s->format = format;
    s->w = width;
    s->h = height;
    s->pitch = width * 4;
    s->pixels = std::calloc(static_cast<size_t>(std::max(1, width * height)), 4);
    s->refcount = 1;
    s->reserved = reinterpret_cast<void*>(1);
    return s;
}
SDL_EXPORT SdlSurface* SDL_CreateSurfaceFrom(int width, int height, uint32_t format, void* pixels, int pitch) {
    auto* s = new SdlSurface{};
    s->flags = 0;
    s->format = format;
    s->w = width;
    s->h = height;
    s->pitch = pitch;
    s->pixels = pixels;
    s->refcount = 1;
    s->reserved = nullptr;
    return s;
}
SDL_EXPORT void SDL_DestroySurface(SdlSurface* surface) {
    if (!surface) return;
    if (--surface->refcount > 0) return;
    if (surface->reserved && surface->pixels) std::free(surface->pixels);
    delete surface;
}
SDL_EXPORT uint32_t SDL_GetSurfaceProperties(SdlSurface*) { return 1u; }
SDL_EXPORT bool SDL_SetSurfaceColorspace(SdlSurface*, uint32_t) { return true; }
SDL_EXPORT uint32_t SDL_GetSurfaceColorspace(SdlSurface*) { return 0u; }
SDL_EXPORT void* SDL_CreateSurfacePalette(SdlSurface*) { return nullptr; }
SDL_EXPORT bool SDL_SetSurfacePalette(SdlSurface*, void*) { return true; }
SDL_EXPORT void* SDL_GetSurfacePalette(SdlSurface*) { return nullptr; }
SDL_EXPORT bool SDL_AddSurfaceAlternateImage(SdlSurface*, SdlSurface*) { return true; }
SDL_EXPORT bool SDL_SurfaceHasAlternateImages(SdlSurface*) { return false; }
SDL_EXPORT SdlSurface** SDL_GetSurfaceImages(SdlSurface*, int* count) {
    if (count) *count = 0;
    return static_cast<SdlSurface**>(std::calloc(1, sizeof(SdlSurface*)));
}
SDL_EXPORT void SDL_RemoveSurfaceAlternateImages(SdlSurface*) {}
SDL_EXPORT bool SDL_LockSurface(SdlSurface*) { return true; }
SDL_EXPORT void SDL_UnlockSurface(SdlSurface*) {}
SDL_EXPORT SdlSurface* SDL_LoadSurface_IO(void*, bool) { return nullptr; }
SDL_EXPORT SdlSurface* SDL_LoadSurface(const char*) { return nullptr; }
SDL_EXPORT SdlSurface* SDL_LoadBMP_IO(void*, bool) { return nullptr; }
SDL_EXPORT SdlSurface* SDL_LoadBMP(const char*) { return nullptr; }
SDL_EXPORT bool SDL_SaveBMP_IO(SdlSurface*, void*, bool) { return false; }
SDL_EXPORT bool SDL_SaveBMP(SdlSurface*, const char*) { return false; }
SDL_EXPORT SdlSurface* SDL_LoadPNG_IO(void*, bool) { return nullptr; }
SDL_EXPORT SdlSurface* SDL_LoadPNG(const char*) { return nullptr; }
SDL_EXPORT bool SDL_SavePNG_IO(SdlSurface*, void*, bool) { return false; }
SDL_EXPORT bool SDL_SavePNG(SdlSurface*, const char*) { return false; }
SDL_EXPORT bool SDL_SetSurfaceRLE(SdlSurface*, bool) { return true; }
SDL_EXPORT bool SDL_SurfaceHasRLE(SdlSurface*) { return false; }
SDL_EXPORT bool SDL_SetSurfaceColorKey(SdlSurface*, bool, uint32_t) { return true; }
SDL_EXPORT bool SDL_SurfaceHasColorKey(SdlSurface*) { return false; }
SDL_EXPORT bool SDL_GetSurfaceColorKey(SdlSurface*, uint32_t* key) { if (key) *key = 0; return false; }
SDL_EXPORT bool SDL_SetSurfaceColorMod(SdlSurface*, uint8_t, uint8_t, uint8_t) { return true; }
SDL_EXPORT bool SDL_GetSurfaceColorMod(SdlSurface*, uint8_t* r, uint8_t* g, uint8_t* b) {
    if (r) *r = 255;
    if (g) *g = 255;
    if (b) *b = 255;
    return true;
}
SDL_EXPORT bool SDL_SetSurfaceAlphaMod(SdlSurface*, uint8_t) { return true; }
SDL_EXPORT bool SDL_GetSurfaceAlphaMod(SdlSurface*, uint8_t* a) { if (a) *a = 255; return true; }
SDL_EXPORT bool SDL_SetSurfaceBlendMode(SdlSurface*, uint32_t) { return true; }
SDL_EXPORT bool SDL_GetSurfaceBlendMode(SdlSurface*, uint32_t* m) { if (m) *m = 0; return true; }
SDL_EXPORT bool SDL_SetSurfaceClipRect(SdlSurface*, const SdlRect*) { return true; }
SDL_EXPORT bool SDL_GetSurfaceClipRect(SdlSurface* s, SdlRect* rect) {
    if (rect) { rect->x = 0; rect->y = 0; rect->w = s ? s->w : 0; rect->h = s ? s->h : 0; }
    return true;
}
SDL_EXPORT bool SDL_FlipSurface(SdlSurface*, int) { return true; }
SDL_EXPORT SdlSurface* SDL_RotateSurface(SdlSurface* s, float) {
    return s ? SDL_CreateSurface(s->w, s->h, s->format) : nullptr;
}
SDL_EXPORT SdlSurface* SDL_DuplicateSurface(SdlSurface* s) {
    return s ? SDL_CreateSurface(s->w, s->h, s->format) : nullptr;
}
SDL_EXPORT SdlSurface* SDL_ScaleSurface(SdlSurface* s, int w, int h, int) {
    return SDL_CreateSurface(w, h, s ? s->format : kSdlPixelFormatRgba8888);
}
SDL_EXPORT SdlSurface* SDL_ConvertSurface(SdlSurface* s, uint32_t fmt) {
    return s ? SDL_CreateSurface(s->w, s->h, fmt) : nullptr;
}
SDL_EXPORT SdlSurface* SDL_ConvertSurfaceAndColorspace(SdlSurface* s, uint32_t fmt, void*, uint32_t, uint32_t) {
    return s ? SDL_CreateSurface(s->w, s->h, fmt) : nullptr;
}
SDL_EXPORT bool SDL_ConvertPixels(int, int, uint32_t, const void*, int, uint32_t, void*, int) { return true; }
SDL_EXPORT bool SDL_ConvertPixelsAndColorspace(int, int, uint32_t, uint32_t, uint32_t, const void*, int, uint32_t, uint32_t, uint32_t, void*, int) { return true; }
SDL_EXPORT bool SDL_PremultiplyAlpha(int, int, uint32_t, const void*, int, uint32_t, void*, int, bool) { return true; }
SDL_EXPORT bool SDL_PremultiplySurfaceAlpha(SdlSurface*, bool) { return true; }
SDL_EXPORT bool SDL_ClearSurface(SdlSurface*, float, float, float, float) { return true; }
SDL_EXPORT bool SDL_FillSurfaceRect(SdlSurface*, const SdlRect*, uint32_t) { return true; }
SDL_EXPORT bool SDL_FillSurfaceRects(SdlSurface*, const SdlRect*, int, uint32_t) { return true; }
SDL_EXPORT bool SDL_BlitSurface(SdlSurface*, const SdlRect*, SdlSurface*, const SdlRect*) { return true; }
SDL_EXPORT bool SDL_BlitSurfaceUnchecked(SdlSurface*, const SdlRect*, SdlSurface*, const SdlRect*) { return true; }
SDL_EXPORT bool SDL_BlitSurfaceScaled(SdlSurface*, const SdlRect*, SdlSurface*, const SdlRect*, int) { return true; }
SDL_EXPORT bool SDL_BlitSurfaceUncheckedScaled(SdlSurface*, const SdlRect*, SdlSurface*, const SdlRect*, int) { return true; }
SDL_EXPORT bool SDL_StretchSurface(SdlSurface*, const SdlRect*, SdlSurface*, const SdlRect*, int) { return true; }
SDL_EXPORT bool SDL_BlitSurfaceTiled(SdlSurface*, const SdlRect*, SdlSurface*, const SdlRect*) { return true; }
SDL_EXPORT bool SDL_BlitSurfaceTiledWithScale(SdlSurface*, const SdlRect*, float, int, SdlSurface*, const SdlRect*) { return true; }
SDL_EXPORT bool SDL_BlitSurface9Grid(SdlSurface*, const SdlRect*, int, int, int, int, float, int, SdlSurface*, const SdlRect*) { return true; }
SDL_EXPORT uint32_t SDL_MapSurfaceRGB(SdlSurface*, uint8_t r, uint8_t g, uint8_t b) {
    return SDL_MapRGB(nullptr, nullptr, r, g, b);
}
SDL_EXPORT uint32_t SDL_MapSurfaceRGBA(SdlSurface*, uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
    return SDL_MapRGBA(nullptr, nullptr, r, g, b, a);
}
SDL_EXPORT bool SDL_ReadSurfacePixel(SdlSurface*, int, int, uint8_t* r, uint8_t* g, uint8_t* b, uint8_t* a) {
    if (r) *r = 0; if (g) *g = 0; if (b) *b = 0; if (a) *a = 255;
    return true;
}
SDL_EXPORT bool SDL_ReadSurfacePixelFloat(SdlSurface*, int, int, float* r, float* g, float* b, float* a) {
    if (r) *r = 0.0f; if (g) *g = 0.0f; if (b) *b = 0.0f; if (a) *a = 1.0f;
    return true;
}
SDL_EXPORT bool SDL_WriteSurfacePixel(SdlSurface*, int, int, uint8_t, uint8_t, uint8_t, uint8_t) { return true; }
SDL_EXPORT bool SDL_WriteSurfacePixelFloat(SdlSurface*, int, int, float, float, float, float) { return true; }

SDL_EXPORT bool SDL_ShowSimpleMessageBox(uint32_t, const char* title, const char* message, void*) {
    __android_log_print(ANDROID_LOG_WARN, "AndroidSDL3", "MessageBox [%s]: %s",
                        title ? title : "", message ? message : "");
    return true;
}

SDL_EXPORT bool SDL_ShowMessageBox(const void*, int* buttonid) {
    if (buttonid) *buttonid = 0;
    return true;
}

}
