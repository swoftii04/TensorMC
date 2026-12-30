#include "glfw/AndroidGlfw.h"
#include "core/AdpfHint.h"

#include <EGL/egl.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <dlfcn.h>
#include <mutex>
#include <string>
#include <thread>
#include <unistd.h>

#define GLFW_EXPORT __attribute__((visibility("default")))

namespace {

constexpr int kGlfwTrue = 1;
constexpr int kGlfwFalse = 0;
constexpr int kGlfwRelease = 0;
constexpr int kGlfwPlatformAny = 0x00060000;
constexpr int kGlfwPlatformX11 = 0x00060004;
constexpr int kGlfwFocused = 0x00020001;
constexpr int kGlfwResizable = 0x00020003;
constexpr int kGlfwVisible = 0x00020004;
constexpr int kGlfwDecorated = 0x00020005;
constexpr int kGlfwHovered = 0x0002000B;
constexpr int kGlfwClientApi = 0x00022001;
constexpr int kGlfwContextVersionMajor = 0x00022002;
constexpr int kGlfwContextVersionMinor = 0x00022003;
constexpr int kGlfwOpenGlProfile = 0x00022008;
constexpr int kGlfwOpenGlApi = 0x00030001;
constexpr int kGlfwOpenGlCoreProfile = 0x00032001;
constexpr int kGlfwCursor = 0x00033001;
constexpr int kGlfwCursorNormal = 0x00034001;
constexpr int kGlfwCursorDisabled = 0x00034003;

struct GlfwVideoMode {
    int width;
    int height;
    int redBits;
    int greenBits;
    int blueBits;
    int refreshRate;
};

struct GlfwGammaRamp {
    unsigned short* red;
    unsigned short* green;
    unsigned short* blue;
    unsigned int size;
};

struct GlfwGamepadState {
    unsigned char buttons[15];
    float axes[6];
};

using GlfwErrorFun = void (*)(int, const char*);
using GlfwWindowPosFun = void (*)(void*, int, int);
using GlfwWindowSizeFun = void (*)(void*, int, int);
using GlfwWindowCloseFun = void (*)(void*);
using GlfwWindowRefreshFun = void (*)(void*);
using GlfwWindowFocusFun = void (*)(void*, int);
using GlfwWindowIconifyFun = void (*)(void*, int);
using GlfwWindowMaximizeFun = void (*)(void*, int);
using GlfwFramebufferSizeFun = void (*)(void*, int, int);
using GlfwWindowContentScaleFun = void (*)(void*, float, float);
using GlfwMouseButtonFun = void (*)(void*, int, int, int);
using GlfwCursorPosFun = void (*)(void*, double, double);
using GlfwCursorEnterFun = void (*)(void*, int);
using GlfwScrollFun = void (*)(void*, double, double);
using GlfwKeyFun = void (*)(void*, int, int, int, int);
using GlfwCharFun = void (*)(void*, unsigned int);
using GlfwCharModsFun = void (*)(void*, unsigned int, int);
using GlfwDropFun = void (*)(void*, int, const char**);
using GlfwMonitorFun = void (*)(void*, int);
using GlfwJoystickFun = void (*)(int, int);
using GlfwGlProc = void (*)();

struct EglApi {
    void* handle = nullptr;
    void* eglHandle = nullptr;
    void* glesHandle = nullptr;
    void (*gl4esSetGetProcAddress)(void* (*)(const char*)) = nullptr;
    void (*gl4esSetGetMainFbSize)(void (*)(int*, int*)) = nullptr;
    void (*gl4esInit)() = nullptr;
    void (*gl4esClose)() = nullptr;
    void* (*gl4esGetProcAddress)(const char*) = nullptr;
    bool gl4esInitialized = false;
    EGLDisplay (*getDisplay)(EGLNativeDisplayType) = nullptr;
    EGLBoolean (*initialize)(EGLDisplay, EGLint*, EGLint*) = nullptr;
    EGLBoolean (*terminate)(EGLDisplay) = nullptr;
    EGLBoolean (*chooseConfig)(EGLDisplay, const EGLint*, EGLConfig*, EGLint, EGLint*) = nullptr;
    EGLSurface (*createWindowSurface)(EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint*) = nullptr;
    EGLBoolean (*destroySurface)(EGLDisplay, EGLSurface) = nullptr;
    EGLContext (*createContext)(EGLDisplay, EGLConfig, EGLContext, const EGLint*) = nullptr;
    EGLBoolean (*destroyContext)(EGLDisplay, EGLContext) = nullptr;
    EGLBoolean (*makeCurrent)(EGLDisplay, EGLSurface, EGLSurface, EGLContext) = nullptr;
    EGLBoolean (*swapBuffers)(EGLDisplay, EGLSurface) = nullptr;
    EGLBoolean (*swapInterval)(EGLDisplay, EGLint) = nullptr;
    EGLBoolean (*bindAPI)(EGLenum) = nullptr;
    EGLint (*getError)() = nullptr;
    GlfwGlProc (*getProcAddress)(const char*) = nullptr;

    bool isGl4es() const { return gl4esInit != nullptr; }

