#include "auth/AccountStore.h"
#include "core/Crypto.h"
#include "core/FileSystem.h"
#include "core/IniFile.h"
#include "core/Json.h"
#include "core/TarXzArchive.h"
#include "core/ZipArchive.h"
#include "glfw/AndroidGlfw.h"
#include "sdl3/AndroidSdl3.h"
#include "instance/InstanceManager.h"
#include "launch/EmbeddedJreRuntime.h"
#include "launch/LaunchBuilder.h"

#include <android/native_window_jni.h>
#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <jni.h>
#include <memory>
#include <mutex>
#include <string>

namespace {

struct NativeState {
    std::mutex mutex;
    std::mutex logMutex;
    std::atomic<bool> hasLogCallback{false};
    amc::InstanceManager instanceManager;
    amc::AccountStore accountStore;
    amc::EmbeddedJreRunner runtimeRunner;
    JavaVM* appJvm = nullptr;
    jobject logCallbackRef = nullptr;
    jmethodID logCallbackMethod = nullptr;
    jobject clipboardBridgeRef = nullptr;
    jmethodID clipboardGetMethod = nullptr;
    jmethodID clipboardSetMethod = nullptr;
};

NativeState& state() {
    static auto* s = new NativeState();
    return *s;
}

std::string fromJString(JNIEnv* env, jstring js) {
    if (!js) return {};
    const char* chars = env->GetStringUTFChars(js, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(js, chars);
    return out;
}

jstring toJString(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

void dispatchLog(const std::string& level, const std::string& message) {
    auto& st = state();
    if (!st.hasLogCallback.load(std::memory_order_acquire)) return;
    std::lock_guard<std::mutex> lock(st.logMutex);
    if (!st.appJvm || !st.logCallbackRef || !st.logCallbackMethod) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (st.appJvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        if (st.appJvm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    if (!env) return;
    jstring jLvl = env->NewStringUTF(level.c_str());
    jstring jMsg = env->NewStringUTF(message.c_str());
    env->CallVoidMethod(st.logCallbackRef, st.logCallbackMethod, jLvl, jMsg);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(jLvl);
    env->DeleteLocalRef(jMsg);
    if (attached) st.appJvm->DetachCurrentThread();
}

void dispatchClipboardGet(char* outBuf, size_t outCap) {
    if (!outBuf || outCap == 0) return;
    outBuf[0] = '\0';
    auto& st = state();
    JavaVM* jvm = nullptr;
    jobject ref = nullptr;
    jmethodID mid = nullptr;
    {
        std::lock_guard<std::mutex> lock(st.mutex);
        jvm = st.appJvm;
        ref = st.clipboardBridgeRef;
        mid = st.clipboardGetMethod;
    }
    if (!jvm || !ref || !mid) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        if (jvm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    if (!env) return;
    auto jStr = static_cast<jstring>(env->CallObjectMethod(ref, mid));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    } else if (jStr) {
        std::string text = fromJString(env, jStr);
        env->DeleteLocalRef(jStr);
        size_t n = std::min(text.size(), outCap - 1);
        std::memcpy(outBuf, text.data(), n);
        outBuf[n] = '\0';
    }
    if (attached) jvm->DetachCurrentThread();
}

void dispatchClipboardSet(const char* text) {
    auto& st = state();
    JavaVM* jvm = nullptr;
    jobject ref = nullptr;
    jmethodID mid = nullptr;
    {
        std::lock_guard<std::mutex> lock(st.mutex);
        jvm = st.appJvm;
        ref = st.clipboardBridgeRef;
        mid = st.clipboardSetMethod;
    }
    if (!jvm || !ref || !mid) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        if (jvm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    if (!env) return;
    jstring jText = env->NewStringUTF(text ? text : "");
    env->CallVoidMethod(ref, mid, jText);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(jText);
    if (attached) jvm->DetachCurrentThread();
}

}

extern "C" {

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    state().appJvm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeInit(
    JNIEnv* env, jobject, jstring jDataRoot, jstring jRuntimeRoot, jstring jNativeLibDir, jint jDefaultMinMem, jint jDefaultMaxMem) {
    std::lock_guard<std::mutex> lock(state().mutex);
    std::string root = fromJString(env, jDataRoot);
    std::string rtRoot = fromJString(env, jRuntimeRoot);
    std::string nativeDir = fromJString(env, jNativeLibDir);
    state().instanceManager.init(root, rtRoot, nativeDir, static_cast<int>(jDefaultMinMem), static_cast<int>(jDefaultMaxMem));
    state().accountStore.load(root);
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetInstancesDir(
    JNIEnv* env, jobject, jstring jInstancesDir) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return state().instanceManager.setInstancesDir(fromJString(env, jInstancesDir)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeGetInstancesDir(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return toJString(env, state().instanceManager.instancesDir());
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeListInstances(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(state().mutex);
    state().instanceManager.reload();
    return toJString(env, state().instanceManager.listInstancesJson().dump(false));
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeCreateInstance(
    JNIEnv* env,
    jobject,
    jstring jName,
    jstring jMcVersion,
    jstring jGroup,
    jstring jIconKey) {
    std::lock_guard<std::mutex> lock(state().mutex);
    auto inst = state().instanceManager.createInstance(
        fromJString(env, jName),
        fromJString(env, jMcVersion),
        fromJString(env, jGroup),
        fromJString(env, jIconKey));
    if (!inst) return toJString(env, "");
    return toJString(env, inst->toSummaryJson().dump(false));
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeUpdateInstance(
    JNIEnv* env,
    jobject,
    jstring jId,
    jstring jName,
    jstring jGroup,
    jstring jNotes,
    jstring jIconKey,
    jboolean jOverrideMem,
    jint jMinMem,
    jint jMaxMem,
    jboolean jOverrideArgs,
    jstring jJvmArgs,
    jstring jRenderer,
    jstring jJrePath) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return state().instanceManager.updateInstance(
        fromJString(env, jId),
        fromJString(env, jName),
        fromJString(env, jGroup),
        fromJString(env, jNotes),
        fromJString(env, jIconKey),
        jOverrideMem == JNI_TRUE,
        jMinMem,
        jMaxMem,
        jOverrideArgs == JNI_TRUE,
        fromJString(env, jJvmArgs),
        fromJString(env, jRenderer),
        fromJString(env, jJrePath)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeDuplicateInstance(
    JNIEnv* env, jobject, jstring jId, jstring jNewName) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return state().instanceManager.duplicateInstance(
        fromJString(env, jId), fromJString(env, jNewName)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeDeleteInstance(JNIEnv* env, jobject, jstring jId) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return state().instanceManager.deleteInstance(fromJString(env, jId)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetFabricLoader(
    JNIEnv* env, jobject, jstring jId, jstring jLoaderVersion) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return state().instanceManager.setFabricLoader(
        fromJString(env, jId), fromJString(env, jLoaderVersion)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeRemoveFabricLoader(
    JNIEnv* env, jobject, jstring jId) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return state().instanceManager.removeFabricLoader(fromJString(env, jId)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeGetGlobalSettings(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(state().mutex);
    auto ini = state().instanceManager.loadGlobalSettings();
    amc::JsonValue obj = amc::JsonValue::object();
    for (const auto& [k, v] : ini.entries()) obj[k] = v;
    return toJString(env, obj.dump(false));
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSaveGlobalSettings(
    JNIEnv* env, jobject, jstring jJson) {
    std::lock_guard<std::mutex> lock(state().mutex);
    auto doc = amc::JsonValue::parse(fromJString(env, jJson));
    if (!doc || !doc->isObject()) return JNI_FALSE;
    amc::IniFile ini = state().instanceManager.loadGlobalSettings();
    for (const auto& [k, v] : doc->asObject()) {
        if (v.isString()) ini.setString(k, v.asString());
        else if (v.isBool()) ini.setBool(k, v.asBool());
        else if (v.isInt() || v.isDouble()) ini.setInt(k, v.asInt());
    }
    return state().instanceManager.saveGlobalSettings(ini) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeListAccounts(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(state().mutex);
    return toJString(env, state().accountStore.toPublicListJson().dump(false));
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeUpsertAccountV3(
    JNIEnv* env, jobject, jstring jAccountJson) {
    std::lock_guard<std::mutex> lock(state().mutex);
    auto doc = amc::JsonValue::parse(fromJString(env, jAccountJson));
    if (!doc) return JNI_FALSE;
    auto rec = amc::AccountRecord::fromJsonV3(*doc);
    if (!rec) return JNI_FALSE;
    state().accountStore.upsertAccount(std::move(*rec));
    return state().accountStore.save(state().instanceManager.dataRoot()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetActiveAccount(
    JNIEnv* env, jobject, jstring jProfileId) {
    std::lock_guard<std::mutex> lock(state().mutex);
    if (!state().accountStore.setActive(fromJString(env, jProfileId))) return JNI_FALSE;
    return state().accountStore.save(state().instanceManager.dataRoot()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeRemoveAccount(
    JNIEnv* env, jobject, jstring jProfileId) {
    std::lock_guard<std::mutex> lock(state().mutex);
    if (!state().accountStore.removeAccount(fromJString(env, jProfileId))) return JNI_FALSE;
    return state().accountStore.save(state().instanceManager.dataRoot()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeGetAccountRefreshToken(
    JNIEnv* env, jobject, jstring jProfileId) {
    std::lock_guard<std::mutex> lock(state().mutex);
    const auto* acc = state().accountStore.findByProfileId(fromJString(env, jProfileId));
    if (!acc) return toJString(env, "");
    return toJString(env, acc->msa.refreshToken);
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeBuildLaunchPlan(
    JNIEnv* env,
    jobject,
    jstring jInstanceId,
    jstring jQuickPlayServer,
    jstring jQuickPlayWorld) {
    std::lock_guard<std::mutex> lock(state().mutex);
    state().instanceManager.reload();
    state().accountStore.load(state().instanceManager.dataRoot());
    const auto* inst = state().instanceManager.findById(fromJString(env, jInstanceId));
    if (!inst) return toJString(env, "");
    auto globalSettings = state().instanceManager.loadGlobalSettings();
    const auto* acc = state().accountStore.activeAccount();
    auto plan = amc::LaunchBuilder::build(
        *inst,
        globalSettings,
        state().instanceManager.dataRoot(),
        state().instanceManager.runtimeRoot(),
        state().instanceManager.nativeLibDir(),
        acc,
        fromJString(env, jQuickPlayServer),
        fromJString(env, jQuickPlayWorld));
    return toJString(env, plan.toJson().dump(false));
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeInspectJre(
    JNIEnv* env, jobject, jstring jJreDir) {
    auto info = amc::EmbeddedJreRunner::inspectJre(fromJString(env, jJreDir));
    amc::JsonValue obj = amc::JsonValue::object();
    obj["valid"] = info.valid;
    obj["libJvmPath"] = info.libJvmPath;
    obj["libJliPath"] = info.libJliPath;
    obj["javaVersion"] = info.javaVersion;
    obj["launchMode"] = info.launchMode;
    obj["arch"] = info.arch;
    obj["error"] = info.error;
    return toJString(env, obj.dump(false));
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetLogCallback(
    JNIEnv* env, jobject, jobject jCallback) {
    std::lock_guard<std::mutex> lock(state().logMutex);
    if (state().logCallbackRef) {
        env->DeleteGlobalRef(state().logCallbackRef);
        state().logCallbackRef = nullptr;
        state().logCallbackMethod = nullptr;
    }
    if (jCallback) {
        state().logCallbackRef = env->NewGlobalRef(jCallback);
        jclass cls = env->GetObjectClass(jCallback);
        state().logCallbackMethod = env->GetMethodID(cls, "onLogLine", "(Ljava/lang/String;Ljava/lang/String;)V");
        env->DeleteLocalRef(cls);
        state().hasLogCallback.store(state().logCallbackMethod != nullptr, std::memory_order_release);
    } else {
        state().hasLogCallback.store(false, std::memory_order_release);
    }
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetClipboardBridge(
    JNIEnv* env, jobject, jobject jBridge) {
    std::lock_guard<std::mutex> lock(state().mutex);
    if (state().clipboardBridgeRef) {
        env->DeleteGlobalRef(state().clipboardBridgeRef);
        state().clipboardBridgeRef = nullptr;
        state().clipboardGetMethod = nullptr;
        state().clipboardSetMethod = nullptr;
    }
    if (jBridge) {
        state().clipboardBridgeRef = env->NewGlobalRef(jBridge);
        jclass cls = env->GetObjectClass(jBridge);
        state().clipboardGetMethod = env->GetMethodID(cls, "getClipboardText", "()Ljava/lang/String;");
        state().clipboardSetMethod = env->GetMethodID(cls, "setClipboardText", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cls);
        amc_glfw_set_clipboard_callbacks(dispatchClipboardGet, dispatchClipboardSet);
        amc_sdl_set_clipboard_callbacks(dispatchClipboardGet, dispatchClipboardSet);
    } else {
        amc_glfw_set_clipboard_callbacks(nullptr, nullptr);
        amc_sdl_set_clipboard_callbacks(nullptr, nullptr);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeStartInstance(
    JNIEnv* env,
    jobject,
    jstring jInstanceId,
    jobject jSurface,
    jstring jQuickPlayServer,
    jstring jQuickPlayWorld,
    jint jSurfaceWidth,
    jint jSurfaceHeight) {
    ANativeWindow* window = jSurface ? ANativeWindow_fromSurface(env, jSurface) : nullptr;
    int surfW = jSurfaceWidth > 0 ? static_cast<int>(jSurfaceWidth) : (window ? ANativeWindow_getWidth(window) : 0);
    int surfH = jSurfaceHeight > 0 ? static_cast<int>(jSurfaceHeight) : (window ? ANativeWindow_getHeight(window) : 0);
    amc::LaunchPlan plan;
    {
        std::lock_guard<std::mutex> lock(state().mutex);
        state().instanceManager.reload();
        state().accountStore.load(state().instanceManager.dataRoot());
        if (!state().accountStore.hasVerifiedMsaAccount()) {
            if (window) ANativeWindow_release(window);
            return JNI_FALSE;
        }
        auto* inst = state().instanceManager.findById(fromJString(env, jInstanceId));
        if (!inst) {
            if (window) ANativeWindow_release(window);
            return JNI_FALSE;
        }
        auto globalSettings = state().instanceManager.loadGlobalSettings();
        const auto* acc = state().accountStore.activeAccount();
        plan = amc::LaunchBuilder::build(
            *inst,
            globalSettings,
            state().instanceManager.dataRoot(),
            state().instanceManager.runtimeRoot(),
            state().instanceManager.nativeLibDir(),
            acc,
            fromJString(env, jQuickPlayServer),
            fromJString(env, jQuickPlayWorld),
            surfW,
            surfH);
    }
    amc_glfw_set_native_window(window);
    amc_sdl_set_native_window(window);
    if (surfW > 0 && surfH > 0) {
        amc_glfw_resize(surfW, surfH);
        amc_sdl_resize(surfW, surfH);
    }
    bool started = state().runtimeRunner.start(plan, window, dispatchLog);
    if (window) ANativeWindow_release(window);
    return started ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeUpdateSurface(
    JNIEnv* env, jobject, jobject jSurface) {
    ANativeWindow* window = jSurface ? ANativeWindow_fromSurface(env, jSurface) : nullptr;
    state().runtimeRunner.updateSurface(window);
    amc_glfw_set_native_window(window);
    amc_sdl_set_native_window(window);
    if (window) ANativeWindow_release(window);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetWindowFocus(JNIEnv*, jobject, jboolean jFocused) {
    int f = (jFocused == JNI_TRUE ? 1 : 0);
    amc_glfw_set_focus(f);
    amc_sdl_set_focus(f);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeStopInstance(JNIEnv*, jobject) {
    amc_glfw_request_close();
    amc_sdl_request_close();
    state().runtimeRunner.stop();
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeResizeSurface(JNIEnv*, jobject, jint w, jint h) {
    amc_glfw_resize(w, h);
    amc_sdl_resize(w, h);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSetDisplayRefreshRate(JNIEnv*, jobject, jint hz) {
    int clamped = (hz < 30) ? 30 : ((hz > 240) ? 240 : static_cast<int>(hz));
    char buf[16];
    std::snprintf(buf, sizeof(buf), "%d", clamped);
    setenv("ANDROIDMC_TARGET_HZ", buf, 1);
    amc_glfw_set_refresh_rate(clamped);
    amc_sdl_set_refresh_rate(clamped);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendCursorNorm(JNIEnv*, jobject, jdouble nx, jdouble ny) {
    amc_glfw_push_cursor_norm(nx, ny);
    amc_sdl_push_cursor_norm(nx, ny);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendCursorDelta(JNIEnv*, jobject, jdouble dx, jdouble dy) {
    amc_glfw_push_cursor_delta(dx, dy);
    amc_sdl_push_cursor_delta(dx, dy);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendCursorPos(JNIEnv*, jobject, jdouble x, jdouble y) {
    amc_glfw_push_cursor_pos(x, y);
    amc_sdl_push_cursor_pos(x, y);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendMouseButton(
    JNIEnv*, jobject, jint button, jint action, jint mods) {
    amc_glfw_push_mouse_button(button, action, mods);
    amc_sdl_push_mouse_button(button, action, mods);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendScroll(
    JNIEnv*, jobject, jdouble xoff, jdouble yoff) {
    amc_glfw_push_scroll(xoff, yoff);
    amc_sdl_push_scroll(xoff, yoff);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendKey(
    JNIEnv*, jobject, jint key, jint scancode, jint action, jint mods) {
    amc_glfw_push_key(key, scancode, action, mods);
    amc_sdl_push_key(key, scancode, action, mods);
}

JNIEXPORT void JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSendChar(JNIEnv*, jobject, jint codepoint) {
    auto cp = static_cast<unsigned int>(codepoint);
    amc_glfw_push_char(cp);
    amc_sdl_push_char(cp);
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeIsCursorGrabbed(JNIEnv*, jobject) {
    return (amc_glfw_is_cursor_grabbed() || amc_sdl_is_cursor_grabbed()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeIsRunning(JNIEnv*, jobject) {
    return state().runtimeRunner.isRunning() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSha1File(JNIEnv* env, jobject, jstring jPath) {
    return toJString(env, amc::crypto::sha1FileHex(fromJString(env, jPath)));
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeSha256File(JNIEnv* env, jobject, jstring jPath) {
    return toJString(env, amc::crypto::sha256FileHex(fromJString(env, jPath)));
}

JNIEXPORT jboolean JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeExtractZip(
    JNIEnv* env, jobject, jstring jZipPath, jstring jDestDir) {
    amc::ZipArchive zip;
    if (!zip.open(fromJString(env, jZipPath))) return JNI_FALSE;
    return zip.extractAll(fromJString(env, jDestDir)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeExtractTarXz(
    JNIEnv* env, jobject, jstring jXzPath, jstring jDestDir) {
    std::string err;
    bool ok = amc::TarXzArchive::extractTarXz(fromJString(env, jXzPath), fromJString(env, jDestDir), &err);
    return toJString(env, ok ? "" : (err.empty() ? "tar.xz extraction failed" : err));
}

JNIEXPORT jstring JNICALL
Java_com_swoft_androidmc_nativebridge_NativeCore_nativeExtractTar(
    JNIEnv* env, jobject, jstring jTarPath, jstring jDestDir) {
    std::string err;
    bool ok = amc::TarXzArchive::extractTar(fromJString(env, jTarPath), fromJString(env, jDestDir), &err);
    return toJString(env, ok ? "" : (err.empty() ? "tar extraction failed" : err));
}

}
