#include "launch/EmbeddedJreRuntime.h"
#include "core/AdpfHint.h"
#include "core/FileSystem.h"

#include <android/log.h>
#include <csignal>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <jni.h>
#include <memory>
#include <pthread.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace amc {

namespace {

constexpr uint16_t kElfMachineAArch64 = 183;

using CreateJavaVmFn = jint (*)(JavaVM**, void**, void*);

jint JNICALL amcLwjglGetPageSize(JNIEnv*, jclass) {
    long sz = sysconf(_SC_PAGESIZE);
    return static_cast<jint>(sz > 0 ? sz : 4096);
}

jint JNICALL amcLwjglGetCacheLineSize(JNIEnv*, jclass) {
#ifdef _SC_LEVEL1_DCACHE_LINESIZE
    long sz = sysconf(_SC_LEVEL1_DCACHE_LINESIZE);
    if (sz > 0) return static_cast<jint>(sz);
#endif
    return 64;
}

struct AmcJvmtiEnv {
    void** functions;
};

constexpr jint kJvmtiVersion12 = 0x30010200;
constexpr jint kJvmtiEnable = 1;
constexpr jint kJvmtiEventClassPrepare = 56;
constexpr jint kJvmtiErrorNone = 0;

using JvmtiSetEventModeFn = jint (JNICALL *)(AmcJvmtiEnv*, jint, jint, jobject);
using JvmtiDeallocateFn = jint (JNICALL *)(AmcJvmtiEnv*, unsigned char*);
using JvmtiGetClassSigFn = jint (JNICALL *)(AmcJvmtiEnv*, jclass, char**, char**);
using JvmtiSetCallbacksFn = jint (JNICALL *)(AmcJvmtiEnv*, const void*, jint);

struct AmcJvmtiCallbacks {
    void* slots[7]{};
};

int registerMemoryUtilNatives(JNIEnv* env, jclass memUtilCls) {
    if (!env || !memUtilCls) return 0;
    int registered = 0;
    JNINativeMethod mPage{
        const_cast<char*>("ngetPageSize"),
        const_cast<char*>("()I"),
        reinterpret_cast<void*>(amcLwjglGetPageSize)
    };
    if (env->RegisterNatives(memUtilCls, &mPage, 1) == JNI_OK) {
        registered++;
    }
    if (env->ExceptionCheck()) env->ExceptionClear();

    JNINativeMethod mCache{
        const_cast<char*>("ngetCacheLineSize"),
        const_cast<char*>("()I"),
        reinterpret_cast<void*>(amcLwjglGetCacheLineSize)
    };
    if (env->RegisterNatives(memUtilCls, &mCache, 1) == JNI_OK) {
        registered++;
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    return registered;
}

void JNICALL onJvmtiClassPrepare(AmcJvmtiEnv* jvmti, JNIEnv* env, jobject, jclass klass) {
    if (!jvmti || !jvmti->functions || !env || !klass) return;
    auto getSig = reinterpret_cast<JvmtiGetClassSigFn>(jvmti->functions[47]);
    auto dealloc = reinterpret_cast<JvmtiDeallocateFn>(jvmti->functions[46]);
    if (!getSig || !dealloc) return;
    char* sig = nullptr;
    if (getSig(jvmti, klass, &sig, nullptr) == kJvmtiErrorNone && sig) {
        if (std::strcmp(sig, "Lorg/lwjgl/system/MemoryUtil;") == 0) {
            int registered = registerMemoryUtilNatives(env, klass);
            __android_log_print(
                ANDROID_LOG_INFO,
                "AndroidMC",
                "[LAUNCHER] Registered LWJGL 3.4.3 MemoryUtil natives via JVMTI (%d)",
                registered);
        }
        dealloc(jvmti, reinterpret_cast<unsigned char*>(sig));
    }
}

bool installLwjgl34JvmtiHook(JavaVM* vm) {
    if (!vm) return false;
    void* raw = nullptr;
    if (vm->GetEnv(&raw, kJvmtiVersion12) != JNI_OK || !raw) return false;
    auto* jvmti = static_cast<AmcJvmtiEnv*>(raw);
    if (!jvmti->functions) return false;
    auto setCallbacks = reinterpret_cast<JvmtiSetCallbacksFn>(jvmti->functions[121]);
    auto setEventMode = reinterpret_cast<JvmtiSetEventModeFn>(jvmti->functions[1]);
    if (!setCallbacks || !setEventMode) return false;
    AmcJvmtiCallbacks callbacks{};
    callbacks.slots[6] = reinterpret_cast<void*>(onJvmtiClassPrepare);
    if (setCallbacks(jvmti, &callbacks, static_cast<jint>(sizeof(callbacks))) != kJvmtiErrorNone) {
        return false;
    }
    return setEventMode(jvmti, kJvmtiEnable, kJvmtiEventClassPrepare, nullptr) == kJvmtiErrorNone;
}

struct SharedLogState {
    std::mutex mutex;
    std::ofstream file;
    std::map<std::string, std::string> censorMap;
    LogSinkFn sink;

    void emit(const char* level, const std::string& msg) {
        std::string censored;
        const std::string& safe = censorMap.empty()
            ? msg
            : (censored = LaunchBuilder::censorLine(msg, censorMap));
        __android_log_print(ANDROID_LOG_INFO, "AndroidMC", "[%s] %s", level, safe.c_str());
        {
            std::lock_guard<std::mutex> lock(mutex);
            if (file.is_open()) {
                file << "[" << level << "] " << safe << "\n";
                file.flush();
            }
        }
        if (sink) sink(level, safe);
    }
};

std::string findFirstExisting(const std::string& root, const std::vector<std::string>& relPaths) {
    for (const auto& rel : relPaths) {
        std::string full = fs::joinPath(root, rel);
        if (fs::exists(full)) return full;
    }
    return {};
}

std::string findLibJvm(const std::string& jreRoot) {
    return findFirstExisting(jreRoot, {
        "lib/server/libjvm.so",
        "lib/aarch64/server/libjvm.so",
        "jre/lib/aarch64/server/libjvm.so",
        "lib/client/libjvm.so",
        "lib/aarch64/client/libjvm.so"
    });
}

std::string findLibJli(const std::string& jreRoot) {
    return findFirstExisting(jreRoot, {
        "lib/libjli.so",
        "lib/jli/libjli.so",
        "lib/aarch64/jli/libjli.so",
        "jre/lib/aarch64/jli/libjli.so"
    });
}

std::string findLibDir(const std::string& jreRoot) {
    for (const char* rel : {"lib/aarch64", "jre/lib/aarch64", "lib"}) {
        std::string full = fs::joinPath(jreRoot, rel);
        if (fs::isDirectory(full)) return full;
    }
    return fs::joinPath(jreRoot, "lib");
}

std::string parseReleaseJavaVersion(const std::string& jreRoot) {
    auto content = fs::readTextFile(fs::joinPath(jreRoot, "release"));
    if (!content) return {};
    size_t pos = content->find("JAVA_VERSION=");
    if (pos == std::string::npos) return {};
    pos += 13;
    size_t end = content->find_first_of("\r\n", pos);
    std::string val = content->substr(pos, end == std::string::npos ? std::string::npos : end - pos);
    if (val.size() >= 2 && val.front() == '"' && val.back() == '"') {
        val = val.substr(1, val.size() - 2);
    }
    return val;
}

bool verifyElfArm64(const std::string& path, std::string& archOut) {
    std::ifstream in(path, std::ios::in | std::ios::binary);
    if (!in) return false;
    uint8_t hdr[20]{};
    if (!in.read(reinterpret_cast<char*>(hdr), sizeof(hdr))) return false;
    if (hdr[0] != 0x7F || hdr[1] != 'E' || hdr[2] != 'L' || hdr[3] != 'F') return false;
    uint8_t elfClass = hdr[4];
    uint16_t machine = static_cast<uint16_t>(hdr[18]) | (static_cast<uint16_t>(hdr[19]) << 8);
    if (elfClass == 2 && machine == kElfMachineAArch64) {
        archOut = "arm64-v8a";
        return true;
    }
    archOut = "unsupported(class=" + std::to_string(elfClass) + ",machine=" + std::to_string(machine) + ")";
    return false;
}

void ensureExecutableSharedLibs(const std::string& libDir, const std::string& libJvmPath) {
    std::error_code ec;
    if (!std::filesystem::is_directory(libDir, ec)) return;
    struct stat st{};
    std::string stamp;
    if (stat(libJvmPath.c_str(), &st) == 0) {
        stamp = std::to_string(static_cast<long long>(st.st_size)) + ":" +
            std::to_string(static_cast<long long>(st.st_mtime));
    }
    std::string stampPath = fs::joinPath(libDir, ".amc_chmod_ok");
    if (!stamp.empty()) {
        auto existing = fs::readTextFile(stampPath);
        if (existing && *existing == stamp) return;
    }
    for (const auto& entry : std::filesystem::recursive_directory_iterator(libDir, ec)) {
        if (entry.is_regular_file(ec)) {
            auto p = entry.path().string();
            if (p.find(".so") != std::string::npos) {
                chmod(p.c_str(), 0755);
            }
        }
    }
    if (!stamp.empty()) {
        fs::writeAtomic(stampPath, stamp);
    }
}

std::string joinClasspath(const std::vector<std::string>& entries) {
    std::string cp;
    for (size_t i = 0; i < entries.size(); ++i) {
        if (i > 0) cp.push_back(':');
        cp += entries[i];
    }
    return cp;
}

std::string toJniClassName(std::string dotName) {
    for (char& c : dotName) {
        if (c == '.') c = '/';
    }
    return dotName;
}

std::string extractJavaExceptionText(JNIEnv* env) {
    jthrowable ex = env->ExceptionOccurred();
    if (!ex) return {};
    env->ExceptionClear();

    std::string result;
    jclass swCls = env->FindClass("java/io/StringWriter");
    jclass pwCls = env->FindClass("java/io/PrintWriter");
    jclass thCls = env->FindClass("java/lang/Throwable");
    if (swCls && pwCls && thCls) {
        jmethodID swInit = env->GetMethodID(swCls, "<init>", "()V");
        jmethodID pwInit = env->GetMethodID(pwCls, "<init>", "(Ljava/io/Writer;)V");
        jmethodID printSt = env->GetMethodID(thCls, "printStackTrace", "(Ljava/io/PrintWriter;)V");
        jmethodID swToStr = env->GetMethodID(swCls, "toString", "()Ljava/lang/String;");
        if (swInit && pwInit && printSt && swToStr) {
            jobject sw = env->NewObject(swCls, swInit);
            jobject pw = env->NewObject(pwCls, pwInit, sw);
            if (sw && pw) {
                env->CallVoidMethod(ex, printSt, pw);
                jstring jstr = static_cast<jstring>(env->CallObjectMethod(sw, swToStr));
                if (jstr) {
                    const char* utf = env->GetStringUTFChars(jstr, nullptr);
                    if (utf) {
                        result = utf;
                        env->ReleaseStringUTFChars(jstr, utf);
                    }
                    env->DeleteLocalRef(jstr);
                }
            }
            if (pw) env->DeleteLocalRef(pw);
            if (sw) env->DeleteLocalRef(sw);
        }
    }
    if (swCls) env->DeleteLocalRef(swCls);
    if (pwCls) env->DeleteLocalRef(pwCls);
    if (thCls) env->DeleteLocalRef(thCls);
    env->DeleteLocalRef(ex);
    if (env->ExceptionCheck()) env->ExceptionClear();
    return result.empty() ? "Java exception thrown (stack trace unavailable)" : result;
}

void logMultiline(const std::shared_ptr<SharedLogState>& log, const char* level, const std::string& text) {
    size_t start = 0;
    while (start < text.size()) {
        size_t nl = text.find('\n', start);
        std::string line = (nl == std::string::npos) ? text.substr(start) : text.substr(start, nl - start);
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (!line.empty()) log->emit(level, line);
        if (nl == std::string::npos) break;
        start = nl + 1;
    }
}

void preloadRuntimeLibraries(
    const JreInspection& jre,
    const std::string& nativeLibDir,
    bool cacioMode,
    const std::shared_ptr<SharedLogState>& log) {
    if (!nativeLibDir.empty()) {
        std::string appFreetype = fs::joinPath(nativeLibDir, "libfreetype.so");
        if (fs::exists(appFreetype)) {
            dlopen(appFreetype.c_str(), RTLD_NOW | RTLD_GLOBAL);
        }
        if (cacioMode) {
            for (const char* awtLib : {"libawt_xawt.so", "libpojavexec_awt.so"}) {
                std::string p = fs::joinPath(nativeLibDir, awtLib);
                if (fs::exists(p)) {
                    dlopen(p.c_str(), RTLD_NOW | RTLD_GLOBAL);
                }
            }
        }
    }
    const std::vector<std::string> preloadNames = {
        "libjsig.so",
        "libandroid-shmem.so",
        "libtinyiconv.so",
        "libfreetype.so",
        "server/libjvm.so",
        "client/libjvm.so",
        "libverify.so",
        "libjava.so",
        "libzip.so",
        "libnet.so",
        "libnio.so",
        "libawt.so",
        "libawt_headless.so",
        "libfontmanager.so",
        "jli/libjli.so",
        "libjli.so"
    };
    for (const auto& rel : preloadNames) {
        std::string full = fs::joinPath(jre.libDir, rel);
        if (!fs::exists(full)) continue;
        void* h = dlopen(full.c_str(), RTLD_NOW | RTLD_GLOBAL);
        if (!h) {
            const char* err = dlerror();
            log->emit("WARN", "Preload skipped for " + rel + ": " + (err ? err : "unknown"));
        }
    }
}

struct JvmThreadArgs {
    LaunchPlan plan;
    JreInspection jre;
    std::shared_ptr<SharedLogState> log;
    std::atomic<bool>* running = nullptr;
};

void* jvmPthreadEntry(void* arg) {
    std::unique_ptr<JvmThreadArgs> ctx(static_cast<JvmThreadArgs*>(arg));
    const auto& plan = ctx->plan;
    const auto& jre = ctx->jre;
    const auto& log = ctx->log;
    pthread_setname_np(pthread_self(), "MC-RenderMain");
    setpriority(PRIO_PROCESS, 0, -4);
    amc::adpf::boostLoading();

    int pipeFd[2]{-1, -1};
    int savedStdout = -1;
    int savedStderr = -1;
    std::thread pipeReader;
    if (pipe(pipeFd) == 0) {
        savedStdout = dup(STDOUT_FILENO);
        savedStderr = dup(STDERR_FILENO);
        dup2(pipeFd[1], STDOUT_FILENO);
        dup2(pipeFd[1], STDERR_FILENO);
        close(pipeFd[1]);
        pipeReader = std::thread([fd = pipeFd[0], log]() {
            char buf[2048];
            std::string pending;
            ssize_t n = 0;
            while ((n = read(fd, buf, sizeof(buf))) > 0) {
                pending.append(buf, static_cast<size_t>(n));
                size_t nl = 0;
                while ((nl = pending.find('\n')) != std::string::npos) {
                    log->emit("GAME", pending.substr(0, nl));
                    pending.erase(0, nl + 1);
                }
            }
            if (!pending.empty()) log->emit("GAME", pending);
            close(fd);
        });
    }

    auto restoreStdio = [&]() {
        fflush(stdout);
        fflush(stderr);
        if (savedStdout >= 0) { dup2(savedStdout, STDOUT_FILENO); close(savedStdout); savedStdout = -1; }
        if (savedStderr >= 0) { dup2(savedStderr, STDERR_FILENO); close(savedStderr); savedStderr = -1; }
        if (pipeReader.joinable()) pipeReader.join();
    };

    log->emit("LAUNCHER", "JRE " + (jre.javaVersion.empty() ? "unknown" : jre.javaVersion) + " [JNI_CreateJavaVM in-process]");
    std::string nativeDir;
    auto ndIt = plan.environment.find("ANDROIDMC_NATIVE_LIB_DIR");
    if (ndIt != plan.environment.end()) nativeDir = ndIt->second;
    bool cacioMode = false;
    for (const auto& opt : plan.jvmArgs) {
        if (opt == "-Djava.awt.headless=false") {
            cacioMode = true;
            break;
        }
    }
    preloadRuntimeLibraries(jre, nativeDir, cacioMode, log);

    void* jvmHandle = dlopen(jre.libJvmPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (!jvmHandle) {
        const char* dlErr = dlerror();
        log->emit("FATAL", std::string("dlopen(libjvm.so) failed: ") + (dlErr ? dlErr : "unknown"));
        restoreStdio();
        ctx->running->store(false);
        return nullptr;
    }

    auto createJavaVm = reinterpret_cast<CreateJavaVmFn>(dlsym(jvmHandle, "JNI_CreateJavaVM"));
    if (!createJavaVm) {
        log->emit("FATAL", "JNI_CreateJavaVM symbol not found in libjvm.so");
        restoreStdio();
        ctx->running->store(false);
        return nullptr;
    }

    std::vector<std::string> vmOpts = plan.jvmArgs;
    int jreMajor = std::atoi(jre.javaVersion.c_str());
    if (jreMajor >= 25) {
        bool hasCompactHdr = false;
        for (const auto& opt : vmOpts) {
            if (opt.find("UseCompactObjectHeaders") != std::string::npos) {
                hasCompactHdr = true;
                break;
            }
        }
        if (!hasCompactHdr) {
            vmOpts.push_back("-XX:+UseCompactObjectHeaders");
        }
    }
    if (!plan.classpath.empty()) {
        vmOpts.push_back("-Djava.class.path=" + joinClasspath(plan.classpath));
    }
    std::vector<JavaVMOption> options(vmOpts.size());
    for (size_t i = 0; i < vmOpts.size(); ++i) {
        options[i].optionString = vmOpts[i].data();
        options[i].extraInfo = nullptr;
    }

    JavaVMInitArgs vmArgs{};
    vmArgs.version = JNI_VERSION_1_6;
    vmArgs.nOptions = static_cast<jint>(options.size());
    vmArgs.options = options.data();
    vmArgs.ignoreUnrecognized = JNI_TRUE;

    std::string memSummary;
    for (const auto& opt : vmOpts) {
        if (opt.rfind("-Xms", 0) == 0 || opt.rfind("-Xmx", 0) == 0) {
            if (!memSummary.empty()) memSummary.push_back(' ');
            memSummary += opt;
        }
    }

    JavaVM* embeddedVm = nullptr;
    JNIEnv* jvmEnv = nullptr;
    log->emit("LAUNCHER", "Creating ARM64 HotSpot VM (" + std::to_string(plan.classpath.size()) +
        " jars" + (memSummary.empty() ? "" : (", " + memSummary)) + ")...");
    jint rc = createJavaVm(&embeddedVm, reinterpret_cast<void**>(&jvmEnv), &vmArgs);
    if (rc != JNI_OK || !embeddedVm || !jvmEnv) {
        log->emit("FATAL", "JNI_CreateJavaVM failed with code " + std::to_string(rc));
        restoreStdio();
        ctx->running->store(false);
        return nullptr;
    }

    if (jclass rtCls = jvmEnv->FindClass("java/lang/Runtime")) {
        jmethodID getRt = jvmEnv->GetStaticMethodID(rtCls, "getRuntime", "()Ljava/lang/Runtime;");
        jmethodID maxMemMid = jvmEnv->GetMethodID(rtCls, "maxMemory", "()J");
        if (getRt && maxMemMid) {
            jobject rt = jvmEnv->CallStaticObjectMethod(rtCls, getRt);
            if (rt) {
                jlong maxBytes = jvmEnv->CallLongMethod(rt, maxMemMid);
                log->emit("LAUNCHER", "HotSpot Runtime.maxMemory = " + std::to_string(maxBytes / (1024LL * 1024LL)) + " MB");
                jvmEnv->DeleteLocalRef(rt);
            }
        }
        jvmEnv->DeleteLocalRef(rtCls);
        if (jvmEnv->ExceptionCheck()) jvmEnv->ExceptionClear();
    }

    if (cacioMode && !nativeDir.empty()) {
        std::string xawtPath = fs::joinPath(nativeDir, "libawt_xawt.so");
        if (fs::exists(xawtPath)) {
            if (jclass sysCls = jvmEnv->FindClass("java/lang/System")) {
                jmethodID loadMid = jvmEnv->GetStaticMethodID(sysCls, "load", "(Ljava/lang/String;)V");
                if (loadMid) {
                    jstring jPath = jvmEnv->NewStringUTF(xawtPath.c_str());
                    jvmEnv->CallStaticVoidMethod(sysCls, loadMid, jPath);
                    jvmEnv->DeleteLocalRef(jPath);
                }
                jvmEnv->DeleteLocalRef(sysCls);
            }
            if (jvmEnv->ExceptionCheck()) {
                logMultiline(log, "WARN", extractJavaExceptionText(jvmEnv));
            }
        }
    }

    if (plan.environment.find("ANDROIDMC_LWJGL34_DIR") != plan.environment.end()) {
        if (installLwjgl34JvmtiHook(embeddedVm)) {
            log->emit("LAUNCHER", "Installed LWJGL 3.4.3 JVMTI MemoryUtil hook");
        } else if (jclass clCls = jvmEnv->FindClass("java/lang/ClassLoader")) {
            jmethodID getSys = jvmEnv->GetStaticMethodID(clCls, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
            jmethodID loadCls = jvmEnv->GetMethodID(clCls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
            if (getSys && loadCls) {
                jobject sysCl = jvmEnv->CallStaticObjectMethod(clCls, getSys);
                if (sysCl) {
                    jstring jName = jvmEnv->NewStringUTF("org.lwjgl.system.MemoryUtil");
                    auto memUtilCls = static_cast<jclass>(jvmEnv->CallObjectMethod(sysCl, loadCls, jName));
                    jvmEnv->DeleteLocalRef(jName);
                    if (memUtilCls && !jvmEnv->ExceptionCheck()) {
                        int registered = registerMemoryUtilNatives(jvmEnv, memUtilCls);
                        if (registered > 0) {
                            log->emit("LAUNCHER", "Registered LWJGL 3.4.3 MemoryUtil natives (" + std::to_string(registered) + ")");
                        }
                        jvmEnv->DeleteLocalRef(memUtilCls);
                    } else if (jvmEnv->ExceptionCheck()) {
                        jvmEnv->ExceptionClear();
                    }
                    jvmEnv->DeleteLocalRef(sysCl);
                }
            }
            jvmEnv->DeleteLocalRef(clCls);
        }
        if (jvmEnv->ExceptionCheck()) jvmEnv->ExceptionClear();
    }

    std::string jniMain = toJniClassName(plan.mainClass);
    log->emit("LAUNCHER", "HotSpot VM initialized; resolving " + plan.mainClass);
    jclass mainCls = jvmEnv->FindClass(jniMain.c_str());
    if (!mainCls) {
        if (jvmEnv->ExceptionCheck()) {
            logMultiline(log, "JAVA_ERR", extractJavaExceptionText(jvmEnv));
        }
        log->emit("FATAL", "Main class not found: " + plan.mainClass);
    } else {
        jmethodID mainMid = jvmEnv->GetStaticMethodID(mainCls, "main", "([Ljava/lang/String;)V");
        if (!mainMid) {
            if (jvmEnv->ExceptionCheck()) {
                logMultiline(log, "JAVA_ERR", extractJavaExceptionText(jvmEnv));
            }
            log->emit("FATAL", "main(String[]) not found on " + plan.mainClass);
        } else {
            jclass strCls = jvmEnv->FindClass("java/lang/String");
            jobjectArray argsArr = jvmEnv->NewObjectArray(static_cast<jsize>(plan.gameArgs.size()), strCls, nullptr);
            for (size_t i = 0; i < plan.gameArgs.size(); ++i) {
                jstring js = jvmEnv->NewStringUTF(plan.gameArgs[i].c_str());
                jvmEnv->SetObjectArrayElement(argsArr, static_cast<jsize>(i), js);
                jvmEnv->DeleteLocalRef(js);
            }
            log->emit("LAUNCHER", "Calling " + plan.mainClass + ".main(" + std::to_string(plan.gameArgs.size()) + " args)");
            jvmEnv->CallStaticVoidMethod(mainCls, mainMid, argsArr);
            if (jvmEnv->ExceptionCheck()) {
                logMultiline(log, "JAVA_ERR", extractJavaExceptionText(jvmEnv));
                log->emit("ERROR", "Minecraft exited with an uncaught Java exception");
            } else {
                log->emit("LAUNCHER", "Minecraft main() returned cleanly");
            }
            jvmEnv->DeleteLocalRef(argsArr);
            jvmEnv->DeleteLocalRef(strCls);
        }
        jvmEnv->DeleteLocalRef(mainCls);
    }

    fflush(stdout);
    fflush(stderr);
    embeddedVm->DestroyJavaVM();
    restoreStdio();
    ctx->running->store(false);
    return nullptr;
}

}

EmbeddedJreRunner::~EmbeddedJreRunner() {
    stop();
    if (worker_.joinable()) worker_.join();
    std::lock_guard<std::mutex> lock(surfaceMutex_);
    if (surfaceWindow_) {
        ANativeWindow_release(surfaceWindow_);
        surfaceWindow_ = nullptr;
    }
}

JreInspection EmbeddedJreRunner::inspectJre(const std::string& jreRoot) {
    JreInspection res;
    if (jreRoot.empty() || !fs::isDirectory(jreRoot)) {
        res.error = "Embedded ARM64 JRE directory not found: " + jreRoot;
        return res;
    }
    res.libDir = findLibDir(jreRoot);
    res.libJvmPath = findLibJvm(jreRoot);
    res.libJliPath = findLibJli(jreRoot);
    res.javaVersion = parseReleaseJavaVersion(jreRoot);

    if (res.libJvmPath.empty()) {
        std::string dylib = findFirstExisting(jreRoot, {
            "lib/server/libjvm.dylib",
            "lib/aarch64/server/libjvm.dylib",
            "jre/lib/server/libjvm.dylib"
        });
        if (!dylib.empty()) {
            res.error = "This archive is an iOS/macOS JRE (.dylib), not an Android arm64-v8a JRE (.so).";
        } else {
            res.error = "libjvm.so not found inside " + jreRoot;
        }
        return res;
    }
    if (!verifyElfArm64(res.libJvmPath, res.arch)) {
        res.error = "libjvm.so is not an arm64-v8a ELF64 binary: " + res.arch;
        return res;
    }
    res.launchMode = "JNI_CreateJavaVM (in-process ARM64)";
    res.valid = true;
    return res;
}

void EmbeddedJreRunner::updateSurface(ANativeWindow* surfaceWindow) {
    std::lock_guard<std::mutex> lock(surfaceMutex_);
    if (surfaceWindow_) ANativeWindow_release(surfaceWindow_);
    surfaceWindow_ = surfaceWindow;
    if (surfaceWindow_) {
        ANativeWindow_acquire(surfaceWindow_);
        char ptrBuf[32];
        std::snprintf(ptrBuf, sizeof(ptrBuf), "%p", static_cast<void*>(surfaceWindow_));
        setenv("ANDROIDMC_SURFACE_PTR", ptrBuf, 1);
    } else {
        unsetenv("ANDROIDMC_SURFACE_PTR");
    }
}

bool EmbeddedJreRunner::start(const LaunchPlan& plan, ANativeWindow* surfaceWindow, LogSinkFn logSink) {
    if (running_.exchange(true)) return false;
    stopRequested_.store(false);
    updateSurface(surfaceWindow);
    if (worker_.joinable()) worker_.join();
    worker_ = std::thread(&EmbeddedJreRunner::runLaunchThread, this, plan, std::move(logSink));
    return true;
}

void EmbeddedJreRunner::stop() {
    stopRequested_.store(true);
}

void EmbeddedJreRunner::runLaunchThread(LaunchPlan plan, LogSinkFn logSink) {
    fs::ensureDir(plan.gameDir);
    fs::ensureDir(fs::joinPath(plan.gameDir, "tmp"));
    fs::ensureDir(plan.nativesDir);

    auto log = std::make_shared<SharedLogState>();
    log->censorMap = plan.censorMap;
    log->sink = std::move(logSink);
    log->file.open(fs::joinPath(plan.gameDir, "latest_launch.log"), std::ios::out | std::ios::trunc);

    log->emit("LAUNCHER", "Preparing instance '" + plan.instanceName + "' (arm64-v8a)");
    LaunchBuilder::extractNativeJars(plan);

    JreInspection jre = inspectJre(plan.jreDir);
    if (!jre.valid) {
        log->emit("FATAL", jre.error);
        running_.store(false);
        return;
    }

    ensureExecutableSharedLibs(jre.libDir, jre.libJvmPath);

    for (const auto& [k, v] : plan.environment) {
        if (k == "MG_DIR_PATH" || k == "ANDROIDMC_VK_CACHE_DIR") {
            fs::ensureDir(v);
            if (k == "MG_DIR_PATH") {
                std::string stampPath = fs::joinPath(v, ".amc_mg_tuned_v2");
                if (!fs::exists(stampPath)) {
                    const std::string cfg =
                        "{\"enableANGLE\":2,\"enableNoError\":1,\"enableExtComputeShader\":0,\"enableExtTimerQuery\":0,\"enableExtDirectStateAccess\":1,\"maxGlslCacheSize\":128,\"angleDepthClearFixMode\":0,\"fsr1Setting\":0,\"hideMGEnvLevel\":0}\n";
                    if (fs::writeAtomic(fs::joinPath(v, "config.json"), cfg)) {
                        fs::writeAtomic(stampPath, "1");
                    }
                }
            }
        }
        setenv(k.c_str(), v.c_str(), 1);
    }

    std::string ldPath = fs::joinPath(jre.libDir, "server") + ":" +
        jre.libDir + ":" +
        fs::joinPath(jre.libDir, "jli") + ":" +
        plan.nativesDir;
    auto nativeDirIt = plan.environment.find("ANDROIDMC_NATIVE_LIB_DIR");
    if (nativeDirIt != plan.environment.end() && !nativeDirIt->second.empty()) {
        ldPath = nativeDirIt->second + ":" + ldPath;
    }
    auto lwjgl34It = plan.environment.find("ANDROIDMC_LWJGL34_DIR");
    if (lwjgl34It != plan.environment.end() && !lwjgl34It->second.empty()) {
        ldPath = lwjgl34It->second + ":" + ldPath;
    }
    if (const char* existingLd = getenv("LD_LIBRARY_PATH")) {
        ldPath += ":";
        ldPath += existingLd;
    }
    setenv("LD_LIBRARY_PATH", ldPath.c_str(), 1);
    setenv("JAVA_HOME", plan.jreDir.c_str(), 1);
    chdir(plan.gameDir.c_str());

    auto* threadArgs = new JvmThreadArgs{plan, jre, log, &running_};
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 8u * 1024u * 1024u);
    pthread_t jvmTid{};
    int rc = pthread_create(&jvmTid, &attr, jvmPthreadEntry, threadArgs);
    pthread_attr_destroy(&attr);
    if (rc != 0) {
        delete threadArgs;
        log->emit("FATAL", "pthread_create for JVM failed with code " + std::to_string(rc));
        running_.store(false);
        return;
    }
    pthread_join(jvmTid, nullptr);
}

}