    bool load() {
        if (handle && getDisplay) return true;
        const char* libName = getenv("ANDROIDMC_GL_LIB");
        if (!libName || !libName[0]) libName = "libmobileglues.so";
        handle = dlopen(libName, RTLD_NOW | RTLD_GLOBAL);
        if (!handle) {
            const char* nativeDir = getenv("ANDROIDMC_NATIVE_LIB_DIR");
            if (nativeDir && nativeDir[0]) {
                std::string full = std::string(nativeDir) + "/" + libName;
                handle = dlopen(full.c_str(), RTLD_NOW | RTLD_GLOBAL);
            }
        }
        if (handle) {
            gl4esSetGetProcAddress = reinterpret_cast<decltype(gl4esSetGetProcAddress)>(dlsym(handle, "set_getprocaddress"));
            gl4esSetGetMainFbSize = reinterpret_cast<decltype(gl4esSetGetMainFbSize)>(dlsym(handle, "set_getmainfbsize"));
            gl4esInit = reinterpret_cast<decltype(gl4esInit)>(dlsym(handle, "initialize_gl4es"));
            gl4esClose = reinterpret_cast<decltype(gl4esClose)>(dlsym(handle, "close_gl4es"));
            gl4esGetProcAddress = reinterpret_cast<decltype(gl4esGetProcAddress)>(dlsym(handle, "gl4es_GetProcAddress"));
        }

        if (handle && dlsym(handle, "eglGetDisplay") != nullptr) {
            eglHandle = handle;
        } else {
            eglHandle = dlopen("libEGL.so", RTLD_NOW | RTLD_GLOBAL);
            glesHandle = dlopen("libGLESv2.so", RTLD_NOW | RTLD_GLOBAL);
            if (!handle) handle = eglHandle;
        }
        if (!eglHandle) {
            __android_log_print(ANDROID_LOG_ERROR, "AndroidGLFW", "Failed to dlopen GL/EGL: %s", dlerror());
            return false;
        }

        auto sym = [&](const char* name) -> void* {
            void* p = dlsym(eglHandle, name);
            if (!p && handle && handle != eglHandle) p = dlsym(handle, name);
            if (!p) p = dlsym(RTLD_DEFAULT, name);
            return p;
        };
        getDisplay = reinterpret_cast<decltype(getDisplay)>(sym("eglGetDisplay"));
        initialize = reinterpret_cast<decltype(initialize)>(sym("eglInitialize"));
        terminate = reinterpret_cast<decltype(terminate)>(sym("eglTerminate"));
        chooseConfig = reinterpret_cast<decltype(chooseConfig)>(sym("eglChooseConfig"));
        createWindowSurface = reinterpret_cast<decltype(createWindowSurface)>(sym("eglCreateWindowSurface"));
        destroySurface = reinterpret_cast<decltype(destroySurface)>(sym("eglDestroySurface"));
        createContext = reinterpret_cast<decltype(createContext)>(sym("eglCreateContext"));
        destroyContext = reinterpret_cast<decltype(destroyContext)>(sym("eglDestroyContext"));
        makeCurrent = reinterpret_cast<decltype(makeCurrent)>(sym("eglMakeCurrent"));
        swapBuffers = reinterpret_cast<decltype(swapBuffers)>(sym("eglSwapBuffers"));
        swapInterval = reinterpret_cast<decltype(swapInterval)>(sym("eglSwapInterval"));
        bindAPI = reinterpret_cast<decltype(bindAPI)>(sym("eglBindAPI"));
        getError = reinterpret_cast<decltype(getError)>(sym("eglGetError"));
        getProcAddress = reinterpret_cast<decltype(getProcAddress)>(sym("eglGetProcAddress"));
        return getDisplay && initialize && chooseConfig && createWindowSurface &&
               createContext && makeCurrent && swapBuffers;
    }
};

struct InputEvent {
    enum class Type { CursorPos, MouseButton, Scroll, Key, Char, Resize, Focus } type;
    double x = 0.0;
    double y = 0.0;
    int a = 0;
    int b = 0;
    int c = 0;
    unsigned int cp = 0;
};

struct GlfwWindowState {
    int width = 1280;
    int height = 720;
    int shouldClose = 0;
    int cursorMode = kGlfwCursorNormal;
    void* userPtr = nullptr;
    std::string title = "Minecraft";
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLConfig config = nullptr;
    EGLSurface surface = EGL_NO_SURFACE;
    EGLContext context = EGL_NO_CONTEXT;
    ANativeWindow* boundWindow = nullptr;

