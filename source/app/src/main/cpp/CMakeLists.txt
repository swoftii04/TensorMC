cmake_minimum_required(VERSION 3.22.1)
project(androidmc_core LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "AndroidMC requires arm64-v8a target ABI, got '${ANDROID_ABI}'")
endif()

add_library(xz_embedded STATIC
    third_party/xz-embedded/src/xz_crc32.c
    third_party/xz-embedded/src/xz_crc64.c
    third_party/xz-embedded/src/xz_dec_lzma2.c
    third_party/xz-embedded/src/xz_dec_stream.c
)
target_include_directories(xz_embedded PUBLIC
    third_party/xz-embedded/include
)
target_compile_options(xz_embedded PRIVATE -O3 -flto=thin -fno-math-errno -ffunction-sections -fdata-sections)

add_library(androidmc_core SHARED
    core/Json.cpp
    core/IniFile.cpp
    core/Version.cpp
    core/FileSystem.cpp
    core/Crypto.cpp
    core/ZipArchive.cpp
    core/TarXzArchive.cpp
    minecraft/OpSys.cpp
    minecraft/Rule.cpp
    minecraft/Library.cpp
    minecraft/VersionFile.cpp
    minecraft/PackProfile.cpp
    instance/Instance.cpp
    instance/InstanceManager.cpp
    auth/AccountStore.cpp
    launch/LaunchBuilder.cpp
    launch/EmbeddedJreRuntime.cpp
    jni/AndroidMcJni.cpp
)

target_include_directories(androidmc_core PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_compile_options(androidmc_core PRIVATE
    -O3
    -flto=thin
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -fstack-protector-strong
    -Wall
    -Wextra
    -Wno-unused-parameter
)

find_library(log-lib log)
find_library(android-lib android)
find_library(z-lib z)

add_library(glfw SHARED
    glfw/AndroidGlfw.cpp
)
target_include_directories(glfw PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)
target_compile_options(glfw PRIVATE
    -O3
    -flto=thin
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -fstack-protector-strong
    -Wall
    -Wextra
    -Wno-unused-parameter
)
target_link_options(glfw PRIVATE
    -flto=thin
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)
target_link_libraries(glfw PRIVATE
    ${log-lib}
    ${android-lib}
    dl
)

add_library(pojavexec_awt SHARED
    awt/AndroidAwtBridge.cpp
)
target_compile_options(pojavexec_awt PRIVATE
    -O3
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -Wall
    -Wextra
    -Wno-unused-parameter
)
target_link_options(pojavexec_awt PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)

add_library(awt_xawt SHARED
    awt/AndroidAwtXawt.cpp
)
target_compile_options(awt_xawt PRIVATE
    -O3
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -Wall
    -Wextra
    -Wno-unused-parameter
)
target_link_options(awt_xawt PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)

add_library(SDL3 SHARED
    sdl3/AndroidSdl3.cpp
)
target_include_directories(SDL3 PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)
target_compile_options(SDL3 PRIVATE
    -O3
    -flto=thin
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -fstack-protector-strong
    -Wall
    -Wextra
    -Wno-unused-parameter
)
target_link_options(SDL3 PRIVATE
    -flto=thin
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)
target_link_libraries(SDL3 PRIVATE
    ${log-lib}
    ${android-lib}
    dl
)

add_library(spirv_tools_shim SHARED
    shaderc/AndroidSpirvToolsShim.cpp
)
target_compile_options(spirv_tools_shim PRIVATE
    -O3
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -fstack-protector-strong
    -Wall
    -Wextra
    -Wno-unused-parameter
)
target_link_options(spirv_tools_shim PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)
target_link_libraries(spirv_tools_shim PRIVATE
    dl
)

add_library(vulkan_shim SHARED
    vulkan/AndroidVulkanShim.cpp
)
target_include_directories(vulkan_shim PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)
target_compile_options(vulkan_shim PRIVATE
    -O3
    -flto=thin
    -fno-math-errno
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -fstack-protector-strong
    -Wall
    -Wextra
    -Wno-unused-parameter
)
target_link_options(vulkan_shim PRIVATE
    -flto=thin
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)
target_link_libraries(vulkan_shim PRIVATE
    ${log-lib}
    dl
)

target_link_options(androidmc_core PRIVATE
    -flto=thin
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
)

target_link_libraries(androidmc_core PRIVATE
    xz_embedded
    glfw
    SDL3
    ${log-lib}
    ${android-lib}
    ${z-lib}
    dl
)
