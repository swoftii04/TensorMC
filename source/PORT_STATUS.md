# AndroidMC Port Status

### Features

- Adds download Stop button, searchable version picker, and internal resolution scaling (`7c57db2`).  
- Adds multi-JRE (`8`/`17`/`21`/`25`), 16 KB GL4ES, and LWJGL `3.3.3` alignment (`e5c30e9`, `55f2072`).  
- Adds LWJGL 2→3/GLFW bridge (`lwjgl-lwjglx.jar`, Java-8 dual-API `lwjgl`/`lwjgl-opengl`/`lwjgl-openal`/`lwjgl-glfw`) and millisecond LWJGL 2 timer mode in `AndroidGlfw.cpp` for `MC 1.0 – 1.12.2` on JRE 8 \+ 16 KB GL4ES.  
- Adds Java 8 Caciocavallo AWT bridge (`cacio-shared.jar`, `cacio-androidnw.jar`, `ResConfHack.jar`), 16 KB-aligned `libpojavexec_awt.so` (`AndroidAwtBridge.cpp`), and 16 KB-aligned `libawt_xawt.so` (`AndroidAwtXawt.cpp`, bootstrap-loaded for `java.awt.Component.initIDs` and AWT peer stubs) for `MC 1.0 – 1.5.2`.  
- Adds `virtual` (`1.6.x`) and `map_to_resources` (`1.0 – 1.5.2`) legacy asset materialization in `AssetDownloader.kt` and `${game_assets}` resolution in `LaunchBuilder.cpp`.  
- Adds 16 KB-aligned `libSDL3.so` (`AndroidSdl3.cpp`, 391 LWJGL `3.4.3` SDL3 symbols) with OpenGL/EGL (`MobileGlues`) and Vulkan 1.4 (`VK_KHR_android_surface`), `libspirv_tools_shim.so` (`AndroidSpirvToolsShim.cpp`, 55/55 `SPV` symbols), and `libvulkan_shim.so` (`AndroidVulkanShim.cpp`, landscape `IDENTITY` preTransform, `VK_SUBOPTIMAL_KHR` suppression, mutex-serialized PowerVR pipeline compilation with shared `VkPipelineCache`) for `MC 26.1 – 26.4.1`.  
- Adds Console Crash copy button, stripped `arm64-v8a` LWJGL 3.4, `libshaderc.so`, `libspirv-cross.so`, and Java 25 JVM flag forwarding for `MC 26.1 – 26.4.1`.  
- Adds focusable `GameImeInputView` with custom `InputConnection` (`commitText`, `setComposingText`, `deleteSurroundingText`, `performEditorAction`) and expanded key/modifier mapping in `GameSurfaceActivity.kt`.  
- Adds skin changer (`SkinManager.kt`, `AccountsScreen.kt`, `AccountStore.cpp`, `NativeCore.kt`) with 2D preview, `.png` import (`64x64`/`64x32`), public Mojang API username fetch, Classic/Slim toggle, reset, and version-matched skin pack sync (`1.0 – 26.4.1`) (`382e4d7`).  
- Adds reference-counted storage pruning on `deleteInstance` in `AndroidMcViewModel.kt` (instance folders, extracted natives, unreferenced libraries, asset indexes/objects/virtual dirs, unused version metadata, import caches; reports freed MB) (`382e4d7`).  
- Changes embedded ARM64 JRE order to `25 -> 21 -> 17 -> 8` in `SettingsScreen.kt` and `JreManager.kt`, removes `(Pixel / Tensor ...)` UI labels in `SettingsScreen.kt` and `InstanceDetailScreen.kt`, and strips code comments in `AndroidMC-Source` (`382e4d7`).  
- Adds `CHAT` HUD button in `GameSurfaceActivity.kt` to open chat and show soft keyboard (`81a00af`).  
- Replaces WASD buttons with 8-way circular `VirtualJoystick` (`W/A/S/D` 45° cones, `0.20` deadzone, auto-release on lift/dispose/menu open) in `GameSurfaceActivity.kt` (`cdedb88`).  
- Adds 9-slot bottom-center `HotbarTapStrip` scaled to Minecraft GUI scale (`182×22` ratio) with tap and slide selection (`1.0 – 26.4.1`) (`cdedb88`).  
- Adds joystick forward auto-sprint (`>86%` push holds `LEFT_CONTROL` on `1.7+`, double-tap `W` on `1.0 – 1.6.4`, suppressed while sneaking, emerald indicator) and converts `SNK` to auto-resetting toggle in `GameSurfaceActivity.kt` (`26139ce`).  
- Adds contextual `SHIFT` and `R-CLK` toggle pills while `!cursorGrabbed` for menu quick-move, stack splitting, and 1-per-slot crafting drag across `1.0 – 26.4.1` (`26139ce`).  
- Enables `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` and applies horizontal `WindowInsets.displayCutout` and corner margins to edge HUD clusters (`26139ce`).  
- Adds `ESC` button alongside `SHIFT | R-CLK` while `!cursorGrabbed && !showLogOverlay` and F3 clean-HUD mode (`f3Visible` / `f3HudExpanded`) collapsing top HUD bars into a top-center `F3 | HUD` pill (`55cc069`).  
- Adds Camera Look Sensitivity (`0.25x – 1.50x`) and Controls Opacity (`30% – 100%`) sliders in `SettingsScreen.kt` (`TouchSensitivity`, `HudOpacity`) forwarded to `GameSurfaceActivity.kt` (`ce92f98`).  
- Adds `OFF` (`GlfwKeys.F`) and `PICK` (middle-click) buttons above `ATK` / `USE` and removes `Log` and `Copy` from the gameplay top-right bar (`!showLogOverlay`), leaving `Hide Pad / Pad`, `KB`, and `Stop` (`ce92f98`).  
- Removes Look Sensitivity slider from `SettingsScreen.kt`, `AndroidMcViewModel.kt`, and `GameSurfaceActivity.kt`, retaining HUD Controls Opacity only (`62f65ab`).  
- Adds instance storage size chips on `InstancesScreen.kt`, storage breakdown (`Instances` / `Libraries & Assets` / `JREs`) in `SettingsScreen.kt`, and `ON_RESUME` auto-refresh in `AndroidMcApp.kt` (`62f65ab`).  
- Adds `Worlds` tab (list, SAF `.zip` export, `.zip` import with `level.dat` detection and deduplication, confirmed delete) and `Packs` tab (`resourcepacks/` and `texturepacks/` `.zip` import/remove, excluding `AndroidMC_Skin.zip`) in `InstanceDetailScreen.kt` and `AndroidMcViewModel.kt` (`62f65ab`).  
- Adds Bluetooth/USB-C controller support (Xbox/PlayStation/Switch layout) in `GameSurfaceActivity.kt`: Left Stick `W/A/S/D`, Right Stick 60Hz curved look, A/Cross/B Jump (menu Left-Click), B/Circle/A Sneak/Dismount/Fly Down (menu Esc), X/Square/Y Inventory/Crafting (menu Right-Click), Y/Triangle/X Inventory (menu Shift-Click), LT/RT Use/Attack (analog+digital deduped), LB/RB Hotbar cycle (menu scroll), L3 Sprint (`LEFT_CONTROL` \+ `≤1.6.4` double-tap `W`), R3 Creative Fly Down, D-Pad `F5`/`Q`/`F`/Chat, Menu/Options/+ Pause, View/Share/- Tab, virtual menu cursor, touch auto-hide, and `FLAG_KEEP_SCREEN_ON` (`875a484`).  
- Adds `Shots` tab in `InstanceDetailScreen.kt` with `MediaStore` Gallery export (`Pictures/AndroidMC`) and delete in `AndroidMcViewModel.kt` (`875a484`).  
- Adds `ClipboardManager` JNI bridge (`NativeCore.kt`, `AndroidMcJni.cpp`) to `AndroidGlfw.cpp` (`glfwGet/SetClipboardString`) and `AndroidSdl3.cpp` (`SDL_Get/Set/HasClipboardText`), plus `Paste` button next to `KB` while `!cursorGrabbed` (`1.0 – 26.4.1`) (`589cf7e`).  
- Adds `Contributions` button in `SettingsScreen.kt` opening credits and license dialog (Mojang Studios / Microsoft, Android SDK/NDK/Jetpack Compose, Vulkan/GPU drivers, MultiMC, PojavLauncher, EclipseJRE/OpenJDK, Caciocavallo, MobileGlues, GL4ES, LWJGL 3, GLFW/SDL3, OpenAL Soft, Shaderc/SPIRV-Tools, SPIRV-Cross, FreeType, JNA, XZ Embedded, zlib, Kotlin/Coroutines, OkHttp).