    GlfwWindowPosFun posCb = nullptr;
    GlfwWindowSizeFun sizeCb = nullptr;
    GlfwWindowCloseFun closeCb = nullptr;
    GlfwWindowRefreshFun refreshCb = nullptr;
    GlfwWindowFocusFun focusCb = nullptr;
    GlfwWindowIconifyFun iconifyCb = nullptr;
    GlfwWindowMaximizeFun maximizeCb = nullptr;
    GlfwFramebufferSizeFun fbSizeCb = nullptr;
    GlfwWindowContentScaleFun scaleCb = nullptr;
    GlfwMouseButtonFun mouseBtnCb = nullptr;
    GlfwCursorPosFun cursorPosCb = nullptr;
    GlfwCursorEnterFun cursorEnterCb = nullptr;
    GlfwScrollFun scrollCb = nullptr;
    GlfwKeyFun keyCb = nullptr;
    GlfwCharFun charCb = nullptr;
    GlfwCharModsFun charModsCb = nullptr;
    GlfwDropFun dropCb = nullptr;
    bool focusSent = false;
    bool enterSent = false;
    bool sizeSent = false;
    bool fbSizeSent = false;
    int pollCount = 0;
    bool lwjgl2PostSplashResend = false;
};

struct GlfwGlobal {
    std::mutex mutex;
    std::condition_variable surfaceCv;
    EglApi egl;
    bool initialized = false;
    std::atomic<bool> surfaceLost{false};
    bool surfaceDetached = true;
    std::atomic<bool> surfaceNeedsRebind{false};
    std::atomic<bool> focused{true};
    std::atomic<bool> hasPendingEvents{false};
    std::atomic<int> swapInterval{1};
    bool lwjgl2TimerChecked = false;
    bool lwjgl2TimerMode = false;
    std::chrono::steady_clock::time_point startTime = std::chrono::steady_clock::now();
    double timeOffset = 0.0;
    ANativeWindow* nativeWindow = nullptr;
    std::atomic<GlfwWindowState*> activeWindow{nullptr};
    GlfwWindowState* currentContextWindow = nullptr;
    GlfwErrorFun errorCb = nullptr;
    GlfwMonitorFun monitorCb = nullptr;
    GlfwJoystickFun joystickCb = nullptr;
    GlfwVideoMode videoMode{1280, 720, 8, 8, 8, 60};
    int dummyMonitor = 1;
    std::atomic<double> cursorX{0.0};
    std::atomic<double> cursorY{0.0};
    unsigned char keyStates[512]{};
    unsigned char mouseStates[16]{};
    int activeMods = 0;
    std::string clipboard;
    AmcGlfwClipboardGetFn clipboardGetFn = nullptr;
    AmcGlfwClipboardSetFn clipboardSetFn = nullptr;
    std::deque<InputEvent> events;
    int hintMajor = 3;
    int hintMinor = 2;
};

GlfwGlobal& g() {
    static auto* inst = new GlfwGlobal();
    return *inst;
}

bool isLwjgl2TimerMode() {
    auto& st = g();
    if (!st.lwjgl2TimerChecked) {
        const char* env = getenv("ANDROIDMC_LWJGL2");
        if (env && env[0]) {
            st.lwjgl2TimerMode = (env[0] == '1');
            st.lwjgl2TimerChecked = true;
        }
    }
    return st.lwjgl2TimerMode;
}

void pushEventLocked(InputEvent ev) {
    if (ev.type == InputEvent::Type::CursorPos &&
        !g().events.empty() &&
        g().events.back().type == InputEvent::Type::CursorPos) {
        g().events.back().x = ev.x;
        g().events.back().y = ev.y;
    } else {
        g().events.push_back(ev);
    }
    g().hasPendingEvents.store(true, std::memory_order_release);
}

void* gl4esGetProcAddressThunk(const char* name) {
    if (!name) return nullptr;
    if (g().egl.glesHandle) {
        void* p = dlsym(g().egl.glesHandle, name);
        if (p) return p;
    }
    if (g().egl.getProcAddress) {
        GlfwGlProc p = g().egl.getProcAddress(name);
        if (p) return reinterpret_cast<void*>(p);
    }
    return dlsym(RTLD_DEFAULT, name);
}

void gl4esGetMainFbSizeThunk(int* width, int* height) {
    auto* win = g().activeWindow.load(std::memory_order_acquire);
    if (width) *width = win ? win->width : g().videoMode.width;
    if (height) *height = win ? win->height : g().videoMode.height;
}

void ensureGl4esInitialized() {
    if (!g().egl.gl4esInit || g().egl.gl4esInitialized) return;
    g().egl.gl4esInitialized = true;
    if (g().egl.gl4esSetGetProcAddress) {
        g().egl.gl4esSetGetProcAddress(gl4esGetProcAddressThunk);
    }
    if (g().egl.gl4esSetGetMainFbSize) {
        g().egl.gl4esSetGetMainFbSize(gl4esGetMainFbSizeThunk);
    }
    g().egl.gl4esInit();
}

ANativeWindow* resolveNativeWindowLocked() {
    if (g().nativeWindow) return g().nativeWindow;
    const char* envPtr = getenv("ANDROIDMC_SURFACE_PTR");
    if (envPtr && envPtr[0]) {
        uintptr_t addr = std::strtoull(envPtr, nullptr, 0);
        if (addr != 0) {
            return reinterpret_cast<ANativeWindow*>(addr);
        }
    }
    return nullptr;
}

bool syncSurfaceOnRenderThread(GlfwWindowState* win) {
    if (!win || win->display == EGL_NO_DISPLAY || win->context == EGL_NO_CONTEXT) return false;

    while (true) {
        EGLDisplay dpy = EGL_NO_DISPLAY;
        EGLSurface oldSurf = EGL_NO_SURFACE;
        ANativeWindow* oldNw = nullptr;
        bool needDetach = false;

        {
            std::unique_lock<std::mutex> lock(g().mutex);
            if ((g().surfaceLost || g().surfaceNeedsRebind) && win->surface != EGL_NO_SURFACE) {
                dpy = win->display;
                oldSurf = win->surface;
                oldNw = win->boundWindow;
                win->surface = EGL_NO_SURFACE;
                win->boundWindow = nullptr;
                if (g().currentContextWindow == win) g().currentContextWindow = nullptr;
                needDetach = true;
            }
        }

        if (needDetach) {
            g().egl.makeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (oldSurf != EGL_NO_SURFACE && g().egl.destroySurface) {
                g().egl.destroySurface(dpy, oldSurf);
            }
            if (oldNw) ANativeWindow_release(oldNw);
            std::lock_guard<std::mutex> lock(g().mutex);
            if (g().surfaceLost) {
                g().surfaceDetached = true;
                g().surfaceCv.notify_all();
            }
        }

        EGLConfig cfg = nullptr;
        EGLContext ctx = EGL_NO_CONTEXT;
        ANativeWindow* targetNw = nullptr;
        int swapInt = 1;

        {
            std::unique_lock<std::mutex> lock(g().mutex);
            while ((g().surfaceLost || !g().nativeWindow) && !win->shouldClose) {
                if (!g().surfaceDetached) {
                    g().surfaceDetached = true;
                    g().surfaceCv.notify_all();
                }
                g().surfaceCv.wait(lock);
            }
            if (win->shouldClose) return false;
            if (win->surface != EGL_NO_SURFACE && !g().surfaceNeedsRebind && win->boundWindow == g().nativeWindow) {
                return true;
            }
            targetNw = g().nativeWindow;
            if (!targetNw) continue;
            ANativeWindow_acquire(targetNw);
            dpy = win->display;
            cfg = win->config;
            ctx = win->context;
            swapInt = g().swapInterval;
        }

        EGLSurface newSurf = g().egl.createWindowSurface(dpy, cfg, targetNw, nullptr);
        if (newSurf == EGL_NO_SURFACE) {
            ANativeWindow_release(targetNw);
            usleep(16000);
            continue;
        }

        if (!g().egl.makeCurrent(dpy, newSurf, newSurf, ctx)) {
            if (g().egl.destroySurface) g().egl.destroySurface(dpy, newSurf);
            ANativeWindow_release(targetNw);
            usleep(16000);
            continue;
        }

        int effSwapInt = amc::adpf::desiredSwapInterval(swapInt);
        if (g().egl.swapInterval) g().egl.swapInterval(dpy, effSwapInt);

        int w = ANativeWindow_getWidth(targetNw);
        int h = ANativeWindow_getHeight(targetNw);

        bool superseded = false;
        {
            std::lock_guard<std::mutex> lock(g().mutex);
            if (g().surfaceLost || g().nativeWindow != targetNw || win->shouldClose) {
                superseded = true;
            } else {
                win->surface = newSurf;
                win->boundWindow = targetNw;
                g().currentContextWindow = win;
                g().surfaceNeedsRebind = false;
                g().surfaceDetached = false;
                if (w > 0 && h > 0) {
                    win->width = w;
                    win->height = h;
                    g().videoMode.width = w;
                    g().videoMode.height = h;
                    pushEventLocked(InputEvent{InputEvent::Type::Resize, 0, 0, w, h, 0, 0});
                }
                if (g().focused) {
                    pushEventLocked(InputEvent{InputEvent::Type::Focus, 0, 0, kGlfwTrue, 0, 0, 0});
                }
            }
        }

        if (superseded) {
            g().egl.makeCurrent(dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (g().egl.destroySurface) g().egl.destroySurface(dpy, newSurf);
            ANativeWindow_release(targetNw);
            continue;
        }

        return true;
    }
}

}

extern "C" {

GLFW_EXPORT void amc_glfw_set_native_window(ANativeWindow* window) {
    std::unique_lock<std::mutex> lock(g().mutex);
    auto* activeWin = g().activeWindow.load(std::memory_order_acquire);
    if (window) {
        if (g().nativeWindow == window && !g().surfaceLost) return;
        if (g().nativeWindow) {
            ANativeWindow_release(g().nativeWindow);
            g().nativeWindow = nullptr;
        }
        ANativeWindow_acquire(window);
        g().nativeWindow = window;
        g().surfaceLost = false;
        g().surfaceNeedsRebind = (activeWin != nullptr);
        int w = ANativeWindow_getWidth(window);
        int h = ANativeWindow_getHeight(window);
        if (w > 0 && h > 0) {
            g().videoMode.width = w;
            g().videoMode.height = h;
            if (activeWin) {
                activeWin->width = w;
                activeWin->height = h;
                pushEventLocked(InputEvent{InputEvent::Type::Resize, 0, 0, w, h, 0, 0});
            }
        }
        g().surfaceCv.notify_all();
    } else {
        if (g().nativeWindow) {
            ANativeWindow_release(g().nativeWindow);
            g().nativeWindow = nullptr;
        }
        g().surfaceLost = true;
        g().surfaceNeedsRebind = false;
        bool hasActiveSurface = (activeWin != nullptr && activeWin->surface != EGL_NO_SURFACE);
        g().surfaceDetached = !hasActiveSurface;
        g().surfaceCv.notify_all();
        if (hasActiveSurface) {
            g().surfaceCv.wait_for(lock, std::chrono::milliseconds(1500), [] {
                auto* aw = g().activeWindow.load(std::memory_order_acquire);
                return g().surfaceDetached || !aw || aw->shouldClose;
            });
        }
    }
}

GLFW_EXPORT void amc_glfw_set_focus(int focused) {
    std::lock_guard<std::mutex> lock(g().mutex);
    g().focused = (focused != 0);
    pushEventLocked(InputEvent{InputEvent::Type::Focus, 0, 0, g().focused ? kGlfwTrue : kGlfwFalse, 0, 0, 0});
}

GLFW_EXPORT void amc_glfw_resize(int width, int height) {
    if (width <= 0 || height <= 0) return;
    std::lock_guard<std::mutex> lock(g().mutex);
    g().videoMode.width = width;
    g().videoMode.height = height;
    if (auto* activeWin = g().activeWindow.load(std::memory_order_acquire)) {
        activeWin->width = width;
        activeWin->height = height;
        pushEventLocked(InputEvent{InputEvent::Type::Resize, 0, 0, width, height, 0, 0});
    }
}

GLFW_EXPORT void amc_glfw_set_refresh_rate(int hz) {
    int clamped = (hz < 30) ? 30 : ((hz > 240) ? 240 : hz);
    {
        std::lock_guard<std::mutex> lock(g().mutex);
        g().videoMode.refreshRate = clamped;
    }
    amc::adpf::setTargetRefreshRate(clamped);
}

GLFW_EXPORT void amc_glfw_push_cursor_norm(double nx, double ny) {
    std::lock_guard<std::mutex> lock(g().mutex);
    auto* activeWin = g().activeWindow.load(std::memory_order_acquire);
    int w = activeWin ? activeWin->width : g().videoMode.width;
    int h = activeWin ? activeWin->height : g().videoMode.height;
    double x = nx * static_cast<double>(w);
    double y = ny * static_cast<double>(h);
    g().cursorX.store(x, std::memory_order_relaxed);
    g().cursorY.store(y, std::memory_order_relaxed);
    pushEventLocked(InputEvent{InputEvent::Type::CursorPos, x, y, 0, 0, 0, 0});
}

GLFW_EXPORT void amc_glfw_push_cursor_delta(double dx, double dy) {
    std::lock_guard<std::mutex> lock(g().mutex);
    double nx = g().cursorX.load(std::memory_order_relaxed) + dx;
    double ny = g().cursorY.load(std::memory_order_relaxed) + dy;
    g().cursorX.store(nx, std::memory_order_relaxed);
    g().cursorY.store(ny, std::memory_order_relaxed);
    pushEventLocked(InputEvent{InputEvent::Type::CursorPos, nx, ny, 0, 0, 0, 0});
}

GLFW_EXPORT void amc_glfw_push_cursor_pos(double x, double y) {
    std::lock_guard<std::mutex> lock(g().mutex);
    g().cursorX.store(x, std::memory_order_relaxed);
    g().cursorY.store(y, std::memory_order_relaxed);
    pushEventLocked(InputEvent{InputEvent::Type::CursorPos, x, y, 0, 0, 0, 0});
}

GLFW_EXPORT void amc_glfw_push_mouse_button(int button, int action, int mods) {
    std::lock_guard<std::mutex> lock(g().mutex);
    if (button >= 0 && button < 16) g().mouseStates[button] = static_cast<unsigned char>(action ? 1 : 0);
    pushEventLocked(InputEvent{InputEvent::Type::MouseButton, 0, 0, button, action, mods, 0});
}

GLFW_EXPORT void amc_glfw_push_scroll(double xoffset, double yoffset) {
    std::lock_guard<std::mutex> lock(g().mutex);
    pushEventLocked(InputEvent{InputEvent::Type::Scroll, xoffset, yoffset, 0, 0, 0, 0});
}

GLFW_EXPORT void amc_glfw_push_key(int key, int scancode, int action, int mods) {
    std::lock_guard<std::mutex> lock(g().mutex);
    if (key >= 0 && key < 512) g().keyStates[key] = static_cast<unsigned char>(action ? 1 : 0);
    g().activeMods = mods;
    int resolvedScancode = (scancode > 0) ? scancode : key;
    pushEventLocked(InputEvent{InputEvent::Type::Key, 0, 0, key, resolvedScancode, action | (mods << 8), 0});
}

GLFW_EXPORT void amc_glfw_push_char(unsigned int codepoint) {
    std::lock_guard<std::mutex> lock(g().mutex);
    pushEventLocked(InputEvent{InputEvent::Type::Char, 0, 0, g().activeMods, 0, 0, codepoint});
}

GLFW_EXPORT int amc_glfw_is_cursor_grabbed() {
    auto* activeWin = g().activeWindow.load(std::memory_order_acquire);
    if (!activeWin) return 0;
    return activeWin->cursorMode == kGlfwCursorDisabled ? 1 : 0;
}

GLFW_EXPORT void amc_glfw_request_close() {
    std::lock_guard<std::mutex> lock(g().mutex);
    if (auto* activeWin = g().activeWindow.load(std::memory_order_acquire)) {
        activeWin->shouldClose = kGlfwTrue;
    }
    g().surfaceCv.notify_all();
}

GLFW_EXPORT void amc_glfw_set_clipboard_callbacks(AmcGlfwClipboardGetFn getFn, AmcGlfwClipboardSetFn setFn) {
    std::lock_guard<std::mutex> lock(g().mutex);
    g().clipboardGetFn = getFn;
    g().clipboardSetFn = setFn;
}

GLFW_EXPORT int glfwInit() {
    std::lock_guard<std::mutex> lock(g().mutex);
    if (!g().egl.load()) return kGlfwFalse;
    g().initialized = true;
    isLwjgl2TimerMode();
    ANativeWindow* nw = resolveNativeWindowLocked();
    if (nw) {
        int w = ANativeWindow_getWidth(nw);
        int h = ANativeWindow_getHeight(nw);
        if (w > 0 && h > 0) {
            g().videoMode.width = w;
            g().videoMode.height = h;
        }
    }
    return kGlfwTrue;
}

GLFW_EXPORT void glfwTerminate() {
    std::lock_guard<std::mutex> lock(g().mutex);
    g().initialized = false;
}

GLFW_EXPORT void glfwInitHint(int, int) {}
GLFW_EXPORT void glfwInitAllocator(const void*) {}
GLFW_EXPORT void glfwInitVulkanLoader(void*) {}

GLFW_EXPORT int glfwGetPlatform() {
    return kGlfwPlatformX11;
}

GLFW_EXPORT int glfwPlatformSupported(int platform) {
    return (platform == kGlfwPlatformAny || platform == kGlfwPlatformX11) ? kGlfwTrue : kGlfwFalse;
}

GLFW_EXPORT void glfwGetVersion(int* major, int* minor, int* rev) {
    if (major) *major = 3;
    if (minor) *minor = 4;
    if (rev) *rev = 0;
}

GLFW_EXPORT const char* glfwGetVersionString() {
    return "3.4.0 AndroidMC EGL MobileGlues";
}

GLFW_EXPORT int glfwGetError(const char** description) {
    if (description) *description = nullptr;
    return 0;
}

GLFW_EXPORT GlfwErrorFun glfwSetErrorCallback(GlfwErrorFun cb) {
    std::lock_guard<std::mutex> lock(g().mutex);
    auto prev = g().errorCb;
    g().errorCb = cb;
    return prev;
}

GLFW_EXPORT void** glfwGetMonitors(int* count) {
    static void* list[1] = {&g().dummyMonitor};
    if (count) *count = 1;
    return list;
}

GLFW_EXPORT void* glfwGetPrimaryMonitor() {
    return &g().dummyMonitor;
}

GLFW_EXPORT void glfwGetMonitorPos(void*, int* xpos, int* ypos) {
    if (xpos) *xpos = 0;
    if (ypos) *ypos = 0;
}

GLFW_EXPORT void glfwGetMonitorWorkarea(void*, int* xpos, int* ypos, int* width, int* height) {
    if (xpos) *xpos = 0;
    if (ypos) *ypos = 0;
    if (width) *width = g().videoMode.width;
    if (height) *height = g().videoMode.height;
}

GLFW_EXPORT void glfwGetMonitorPhysicalSize(void*, int* widthMM, int* heightMM) {
    if (widthMM) *widthMM = 155;
    if (heightMM) *heightMM = 72;
}

GLFW_EXPORT void glfwGetMonitorContentScale(void*, float* xscale, float* yscale) {
    if (xscale) *xscale = 1.0f;
    if (yscale) *yscale = 1.0f;
}

GLFW_EXPORT const char* glfwGetMonitorName(void*) {
    return "Android Display";
}

GLFW_EXPORT void glfwSetMonitorUserPointer(void*, void*) {}
GLFW_EXPORT void* glfwGetMonitorUserPointer(void*) { return nullptr; }

GLFW_EXPORT GlfwMonitorFun glfwSetMonitorCallback(GlfwMonitorFun cb) {
    auto prev = g().monitorCb;
    g().monitorCb = cb;
    return prev;
}

GLFW_EXPORT const GlfwVideoMode* glfwGetVideoModes(void*, int* count) {
    if (count) *count = 1;
    return &g().videoMode;
}

GLFW_EXPORT const GlfwVideoMode* glfwGetVideoMode(void*) {
    return &g().videoMode;
}

GLFW_EXPORT void glfwSetGamma(void*, float) {}
GLFW_EXPORT const GlfwGammaRamp* glfwGetGammaRamp(void*) { return nullptr; }
GLFW_EXPORT void glfwSetGammaRamp(void*, const GlfwGammaRamp*) {}

GLFW_EXPORT void glfwDefaultWindowHints() {
    g().hintMajor = 3;
    g().hintMinor = 2;
}

GLFW_EXPORT void glfwWindowHint(int hint, int value) {
    if (hint == kGlfwContextVersionMajor) g().hintMajor = value;
    else if (hint == kGlfwContextVersionMinor) g().hintMinor = value;
}

GLFW_EXPORT void glfwWindowHintString(int, const char*) {}

GLFW_EXPORT void* glfwCreateWindow(int width, int height, const char* title, void*, void*) {
    std::unique_lock<std::mutex> lock(g().mutex);
    if (!g().egl.load()) return nullptr;

    ANativeWindow* nw = resolveNativeWindowLocked();
    if (!nw) {
        g().surfaceCv.wait_for(lock, std::chrono::seconds(5), [] {
            return resolveNativeWindowLocked() != nullptr;
        });
        nw = resolveNativeWindowLocked();
    }
    if (!nw) {
        __android_log_print(ANDROID_LOG_ERROR, "AndroidGLFW", "ANativeWindow not ready for glfwCreateWindow");
        return nullptr;
    }

    auto* win = new GlfwWindowState();
    win->title = title ? title : "Minecraft";
    ANativeWindow_acquire(nw);
    win->boundWindow = nw;
    int nwW = ANativeWindow_getWidth(nw);
    int nwH = ANativeWindow_getHeight(nw);
    win->width = (nwW > 0) ? nwW : (width > 0 ? width : 1280);
    win->height = (nwH > 0) ? nwH : (height > 0 ? height : 720);
    win->lwjgl2PostSplashResend = isLwjgl2TimerMode() && (win->width != width || win->height != height);
    g().videoMode.width = win->width;
    g().videoMode.height = win->height;

    EGLDisplay dpy = g().egl.getDisplay(EGL_DEFAULT_DISPLAY);
    if (dpy == EGL_NO_DISPLAY) {
        ANativeWindow_release(nw);
        delete win;
        return nullptr;
    }
    EGLint maj = 0, min = 0;
    if (!g().egl.initialize(dpy, &maj, &min)) {
        ANativeWindow_release(nw);
        delete win;
        return nullptr;
    }
    if (g().egl.bindAPI) g().egl.bindAPI(EGL_OPENGL_ES_API);

    const EGLint renderableBit = g().egl.isGl4es() ? EGL_OPENGL_ES2_BIT : EGL_OPENGL_ES3_BIT;
    const EGLint cfgAttribs[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, renderableBit,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24,
        EGL_STENCIL_SIZE, 8,
        EGL_NONE
    };
    EGLConfig cfg = nullptr;
    EGLint numCfg = 0;
    if (!g().egl.chooseConfig(dpy, cfgAttribs, &cfg, 1, &numCfg) || numCfg < 1) {
        const EGLint fallbackAttribs[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_DEPTH_SIZE, 16,
            EGL_NONE
        };
        if (!g().egl.chooseConfig(dpy, fallbackAttribs, &cfg, 1, &numCfg) || numCfg < 1) {
            ANativeWindow_release(nw);
            delete win;
            return nullptr;
        }
    }

    EGLSurface surf = g().egl.createWindowSurface(dpy, cfg, nw, nullptr);
    if (surf == EGL_NO_SURFACE) {
        __android_log_print(ANDROID_LOG_ERROR, "AndroidGLFW", "eglCreateWindowSurface failed: 0x%x",
                            g().egl.getError ? g().egl.getError() : 0);
        ANativeWindow_release(nw);
        delete win;
        return nullptr;
    }

    const EGLint ctxVersion = g().egl.isGl4es() ? 2 : 3;
    const EGLint ctxAttribs[] = {
        EGL_CONTEXT_CLIENT_VERSION, ctxVersion,
        EGL_NONE
    };
    EGLContext ctx = g().egl.createContext(dpy, cfg, EGL_NO_CONTEXT, ctxAttribs);
    if (ctx == EGL_NO_CONTEXT) {
        __android_log_print(ANDROID_LOG_ERROR, "AndroidGLFW", "eglCreateContext failed: 0x%x",
                            g().egl.getError ? g().egl.getError() : 0);
        if (g().egl.destroySurface) g().egl.destroySurface(dpy, surf);
        ANativeWindow_release(nw);
        delete win;
        return nullptr;
    }

    win->display = dpy;
    win->config = cfg;
    win->surface = surf;
    win->context = ctx;
    int initEffSwap = amc::adpf::desiredSwapInterval(g().swapInterval.load());
    g().swapInterval = initEffSwap;
    if (g().egl.swapInterval) g().egl.swapInterval(dpy, initEffSwap);
    g().activeWindow.store(win, std::memory_order_release);
    g().surfaceLost = false;
    g().surfaceDetached = false;
    g().surfaceNeedsRebind = false;
    std::printf("[GLFW] Created EGL window %p (%dx%d, EGL %d.%d)\n",
                static_cast<void*>(win), win->width, win->height, maj, min);
    std::fflush(stdout);
    return win;
}

GLFW_EXPORT void glfwDestroyWindow(void* handle) {
    std::lock_guard<std::mutex> lock(g().mutex);
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (!win) return;
    if (win->display != EGL_NO_DISPLAY) {
        g().egl.makeCurrent(win->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (win->context != EGL_NO_CONTEXT && g().egl.destroyContext) g().egl.destroyContext(win->display, win->context);
        if (win->surface != EGL_NO_SURFACE && g().egl.destroySurface) g().egl.destroySurface(win->display, win->surface);
    }
    if (win->boundWindow) {
        ANativeWindow_release(win->boundWindow);
        win->boundWindow = nullptr;
    }
    if (g().activeWindow.load(std::memory_order_acquire) == win) {
        g().activeWindow.store(nullptr, std::memory_order_release);
    }
    if (g().currentContextWindow == win) g().currentContextWindow = nullptr;
    g().surfaceDetached = true;
    g().surfaceCv.notify_all();
    delete win;
}

GLFW_EXPORT int glfwWindowShouldClose(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    return win ? win->shouldClose : kGlfwTrue;
}

GLFW_EXPORT void glfwSetWindowShouldClose(void* handle, int value) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (win) win->shouldClose = value;
}

GLFW_EXPORT const char* glfwGetWindowTitle(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    return win ? win->title.c_str() : "";
}

GLFW_EXPORT void glfwSetWindowTitle(void* handle, const char* title) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (win && title) win->title = title;
}

GLFW_EXPORT void glfwSetWindowIcon(void*, int, const void*) {}

GLFW_EXPORT void glfwGetWindowPos(void*, int* xpos, int* ypos) {
    if (xpos) *xpos = 0;
    if (ypos) *ypos = 0;
}

GLFW_EXPORT void glfwSetWindowPos(void*, int, int) {}

GLFW_EXPORT void glfwGetWindowSize(void* handle, int* width, int* height) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (width) *width = win ? win->width : g().videoMode.width;
    if (height) *height = win ? win->height : g().videoMode.height;
}

