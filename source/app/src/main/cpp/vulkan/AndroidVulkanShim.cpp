#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>
#include "core/AdpfHint.h"

#include <android/log.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdio>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <fstream>
#include <functional>
#include <mutex>
#include <pthread.h>
#include <string>
#include <unistd.h>
#include <unordered_map>
#include <vector>

#define VK_SHIM_EXPORT __attribute__((visibility("default")))

namespace {

struct SpvDiagnostic {
    size_t line;
    size_t column;
    size_t index;
    char* error;
    bool isTextSource;
};

struct SpvBinary {
    uint32_t* code;
    size_t wordCount;
};

struct FragEffects {
    bool parsed = false;
    bool writesColorOutput = false;
    bool writesDepth = false;
    bool hasSideEffects = false;
};

struct ShaderMeta {
    size_t codeSize = 0;
    uint32_t spvVersion = 0;
    std::vector<uint32_t> words;
    std::vector<uint32_t> origWords;
};

struct DeviceDispatch {
    VkPhysicalDevice physDev = VK_NULL_HANDLE;
    PFN_vkGetDeviceProcAddr getDeviceProcAddr = nullptr;
    PFN_vkDestroyDevice destroyDevice = nullptr;
    PFN_vkDeviceWaitIdle deviceWaitIdle = nullptr;
    PFN_vkCreateShaderModule createShaderModule = nullptr;
    PFN_vkDestroyShaderModule destroyShaderModule = nullptr;
    PFN_vkCreateDescriptorSetLayout createDescriptorSetLayout = nullptr;
    PFN_vkCreatePipelineLayout createPipelineLayout = nullptr;
    PFN_vkCreatePipelineCache createPipelineCache = nullptr;
    PFN_vkDestroyPipelineCache destroyPipelineCache = nullptr;
    PFN_vkGetPipelineCacheData getPipelineCacheData = nullptr;
    PFN_vkCreateGraphicsPipelines createGraphicsPipelines = nullptr;
    PFN_vkCreateComputePipelines createComputePipelines = nullptr;
    PFN_vkCreateSwapchainKHR createSwapchain = nullptr;
    PFN_vkAcquireNextImageKHR acquireNextImage = nullptr;
    PFN_vkQueuePresentKHR queuePresent = nullptr;
    VkPipelineCache sharedCache = VK_NULL_HANDLE;
};

struct CompileWorker {
    std::mutex callMutex;
    std::mutex taskMutex;
    std::condition_variable taskCv;
    std::condition_variable doneCv;
    std::function<void()> task;
    bool hasTask = false;
    bool done = false;
    bool started = false;
    pthread_t thread{};

    static void* entry(void* arg) {
        auto* self = static_cast<CompileWorker*>(arg);
        for (;;) {
            std::function<void()> fn;
            {
                std::unique_lock<std::mutex> lock(self->taskMutex);
                self->taskCv.wait(lock, [self] { return self->hasTask; });
                fn = std::move(self->task);
                self->hasTask = false;
            }
            if (fn) fn();
            {
                std::lock_guard<std::mutex> lock(self->taskMutex);
                self->done = true;
            }
            self->doneCv.notify_one();
        }
        return nullptr;
    }

    void ensureStartedLocked() {
        if (started) return;
        pthread_attr_t attr;
        pthread_attr_init(&attr);
        pthread_attr_setstacksize(&attr, 8u * 1024u * 1024u);
        if (pthread_create(&thread, &attr, &CompileWorker::entry, this) == 0) {
            started = true;
        }
        pthread_attr_destroy(&attr);
    }

