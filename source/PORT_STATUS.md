# AndroidMC Port Status

## Completed Milestones
1. **App switching breaks display / stops rendering** (`ef5122f`)
2. **Memory limits do not reflect in-game** (`dcca920`)
3. **Installing multiple instances fails** (`a5b5cd5`)
4. **Menu scrolling does not work** (`bcec2c9`)
5. **Download Stop button, Searchable Version Picker, Internal Resolution Scaling** (`7c57db2`)
6. **Pixel / Tensor Legacy Support: Multi-JRE (8/17/21/25) + 16 KB GL4ES + LWJGL 3.3.3 Alignment** (`e5c30e9`, `55f2072`)
7. **Practical Pixel / Tensor Optimizations & Offline-Only Accounts**
   - Removed Microsoft OAuth login (`MicrosoftAuthManager`, Device Code UI, `androidx.browser`), keeping clean offline profiles (`OfflineAccountManager`).
   - Eliminated exit `FORTIFY: pthread_mutex_lock called on a destroyed mutex` via immortal `NativeState` & `GlfwGlobal` singletons and safe GL4ES teardown.
   - Made `glfwPollEvents()` lock-free on idle render frames using `std::atomic<bool> hasPendingEvents` and atomic `activeWindow`.
   - Tuned HotSpot G1GC for Tensor ARM64 (`ParallelRefProcEnabled`, `MaxGCPauseMillis=35`, `G1NewSizePercent=20`, `G1ReservePercent=15`, `InitiatingHeapOccupancyPercent=25`), removed `DebugLoader=true`, fixed `1.16.5` JNA mismatch warning (`jna.nosys=true` on JRE 8), and accelerated repeat launches with size-first library verification in `AssetDownloader`.
   - Compiled 16 KB-aligned (`0x4000`) `libfreetype.so` (`2.13.3`) with NDK 27 and updated `libmobileglues.so` to stable `V2.0.1.1`.
   - Replaced `material-icons-extended` with lightweight `AppIcons.kt` vector paths (`material-icons-core` only), shrinking debug APK from `101.1 MB` to `28.1 MB` (-72%).
8. **Universal Era Coverage (Minecraft `1.0` through `26.4.1`)**
   - Added LWJGL 2 → LWJGL 3/GLFW runtime bridge (`lwjgl-lwjglx.jar`, Java-8 dual-API `lwjgl`/`lwjgl-opengl`/`lwjgl-openal`/`lwjgl-glfw`) and millisecond LWJGL 2 timer mode in `AndroidGlfw.cpp`, unlocking `MC 1.0 – 1.12.2` on JRE 8 + 16 KB GL4ES.
   - Added Java 8 Caciocavallo AWT bridge (`cacio-shared.jar`, `cacio-androidnw.jar`, `ResConfHack.jar`), 16 KB-aligned `libpojavexec_awt.so` (`AndroidAwtBridge.cpp`), and 16 KB-aligned `libawt_xawt.so` (`AndroidAwtXawt.cpp`, bootstrap-loaded for `java.awt.Component.initIDs` and AWT peer stubs), eliminating `HeadlessException` and `UnsatisfiedLinkError` on pre-1.6 (`MC 1.0 – 1.5.2`).
   - Added automatic `virtual` (`1.6.x`) and `map_to_resources` (`1.0 – 1.5.2`) legacy asset materialization in `AssetDownloader.kt` and dynamic `${game_assets}` resolution in `LaunchBuilder.cpp`.
   - Added 16 KB-aligned `libSDL3.so` (`AndroidSdl3.cpp`, all 391 LWJGL 3.4.3 SDL3 symbols exported) with OpenGL/EGL (`MobileGlues`) and native Android Vulkan 1.4 (`VK_KHR_android_surface`), 16 KB-aligned `libspirv_tools_shim.so` (`AndroidSpirvToolsShim.cpp`, 55/55 `SPV` symbols), 16 KB-aligned `libvulkan_shim.so` (`AndroidVulkanShim.cpp`, Android landscape `IDENTITY` preTransform + `VK_SUBOPTIMAL_KHR` suppression + mutex-serialized PowerVR pipeline compilation with shared `VkPipelineCache`), one-tap Console **Crash** copy button, plus stripped `arm64-v8a` LWJGL 3.4 + `libshaderc.so` + `libspirv-cross.so` + Java 25 JVM flag forwarding, unlocking `MC 26.1 – 26.4.1`.