GLFW_EXPORT void glfwSetWindowSizeLimits(void*, int, int, int, int) {}
GLFW_EXPORT void glfwSetWindowAspectRatio(void*, int, int) {}
GLFW_EXPORT void glfwSetWindowSize(void*, int, int) {}

GLFW_EXPORT void glfwGetFramebufferSize(void* handle, int* width, int* height) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (width) *width = win ? win->width : g().videoMode.width;
    if (height) *height = win ? win->height : g().videoMode.height;
}

GLFW_EXPORT void glfwGetWindowFrameSize(void*, int* left, int* top, int* right, int* bottom) {
    if (left) *left = 0;
    if (top) *top = 0;
    if (right) *right = 0;
    if (bottom) *bottom = 0;
}

GLFW_EXPORT void glfwGetWindowContentScale(void*, float* xscale, float* yscale) {
    if (xscale) *xscale = 1.0f;
    if (yscale) *yscale = 1.0f;
}

GLFW_EXPORT float glfwGetWindowOpacity(void*) { return 1.0f; }
GLFW_EXPORT void glfwSetWindowOpacity(void*, float) {}
GLFW_EXPORT void glfwIconifyWindow(void*) {}
GLFW_EXPORT void glfwRestoreWindow(void*) {}
GLFW_EXPORT void glfwMaximizeWindow(void*) {}
GLFW_EXPORT void glfwShowWindow(void*) {}
GLFW_EXPORT void glfwHideWindow(void*) {}
GLFW_EXPORT void glfwFocusWindow(void*) {}
GLFW_EXPORT void glfwRequestWindowAttention(void*) {}
GLFW_EXPORT void* glfwGetWindowMonitor(void*) { return nullptr; }
GLFW_EXPORT void glfwSetWindowMonitor(void*, void*, int, int, int, int, int) {}

