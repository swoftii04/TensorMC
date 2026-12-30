#pragma once

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdlib>
#include <dlfcn.h>
#include <mutex>
#include <thread>
#include <unistd.h>

namespace amc::adpf {

struct Api {
    using GetManagerFn = void* (*)();
    using CreateSessionFn = void* (*)(void*, const int32_t*, size_t, int64_t);
    using ReportFn = int (*)(void*, int64_t);
    using UpdateTargetFn = int (*)(void*, int64_t);
    using SendHintFn = int (*)(void*, int32_t);
    using CloseFn = void (*)(void*);

    std::once_flag initFlag;
    GetManagerFn getManager = nullptr;
    CreateSessionFn createSession = nullptr;
    ReportFn reportActual = nullptr;
    UpdateTargetFn updateTarget = nullptr;
    SendHintFn sendHint = nullptr;
    CloseFn closeSession = nullptr;
    void* manager = nullptr;

    void ensureLoaded() {
        std::call_once(initFlag, [this]() {
            void* h = dlopen("libandroid.so", RTLD_LAZY | RTLD_LOCAL);
            if (!h) return;
            getManager = reinterpret_cast<GetManagerFn>(dlsym(h, "APerformanceHint_getManager"));
            createSession = reinterpret_cast<CreateSessionFn>(dlsym(h, "APerformanceHint_createSession"));
            reportActual = reinterpret_cast<ReportFn>(dlsym(h, "APerformanceHint_reportActualWorkDuration"));
            updateTarget = reinterpret_cast<UpdateTargetFn>(dlsym(h, "APerformanceHint_updateTargetWorkDuration"));
            sendHint = reinterpret_cast<SendHintFn>(dlsym(h, "APerformanceHint_sendHint"));
            closeSession = reinterpret_cast<CloseFn>(dlsym(h, "APerformanceHint_closeSession"));
            if (getManager && createSession && reportActual) {
                manager = getManager();
            }
        });
    }
};

constexpr int32_t kHintCpuLoadUp = 0;
constexpr int32_t kHintCpuLoadReset = 1;

inline Api& api() {
    static auto* inst = new Api();
    return *inst;
}

inline std::atomic<int64_t>& targetDurationNs() {
    static std::atomic<int64_t> ns{16666667LL};
    return ns;
}

inline std::atomic<int>& actualDisplayHz() {
    static std::atomic<int> hz{60};
    return hz;
}

inline std::atomic<bool>& swapIntervalDirty() {
    static std::atomic<bool> dirty{false};
    return dirty;
}

inline int fpsCapFromEnv() {
    static int cap = []() {
        const char* env = std::getenv("ANDROIDMC_FPS_CAP");
        if (!env || !env[0]) return 0;
        int v = std::atoi(env);
        return (v >= 15 && v <= 240) ? v : 0;
    }();
    return cap;
}

inline void setTargetRefreshRate(int hz) {
    int clamped = std::clamp(hz, 30, 240);
    int prev = actualDisplayHz().exchange(clamped, std::memory_order_relaxed);
    int cap = fpsCapFromEnv();
    int effectiveTarget = (cap > 0) ? cap : clamped;
    targetDurationNs().store(1000000000LL / static_cast<int64_t>(effectiveTarget), std::memory_order_relaxed);
    if (prev != clamped && cap > 0) {
        swapIntervalDirty().store(true, std::memory_order_release);
    }
}

inline int desiredSwapInterval(int requestedInterval) {
    const char* uncappedEnv = std::getenv("ANDROIDMC_UNCAPPED_FPS");
    if (uncappedEnv && uncappedEnv[0] == '1') return 0;
    int cap = fpsCapFromEnv();
    if (cap <= 0) return requestedInterval;
    int hz = actualDisplayHz().load(std::memory_order_relaxed);
    if (hz >= cap * 2 - 12 && hz <= cap * 2 + 12) return 2;
    if (hz >= cap * 3 - 15 && hz <= cap * 3 + 15) return 3;
    return 1;
}

inline void paceFrame() {
    int cap = fpsCapFromEnv();
    if (cap <= 0) return;
    const auto period = std::chrono::nanoseconds(1000000000LL / static_cast<int64_t>(cap));
    const auto spinMargin = std::chrono::microseconds(2000);
    thread_local bool initialized = false;
    thread_local std::chrono::steady_clock::time_point lastSwap{};
    auto now = std::chrono::steady_clock::now();
    if (!initialized) {
        initialized = true;
        lastSwap = now;
        return;
    }
    auto elapsed = now - lastSwap;
    if (elapsed >= period - std::chrono::microseconds(400)) {
        lastSwap = now;
        return;
    }
    auto target = lastSwap + period;
    auto remaining = target - now;
    if (remaining > spinMargin) {
        std::this_thread::sleep_until(target - spinMargin);
    }
    while (std::chrono::steady_clock::now() < target) {
        std::this_thread::yield();
    }
    auto after = std::chrono::steady_clock::now();
    lastSwap = (after - target > std::chrono::milliseconds(16)) ? after : target;
}

inline void ensureThreadSession(Api& a, void*& session, int32_t& tid, int64_t& targetNs, bool& hasStart) {
    int32_t curTid = static_cast<int32_t>(gettid());
    int64_t wantTarget = targetDurationNs().load(std::memory_order_relaxed);
    if (!session || tid != curTid) {
        if (session && a.closeSession) a.closeSession(session);
        tid = curTid;
        targetNs = wantTarget;
        session = a.createSession(a.manager, &tid, 1, targetNs);
        hasStart = false;
    } else if (targetNs != wantTarget && a.updateTarget) {
        targetNs = wantTarget;
        a.updateTarget(session, wantTarget);
    }
}

struct ThreadFrameState {
    void* session = nullptr;
    int32_t tid = 0;
    int64_t targetNs = 0;
    std::chrono::steady_clock::time_point workStart{};
    std::chrono::steady_clock::time_point lastLoadUp{};
    int easyFrames = 0;
    bool loadElevated = false;
    bool hasWorkStart = false;
};

inline ThreadFrameState& threadFrameState() {
    thread_local ThreadFrameState ts;
    return ts;
}

inline void boostLoading() {
    Api& a = api();
    a.ensureLoaded();
    if (!a.manager || !a.sendHint) return;
    ThreadFrameState& ts = threadFrameState();
    ensureThreadSession(a, ts.session, ts.tid, ts.targetNs, ts.hasWorkStart);
    if (!ts.session) return;
    a.sendHint(ts.session, kHintCpuLoadUp);
    ts.loadElevated = true;
    ts.easyFrames = 0;
    ts.lastLoadUp = std::chrono::steady_clock::now();
}

inline void beginFrameWork() {
    Api& a = api();
    a.ensureLoaded();
    if (!a.manager) return;
    ThreadFrameState& ts = threadFrameState();
    ensureThreadSession(a, ts.session, ts.tid, ts.targetNs, ts.hasWorkStart);
    if (!ts.session) return;
    ts.workStart = std::chrono::steady_clock::now();
    ts.hasWorkStart = true;
}

inline void endFrameWork() {
    Api& a = api();
    a.ensureLoaded();
    if (!a.manager) return;
    ThreadFrameState& ts = threadFrameState();
    ensureThreadSession(a, ts.session, ts.tid, ts.targetNs, ts.hasWorkStart);
    if (!ts.session || !ts.hasWorkStart) return;
    auto now = std::chrono::steady_clock::now();
    int64_t dt = std::chrono::duration_cast<std::chrono::nanoseconds>(now - ts.workStart).count();
    ts.hasWorkStart = false;
    if (dt >= 200000LL && dt <= 100000000LL) {
        a.reportActual(ts.session, dt);
        if (a.sendHint && ts.targetNs > 0) {
            if (dt > ts.targetNs + (ts.targetNs / 8)) {
                ts.easyFrames = 0;
                if (now - ts.lastLoadUp >= std::chrono::milliseconds(500)) {
                    a.sendHint(ts.session, kHintCpuLoadUp);
                    ts.loadElevated = true;
                    ts.lastLoadUp = now;
                }
            } else if (ts.loadElevated && dt <= (ts.targetNs * 3) / 4) {
                if (++ts.easyFrames >= 120) {
                    a.sendHint(ts.session, kHintCpuLoadReset);
                    ts.loadElevated = false;
                    ts.easyFrames = 0;
                }
            } else {
                ts.easyFrames = 0;
            }
        }
    }
}

}
