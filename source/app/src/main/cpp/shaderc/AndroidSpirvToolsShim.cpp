#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <dlfcn.h>
#include <mutex>
#include <string>

#define SPV_EXPORT __attribute__((visibility("default")))

namespace {

std::mutex gMutex;
void* gShadercHandle = nullptr;

void* shadercHandle() {
    std::lock_guard<std::mutex> lock(gMutex);
    if (gShadercHandle) return gShadercHandle;
    const char* dir = std::getenv("ANDROIDMC_LWJGL34_DIR");
    if (dir && dir[0]) {
        std::string full = std::string(dir) + "/libshaderc.so";
        gShadercHandle = dlopen(full.c_str(), RTLD_NOW | RTLD_LOCAL);
    }
    if (!gShadercHandle) {
        gShadercHandle = dlopen("libshaderc.so", RTLD_NOW | RTLD_LOCAL);
    }
    return gShadercHandle;
}

template <typename Fn>
Fn resolveSym(const char* name) {
    void* h = shadercHandle();
    void* p = h ? dlsym(h, name) : nullptr;
    if (!p) p = dlsym(RTLD_DEFAULT, name);
    return reinterpret_cast<Fn>(p);
}

}

extern "C" {

SPV_EXPORT const char* spvSoftwareVersionString() {
    return "SPIRV-Tools v2025.1";
}

SPV_EXPORT const char* spvSoftwareVersionDetailsString() {
    return "SPIRV-Tools v2025.1 (AndroidMC)";
}

SPV_EXPORT const char* spvTargetEnvDescription(int env) {
    using Fn = const char* (*)(int);
    static Fn fn = resolveSym<Fn>("spvTargetEnvDescription");
    return fn ? fn(env) : "Vulkan 1.2";
}

SPV_EXPORT bool spvParseTargetEnv(const char* s, int* env) {
    using Fn = bool (*)(const char*, int*);
    static Fn fn = resolveSym<Fn>("spvParseTargetEnv");
    return fn ? fn(s, env) : false;
}

SPV_EXPORT bool spvParseVulkanEnv(uint32_t vkVer, uint32_t spvVer, int* env) {
    using Fn = bool (*)(uint32_t, uint32_t, int*);
    static Fn fn = resolveSym<Fn>("spvParseVulkanEnv");
    return fn ? fn(vkVer, spvVer, env) : false;
}

SPV_EXPORT void* spvContextCreate(int env) {
    using Fn = void* (*)(int);
    static Fn fn = resolveSym<Fn>("spvContextCreate");
    if (!fn) return nullptr;
    void* ctx = fn(env);
    if (!ctx && env > 23) ctx = fn(23);
    return ctx;
}

SPV_EXPORT void spvContextDestroy(void* ctx) {
    using Fn = void (*)(void*);
    static Fn fn = resolveSym<Fn>("spvContextDestroy");
    if (fn) fn(ctx);
}

SPV_EXPORT void* spvValidatorOptionsCreate() {
    using Fn = void* (*)();
    static Fn fn = resolveSym<Fn>("spvValidatorOptionsCreate");
    return fn ? fn() : nullptr;
}

SPV_EXPORT void spvValidatorOptionsDestroy(void* opts) {
    using Fn = void (*)(void*);
    static Fn fn = resolveSym<Fn>("spvValidatorOptionsDestroy");
    if (fn) fn(opts);
}

SPV_EXPORT void spvValidatorOptionsSetUniversalLimit(void* opts, int limitType, uint32_t limit) {
    using Fn = void (*)(void*, int, uint32_t);
    static Fn fn = resolveSym<Fn>("spvValidatorOptionsSetUniversalLimit");
    if (fn) fn(opts, limitType, limit);
}

#define SPV_FWD_BOOL_OPT(NAME)                                           \
    SPV_EXPORT void NAME(void* opts, bool val) {                         \
        using Fn = void (*)(void*, bool);                                \
        static Fn fn = resolveSym<Fn>(#NAME);                            \
        if (fn) fn(opts, val);                                           \
    }

SPV_FWD_BOOL_OPT(spvValidatorOptionsSetRelaxStoreStruct)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetRelaxLogicalPointer)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetBeforeHlslLegalization)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetRelaxBlockLayout)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetUniformBufferStandardLayout)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetScalarBlockLayout)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetWorkgroupScalarBlockLayout)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetSkipBlockLayout)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetAllowLocalSizeId)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetAllowOffsetTextureOperand)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetAllowVulkan32BitBitwise)
SPV_FWD_BOOL_OPT(spvValidatorOptionsSetFriendlyNames)

SPV_EXPORT void* spvOptimizerOptionsCreate() {
    using Fn = void* (*)();
    static Fn fn = resolveSym<Fn>("spvOptimizerOptionsCreate");
    return fn ? fn() : nullptr;
}

SPV_EXPORT void spvOptimizerOptionsDestroy(void* opts) {
    using Fn = void (*)(void*);
    static Fn fn = resolveSym<Fn>("spvOptimizerOptionsDestroy");
    if (fn) fn(opts);
}

SPV_FWD_BOOL_OPT(spvOptimizerOptionsSetRunValidator)
SPV_FWD_BOOL_OPT(spvOptimizerOptionsSetPreserveBindings)
SPV_FWD_BOOL_OPT(spvOptimizerOptionsSetPreserveSpecConstants)

SPV_EXPORT void spvOptimizerOptionsSetValidatorOptions(void* opts, void* val) {
    using Fn = void (*)(void*, void*);
    static Fn fn = resolveSym<Fn>("spvOptimizerOptionsSetValidatorOptions");
    if (fn) fn(opts, val);
}