GLFW_EXPORT int glfwGetWindowAttrib(void*, int attrib) {
    switch (attrib) {
        case kGlfwFocused: return g().focused ? kGlfwTrue : kGlfwFalse;
        case kGlfwVisible: return g().surfaceLost ? kGlfwFalse : kGlfwTrue;
        case kGlfwResizable: return kGlfwTrue;
        case kGlfwDecorated: return kGlfwFalse;
        case kGlfwHovered: return kGlfwTrue;
        case kGlfwClientApi: return kGlfwOpenGlApi;
        case kGlfwContextVersionMajor: return g().hintMajor;
        case kGlfwContextVersionMinor: return g().hintMinor;
        case kGlfwOpenGlProfile: return kGlfwOpenGlCoreProfile;
        default: return 0;
    }
}

GLFW_EXPORT void glfwSetWindowAttrib(void*, int, int) {}
GLFW_EXPORT void glfwSetWindowUserPointer(void* h, void* p) { if (h) static_cast<GlfwWindowState*>(h)->userPtr = p; }
GLFW_EXPORT void* glfwGetWindowUserPointer(void* h) { return h ? static_cast<GlfwWindowState*>(h)->userPtr : nullptr; }

#define DEF_WIN_CB(fnName, cbType, field) \
    GLFW_EXPORT cbType fnName(void* h, cbType cb) { \
        auto* w = static_cast<GlfwWindowState*>(h); \
        if (!w) return nullptr; \
        auto prev = w->field; \
        w->field = cb; \
        return prev; \
    }