### Fixes

- Fixes app switching breaking display/rendering (`ef5122f`).  
- Fixes memory limits not applying in-game (`dcca920`).  
- Fixes installing multiple instances failing (`a5b5cd5`).  
- Fixes menu scrolling (`bcec2c9`).  
- Fixes exit `FORTIFY: pthread_mutex_lock called on a destroyed mutex` via immortal `NativeState` and `GlfwGlobal` singletons and GL4ES teardown.  
- Fixes `1.16.5` JNA mismatch warning via `jna.nosys=true` on JRE 8 and removes `DebugLoader=true`.  
- Fixes `HeadlessException` and `UnsatisfiedLinkError` on `MC 1.0 – 1.5.2` via Caciocavallo AWT bridge and `libawt_xawt.so`.  
- Fixes missing typed characters on `1.13 – 1.20.4` (`1.16.5`, `1.20.4`) by dispatching `glfwSetCharModsCallback` (`win->charModsCb`) alongside `charCb` in `AndroidGlfw.cpp`.  
- Fixes GBoard soft-keyboard typing across all versions via `GameImeInputView`.  
- Fixes misaligned/dead menu touches on `1.12.2` by passing scaled surface dimensions (`--width`/`--height`, Cacio `AWTSTUB`) through `NativeCore` \-\> `LaunchBuilder`, adding a post-splash LWJGL 2 resize resend guard in `AndroidGlfw.cpp`, and expanding `showLogOverlay` auto-hide markers (`1.0 – 1.12.2`).  
- Fixes `MC 26.1.2` launch by exporting `glfwGetWindowTitle`, `GLFWNativeEGL`, and preedit callbacks in `AndroidGlfw.cpp` (`118/118` required, `7/7` optional).  
- Fixes `MC 1.12.2` `Timer.updateTimer()` negative tick lockup by resolving `ANDROIDMC_LWJGL2` millisecond timer lazily on first `glfwGetTimerValue()` using monotonic elapsed time since process start without resetting `startTime` in `glfwInit()`.  
- Fixes in-world soft-keyboard input (`1.0 – 26.4.1`) in `GameSurfaceActivity.kt` (`emitTextToGame`, `GameImeInputView`, `handleGameKeyEvent`) to dispatch `45ms` timed GLFW/SDL3 key presses for printable ASCII (`t`, `/`, `1`–`9`, `f`, `e`, `q`, `l`, etc.) when `isCursorGrabbed()` is true and `sendChar` only when `!isCursorGrabbed()` (`81a00af`).  
- Fixes fallback scancodes in `AndroidGlfw.cpp` (`amc_glfw_push_key`) and punctuation/control key symmetry in `AndroidSdl3.cpp` (`SDL_GetKeyFromScancode`, `SDL_GetScancodeFromKey`, keyboard `which=1`) (`81a00af`).  
- Fixes immersive fullscreen bar persistence in `GameSurfaceActivity.kt` by disabling system bar contrast scrims, re-applying immersive hide post-attach and on controller activation, and adding a `1.5s` `OnApplyWindowInsetsListener` auto-rehide timer (`589cf7e`).