SPV_EXPORT void spvOptimizerOptionsSetMaxIdBound(void* opts, uint32_t val) {
    using Fn = void (*)(void*, uint32_t);
    static Fn fn = resolveSym<Fn>("spvOptimizerOptionsSetMaxIdBound");
    if (fn) fn(opts, val);
}

SPV_EXPORT void* spvReducerOptionsCreate() { return std::calloc(1, 16); }
SPV_EXPORT void spvReducerOptionsDestroy(void* opts) { std::free(opts); }
SPV_EXPORT void spvReducerOptionsSetStepLimit(void*, uint32_t) {}
SPV_EXPORT void spvReducerOptionsSetFailOnValidationError(void*, bool) {}
SPV_EXPORT void spvReducerOptionsSetTargetFunction(void*, uint32_t) {}

SPV_EXPORT void* spvFuzzerOptionsCreate() { return std::calloc(1, 16); }
SPV_EXPORT void spvFuzzerOptionsDestroy(void* opts) { std::free(opts); }
SPV_EXPORT void spvFuzzerOptionsEnableReplayValidation(void*) {}
SPV_EXPORT void spvFuzzerOptionsSetRandomSeed(void*, uint32_t) {}
SPV_EXPORT void spvFuzzerOptionsSetReplayRange(void*, int32_t) {}
SPV_EXPORT void spvFuzzerOptionsSetShrinkerStepLimit(void*, uint32_t) {}
SPV_EXPORT void spvFuzzerOptionsEnableFuzzerPassValidation(void*) {}
SPV_EXPORT void spvFuzzerOptionsEnableAllPasses(void*) {}

SPV_EXPORT int spvTextToBinary(const void* ctx, const char* text, size_t len, void** binary, void** diag) {
    using Fn = int (*)(const void*, const char*, size_t, void**, void**);
    static Fn fn = resolveSym<Fn>("spvTextToBinary");
    return fn ? fn(ctx, text, len, binary, diag) : -1;
}

SPV_EXPORT int spvTextToBinaryWithOptions(const void* ctx, const char* text, size_t len, uint32_t opts, void** binary, void** diag) {
    using Fn = int (*)(const void*, const char*, size_t, uint32_t, void**, void**);
    static Fn fn = resolveSym<Fn>("spvTextToBinaryWithOptions");
    return fn ? fn(ctx, text, len, opts, binary, diag) : -1;
}

SPV_EXPORT void spvTextDestroy(void* text) {
    using Fn = void (*)(void*);
    static Fn fn = resolveSym<Fn>("spvTextDestroy");
    if (fn) fn(text);
}

SPV_EXPORT int spvBinaryToText(const void* ctx, const uint32_t* binary, size_t wordCount, uint32_t opts, void** text, void** diag) {
    using Fn = int (*)(const void*, const uint32_t*, size_t, uint32_t, void**, void**);
    static Fn fn = resolveSym<Fn>("spvBinaryToText");
    return fn ? fn(ctx, binary, wordCount, opts, text, diag) : -1;
}

SPV_EXPORT void spvBinaryDestroy(void* binary) {
    using Fn = void (*)(void*);
    static Fn fn = resolveSym<Fn>("spvBinaryDestroy");
    if (fn) fn(binary);
}

SPV_EXPORT int spvValidate(const void* ctx, const void* binary, void** diag) {
    using Fn = int (*)(const void*, const void*, void**);
    static Fn fn = resolveSym<Fn>("spvValidate");
    return fn ? fn(ctx, binary, diag) : -1;
}

SPV_EXPORT int spvValidateWithOptions(const void* ctx, const void* opts, const void* binary, void** diag) {
    using Fn = int (*)(const void*, const void*, const void*, void**);
    static Fn fn = resolveSym<Fn>("spvValidateWithOptions");
    return fn ? fn(ctx, opts, binary, diag) : -1;
}

SPV_EXPORT int spvValidateBinary(const void* ctx, const uint32_t* words, size_t numWords, void** diag) {
    using Fn = int (*)(const void*, const uint32_t*, size_t, void**);
    static Fn fn = resolveSym<Fn>("spvValidateBinary");
    return fn ? fn(ctx, words, numWords, diag) : -1;
}

SPV_EXPORT void* spvDiagnosticCreate(const void* pos, const char* msg) {
    using Fn = void* (*)(const void*, const char*);
    static Fn fn = resolveSym<Fn>("spvDiagnosticCreate");
    return fn ? fn(pos, msg) : nullptr;
}

SPV_EXPORT void spvDiagnosticDestroy(void* diag) {
    using Fn = void (*)(void*);
    static Fn fn = resolveSym<Fn>("spvDiagnosticDestroy");
    if (fn) fn(diag);
}

SPV_EXPORT int spvDiagnosticPrint(const void* diag) {
    using Fn = int (*)(const void*);
    static Fn fn = resolveSym<Fn>("spvDiagnosticPrint");
    return fn ? fn(diag) : -1;
}

SPV_EXPORT const char* spvOpcodeString(uint32_t opcode) {
    using Fn = const char* (*)(uint32_t);
    static Fn fn = resolveSym<Fn>("spvOpcodeString");
    return fn ? fn(opcode) : "";
}

SPV_EXPORT int spvBinaryParse(const void* ctx, void* userData, const uint32_t* words, size_t numWords, void* headerFn, void* instrFn, void** diag) {
    using Fn = int (*)(const void*, void*, const uint32_t*, size_t, void*, void*, void**);
    static Fn fn = resolveSym<Fn>("spvBinaryParse");
    return fn ? fn(ctx, userData, words, numWords, headerFn, instrFn, diag) : -1;
}

}