DEF_WIN_CB(glfwSetWindowPosCallback, GlfwWindowPosFun, posCb)
DEF_WIN_CB(glfwSetWindowSizeCallback, GlfwWindowSizeFun, sizeCb)
DEF_WIN_CB(glfwSetWindowCloseCallback, GlfwWindowCloseFun, closeCb)
DEF_WIN_CB(glfwSetWindowRefreshCallback, GlfwWindowRefreshFun, refreshCb)
DEF_WIN_CB(glfwSetWindowFocusCallback, GlfwWindowFocusFun, focusCb)
DEF_WIN_CB(glfwSetWindowIconifyCallback, GlfwWindowIconifyFun, iconifyCb)
DEF_WIN_CB(glfwSetWindowMaximizeCallback, GlfwWindowMaximizeFun, maximizeCb)
DEF_WIN_CB(glfwSetFramebufferSizeCallback, GlfwFramebufferSizeFun, fbSizeCb)
DEF_WIN_CB(glfwSetWindowContentScaleCallback, GlfwWindowContentScaleFun, scaleCb)
DEF_WIN_CB(glfwSetMouseButtonCallback, GlfwMouseButtonFun, mouseBtnCb)
DEF_WIN_CB(glfwSetCursorPosCallback, GlfwCursorPosFun, cursorPosCb)
DEF_WIN_CB(glfwSetCursorEnterCallback, GlfwCursorEnterFun, cursorEnterCb)
DEF_WIN_CB(glfwSetScrollCallback, GlfwScrollFun, scrollCb)
DEF_WIN_CB(glfwSetKeyCallback, GlfwKeyFun, keyCb)
DEF_WIN_CB(glfwSetCharCallback, GlfwCharFun, charCb)
DEF_WIN_CB(glfwSetCharModsCallback, GlfwCharModsFun, charModsCb)
DEF_WIN_CB(glfwSetDropCallback, GlfwDropFun, dropCb)