    void run(std::function<void()> fn) {
        std::lock_guard<std::mutex> callLock(callMutex);
        ensureStartedLocked();
        if (!started) {
            fn();
            return;
        }
        {
            std::lock_guard<std::mutex> lock(taskMutex);
            task = std::move(fn);
            hasTask = true;
            done = false;
        }
        taskCv.notify_one();
        std::unique_lock<std::mutex> lock(taskMutex);
        doneCv.wait(lock, [this] { return done; });
    }
};

struct ShimState {
    std::mutex loaderMutex;
    std::mutex tableMutex;
    CompileWorker worker;
    void* realHandle = nullptr;
    void* shadercHandle = nullptr;
    PFN_vkGetInstanceProcAddr realGetInstanceProcAddr = nullptr;
    PFN_vkGetDeviceProcAddr realGetDeviceProcAddr = nullptr;
    PFN_vkCreateDevice realCreateDevice = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR realGetSurfCaps = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceCapabilities2KHR realGetSurfCaps2 = nullptr;
    PFN_vkGetPhysicalDeviceSurfacePresentModesKHR realGetSurfPresentModes = nullptr;
    std::atomic<bool> rotatedSurfaceForced{false};
    std::atomic<VkDevice> fastDevice{VK_NULL_HANDLE};
    std::atomic<PFN_vkAcquireNextImageKHR> fastAcquire{nullptr};
    std::atomic<PFN_vkQueuePresentKHR> fastPresent{nullptr};
    uint32_t cachedMinImages = 0;
    uint32_t cachedMaxImages = 0;
    bool loggedCaps = false;
    bool loggedSwapchain = false;
    bool spvCacheLoaded = false;
    bool spvCacheDirty = false;
    std::atomic<bool> spvCacheDirtyAtomic{false};
    std::atomic<bool> pipeCacheDirtyAtomic{false};
    std::atomic<int64_t> lastCacheSaveMs{0};
    std::string spvCachePath;
    size_t spvCacheBytes = 0;
    std::unordered_map<uint64_t, std::vector<uint32_t>> spvOptCache;
    int okPipelines = 0;
    int failPipelines = 0;
    int recoveredCount = 0;
    uint32_t winningFixMask = 0;
    std::unordered_map<VkDevice, DeviceDispatch> devices;
    std::unordered_map<VkDevice, std::string> deviceCachePaths;
    std::unordered_map<VkQueue, VkDevice> queueToDevice;
    std::unordered_map<uint64_t, ShaderMeta> shaders;
    std::unordered_map<uint64_t, std::vector<VkDescriptorSetLayoutBinding>> setLayouts;
    std::unordered_map<uint64_t, std::vector<uint64_t>> pipeLayouts;
};

ShimState& st() {
    static auto* s = new ShimState();
    return *s;
}

bool ensureRealLoaded() {
    std::lock_guard<std::mutex> lock(st().loaderMutex);
    if (st().realGetInstanceProcAddr) return true;
    st().realHandle = dlopen("/system/lib64/libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!st().realHandle) st().realHandle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!st().realHandle) return false;
    st().realGetInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
        dlsym(st().realHandle, "vkGetInstanceProcAddr"));
    st().realGetDeviceProcAddr = reinterpret_cast<PFN_vkGetDeviceProcAddr>(
        dlsym(st().realHandle, "vkGetDeviceProcAddr"));
    return st().realGetInstanceProcAddr != nullptr;
}

void* ensureShadercHandle() {
    std::lock_guard<std::mutex> lock(st().loaderMutex);
    if (st().shadercHandle) return st().shadercHandle;
    const char* dir = std::getenv("ANDROIDMC_LWJGL34_DIR");
    if (dir && dir[0]) {
        std::string full = std::string(dir) + "/libshaderc.so";
        st().shadercHandle = dlopen(full.c_str(), RTLD_NOW | RTLD_LOCAL);
    }
    if (!st().shadercHandle) st().shadercHandle = dlopen("libshaderc.so", RTLD_NOW | RTLD_LOCAL);
    return st().shadercHandle;
}

std::string validateSpvWords(const std::vector<uint32_t>& words) {
    if (words.size() < 5) return "too_short";
    void* h = ensureShadercHandle();
    if (!h) return "no_shaderc";
    using CreateCtxFn = void* (*)(int);
    using DestroyCtxFn = void (*)(void*);
    using ValBinFn = int (*)(const void*, const uint32_t*, size_t, SpvDiagnostic**);
    using DestroyDiagFn = void (*)(SpvDiagnostic*);
    auto createCtx = reinterpret_cast<CreateCtxFn>(dlsym(h, "spvContextCreate"));
    auto destroyCtx = reinterpret_cast<DestroyCtxFn>(dlsym(h, "spvContextDestroy"));
    auto valBin = reinterpret_cast<ValBinFn>(dlsym(h, "spvValidateBinary"));
    auto destroyDiag = reinterpret_cast<DestroyDiagFn>(dlsym(h, "spvDiagnosticDestroy"));
    if (!createCtx || !destroyCtx || !valBin) return "no_spv_syms";
    void* ctx = createCtx(23);
    if (!ctx) return "ctx_null";
    SpvDiagnostic* diag = nullptr;
    int rc = valBin(ctx, words.data(), words.size(), &diag);
    std::string out = rc == 0 ? "VALID" : ("INVALID(" + std::to_string(rc) + "): " + ((diag && diag->error) ? diag->error : "unknown"));
    if (diag && destroyDiag) destroyDiag(diag);
    destroyCtx(ctx);
    return out;
}

std::vector<uint32_t> stripDebugInfoFromSpv(const std::vector<uint32_t>& in) {
    if (in.size() < 5 || in[0] != 0x07230203u) return in;
    std::vector<uint32_t> out;
    out.reserve(in.size());
    for (size_t i = 0; i < 5; ++i) out.push_back(in[i]);
    size_t i = 5;
    while (i < in.size()) {
        uint32_t word = in[i];
        uint32_t count = word >> 16;
        uint32_t op = word & 0xFFFFu;
        if (count == 0 || i + count > in.size()) return in;
        bool isDebug = (op == 2 || op == 3 || op == 4 || op == 5 || op == 6 ||
                        op == 7 || op == 8 || op == 317 || op == 330);
        if (!isDebug) {
            for (uint32_t k = 0; k < count; ++k) out.push_back(in[i + k]);
        }
        i += count;
    }
    return out;
}

std::string summarizeSpvDecorations(const std::vector<uint32_t>& in) {
    if (in.size() < 5 || in[0] != 0x07230203u) return "bad_magic";
    std::string out;
    size_t i = 5;
    while (i < in.size()) {
        uint32_t word = in[i];
        uint32_t count = word >> 16;
        uint32_t op = word & 0xFFFFu;
        if (count == 0 || i + count > in.size()) break;
        if (op == 71 && count >= 4) {
            uint32_t target = in[i + 1];
            uint32_t dec = in[i + 2];
            uint32_t val = in[i + 3];
            if (dec == 30 || dec == 33 || dec == 34) {
                char buf[40];
                const char* tag = (dec == 30) ? "loc" : ((dec == 33) ? "bind" : "set");
                std::snprintf(buf, sizeof(buf), "%%%u:%s=%u ", target, tag, val);
                out += buf;
            }
        }
        i += count;
    }
    return out;
}

DeviceDispatch getDispatch(VkDevice device) {
    std::lock_guard<std::mutex> lock(st().tableMutex);
    auto it = st().devices.find(device);
    if (it != st().devices.end()) return it->second;
    return DeviceDispatch{};
}

std::string resolveVulkanCacheFile() {
    const char* dir = std::getenv("ANDROIDMC_VK_CACHE_DIR");
    if (!dir || !dir[0]) return {};
    return std::string(dir) + "/powervr_pipeline.cache";
}

std::string resolveSpvCacheFile() {
    const char* dir = std::getenv("ANDROIDMC_VK_CACHE_DIR");
    if (!dir || !dir[0]) return {};
    return std::string(dir) + "/spv_opt_v1.cache";
}

uint64_t hashSpvWords(const uint32_t* words, size_t count) {
    uint64_t h = 14695981039346656037ULL;
    const auto* bytes = reinterpret_cast<const uint8_t*>(words);
    size_t n = count * 4;
    for (size_t i = 0; i < n; ++i) {
        h ^= static_cast<uint64_t>(bytes[i]);
        h *= 1099511628211ULL;
    }
    h ^= static_cast<uint64_t>(count) * 0x9E3779B97F4A7C15ULL;
    return h;
}

void loadSpvOptCacheLocked() {
    if (st().spvCacheLoaded) return;
    st().spvCacheLoaded = true;
    st().spvCachePath = resolveSpvCacheFile();
    if (st().spvCachePath.empty()) return;
    std::ifstream in(st().spvCachePath, std::ios::binary);
    if (!in) return;
    uint32_t hdr[3]{};
    if (!in.read(reinterpret_cast<char*>(hdr), sizeof(hdr))) return;
    if (hdr[0] != 0x53434D41u || hdr[1] != 1u || hdr[2] > 2048u) return;
    for (uint32_t i = 0; i < hdr[2]; ++i) {
        uint64_t key = 0;
        uint32_t wordCount = 0;
        if (!in.read(reinterpret_cast<char*>(&key), sizeof(key))) break;
        if (!in.read(reinterpret_cast<char*>(&wordCount), sizeof(wordCount))) break;
        if (wordCount < 5 || wordCount > 262144u) break;
        std::vector<uint32_t> words(wordCount);
        if (!in.read(reinterpret_cast<char*>(words.data()), static_cast<std::streamsize>(wordCount) * 4)) break;
        if (words[0] != 0x07230203u) break;
        st().spvCacheBytes += words.size() * 4;
        if (st().spvCacheBytes > 32u * 1024u * 1024u) break;
        st().spvOptCache[key] = std::move(words);
    }
}

void saveSpvOptCache() {
    std::string path;
    std::vector<std::pair<uint64_t, std::vector<uint32_t>>> snapshot;
    {
        std::lock_guard<std::mutex> lock(st().tableMutex);
        if (!st().spvCacheDirty || st().spvCachePath.empty() || st().spvOptCache.empty()) return;
        st().spvCacheDirty = false;
        st().spvCacheDirtyAtomic.store(false, std::memory_order_relaxed);
        path = st().spvCachePath;
        snapshot.reserve(st().spvOptCache.size());
        for (const auto& kv : st().spvOptCache) snapshot.push_back(kv);
    }
    std::string tmpPath = path + ".tmp";
    std::ofstream out(tmpPath, std::ios::binary | std::ios::trunc);
    if (!out) return;
    uint32_t hdr[3] = {0x53434D41u, 1u, static_cast<uint32_t>(snapshot.size())};
    out.write(reinterpret_cast<const char*>(hdr), sizeof(hdr));
    for (const auto& [key, words] : snapshot) {
        uint32_t wc = static_cast<uint32_t>(words.size());
        out.write(reinterpret_cast<const char*>(&key), sizeof(key));
        out.write(reinterpret_cast<const char*>(&wc), sizeof(wc));
        out.write(reinterpret_cast<const char*>(words.data()), static_cast<std::streamsize>(wc) * 4);
    }
    out.close();
    if (!out.good()) {
        std::remove(tmpPath.c_str());
        return;
    }
    if (std::rename(tmpPath.c_str(), path.c_str()) != 0) {
        std::remove(tmpPath.c_str());
    }
}

std::vector<uint8_t> loadBinaryFile(const std::string& path) {
    if (path.empty()) return {};
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    if (!in) return {};
    std::streamsize sz = in.tellg();
    if (sz <= 0 || sz > 64 * 1024 * 1024) return {};
    std::vector<uint8_t> out(static_cast<size_t>(sz));
    in.seekg(0, std::ios::beg);
    if (!in.read(reinterpret_cast<char*>(out.data()), sz)) return {};
    return out;
}

int64_t nowSteadyMs() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}

void savePipelineCacheToDisk(VkDevice device, const DeviceDispatch& d) {
    if (d.sharedCache == VK_NULL_HANDLE || !d.getPipelineCacheData) return;
    std::string cacheFilePath;
    {
        std::lock_guard<std::mutex> lock(st().tableMutex);
        auto it = st().deviceCachePaths.find(device);
        if (it != st().deviceCachePaths.end()) cacheFilePath = it->second;
    }
    if (cacheFilePath.empty()) return;
    size_t dataSize = 0;
    if (d.getPipelineCacheData(device, d.sharedCache, &dataSize, nullptr) != VK_SUCCESS) return;
    if (dataSize == 0 || dataSize > 64u * 1024u * 1024u) return;
    std::vector<uint8_t> buf(dataSize);
    if (d.getPipelineCacheData(device, d.sharedCache, &dataSize, buf.data()) != VK_SUCCESS || dataSize == 0) return;
    std::string tmpPath = cacheFilePath + ".tmp";
    std::ofstream out(tmpPath, std::ios::binary | std::ios::trunc);
    if (!out) return;
    out.write(reinterpret_cast<const char*>(buf.data()), static_cast<std::streamsize>(dataSize));
    out.close();
    if (!out.good()) {
        std::remove(tmpPath.c_str());
        return;
    }
    if (std::rename(tmpPath.c_str(), cacheFilePath.c_str()) != 0) {
        std::remove(tmpPath.c_str());
    }
    st().pipeCacheDirtyAtomic.store(false, std::memory_order_relaxed);
    st().lastCacheSaveMs.store(nowSteadyMs(), std::memory_order_relaxed);
}