9. **Cross-Era Input Fixes (`1.12.2`, `1.16.5`, `1.20.4`, all eras)**
   - Dispatched `glfwSetCharModsCallback` (`win->charModsCb`) alongside `charCb` in `AndroidGlfw.cpp`, fixing missing typed characters on `1.13 – 1.20.4` (`1.16.5`, `1.20.4`).
   - Added a dedicated focusable `GameImeInputView` with custom `InputConnection` (`commitText`, `setComposingText`, `deleteSurroundingText`, `performEditorAction`) and expanded key/modifier mapping in `GameSurfaceActivity.kt`, fixing GBoard soft-keyboard typing across all eras.
   - Passed scaled surface dimensions (`--width`/`--height` and Cacio `AWTSTUB` size) through `NativeCore` -> `LaunchBuilder`, added a post-splash LWJGL 2 resize resend guard in `AndroidGlfw.cpp`, and expanded `showLogOverlay` auto-hide markers for legacy logs (`1.0 – 1.12.2`), fixing misaligned/dead menu touches on `1.12.2`.
   - Exported remaining LWJGL 3.4.1 / GLFW 3.4 symbols (`glfwGetWindowTitle`, `GLFWNativeEGL`, and preedit callbacks) in `AndroidGlfw.cpp` (`118/118` required, `7/7` optional), fixing `MC 26.1.2` launch.
   - Resolved `ANDROIDMC_LWJGL2` millisecond timer mode lazily on the first `glfwGetTimerValue()` call using monotonic elapsed time since process start (without resetting `startTime` in `glfwInit()`), fixing `MC 1.12.2` `Timer.updateTimer()` negative tick lockup that prevented `runTick()` / menu clicks from ever running.
10. **Quality of Life & Storage Cleanup** (`382e4d7`)
   - Added built-in **Skin Changer** (`SkinManager.kt`, `AccountsScreen.kt`, `AccountStore.cpp`, `NativeCore.kt`) with 2D pixel-art character preview, `.png` skin import (`64x64`/`64x32`), official Minecraft username skin fetch (public Mojang API, no OAuth required), Classic/Slim toggle, reset, and automatic version-matched skin resource/texture pack sync (`1.0 – 26.4.1`).
   - Added reference-counted storage pruning on `deleteInstance` in `AndroidMcViewModel.kt`, removing instance folders, extracted natives, unreferenced libraries, unreferenced asset indexes/objects/virtual dirs, unused version metadata, and import caches while reporting freed MB.
   - Reordered Embedded ARM64 JREs newest-to-oldest (`25 -> 21 -> 17 -> 8`) in `SettingsScreen.kt` & `JreManager.kt`, removed `(Pixel / Tensor ...)` UI labels in `SettingsScreen.kt` & `InstanceDetailScreen.kt`, and stripped all code comments across `AndroidMC-Source`.
11. **Universal In-World Keyboard Actions & Chat Fix (`1.0 – 26.4.1`)** (`81a00af`)
   - Fixed `GameSurfaceActivity.kt` (`emitTextToGame`, `GameImeInputView`, `handleGameKeyEvent`) so soft-keyboard input dispatches timed GLFW/SDL3 key presses (`45ms` hold) for all printable ASCII keys (`t`, `/`, `1`–`9`, `f`, `e`, `q`, `l`, etc.) when `isCursorGrabbed()` is true (in-world) without leaking stray `sendChar` events, and sends `sendChar` only when a GUI/text screen is open (`!isCursorGrabbed()`), plus added a one-tap `CHAT` HUD button that opens chat and brings up the soft keyboard.
   - Resolved fallback scancodes in `AndroidGlfw.cpp` (`amc_glfw_push_key`) and completed full punctuation/control key symmetry in `AndroidSdl3.cpp` (`SDL_GetKeyFromScancode`, `SDL_GetScancodeFromKey`, keyboard `which=1`).
12. **Touch Controls QoL Batch 1: Virtual Joystick & Hotbar Slot Tapping** (`cdedb88`)
   - Replaced the WASD buttons in `GameSurfaceActivity.kt` with an 8-way circular `VirtualJoystick` (`W/A/S/D` 45° cones, `0.20` deadzone, automatic key release on lift/dispose/menu open).
   - Added a transparent bottom-center 9-slot `HotbarTapStrip` scaled dynamically to Minecraft's GUI scale (`182×22` ratio), supporting both direct tap and horizontal slide-to-select across hotbar slots `1`–`9` (`1.0 – 26.4.1`).