GLFW_EXPORT void glfwPollEvents() {
    GlfwWindowState* win = g().activeWindow.load(std::memory_order_acquire);
    if (!win) return;
    if (g().surfaceLost.load(std::memory_order_acquire) ||
        g().surfaceNeedsRebind.load(std::memory_order_acquire) ||
        win->surface == EGL_NO_SURFACE) {
        if (!syncSurfaceOnRenderThread(win)) return;
    }

    if (win->sizeCb && !win->sizeSent) {
        win->sizeSent = true;
        win->sizeCb(win, win->width, win->height);
    }
    if (win->fbSizeCb && !win->fbSizeSent) {
        win->fbSizeSent = true;
        win->fbSizeCb(win, win->width, win->height);
    }
    if (win->lwjgl2PostSplashResend && ++win->pollCount >= 25) {
        win->lwjgl2PostSplashResend = false;
        if (win->sizeCb) win->sizeCb(win, win->width, win->height);
        if (win->fbSizeCb) win->fbSizeCb(win, win->width, win->height);
    }
    if (win->focusCb && !win->focusSent) {
        win->focusSent = true;
        win->focusCb(win, g().focused.load(std::memory_order_acquire) ? kGlfwTrue : kGlfwFalse);
    }
    if (win->cursorEnterCb && !win->enterSent) {
        win->enterSent = true;
        win->cursorEnterCb(win, kGlfwTrue);
    }

    if (!g().hasPendingEvents.load(std::memory_order_acquire)) return;

    std::deque<InputEvent> pending;
    {
        std::lock_guard<std::mutex> lock(g().mutex);
        pending.swap(g().events);
        g().hasPendingEvents.store(false, std::memory_order_release);
    }
    for (const auto& ev : pending) {
        switch (ev.type) {
            case InputEvent::Type::CursorPos:
                if (win->cursorPosCb) win->cursorPosCb(win, ev.x, ev.y);
                break;
            case InputEvent::Type::MouseButton:
                if (win->mouseBtnCb) win->mouseBtnCb(win, ev.a, ev.b, ev.c);
                break;
            case InputEvent::Type::Scroll:
                if (win->scrollCb) win->scrollCb(win, ev.x, ev.y);
                break;
            case InputEvent::Type::Key:
                if (win->keyCb) win->keyCb(win, ev.a, ev.b, ev.c & 0xFF, ev.c >> 8);
                break;
            case InputEvent::Type::Char:
                if (win->charCb) win->charCb(win, ev.cp);
                if (win->charModsCb) win->charModsCb(win, ev.cp, ev.a);
                break;
            case InputEvent::Type::Resize:
                if (win->sizeCb) win->sizeCb(win, ev.a, ev.b);
                if (win->fbSizeCb) win->fbSizeCb(win, ev.a, ev.b);
                break;
            case InputEvent::Type::Focus:
                if (win->focusCb) win->focusCb(win, ev.a);
                break;
        }
    }
}

GLFW_EXPORT void glfwWaitEvents() {
    glfwPollEvents();
    usleep(8000);
}

GLFW_EXPORT void glfwWaitEventsTimeout(double timeout) {
    glfwPollEvents();
    if (timeout > 0) usleep(static_cast<useconds_t>(std::min(timeout, 0.05) * 1e6));
}

GLFW_EXPORT void glfwPostEmptyEvent() {}

GLFW_EXPORT int glfwGetInputMode(void* h, int mode) {
    auto* win = static_cast<GlfwWindowState*>(h);
    if (mode == kGlfwCursor && win) return win->cursorMode;
    return 0;
}

GLFW_EXPORT void glfwSetInputMode(void* h, int mode, int value) {
    auto* win = static_cast<GlfwWindowState*>(h);
    if (mode == kGlfwCursor && win) win->cursorMode = value;
}

GLFW_EXPORT int glfwRawMouseMotionSupported() { return kGlfwFalse; }
GLFW_EXPORT const char* glfwGetKeyName(int, int) { return nullptr; }
GLFW_EXPORT int glfwGetKeyScancode(int key) { return key; }
GLFW_EXPORT int glfwGetKey(void*, int key) {
    return (key >= 0 && key < 512) ? g().keyStates[key] : kGlfwRelease;
}
GLFW_EXPORT int glfwGetMouseButton(void*, int button) {
    return (button >= 0 && button < 16) ? g().mouseStates[button] : kGlfwRelease;
}
GLFW_EXPORT void glfwGetCursorPos(void*, double* xpos, double* ypos) {
    if (xpos) *xpos = g().cursorX.load(std::memory_order_relaxed);
    if (ypos) *ypos = g().cursorY.load(std::memory_order_relaxed);
}
GLFW_EXPORT void glfwSetCursorPos(void*, double xpos, double ypos) {
    g().cursorX.store(xpos, std::memory_order_relaxed);
    g().cursorY.store(ypos, std::memory_order_relaxed);
}
GLFW_EXPORT void* glfwCreateCursor(const void*, int, int) { return reinterpret_cast<void*>(1); }
GLFW_EXPORT void* glfwCreateStandardCursor(int) { return reinterpret_cast<void*>(1); }
GLFW_EXPORT void glfwDestroyCursor(void*) {}
GLFW_EXPORT void glfwSetCursor(void*, void*) {}

GLFW_EXPORT int glfwJoystickPresent(int) { return kGlfwFalse; }
GLFW_EXPORT const float* glfwGetJoystickAxes(int, int* count) { if (count) *count = 0; return nullptr; }
GLFW_EXPORT const unsigned char* glfwGetJoystickButtons(int, int* count) { if (count) *count = 0; return nullptr; }
GLFW_EXPORT const unsigned char* glfwGetJoystickHats(int, int* count) { if (count) *count = 0; return nullptr; }
GLFW_EXPORT const char* glfwGetJoystickName(int) { return nullptr; }
GLFW_EXPORT const char* glfwGetJoystickGUID(int) { return nullptr; }
GLFW_EXPORT void glfwSetJoystickUserPointer(int, void*) {}
GLFW_EXPORT void* glfwGetJoystickUserPointer(int) { return nullptr; }
GLFW_EXPORT int glfwJoystickIsGamepad(int) { return kGlfwFalse; }
GLFW_EXPORT GlfwJoystickFun glfwSetJoystickCallback(GlfwJoystickFun cb) {
    auto prev = g().joystickCb;
    g().joystickCb = cb;
    return prev;
}
GLFW_EXPORT int glfwUpdateGamepadMappings(const char*) { return kGlfwTrue; }
GLFW_EXPORT const char* glfwGetGamepadName(int) { return nullptr; }
GLFW_EXPORT int glfwGetGamepadState(int, GlfwGamepadState*) { return kGlfwFalse; }

