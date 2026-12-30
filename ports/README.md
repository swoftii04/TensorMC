# TensorMC Modified Ports

Modified upstream dependencies for TensorMC (`arm64-v8a`, 16 KB page alignment) and standalone patch files.

## MobileGlues (`ports/MobileGlues/`)
- Upstream: https://github.com/MobileGL-Dev/MobileGlues.git
- Base commit: `e341beb88fea57e9e4153d36efa0ba1333f77dc0`
- License: GNU LGPL-2.1
- Patch: `MobileGlues-androidmc.patch`
- Output: `AndroidMC-Source/app/src/main/jniLibs/arm64-v8a/libmobileglues.so` (16 KB aligned)
- `MobileGlues-cpp/CMakeLists.txt`: Fixes `AND NOT MATCHES "AppleClang"` check (`CMAKE_CXX_COMPILER_ID`) to enable `-O3 -ffunction-sections -fdata-sections -Wl,--gc-sections`.
- `MobileGlues-cpp/config/settings.cpp`: Adds `ANDROIDMC_VERSION_CODE` handling.
- `MobileGlues-cpp/gl/getter.cpp`: Removes synchronous `GLES.glGetError()` round-trips inside `glGetError()`.
- Build flags: `-O3 -fno-math-errno -ffunction-sections -fdata-sections -flto=thin -Wl,--gc-sections -Wl,-Bsymbolic-functions -DGLOBAL_DEBUG_FORCE_OFF=1`.

## GL4ES (`ports/gl4es/`)
- Upstream: https://github.com/ptitSeb/gl4es.git
- Base commit: `afa2a3466a91b6e84c284e95e7586107c4cbd869`
- License: MIT
- Patch: `gl4es-androidmc.patch`
- Output: `AndroidMC-Source/app/src/main/jniLibs/arm64-v8a/libgl4es_114.so` (16 KB aligned)
- `src/gl/init.c`: Moves `LIBGL_RECYCLEFBO` parsing before `gl_init()`.
- `src/gl/framebuffers.c`: Adds null-safe lazy allocation of `glstate->fbo.old` to prevent `SIGSEGV` when `LIBGL_RECYCLEFBO=1`.
- Build flags: `-O3 -DNDEBUG -fno-math-errno -ffunction-sections -fdata-sections -flto=thin -Wl,--gc-sections -Wl,-Bsymbolic-functions -Wl,-z,max-page-size=16384 -DUSE_ANDROID_LOG=OFF`.

## Related Components
- EclipseJRE ARM64 (unmodified upstream binaries): `../External-Runtimes/EclipseJRE/` (`SHA256SUMS.txt`).
- Native bridges: `../AndroidMC-Source/app/src/main/cpp/` (`AdpfHint.h`, `AndroidGlfw.cpp`, `AndroidSdl3.cpp`, `AndroidVulkanShim.cpp`, `AndroidSpirvToolsShim.cpp`, `AndroidAwtBridge.cpp`, `AndroidAwtXawt.cpp`, `EmbeddedJreRuntime.cpp`, `LaunchBuilder.cpp`).
- Vendored C library: `../AndroidMC-Source/app/src/main/cpp/third_party/xz-embedded/`.