void maybeFlushCachesOnPresent() {
    bool spvDirty = st().spvCacheDirtyAtomic.load(std::memory_order_relaxed);
    bool pipeDirty = st().pipeCacheDirtyAtomic.load(std::memory_order_relaxed);
    if (!spvDirty && !pipeDirty) return;
    int64_t nowMs = nowSteadyMs();
    int64_t lastMs = st().lastCacheSaveMs.load(std::memory_order_relaxed);
    if (nowMs - lastMs < 30000LL) return;
    st().lastCacheSaveMs.store(nowMs, std::memory_order_relaxed);
    if (spvDirty) saveSpvOptCache();
    if (pipeDirty) {
        VkDevice dev = st().fastDevice.load(std::memory_order_acquire);
        if (dev != VK_NULL_HANDLE) {
            DeviceDispatch d = getDispatch(dev);
            if (d.sharedCache != VK_NULL_HANDLE) {
                st().worker.run([&] { savePipelineCacheToDisk(dev, d); });
            }
        }
    }
}

void patchSurfaceCapabilities(VkSurfaceCapabilitiesKHR* caps) {
    if (!caps) return;
    {
        std::lock_guard<std::mutex> lock(st().tableMutex);
        st().cachedMinImages = caps->minImageCount;
        st().cachedMaxImages = caps->maxImageCount;
    }
    VkSurfaceTransformFlagBitsKHR cur = caps->currentTransform;
    bool isRotated = (cur == VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR ||
                      cur == VK_SURFACE_TRANSFORM_ROTATE_180_BIT_KHR ||
                      cur == VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR);
    if (!st().loggedCaps) {
        st().loggedCaps = true;
    }
    if (isRotated && (caps->supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR) != 0) {
        caps->currentTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
        st().rotatedSurfaceForced.store(true, std::memory_order_relaxed);
    }
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkGetPhysicalDeviceSurfaceCapabilitiesKHR(
    VkPhysicalDevice physDev,
    VkSurfaceKHR surface,
    VkSurfaceCapabilitiesKHR* pCaps) {
    if (!st().realGetSurfCaps) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = st().realGetSurfCaps(physDev, surface, pCaps);
    if (rc == VK_SUCCESS) patchSurfaceCapabilities(pCaps);
    return rc;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkGetPhysicalDeviceSurfaceCapabilities2KHR(
    VkPhysicalDevice physDev,
    const VkPhysicalDeviceSurfaceInfo2KHR* pSurfaceInfo,
    VkSurfaceCapabilities2KHR* pCaps) {
    if (!st().realGetSurfCaps2) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = st().realGetSurfCaps2(physDev, pSurfaceInfo, pCaps);
    if (rc == VK_SUCCESS && pCaps) patchSurfaceCapabilities(&pCaps->surfaceCapabilities);
    return rc;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreateSwapchainKHR(
    VkDevice device,
    const VkSwapchainCreateInfoKHR* pCreateInfo,
    const VkAllocationCallbacks* pAllocator,
    VkSwapchainKHR* pSwapchain) {
    auto d = getDispatch(device);
    if (!d.createSwapchain) return VK_ERROR_INITIALIZATION_FAILED;
    if (!pCreateInfo) return d.createSwapchain(device, pCreateInfo, pAllocator, pSwapchain);
    VkSwapchainCreateInfoKHR patched = *pCreateInfo;
    bool modified = false;
    if (patched.preTransform != VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR) {
        patched.preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
        st().rotatedSurfaceForced.store(true, std::memory_order_relaxed);
        modified = true;
    }
    uint32_t maxImages = 0;
    {
        std::lock_guard<std::mutex> lock(st().tableMutex);
        maxImages = st().cachedMaxImages;
    }
    uint32_t targetImages = (patched.minImageCount < 3u) ? 3u : patched.minImageCount;
    if (maxImages > 0 && targetImages > maxImages) targetImages = maxImages;
    if (targetImages > patched.minImageCount) {
        patched.minImageCount = targetImages;
        modified = true;
    }
    const char* uncappedEnv = std::getenv("ANDROIDMC_UNCAPPED_FPS");
    if (uncappedEnv && uncappedEnv[0] == '1' &&
        patched.presentMode == VK_PRESENT_MODE_FIFO_KHR &&
        d.physDev != VK_NULL_HANDLE &&
        st().realGetSurfPresentModes) {
        uint32_t modeCount = 0;
        if (st().realGetSurfPresentModes(d.physDev, patched.surface, &modeCount, nullptr) == VK_SUCCESS && modeCount > 0) {
            std::vector<VkPresentModeKHR> modes(modeCount);
            if (st().realGetSurfPresentModes(d.physDev, patched.surface, &modeCount, modes.data()) == VK_SUCCESS) {
                bool hasMailbox = false;
                bool hasImmediate = false;
                for (uint32_t i = 0; i < modeCount; ++i) {
                    if (modes[i] == VK_PRESENT_MODE_MAILBOX_KHR) hasMailbox = true;
                    else if (modes[i] == VK_PRESENT_MODE_IMMEDIATE_KHR) hasImmediate = true;
                }
                if (hasMailbox) {
                    patched.presentMode = VK_PRESENT_MODE_MAILBOX_KHR;
                    modified = true;
                } else if (hasImmediate) {
                    patched.presentMode = VK_PRESENT_MODE_IMMEDIATE_KHR;
                    modified = true;
                }
            }
        }
    }
    VkResult rc = d.createSwapchain(device, modified ? &patched : pCreateInfo, pAllocator, pSwapchain);
    if (rc == VK_SUCCESS && !st().loggedSwapchain) {
        st().loggedSwapchain = true;
        std::fprintf(stderr, "[VulkanShim] Swapchain %ux%u imgs=%u mode=%d\n",
                     patched.imageExtent.width, patched.imageExtent.height,
                     patched.minImageCount, static_cast<int>(patched.presentMode));
        std::fflush(stderr);
    }
    return rc;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkAcquireNextImageKHR(
    VkDevice device,
    VkSwapchainKHR swapchain,
    uint64_t timeout,
    VkSemaphore semaphore,
    VkFence fence,
    uint32_t* pImageIndex) {
    PFN_vkAcquireNextImageKHR fn = (st().fastDevice.load(std::memory_order_acquire) == device)
        ? st().fastAcquire.load(std::memory_order_relaxed)
        : getDispatch(device).acquireNextImage;
    if (!fn) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = fn(device, swapchain, timeout, semaphore, fence, pImageIndex);
    if (rc == VK_SUBOPTIMAL_KHR && st().rotatedSurfaceForced.load(std::memory_order_relaxed)) return VK_SUCCESS;
    return rc;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkQueuePresentKHR(
    VkQueue queue,
    const VkPresentInfoKHR* pPresentInfo) {
    PFN_vkQueuePresentKHR fn = st().fastPresent.load(std::memory_order_acquire);
    if (!fn) {
        VkDevice dev = VK_NULL_HANDLE;
        {
            std::lock_guard<std::mutex> lock(st().tableMutex);
            auto it = st().queueToDevice.find(queue);
            if (it != st().queueToDevice.end()) dev = it->second;
            else if (!st().devices.empty()) dev = st().devices.begin()->first;
        }
        fn = getDispatch(dev).queuePresent;
    }
    if (!fn) return VK_ERROR_INITIALIZATION_FAILED;
    amc::adpf::endFrameWork();
    amc::adpf::paceFrame();
    VkResult rc = fn(queue, pPresentInfo);
    if (rc == VK_SUBOPTIMAL_KHR && st().rotatedSurfaceForced.load(std::memory_order_relaxed)) rc = VK_SUCCESS;
    amc::adpf::beginFrameWork();
    if (rc == VK_SUCCESS) maybeFlushCachesOnPresent();
    return rc;
}

VKAPI_ATTR void VKAPI_CALL shim_vkGetDeviceQueue(
    VkDevice device,
    uint32_t queueFamilyIndex,
    uint32_t queueIndex,
    VkQueue* pQueue) {
    auto d = getDispatch(device);
    auto realFn = reinterpret_cast<PFN_vkGetDeviceQueue>(
        d.getDeviceProcAddr ? d.getDeviceProcAddr(device, "vkGetDeviceQueue") : nullptr);
    if (realFn) {
        realFn(device, queueFamilyIndex, queueIndex, pQueue);
        if (pQueue && *pQueue) {
            std::lock_guard<std::mutex> lock(st().tableMutex);
            st().queueToDevice[*pQueue] = device;
        }
    }
}

std::vector<uint32_t> optimizeSpvWords(const std::vector<uint32_t>& in);

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreateShaderModule(
    VkDevice device,
    const VkShaderModuleCreateInfo* pCreateInfo,
    const VkAllocationCallbacks* pAllocator,
    VkShaderModule* pShaderModule) {
    auto d = getDispatch(device);
    if (!d.createShaderModule) return VK_ERROR_INITIALIZATION_FAILED;
    std::vector<uint32_t> rawWords;
    std::vector<uint32_t> optWords;
    bool usedOpt = false;
    const char* optEnv = std::getenv("ANDROIDMC_VK_OPT_SPV");
    bool wantOpt = (!optEnv || optEnv[0] != '0');
    if (pCreateInfo && pCreateInfo->pCode && (pCreateInfo->codeSize / 4) >= 5) {
        size_t wc = pCreateInfo->codeSize / 4;
        rawWords.assign(pCreateInfo->pCode, pCreateInfo->pCode + wc);
        if (wantOpt && wc >= 16 && rawWords[0] == 0x07230203u) {
            uint64_t key = hashSpvWords(rawWords.data(), wc);
            bool cacheHit = false;
            {
                std::lock_guard<std::mutex> tlock(st().tableMutex);
                loadSpvOptCacheLocked();
                auto it = st().spvOptCache.find(key);
                if (it != st().spvOptCache.end()) {
                    optWords = it->second;
                    cacheHit = true;
                }
            }
            if (!cacheHit) {
                std::vector<uint32_t> stripped = stripDebugInfoFromSpv(rawWords);
                std::vector<uint32_t> candidate = optimizeSpvWords(stripped.size() >= 5 ? stripped : rawWords);
                if (candidate.size() >= 5 && candidate[0] == 0x07230203u) {
                    optWords = std::move(candidate);
                    std::lock_guard<std::mutex> tlock(st().tableMutex);
                    size_t addBytes = optWords.size() * 4;
                    if (st().spvOptCache.size() < 2048u && st().spvCacheBytes + addBytes <= 32u * 1024u * 1024u) {
                        st().spvOptCache[key] = optWords;
                        st().spvCacheBytes += addBytes;
                        st().spvCacheDirty = true;
                        st().spvCacheDirtyAtomic.store(true, std::memory_order_relaxed);
                    }
                }
            }
        }
    }
    VkResult rc = VK_ERROR_UNKNOWN;
    st().worker.run([&] {
        if (optWords.size() >= 5) {
            VkShaderModuleCreateInfo optCi = *pCreateInfo;
            optCi.codeSize = optWords.size() * 4;
            optCi.pCode = optWords.data();
            rc = d.createShaderModule(device, &optCi, pAllocator, pShaderModule);
            if (rc == VK_SUCCESS) {
                usedOpt = true;
                return;
            }
        }
        rc = d.createShaderModule(device, pCreateInfo, pAllocator, pShaderModule);
    });
    if (rc == VK_SUCCESS && pCreateInfo && pShaderModule) {
        ShaderMeta meta;
        if (usedOpt) {
            meta.codeSize = optWords.size() * 4;
            meta.spvVersion = optWords[1];
            meta.words = std::move(optWords);
            meta.origWords = std::move(rawWords);
        } else {
            meta.codeSize = pCreateInfo->codeSize;
            if (rawWords.size() >= 2) {
                meta.spvVersion = rawWords[1];
                meta.words = std::move(rawWords);
            }
        }
        std::lock_guard<std::mutex> tlock(st().tableMutex);
        st().shaders[reinterpret_cast<uint64_t>(*pShaderModule)] = std::move(meta);
    }
    return rc;
}

VKAPI_ATTR void VKAPI_CALL shim_vkDestroyShaderModule(
    VkDevice device,
    VkShaderModule shaderModule,
    const VkAllocationCallbacks* pAllocator) {
    auto d = getDispatch(device);
    if (!d.destroyShaderModule) return;
    {
        std::lock_guard<std::mutex> tlock(st().tableMutex);
        st().shaders.erase(reinterpret_cast<uint64_t>(shaderModule));
    }
    st().worker.run([&] {
        d.destroyShaderModule(device, shaderModule, pAllocator);
    });
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreateDescriptorSetLayout(
    VkDevice device,
    const VkDescriptorSetLayoutCreateInfo* pCreateInfo,
    const VkAllocationCallbacks* pAllocator,
    VkDescriptorSetLayout* pSetLayout) {
    auto d = getDispatch(device);
    if (!d.createDescriptorSetLayout) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = VK_ERROR_UNKNOWN;
    st().worker.run([&] {
        rc = d.createDescriptorSetLayout(device, pCreateInfo, pAllocator, pSetLayout);
    });
    if (rc == VK_SUCCESS && pCreateInfo && pSetLayout) {
        std::vector<VkDescriptorSetLayoutBinding> list;
        if (pCreateInfo->pBindings && pCreateInfo->bindingCount > 0) {
            list.assign(pCreateInfo->pBindings, pCreateInfo->pBindings + pCreateInfo->bindingCount);
        }
        std::lock_guard<std::mutex> tlock(st().tableMutex);
        st().setLayouts[reinterpret_cast<uint64_t>(*pSetLayout)] = std::move(list);
    }
    return rc;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreatePipelineLayout(
    VkDevice device,
    const VkPipelineLayoutCreateInfo* pCreateInfo,
    const VkAllocationCallbacks* pAllocator,
    VkPipelineLayout* pPipelineLayout) {
    auto d = getDispatch(device);
    if (!d.createPipelineLayout) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = VK_ERROR_UNKNOWN;
    st().worker.run([&] {
        rc = d.createPipelineLayout(device, pCreateInfo, pAllocator, pPipelineLayout);
    });
    if (rc == VK_SUCCESS && pCreateInfo && pPipelineLayout) {
        std::vector<uint64_t> sets;
        for (uint32_t i = 0; i < pCreateInfo->setLayoutCount && pCreateInfo->pSetLayouts; ++i) {
            sets.push_back(reinterpret_cast<uint64_t>(pCreateInfo->pSetLayouts[i]));
        }
        std::lock_guard<std::mutex> tlock(st().tableMutex);
        st().pipeLayouts[reinterpret_cast<uint64_t>(*pPipelineLayout)] = std::move(sets);
    }
    return rc;
}

std::vector<uint32_t> optimizeSpvWords(const std::vector<uint32_t>& in) {
    if (in.size() < 5 || in[0] != 0x07230203u) return {};
    void* h = ensureShadercHandle();
    if (!h) return {};
    using OptCreateFn = void* (*)(int);
    using OptDestroyFn = void (*)(void*);
    using OptRegPerfFn = void (*)(void*);
    using OptOptsCreateFn = void* (*)();
    using OptOptsDestroyFn = void (*)(void*);
    using OptOptsBoolFn = void (*)(void*, bool);
    using OptRunFn = int (*)(void*, const uint32_t*, size_t, SpvBinary**, void*);
    using BinDestroyFn = void (*)(SpvBinary*);
    static auto optCreate = reinterpret_cast<OptCreateFn>(dlsym(h, "spvOptimizerCreate"));
    static auto optDestroy = reinterpret_cast<OptDestroyFn>(dlsym(h, "spvOptimizerDestroy"));
    static auto optRegPerf = reinterpret_cast<OptRegPerfFn>(dlsym(h, "spvOptimizerRegisterPerformancePasses"));
    static auto optsCreate = reinterpret_cast<OptOptsCreateFn>(dlsym(h, "spvOptimizerOptionsCreate"));
    static auto optsDestroy = reinterpret_cast<OptOptsDestroyFn>(dlsym(h, "spvOptimizerOptionsDestroy"));
    static auto optsRunVal = reinterpret_cast<OptOptsBoolFn>(dlsym(h, "spvOptimizerOptionsSetRunValidator"));
    static auto optsKeepBind = reinterpret_cast<OptOptsBoolFn>(dlsym(h, "spvOptimizerOptionsSetPreserveBindings"));
    static auto optsKeepSpec = reinterpret_cast<OptOptsBoolFn>(dlsym(h, "spvOptimizerOptionsSetPreserveSpecConstants"));
    static auto optRun = reinterpret_cast<OptRunFn>(dlsym(h, "spvOptimizerRun"));
    static auto binDestroy = reinterpret_cast<BinDestroyFn>(dlsym(h, "spvBinaryDestroy"));
    if (!optCreate || !optDestroy || !optRegPerf || !optsCreate || !optsDestroy || !optRun || !binDestroy) {
        return {};
    }
    void* opt = optCreate(23);
    if (!opt) opt = optCreate(0);
    if (!opt) return {};
    optRegPerf(opt);
    void* opts = optsCreate();
    if (opts) {
        if (optsRunVal) optsRunVal(opts, false);
        if (optsKeepBind) optsKeepBind(opts, true);
        if (optsKeepSpec) optsKeepSpec(opts, true);
    }
    SpvBinary* outBin = nullptr;
    int rc = optRun(opt, in.data(), in.size(), &outBin, opts);
    std::vector<uint32_t> out;
    if (rc == 0 && outBin && outBin->code && outBin->wordCount >= 5) {
        out.assign(outBin->code, outBin->code + outBin->wordCount);
    }
    if (outBin) binDestroy(outBin);
    if (opts) optsDestroy(opts);
    optDestroy(opt);
    return out;
}

FragEffects analyzeFragEffects(const std::vector<uint32_t>& in) {
    FragEffects fx{};
    if (in.size() < 5 || in[0] != 0x07230203u) return fx;
    uint32_t entryId = 0;
    std::unordered_map<uint32_t, uint32_t> varStorage;
    std::unordered_map<uint32_t, uint32_t> builtInOf;
    std::unordered_map<uint32_t, uint32_t> ptrParent;
    std::unordered_map<uint32_t, std::pair<size_t, size_t>> funcRanges;
    uint32_t curFunc = 0;
    size_t curStart = 0;

    size_t i = 5;
    while (i < in.size()) {
        uint32_t word = in[i];
        uint32_t count = word >> 16;
        uint32_t op = word & 0xFFFFu;
        if (count == 0 || i + count > in.size()) return fx;
        if (op == 15 && count >= 4 && in[i + 1] == 4) {
            entryId = in[i + 2];
        } else if (op == 71 && count >= 4 && in[i + 2] == 11) {
            builtInOf[in[i + 1]] = in[i + 3];
        } else if (op == 59 && count >= 4) {
            varStorage[in[i + 2]] = in[i + 3];
        } else if ((op == 65 || op == 66 || op == 67) && count >= 4) {
            ptrParent[in[i + 2]] = in[i + 3];
        } else if (op == 83 && count >= 4) {
            ptrParent[in[i + 2]] = in[i + 3];
        } else if (op == 54 && count >= 5) {
            curFunc = in[i + 2];
            curStart = i + count;
        } else if (op == 56 && curFunc != 0) {
            funcRanges[curFunc] = {curStart, i};
            curFunc = 0;
        }
        i += count;
    }

    if (entryId == 0 || funcRanges.find(entryId) == funcRanges.end()) return fx;

    auto resolveRootVar = [&](uint32_t id) -> uint32_t {
        for (int depth = 0; depth < 32; ++depth) {
            if (varStorage.find(id) != varStorage.end()) return id;
            auto pit = ptrParent.find(id);
            if (pit == ptrParent.end()) return 0;
            id = pit->second;
        }
        return 0;
    };

    auto recordStore = [&](uint32_t ptrId) {
        uint32_t root = resolveRootVar(ptrId);
        if (root == 0) {
            fx.hasSideEffects = true;
            return;
        }
        uint32_t sc = varStorage[root];
        if (sc == 6 || sc == 7) return;
        if (sc == 3) {
            auto bit = builtInOf.find(root);
            if (bit != builtInOf.end() && bit->second == 22) fx.writesDepth = true;
            else if (bit == builtInOf.end()) fx.writesColorOutput = true;
            return;
        }
        fx.hasSideEffects = true;
    };

    std::vector<uint32_t> queue;
    std::unordered_map<uint32_t, bool> visited;
    queue.push_back(entryId);
    visited[entryId] = true;

    for (size_t q = 0; q < queue.size(); ++q) {
        auto fit = funcRanges.find(queue[q]);
        if (fit == funcRanges.end()) {
            fx.hasSideEffects = true;
            continue;
        }
        size_t pos = fit->second.first;
        size_t end = fit->second.second;
        while (pos < end) {
            uint32_t word = in[pos];
            uint32_t count = word >> 16;
            uint32_t op = word & 0xFFFFu;
            if (count == 0 || pos + count > end) return fx;
            if (op == 57 && count >= 4) {
                uint32_t callee = in[pos + 3];
                if (!visited[callee]) {
                    visited[callee] = true;
                    queue.push_back(callee);
                }
            } else if ((op == 62 && count >= 3) || ((op == 63 || op == 64) && count >= 3)) {
                recordStore(in[pos + 1]);
            } else if (op == 99 || op == 224 || op == 225 ||
                       (op >= 227 && op <= 242) || op == 318 || op == 319) {
                fx.hasSideEffects = true;
            }
            pos += count;
        }
    }

    fx.parsed = true;
    return fx;
}

std::vector<uint32_t> buildNoOpFragSpv(uint32_t version) {
    uint32_t clamped = (version >= 0x00010000u && version <= 0x00010600u) ? version : 0x00010300u;
    return {
        0x07230203u, clamped, 0u, 5u, 0u,
        (2u << 16) | 17u, 1u,
        (3u << 16) | 14u, 0u, 1u,
        (5u << 16) | 15u, 4u, 4u, 0x6E69616Du, 0u,
        (3u << 16) | 16u, 4u, 7u,
        (2u << 16) | 19u, 1u,
        (3u << 16) | 33u, 2u, 1u,
        (5u << 16) | 54u, 1u, 4u, 0u, 2u,
        (2u << 16) | 248u, 3u,
        (1u << 16) | 253u,
        (1u << 16) | 56u
    };
}

std::vector<uint32_t> getShaderWords(VkShaderModule module) {
    std::lock_guard<std::mutex> tlock(st().tableMutex);
    auto it = st().shaders.find(reinterpret_cast<uint64_t>(module));
    if (it != st().shaders.end()) return it->second.words;
    return {};
}

std::vector<uint32_t> getOrigShaderWords(VkShaderModule module) {
    std::lock_guard<std::mutex> tlock(st().tableMutex);
    auto it = st().shaders.find(reinterpret_cast<uint64_t>(module));
    if (it != st().shaders.end()) return it->second.origWords;
    return {};
}

std::vector<uint32_t> findFragShaderWords(const VkGraphicsPipelineCreateInfo& ci) {
    for (uint32_t i = 0; i < ci.stageCount && ci.pStages; ++i) {
        if (ci.pStages[i].stage == VK_SHADER_STAGE_FRAGMENT_BIT) {
            return getShaderWords(ci.pStages[i].module);
        }
    }
    return {};
}

const VkPipelineRenderingCreateInfoKHR* findRenderingInfo(const VkGraphicsPipelineCreateInfo& ci) {
    const auto* node = static_cast<const VkBaseInStructure*>(ci.pNext);
    while (node) {
        if (node->sType == VK_STRUCTURE_TYPE_PIPELINE_RENDERING_CREATE_INFO_KHR) {
            return reinterpret_cast<const VkPipelineRenderingCreateInfoKHR*>(node);
        }
        node = node->pNext;
    }
    return nullptr;
}

constexpr uint32_t kFixIdentityBlend = 1u << 0;
constexpr uint32_t kFixNullEmptyVtx = 1u << 1;
constexpr uint32_t kFixStripDebugSpv = 1u << 2;
constexpr uint32_t kFixWaitIdle = 1u << 3;
constexpr uint32_t kFixNullDepth = 1u << 4;
constexpr uint32_t kFixOptimizeFrag = 1u << 5;
constexpr uint32_t kFixOptimizeAll = 1u << 6;
constexpr uint32_t kFixDisableUnusedColor = 1u << 7;
constexpr uint32_t kFixNoOpDiscard = 1u << 8;
constexpr uint32_t kFixUseOrigSpv = 1u << 9;
constexpr uint32_t kPerPipelineFixBits = kFixOptimizeFrag | kFixOptimizeAll | kFixDisableUnusedColor | kFixNoOpDiscard | kFixUseOrigSpv;

VkResult tryCreateSinglePipeline(
    const DeviceDispatch& d,
    VkDevice device,
    VkPipelineCache cache,
    const VkGraphicsPipelineCreateInfo& origCi,
    const VkAllocationCallbacks* pAllocator,
    VkPipeline* pPipelines,
    uint32_t fixMask) {
    VkGraphicsPipelineCreateInfo ci = origCi;
    VkPipelineColorBlendStateCreateInfo blendState{};
    std::vector<VkPipelineColorBlendAttachmentState> blendAtts;
    VkPipelineVertexInputStateCreateInfo vtxState{};
    std::vector<VkPipelineShaderStageCreateInfo> stages;
    std::vector<VkShaderModule> tempModules;
    FragEffects fragFx{};
    bool fragAnalyzed = false;

    auto ensureFragFx = [&]() -> const FragEffects& {
        if (!fragAnalyzed) {
            fragAnalyzed = true;
            fragFx = analyzeFragEffects(findFragShaderWords(origCi));
        }
        return fragFx;
    };

    if (fixMask & kFixNoOpDiscard) {
        const FragEffects& fx = ensureFragFx();
        bool depthWrite = ci.pDepthStencilState && ci.pDepthStencilState->depthWriteEnable;
        bool stencilEn = ci.pDepthStencilState && ci.pDepthStencilState->stencilTestEnable;
        if (!fx.parsed || fx.writesColorOutput || fx.writesDepth || fx.hasSideEffects || depthWrite || stencilEn) {
            return VK_ERROR_UNKNOWN;
        }
    }

    if (fixMask & kFixDisableUnusedColor) {
        const FragEffects& fx = ensureFragFx();
        if (!fx.parsed || fx.writesColorOutput || fx.hasSideEffects) {
            return VK_ERROR_UNKNOWN;
        }
    }

    if (((fixMask & kFixDisableUnusedColor) || (fixMask & kFixNoOpDiscard)) &&
        ci.pColorBlendState && ci.pColorBlendState->attachmentCount > 0 && ci.pColorBlendState->pAttachments) {
        blendState = *ci.pColorBlendState;
        blendAtts.assign(ci.pColorBlendState->pAttachments,
                         ci.pColorBlendState->pAttachments + ci.pColorBlendState->attachmentCount);
        for (auto& a : blendAtts) {
            a.blendEnable = VK_FALSE;
            a.colorWriteMask = 0;
        }
        blendState.pAttachments = blendAtts.data();
        ci.pColorBlendState = &blendState;
    } else if ((fixMask & kFixIdentityBlend) && ci.pColorBlendState && ci.pColorBlendState->attachmentCount > 0 && ci.pColorBlendState->pAttachments) {
        blendState = *ci.pColorBlendState;
        blendAtts.assign(ci.pColorBlendState->pAttachments,
                         ci.pColorBlendState->pAttachments + ci.pColorBlendState->attachmentCount);
        for (auto& a : blendAtts) {
            if (!a.blendEnable) {
                a.blendEnable = VK_TRUE;
                a.srcColorBlendFactor = VK_BLEND_FACTOR_ONE;
                a.dstColorBlendFactor = VK_BLEND_FACTOR_ZERO;
                a.colorBlendOp = VK_BLEND_OP_ADD;
                a.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
                a.dstAlphaBlendFactor = VK_BLEND_FACTOR_ZERO;
                a.alphaBlendOp = VK_BLEND_OP_ADD;
            }
        }
        blendState.pAttachments = blendAtts.data();
        ci.pColorBlendState = &blendState;
    }

    if ((fixMask & kFixNullEmptyVtx) && ci.pVertexInputState) {
        vtxState = *ci.pVertexInputState;
        if (vtxState.vertexBindingDescriptionCount == 0) vtxState.pVertexBindingDescriptions = nullptr;
        if (vtxState.vertexAttributeDescriptionCount == 0) vtxState.pVertexAttributeDescriptions = nullptr;
        ci.pVertexInputState = &vtxState;
    }

    if ((fixMask & kFixNullDepth) && ci.pDepthStencilState &&
        !ci.pDepthStencilState->depthTestEnable &&
        !ci.pDepthStencilState->depthWriteEnable &&
        !ci.pDepthStencilState->stencilTestEnable) {
        ci.pDepthStencilState = nullptr;
    }

    bool rewriteStages = (fixMask & (kFixStripDebugSpv | kFixOptimizeFrag | kFixOptimizeAll | kFixNoOpDiscard | kFixUseOrigSpv)) != 0;
    if (rewriteStages && ci.stageCount > 0 && ci.pStages && d.createShaderModule) {
        bool anyReplaced = false;
        stages.assign(ci.pStages, ci.pStages + ci.stageCount);
        for (auto& s : stages) {
            std::vector<uint32_t> words = (fixMask & kFixUseOrigSpv) ? getOrigShaderWords(s.module) : getShaderWords(s.module);
            if (words.size() < 5) continue;
            bool isFrag = (s.stage == VK_SHADER_STAGE_FRAGMENT_BIT);
            std::vector<uint32_t> patched;
            if ((fixMask & kFixNoOpDiscard) && isFrag) {
                patched = buildNoOpFragSpv(words[1]);
            } else if (fixMask & kFixUseOrigSpv) {
                patched = std::move(words);
            } else {
                std::vector<uint32_t> cur = words;
                bool changed = false;
                if (fixMask & kFixStripDebugSpv) {
                    auto stripped = stripDebugInfoFromSpv(cur);
                    if (stripped.size() >= 5 && stripped.size() != cur.size()) {
                        cur = std::move(stripped);
                        changed = true;
                    }
                }
                if ((fixMask & kFixOptimizeAll) || ((fixMask & kFixOptimizeFrag) && isFrag)) {
                    auto opt = optimizeSpvWords(cur);
                    if (opt.size() >= 5) {
                        cur = std::move(opt);
                        changed = true;
                    }
                }
                if (changed) patched = std::move(cur);
            }
            if (patched.size() >= 5) {
                VkShaderModuleCreateInfo smCi{};
                smCi.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
                smCi.codeSize = patched.size() * 4;
                smCi.pCode = patched.data();
                VkShaderModule tmpMod = VK_NULL_HANDLE;
                if (d.createShaderModule(device, &smCi, nullptr, &tmpMod) == VK_SUCCESS && tmpMod != VK_NULL_HANDLE) {
                    s.module = tmpMod;
                    tempModules.push_back(tmpMod);
                    anyReplaced = true;
                }
            }
        }
        if ((fixMask & (kFixOptimizeFrag | kFixOptimizeAll | kFixNoOpDiscard | kFixUseOrigSpv)) && !anyReplaced) {
            if (d.destroyShaderModule) {
                for (VkShaderModule m : tempModules) d.destroyShaderModule(device, m, nullptr);
            }
            return VK_ERROR_UNKNOWN;
        }
        ci.pStages = stages.data();
    }

    if ((fixMask & kFixWaitIdle) && d.deviceWaitIdle) {
        d.deviceWaitIdle(device);
    }

    VkResult rc = d.createGraphicsPipelines(device, cache, 1, &ci, pAllocator, pPipelines);

    if (d.destroyShaderModule) {
        for (VkShaderModule m : tempModules) {
            d.destroyShaderModule(device, m, nullptr);
        }
    }
    return rc;
}

std::string describeBindings(VkPipelineLayout layout) {
    std::lock_guard<std::mutex> tlock(st().tableMutex);
    auto pit = st().pipeLayouts.find(reinterpret_cast<uint64_t>(layout));
    if (pit == st().pipeLayouts.end()) return "none";
    std::string out;
    for (uint64_t setId : pit->second) {
        auto sit = st().setLayouts.find(setId);
        if (sit == st().setLayouts.end()) continue;
        for (const auto& b : sit->second) {
            char buf[32];
            std::snprintf(buf, sizeof(buf), "b%u:t%d:s0x%x ", b.binding, static_cast<int>(b.descriptorType), static_cast<unsigned>(b.stageFlags));
            out += buf;
        }
    }
    return out.empty() ? "empty" : out;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreateGraphicsPipelines(
    VkDevice device,
    VkPipelineCache pipelineCache,
    uint32_t createInfoCount,
    const VkGraphicsPipelineCreateInfo* pCreateInfos,
    const VkAllocationCallbacks* pAllocator,
    VkPipeline* pPipelines) {
    auto d = getDispatch(device);
    if (!d.createGraphicsPipelines) return VK_ERROR_INITIALIZATION_FAILED;

    pid_t callerTid = gettid();
    VkResult rc = VK_ERROR_UNKNOWN;

    st().worker.run([&] {
        VkPipelineCache effCache = (d.sharedCache != VK_NULL_HANDLE) ? d.sharedCache : pipelineCache;
        if (createInfoCount != 1 || !pCreateInfos) {
            rc = d.createGraphicsPipelines(device, effCache, createInfoCount, pCreateInfos, pAllocator, pPipelines);
            if (rc != VK_SUCCESS && effCache != VK_NULL_HANDLE) {
                rc = d.createGraphicsPipelines(device, VK_NULL_HANDLE, createInfoCount, pCreateInfos, pAllocator, pPipelines);
            }
            return;
        }
        const auto& ci = pCreateInfos[0];
        uint32_t appliedMask = st().winningFixMask;
        rc = (appliedMask == 0)
            ? d.createGraphicsPipelines(device, effCache, 1, &ci, pAllocator, pPipelines)
            : tryCreateSinglePipeline(d, device, effCache, ci, pAllocator, pPipelines, appliedMask);

        if (rc != VK_SUCCESS && effCache != VK_NULL_HANDLE) {
            rc = (appliedMask == 0)
                ? d.createGraphicsPipelines(device, VK_NULL_HANDLE, 1, &ci, pAllocator, pPipelines)
                : tryCreateSinglePipeline(d, device, VK_NULL_HANDLE, ci, pAllocator, pPipelines, appliedMask);
        }

        if (rc != VK_SUCCESS) {
            static const uint32_t kCandidates[] = {
                kFixIdentityBlend,
                kFixNullEmptyVtx,
                kFixStripDebugSpv,
                kFixWaitIdle,
                kFixIdentityBlend | kFixNullEmptyVtx,
                kFixIdentityBlend | kFixStripDebugSpv,
                kFixNullEmptyVtx | kFixStripDebugSpv,
                kFixIdentityBlend | kFixNullEmptyVtx | kFixStripDebugSpv | kFixNullDepth,
                kFixIdentityBlend | kFixNullEmptyVtx | kFixStripDebugSpv | kFixWaitIdle,
                kFixUseOrigSpv,
                kFixOptimizeFrag,
                kFixStripDebugSpv | kFixOptimizeFrag,
                kFixOptimizeAll,
                kFixDisableUnusedColor,
                kFixOptimizeFrag | kFixDisableUnusedColor,
                kFixNoOpDiscard,
                kFixOptimizeAll | kFixNoOpDiscard
            };
            for (uint32_t mask : kCandidates) {
                VkResult retryRc = tryCreateSinglePipeline(d, device, VK_NULL_HANDLE, ci, pAllocator, pPipelines, mask);
                if (retryRc == VK_SUCCESS) {
                    rc = VK_SUCCESS;
                    if ((mask & kPerPipelineFixBits) == 0) {
                        st().winningFixMask = mask;
                    }
                    int rec = ++st().recoveredCount;
                    if (rec <= 16) {
                        std::fprintf(stderr, "[VulkanShim] RECOVERED #%d mask=0x%x ok=%d\n", rec, mask, st().okPipelines);
                        std::fflush(stderr);
                    }
                    break;
                }
            }
        }

        if (rc == VK_SUCCESS) {
            int idx = ++st().okPipelines;
            st().pipeCacheDirtyAtomic.store(true, std::memory_order_relaxed);
            if (d.sharedCache != VK_NULL_HANDLE &&
                (idx == 16 || idx == 48 || idx == 96 || idx == 180 || (idx > 180 && (idx % 128) == 0))) {
                savePipelineCacheToDisk(device, d);
                saveSpvOptCache();
            }
        } else {
            int blendEn = (ci.pColorBlendState && ci.pColorBlendState->attachmentCount > 0 && ci.pColorBlendState->pAttachments)
                ? static_cast<int>(ci.pColorBlendState->pAttachments[0].blendEnable) : -1;
            unsigned cull = ci.pRasterizationState ? static_cast<unsigned>(ci.pRasterizationState->cullMode) : 0u;
            int fidx = ++st().failPipelines;
            if (fidx <= 8) {
                const VkPipelineRenderingCreateInfoKHR* rInfo = findRenderingInfo(ci);
                std::string cFmts;
                if (rInfo && rInfo->pColorAttachmentFormats) {
                    for (uint32_t k = 0; k < rInfo->colorAttachmentCount; ++k) {
                        char b[16];
                        std::snprintf(b, sizeof(b), "%s%d", k ? "," : "", static_cast<int>(rInfo->pColorAttachmentFormats[k]));
                        cFmts += b;
                    }
                }
                std::string bInfo;
                if (ci.pColorBlendState && ci.pColorBlendState->pAttachments) {
                    for (uint32_t k = 0; k < ci.pColorBlendState->attachmentCount; ++k) {
                        const auto& a = ci.pColorBlendState->pAttachments[k];
                        char b[64];
                        std::snprintf(b, sizeof(b), "%s%d:%d/%d/%d:m%x", k ? "," : "",
                                      static_cast<int>(a.blendEnable), static_cast<int>(a.colorBlendOp),
                                      static_cast<int>(a.srcColorBlendFactor), static_cast<int>(a.dstColorBlendFactor),
                                      static_cast<unsigned>(a.colorWriteMask));
                        bInfo += b;
                    }
                }
                FragEffects fx = analyzeFragEffects(findFragShaderWords(ci));
                std::fprintf(stderr,
                             "[VulkanShim] FAIL #%d rc=%d tid=%d ok=%d cull=%u blend=%d vBind=%u vAttr=%u depth=%d dWrite=%d dBias=%d stencil=%d cFmt=[%s] dFmt=%d bAtt=[%s] fx=(p%d,wc%d,wd%d,se%d) binds=[%s]\n",
                             fidx, static_cast<int>(rc), static_cast<int>(callerTid), st().okPipelines, cull, blendEn,
                             ci.pVertexInputState ? ci.pVertexInputState->vertexBindingDescriptionCount : 0u,
                             ci.pVertexInputState ? ci.pVertexInputState->vertexAttributeDescriptionCount : 0u,
                             ci.pDepthStencilState ? static_cast<int>(ci.pDepthStencilState->depthTestEnable) : -1,
                             ci.pDepthStencilState ? static_cast<int>(ci.pDepthStencilState->depthWriteEnable) : -1,
                             ci.pRasterizationState ? static_cast<int>(ci.pRasterizationState->depthBiasEnable) : -1,
                             ci.pDepthStencilState ? static_cast<int>(ci.pDepthStencilState->stencilTestEnable) : -1,
                             cFmts.c_str(),
                             rInfo ? static_cast<int>(rInfo->depthAttachmentFormat) : -1,
                             bInfo.c_str(),
                             static_cast<int>(fx.parsed), static_cast<int>(fx.writesColorOutput),
                             static_cast<int>(fx.writesDepth), static_cast<int>(fx.hasSideEffects),
                             describeBindings(ci.layout).c_str());
                for (uint32_t i = 0; i < ci.stageCount && ci.pStages; ++i) {
                    std::vector<uint32_t> words = getShaderWords(ci.pStages[i].module);
                    std::string val = validateSpvWords(words);
                    std::string decs = summarizeSpvDecorations(words);
                    std::fprintf(stderr,
                                 "[VulkanShim]   st[%u] flag=0x%x bytes=%zu val=%s dec=[%s]\n",
                                 i, static_cast<unsigned>(ci.pStages[i].stage), words.size() * 4,
                                 val.c_str(), decs.c_str());
                }
                std::fflush(stderr);
            }
        }
    });
    return rc;
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreateComputePipelines(
    VkDevice device,
    VkPipelineCache pipelineCache,
    uint32_t createInfoCount,
    const VkComputePipelineCreateInfo* pCreateInfos,
    const VkAllocationCallbacks* pAllocator,
    VkPipeline* pPipelines) {
    auto d = getDispatch(device);
    if (!d.createComputePipelines) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = VK_ERROR_UNKNOWN;
    st().worker.run([&] {
        VkPipelineCache effCache = (d.sharedCache != VK_NULL_HANDLE) ? d.sharedCache : pipelineCache;
        rc = d.createComputePipelines(device, effCache, createInfoCount, pCreateInfos, pAllocator, pPipelines);
        if (rc != VK_SUCCESS && effCache != VK_NULL_HANDLE) {
            rc = d.createComputePipelines(device, VK_NULL_HANDLE, createInfoCount, pCreateInfos, pAllocator, pPipelines);
        }
    });
    return rc;
}

VKAPI_ATTR void VKAPI_CALL shim_vkDestroyDevice(
    VkDevice device,
    const VkAllocationCallbacks* pAllocator) {
    DeviceDispatch d;
    {
        std::lock_guard<std::mutex> lock(st().tableMutex);
        auto it = st().devices.find(device);
        if (it != st().devices.end()) {
            d = it->second;
            st().devices.erase(it);
        }
        st().deviceCachePaths.erase(device);
        for (auto qit = st().queueToDevice.begin(); qit != st().queueToDevice.end();) {
            if (qit->second == device) qit = st().queueToDevice.erase(qit);
            else ++qit;
        }
        if (st().fastDevice.load(std::memory_order_relaxed) == device) {
            st().fastDevice.store(VK_NULL_HANDLE, std::memory_order_release);
            st().fastAcquire.store(nullptr, std::memory_order_release);
            st().fastPresent.store(nullptr, std::memory_order_release);
        }
    }
    if (d.sharedCache != VK_NULL_HANDLE) {
        st().worker.run([&] {
            savePipelineCacheToDisk(device, d);
            saveSpvOptCache();
            if (d.destroyPipelineCache) {
                d.destroyPipelineCache(device, d.sharedCache, nullptr);
            }
        });
    }
    if (d.destroyDevice) d.destroyDevice(device, pAllocator);
}

VKAPI_ATTR VkResult VKAPI_CALL shim_vkCreateDevice(
    VkPhysicalDevice physicalDevice,
    const VkDeviceCreateInfo* pCreateInfo,
    const VkAllocationCallbacks* pAllocator,
    VkDevice* pDevice) {
    if (!st().realCreateDevice) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult rc = st().realCreateDevice(physicalDevice, pCreateInfo, pAllocator, pDevice);
    if (rc == VK_SUCCESS && pDevice && *pDevice) {
        const char* hzEnv = std::getenv("ANDROIDMC_TARGET_HZ");
        if (hzEnv && hzEnv[0]) {
            int hz = std::atoi(hzEnv);
            if (hz >= 30 && hz <= 240) amc::adpf::setTargetRefreshRate(hz);
        }
        VkDevice dev = *pDevice;
        DeviceDispatch d{};
        d.physDev = physicalDevice;
        d.getDeviceProcAddr = st().realGetDeviceProcAddr;
        auto loadDev = [&](const char* name) -> PFN_vkVoidFunction {
            return d.getDeviceProcAddr ? d.getDeviceProcAddr(dev, name) : nullptr;
        };
        d.destroyDevice = reinterpret_cast<PFN_vkDestroyDevice>(loadDev("vkDestroyDevice"));
        d.deviceWaitIdle = reinterpret_cast<PFN_vkDeviceWaitIdle>(loadDev("vkDeviceWaitIdle"));
        d.createShaderModule = reinterpret_cast<PFN_vkCreateShaderModule>(loadDev("vkCreateShaderModule"));
        d.destroyShaderModule = reinterpret_cast<PFN_vkDestroyShaderModule>(loadDev("vkDestroyShaderModule"));
        d.createDescriptorSetLayout = reinterpret_cast<PFN_vkCreateDescriptorSetLayout>(loadDev("vkCreateDescriptorSetLayout"));
        d.createPipelineLayout = reinterpret_cast<PFN_vkCreatePipelineLayout>(loadDev("vkCreatePipelineLayout"));
        d.createPipelineCache = reinterpret_cast<PFN_vkCreatePipelineCache>(loadDev("vkCreatePipelineCache"));
        d.destroyPipelineCache = reinterpret_cast<PFN_vkDestroyPipelineCache>(loadDev("vkDestroyPipelineCache"));
        d.getPipelineCacheData = reinterpret_cast<PFN_vkGetPipelineCacheData>(loadDev("vkGetPipelineCacheData"));
        d.createGraphicsPipelines = reinterpret_cast<PFN_vkCreateGraphicsPipelines>(loadDev("vkCreateGraphicsPipelines"));
        d.createComputePipelines = reinterpret_cast<PFN_vkCreateComputePipelines>(loadDev("vkCreateComputePipelines"));
        d.createSwapchain = reinterpret_cast<PFN_vkCreateSwapchainKHR>(loadDev("vkCreateSwapchainKHR"));
        d.acquireNextImage = reinterpret_cast<PFN_vkAcquireNextImageKHR>(loadDev("vkAcquireNextImageKHR"));
        d.queuePresent = reinterpret_cast<PFN_vkQueuePresentKHR>(loadDev("vkQueuePresentKHR"));
        std::string cacheFilePath = resolveVulkanCacheFile();
        if (d.createPipelineCache && !cacheFilePath.empty()) {
            std::vector<uint8_t> initData = loadBinaryFile(cacheFilePath);
            VkPipelineCacheCreateInfo pcCi{};
            pcCi.sType = VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO;
            pcCi.initialDataSize = initData.size();
            pcCi.pInitialData = initData.empty() ? nullptr : initData.data();
            if (d.createPipelineCache(dev, &pcCi, nullptr, &d.sharedCache) != VK_SUCCESS && !initData.empty()) {
                pcCi.initialDataSize = 0;
                pcCi.pInitialData = nullptr;
                d.createPipelineCache(dev, &pcCi, nullptr, &d.sharedCache);
            }
        }
        std::lock_guard<std::mutex> lock(st().tableMutex);
        st().devices[dev] = d;
        if (!cacheFilePath.empty()) st().deviceCachePaths[dev] = std::move(cacheFilePath);
        if (st().devices.size() == 1) {
            st().fastAcquire.store(d.acquireNextImage, std::memory_order_relaxed);
            st().fastPresent.store(d.queuePresent, std::memory_order_release);
            st().fastDevice.store(dev, std::memory_order_release);
        } else {
            st().fastDevice.store(VK_NULL_HANDLE, std::memory_order_release);
            st().fastAcquire.store(nullptr, std::memory_order_release);
            st().fastPresent.store(nullptr, std::memory_order_release);
        }
    }
    return rc;
}

PFN_vkVoidFunction lookupDeviceHook(const char* name) {
    if (!name) return nullptr;
    if (std::strcmp(name, "vkGetDeviceQueue") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkGetDeviceQueue);
    if (std::strcmp(name, "vkCreateShaderModule") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreateShaderModule);
    if (std::strcmp(name, "vkDestroyShaderModule") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkDestroyShaderModule);
    if (std::strcmp(name, "vkCreateDescriptorSetLayout") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreateDescriptorSetLayout);
    if (std::strcmp(name, "vkCreatePipelineLayout") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreatePipelineLayout);
    if (std::strcmp(name, "vkCreateGraphicsPipelines") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreateGraphicsPipelines);
    if (std::strcmp(name, "vkCreateComputePipelines") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreateComputePipelines);
    if (std::strcmp(name, "vkDestroyDevice") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkDestroyDevice);
    if (std::strcmp(name, "vkCreateSwapchainKHR") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreateSwapchainKHR);
    if (std::strcmp(name, "vkAcquireNextImageKHR") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkAcquireNextImageKHR);
    if (std::strcmp(name, "vkQueuePresentKHR") == 0) return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkQueuePresentKHR);
    return nullptr;
}

}

extern "C" {

VK_SHIM_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetDeviceProcAddr(VkDevice device, const char* pName) {
    if (!ensureRealLoaded() || !pName) return nullptr;
    if (std::strcmp(pName, "vkGetDeviceProcAddr") == 0) {
        return reinterpret_cast<PFN_vkVoidFunction>(&vkGetDeviceProcAddr);
    }
    auto d = getDispatch(device);
    PFN_vkGetDeviceProcAddr realGet = d.getDeviceProcAddr ? d.getDeviceProcAddr : st().realGetDeviceProcAddr;
    PFN_vkVoidFunction realFn = realGet ? realGet(device, pName) : nullptr;
    if (!realFn) return nullptr;
    if (PFN_vkVoidFunction hook = lookupDeviceHook(pName)) return hook;
    return realFn;
}

VK_SHIM_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetInstanceProcAddr(VkInstance instance, const char* pName) {
    if (!ensureRealLoaded() || !pName) return nullptr;
    if (std::strcmp(pName, "vkGetInstanceProcAddr") == 0) {
        return reinterpret_cast<PFN_vkVoidFunction>(&vkGetInstanceProcAddr);
    }
    if (std::strcmp(pName, "vkGetDeviceProcAddr") == 0) {
        if (instance) {
            auto realDevProc = reinterpret_cast<PFN_vkGetDeviceProcAddr>(
                st().realGetInstanceProcAddr(instance, "vkGetDeviceProcAddr"));
            if (realDevProc) st().realGetDeviceProcAddr = realDevProc;
        }
        return reinterpret_cast<PFN_vkVoidFunction>(&vkGetDeviceProcAddr);
    }
    PFN_vkVoidFunction realFn = st().realGetInstanceProcAddr(instance, pName);
    if (!realFn) return nullptr;
    if (instance != VK_NULL_HANDLE) {
        if (std::strcmp(pName, "vkCreateDevice") == 0) {
            st().realCreateDevice = reinterpret_cast<PFN_vkCreateDevice>(realFn);
            return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkCreateDevice);
        }
        if (std::strcmp(pName, "vkGetPhysicalDeviceSurfaceCapabilitiesKHR") == 0) {
            st().realGetSurfCaps = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR>(realFn);
            return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkGetPhysicalDeviceSurfaceCapabilitiesKHR);
        }
        if (std::strcmp(pName, "vkGetPhysicalDeviceSurfaceCapabilities2KHR") == 0) {
            st().realGetSurfCaps2 = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfaceCapabilities2KHR>(realFn);
            return reinterpret_cast<PFN_vkVoidFunction>(&shim_vkGetPhysicalDeviceSurfaceCapabilities2KHR);
        }
        if (std::strcmp(pName, "vkGetPhysicalDeviceSurfacePresentModesKHR") == 0) {
            st().realGetSurfPresentModes = reinterpret_cast<PFN_vkGetPhysicalDeviceSurfacePresentModesKHR>(realFn);
            return realFn;
        }
        if (PFN_vkVoidFunction devHook = lookupDeviceHook(pName)) {
            return devHook;
        }
    }
    return realFn;
}

}