### Performance

- Makes `glfwPollEvents()` lock-free on idle frames via `std::atomic<bool> hasPendingEvents` and atomic `activeWindow`.  
- Tunes HotSpot G1GC for Tensor ARM64 (`ParallelRefProcEnabled`, `MaxGCPauseMillis=35`, `G1NewSizePercent=20`, `G1ReservePercent=15`, `InitiatingHeapOccupancyPercent=25`).  
- Adds size-first library verification in `AssetDownloader` for repeat launches.  
- Replaces `material-icons-extended` with `AppIcons.kt` vector paths (`material-icons-core` only), reducing debug APK from `101.1 MB` to `28.1 MB` (-72%).  
- Sets `android:appCategory="game"`, `android:isGame="true"`, and `android:largeHeap="true"` in `AndroidManifest.xml` (no Material You icon).  
- Tunes G1GC and LWJGL flags across JREs `8`/`17`/`21`/`25` in `LaunchBuilder.cpp`: `-Dorg.lwjgl.util.NoChecks=true`, `-Dorg.lwjgl.util.Debug=false`, `-XX:+DisableExplicitGC`, `-XX:+PerfDisableSharedMem`, adaptive `-XX:G1HeapRegionSize` (`4M`/`8M`), `-XX:G1MaxNewSizePercent=40`, `-XX:G1HeapWastePercent=5`, `-XX:G1MixedGCCountTarget=4`, `-XX:SurvivorRatio=32`, `-XX:MaxTenuringThreshold=1`, plus `LIBGL_SILENTSTUB=1` and `LIBGL_NOBANNER=1` for GL4ES.  
- Adds persistent shader/pipeline caching on Android 16 scoped storage: `MG_DIR_PATH` (`<dataRoot>/cache/mg`) for MobileGlues GLSL cache (`1.17 – 26.1.2`) and `<dataRoot>/cache/vulkan/powervr_pipeline.cache` in `AndroidVulkanShim.cpp` (`26.3 – 26.4.1`) with `VK_NULL_HANDLE` fallback and periodic atomic saves.  
- Adds lock-free atomic fast paths in `AndroidVulkanShim.cpp` (`vkAcquireNextImageKHR`, `vkQueuePresentKHR`) and `AndroidSdl3.cpp` (`SDL_PollEvent`, `SDL_HasEvents`), coalesces consecutive cursor/motion events in `AndroidGlfw.cpp` and `AndroidSdl3.cpp`, and adds `-fno-math-errno -ffunction-sections -fdata-sections -Wl,--gc-sections` in `CMakeLists.txt`.  
- Stamps repeat JRE `chmod`, native jar extraction, and legacy asset materialization; sets JVM render thread `setpriority -4`; batches log disk flushes and detaches JNI log callback once gameplay starts; gates 60Hz controller stick loop on `controllerActiveState`; increases OkHttp/`AssetDownloader` concurrency to 12 workers.  
- Builds R8-minified, resource-shrunk, symbol-stripped `arm64-v8a` release APK (`versionCode=2`, `versionName=1.0.0`, `13.86 MB`, `0x4000` ELF alignment, JNI bridges preserved in `proguard-rules.pro`).

### Dependencies

- Compiles 16 KB-aligned (`0x4000`) `libfreetype.so` (`2.13.3`) with NDK 27 and updates `libmobileglues.so` to `V2.0.1.1`.