13. **Touch Controls QoL Batch 2: Auto-Sprint, Sneak Toggle, Menu Helpers & Cutout Safe Padding** (`26139ce`)
   - Added joystick forward auto-sprint (`>86%` push holds `LEFT_CONTROL` for `1.7+` and triggers a double-tap `W` pulse for `1.0 – 1.6.4`, suppressed while sneaking, with emerald sprint indicator) and converted `SNK` into an auto-resetting toggle in `GameSurfaceActivity.kt`.
   - Added contextual `SHIFT` and `R-CLK` toggle pills (shown only while `!cursorGrabbed`) wired into menu tap & drag gestures for quick-moving stacks, splitting stacks, and 1-per-slot crafting drag across `1.0 – 26.4.1`.
   - Enabled `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` and applied horizontal `WindowInsets.displayCutout` + corner margins to all edge HUD clusters while keeping the game surface and `HotbarTapStrip` full-bleed centered.
14. **Menu ESC Button & F3 Clean Debug HUD** (`55cc069`)
   - Added an `ESC` button alongside `SHIFT | R-CLK` whenever a menu, inventory, chest, or container screen is open (`!cursorGrabbed && !showLogOverlay`) in `GameSurfaceActivity.kt`.
   - Added automatic F3 clean-HUD mode (`f3Visible` / `f3HudExpanded`): toggling `F3` collapses both top-left and top-right HUD bars completely off Minecraft's F3 debug columns into a minimal top-center `F3 | HUD` pill so every line of debug info is unobstructed.
15. **Touch Controls QoL Batch 3: Sensitivity/Opacity Sliders, OFF/PICK, Clean Gameplay Top Bar** (`ce92f98`)
   - Added **Camera Look Sensitivity** (`0.25x – 1.50x`) and **Controls Opacity** (`30% – 100%`) sliders in `SettingsScreen.kt`, persisted via `AndroidMcViewModel.kt` (`TouchSensitivity`, `HudOpacity`) and forwarded into `GameSurfaceActivity.kt`.
   - Added compact `OFF` (`GlfwKeys.F`) and `PICK` (middle-click) buttons above `ATK` / `USE` on the bottom-right HUD cluster.
   - Removed `Log` and `Copy` buttons from the top-right bar during gameplay (`!showLogOverlay`), leaving only `Hide Pad / Pad`, `KB`, and `Stop`.