GLFW_EXPORT void glfwSetClipboardString(void*, const char* str) {
    AmcGlfwClipboardSetFn setFn = nullptr;
    std::string copy = str ? str : "";
    {
        std::lock_guard<std::mutex> lock(g().mutex);
        g().clipboard = copy;
        setFn = g().clipboardSetFn;
    }
    if (setFn) setFn(copy.c_str());
}
GLFW_EXPORT const char* glfwGetClipboardString(void*) {
    AmcGlfwClipboardGetFn getFn = nullptr;
    {
        std::lock_guard<std::mutex> lock(g().mutex);
        getFn = g().clipboardGetFn;
    }
    if (getFn) {
        char buf[8192];
        buf[0] = '\0';
        getFn(buf, sizeof(buf));
        std::lock_guard<std::mutex> lock(g().mutex);
        g().clipboard = buf;
        return g().clipboard.c_str();
    }
    std::lock_guard<std::mutex> lock(g().mutex);
    return g().clipboard.c_str();
}

GLFW_EXPORT double glfwGetTime() {
    auto now = std::chrono::steady_clock::now();
    std::chrono::duration<double> diff = now - g().startTime;
    return diff.count() + g().timeOffset;
}

GLFW_EXPORT void glfwSetTime(double time) {
    g().startTime = std::chrono::steady_clock::now();
    g().timeOffset = time;
}

GLFW_EXPORT uint64_t glfwGetTimerValue() {
    auto diff = std::chrono::steady_clock::now() - g().startTime;
    if (isLwjgl2TimerMode()) {
        auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(diff).count();
        return static_cast<uint64_t>(ms > 0 ? ms : 0) + 1000ULL;
    }
    auto ns = std::chrono::duration_cast<std::chrono::nanoseconds>(diff).count();
    return static_cast<uint64_t>(ns > 0 ? ns : 0) + 1000000000ULL;
}

GLFW_EXPORT uint64_t glfwGetTimerFrequency() {
    return isLwjgl2TimerMode() ? 1000ULL : 1000000000ULL;
}

GLFW_EXPORT void glfwMakeContextCurrent(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (!win) {
        if (g().currentContextWindow && g().currentContextWindow->display != EGL_NO_DISPLAY) {
            g().egl.makeCurrent(g().currentContextWindow->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        }
        g().currentContextWindow = nullptr;
        return;
    }
    if (g().surfaceLost || g().surfaceNeedsRebind || win->surface == EGL_NO_SURFACE) {
        syncSurfaceOnRenderThread(win);
        return;
    }
    if (g().egl.makeCurrent(win->display, win->surface, win->surface, win->context)) {
        g().currentContextWindow = win;
        ensureGl4esInitialized();
    }
}

GLFW_EXPORT void* glfwGetCurrentContext() {
    return g().currentContextWindow;
}

GLFW_EXPORT void glfwSwapBuffers(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    if (!win || win->display == EGL_NO_DISPLAY) return;
    if (g().surfaceLost || g().surfaceNeedsRebind || win->surface == EGL_NO_SURFACE) {
        if (!syncSurfaceOnRenderThread(win)) return;
    }
    if (win->surface != EGL_NO_SURFACE) {
        if (amc::adpf::swapIntervalDirty().exchange(false, std::memory_order_acq_rel)) {
            int eff = amc::adpf::desiredSwapInterval(g().swapInterval.load());
            if (g().egl.swapInterval) g().egl.swapInterval(win->display, eff);
        }
        amc::adpf::endFrameWork();
        if (!g().egl.swapBuffers(win->display, win->surface)) {
            EGLint err = g().egl.getError ? g().egl.getError() : EGL_SUCCESS;
            if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) {
                std::lock_guard<std::mutex> lock(g().mutex);
                g().surfaceNeedsRebind = true;
            }
        }
        amc::adpf::paceFrame();
        amc::adpf::beginFrameWork();
    }
}

GLFW_EXPORT void glfwSwapInterval(int interval) {
    int eff = amc::adpf::desiredSwapInterval(interval);
    g().swapInterval = eff;
    auto* win = g().currentContextWindow;
    if (win && win->display != EGL_NO_DISPLAY && win->surface != EGL_NO_SURFACE && g().egl.swapInterval) {
        g().egl.swapInterval(win->display, eff);
    }
}

GLFW_EXPORT int glfwExtensionSupported(const char*) {
    return kGlfwTrue;
}

GLFW_EXPORT GlfwGlProc glfwGetProcAddress(const char* procname) {
    if (!procname) return nullptr;
    if (g().egl.gl4esGetProcAddress) {
        void* p = g().egl.gl4esGetProcAddress(procname);
        if (p) return reinterpret_cast<GlfwGlProc>(p);
    }
    if (g().egl.handle) {
        void* p = dlsym(g().egl.handle, procname);
        if (p) return reinterpret_cast<GlfwGlProc>(p);
    }
    if (!g().egl.isGl4es() && g().egl.getProcAddress) {
        GlfwGlProc p = g().egl.getProcAddress(procname);
        if (p) return p;
    }
    void* p = dlsym(RTLD_DEFAULT, procname);
    return reinterpret_cast<GlfwGlProc>(p);
}

GLFW_EXPORT void glfwGetPreeditCursorRectangle(void*, int* x, int* y, int* w, int* h) {
    if (x) *x = 0;
    if (y) *y = 0;
    if (w) *w = 0;
    if (h) *h = 0;
}
GLFW_EXPORT void glfwSetPreeditCursorRectangle(void*, int, int, int, int) {}
GLFW_EXPORT void glfwResetPreeditText(void*) {}
GLFW_EXPORT unsigned int* glfwGetPreeditCandidate(void*, int, int* textCount) {
    if (textCount) *textCount = 0;
    return nullptr;
}
GLFW_EXPORT void* glfwSetPreeditCallback(void*, void*) { return nullptr; }
GLFW_EXPORT void* glfwSetIMEStatusCallback(void*, void*) { return nullptr; }
GLFW_EXPORT void* glfwSetPreeditCandidateCallback(void*, void*) { return nullptr; }

GLFW_EXPORT EGLDisplay glfwGetEGLDisplay() {
    auto* win = g().activeWindow.load(std::memory_order_acquire);
    return win ? win->display : EGL_NO_DISPLAY;
}
GLFW_EXPORT EGLContext glfwGetEGLContext(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    return win ? win->context : EGL_NO_CONTEXT;
}
GLFW_EXPORT EGLSurface glfwGetEGLSurface(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    return win ? win->surface : EGL_NO_SURFACE;
}
GLFW_EXPORT EGLConfig glfwGetEGLConfig(void* handle) {
    auto* win = static_cast<GlfwWindowState*>(handle);
    return win ? win->config : nullptr;
}

GLFW_EXPORT int glfwVulkanSupported() { return kGlfwFalse; }
GLFW_EXPORT const char** glfwGetRequiredInstanceExtensions(uint32_t* count) { if (count) *count = 0; return nullptr; }
GLFW_EXPORT GlfwGlProc glfwGetInstanceProcAddress(void*, const char*) { return nullptr; }
GLFW_EXPORT int glfwGetPhysicalDevicePresentationSupport(void*, void*, uint32_t) { return kGlfwFalse; }
GLFW_EXPORT int glfwCreateWindowSurface(void*, void*, const void*, void*) { return -1; }

}