16. **Launcher & World Management QoL Batch 4 (Plus Sensitivity Slider Cleanup)** (`62f65ab`)
   - Removed redundant Look Sensitivity slider from `SettingsScreen.kt` / `AndroidMcViewModel.kt` / `GameSurfaceActivity.kt` (retaining **HUD Controls Opacity** only, using Minecraft's built-in Mouse Sensitivity).
   - Added live instance storage size chips on `InstancesScreen.kt` cards, total storage breakdown (Instances / Libraries & Assets / JREs) in `SettingsScreen.kt`, and `ON_RESUME` auto-refresh in `AndroidMcApp.kt`.
   - Added **Worlds** tab (list saves, one-tap SAF `.zip` Export backup, `.zip` Import with `level.dat` auto-detection & safe deduplication, confirmed Delete) and **Packs** tab (vanilla `resourcepacks/` & legacy `texturepacks/` `.zip` import/remove, excluding `AndroidMC_Skin.zip`) to `InstanceDetailScreen.kt` and `AndroidMcViewModel.kt`.
17. **Gamepad Support, Screenshots Gallery & Keep Screen Awake (Batch 5)** (`875a484`)
   - Added full Bluetooth/USB-C controller support (`Xbox / PlayStation / Nintendo Switch` default layout) in `GameSurfaceActivity.kt`: Left Stick movement (`W/A/S/D`), Right Stick 60Hz curved camera look, A/Cross/B Jump (menu Left-Click), B/Circle/A Sneak/Dismount/Fly Down (menu Esc), X/Square/Y Inventory/Crafting (menu Right-Click), Y/Triangle/X Inventory (menu Shift-Click), LT/RT Use/Attack (analog + digital deduped), LB/RB Hotbar cycle (menu scroll), L3 Sprint (`LEFT_CONTROL` + `≤1.6.4` double-tap `W`), R3 Creative Fly Down, D-Pad Up/Down/Left/Right (`F5` / `Q` / `F` offhand / Chat), Menu/Options/+ Pause, View/Share/- Tab, visible virtual menu cursor reticle, auto-hiding touch controls while controller is active, and `FLAG_KEEP_SCREEN_ON`.
   - Added **Shots** tab in `InstanceDetailScreen.kt` and `MediaStore` Gallery export (`Pictures/AndroidMC`) + delete in `AndroidMcViewModel.kt`.
18. **Android Clipboard Bridge & Strict Controller Immersive Mode (Batch 6)** (`589cf7e`)
   - Wired native Android `ClipboardManager` callbacks through JNI (`NativeCore.kt`, `AndroidMcJni.cpp`) into both `AndroidGlfw.cpp` (`glfwGet/SetClipboardString`) and `AndroidSdl3.cpp` (`SDL_Get/Set/HasClipboardText`), plus added a one-tap `Paste` button next to `KB` in menus/text screens (`!cursorGrabbed`) across all versions `1.0 – 26.4.1`.
   - Hardened immersive fullscreen in `GameSurfaceActivity.kt`: disabled system bar contrast scrims, re-applied immersive hide post-attach and on controller activation, and added an `OnApplyWindowInsetsListener` auto-rehide timer (`1.5s`) so Android status/navigation bars never stay stuck during controller gameplay.
19. **Stable Release 1.0.0 & Cross-Version Performance Optimizations (Batch 7)**
   - Configured Android Game Mode & heap hints (`android:appCategory="game"`, `android:isGame="true"`, `android:largeHeap="true"`) in `AndroidManifest.xml` without adding a Material You icon.
   - Tuned universal HotSpot G1GC & LWJGL flags across all 4 JREs (`8/17/21/25`) in `LaunchBuilder.cpp`: universal `-Dorg.lwjgl.util.NoChecks=true`, `-Dorg.lwjgl.util.Debug=false`, `-XX:+DisableExplicitGC`, `-XX:+PerfDisableSharedMem`, adaptive `-XX:G1HeapRegionSize` (`4M`/`8M`), `-XX:G1MaxNewSizePercent=40`, `-XX:G1HeapWastePercent=5`, `-XX:G1MixedGCCountTarget=4`, `-XX:SurvivorRatio=32`, `-XX:MaxTenuringThreshold=1`, plus `LIBGL_SILENTSTUB=1` / `LIBGL_NOBANNER=1` for GL4ES.
   - Enabled persistent shader/pipeline caching on Android 16 scoped storage for both modern renderers: `MG_DIR_PATH` (`<dataRoot>/cache/mg`) for MobileGlues GLSL cache (`1.17 – 26.1.2`) and disk-backed `VkPipelineCache` (`<dataRoot>/cache/vulkan/powervr_pipeline.cache`) in `AndroidVulkanShim.cpp` (`26.3 – 26.4.1`) with automatic `VK_NULL_HANDLE` fallback and periodic atomic saves.
   - Eliminated per-frame locks and event churn: lock-free atomic fast paths in `AndroidVulkanShim.cpp` (`vkAcquireNextImageKHR`, `vkQueuePresentKHR`) and `AndroidSdl3.cpp` (`SDL_PollEvent`, `SDL_HasEvents`), consecutive cursor/motion event coalescing in `AndroidGlfw.cpp` and `AndroidSdl3.cpp`, and `-fno-math-errno -ffunction-sections -fdata-sections -Wl,--gc-sections` in `CMakeLists.txt`.
   - Cut runtime CPU & I/O overhead in `EmbeddedJreRuntime.cpp`, `AndroidMcJni.cpp`, `LaunchBuilder.cpp`, and `GameSurfaceActivity.kt`: stamped repeat JRE `chmod`, native jar extraction, and legacy asset materialization; boosted JVM render thread priority (`setpriority -4`); batched log disk flushes and detached JNI log callback automatically once gameplay begins; gated the 60Hz controller stick loop strictly on `controllerActiveState`; bumped OkHttp/AssetDownloader concurrency to 12 parallel workers.
   - Built R8-minified, resource-shrunk, symbol-stripped `arm64-v8a` Release APK (`versionCode=2`, `versionName=1.0.0`, `13.86 MB`, compatible signing key, verified `0x4000` ELF alignment on all compiled `.so`s and preserved JNI bridges in `proguard-rules.pro`).
   - Added a **Contributions** button at the bottom of `SettingsScreen.kt` opening a categorized credits & license dialog attributing all open-source projects, bundled libraries, and proprietary/official platform sources (Mojang Studios / Microsoft, Android SDK/NDK/Jetpack Compose, Vulkan/GPU drivers, MultiMC, PojavLauncher, EclipseJRE/OpenJDK, Caciocavallo, MobileGlues, GL4ES, LWJGL 3, GLFW/SDL3, OpenAL Soft, Shaderc/SPIRV-Tools, SPIRV-Cross, FreeType, JNA, XZ Embedded, zlib, Kotlin/Coroutines, and OkHttp).

## In Progress
- None

## Remaining Bugs
- None

## Last Build Error
None
