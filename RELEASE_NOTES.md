## TensorMC v1.0.0

### Features

- Adds embedded ARM64 JREs (`8`, `17`, `21`, `25`), LWJGL 2→3 bridge, Caciocavallo AWT bridge, 16 KB page-aligned GL4ES and MobileGlues, and SDL3 / Vulkan 1.4 shim for Minecraft `1.0 – 26.4.1`.  
- Adds offline profiles with skin changer: `.png` (`64x64` / `64x32`) import, public Mojang API username skin fetch, Classic/Slim toggle, and version-matched skin pack sync.  
- Adds touch controls: 8-way virtual joystick with auto-sprint, sneak toggle, 9-slot hotbar tap/slide strip, contextual `SHIFT` / `R-CLK` / `ESC` pills, F3 clean-HUD mode, HUD opacity slider, and clipboard paste bridge.  
- Adds Xbox, PlayStation, and Switch controller support.  
- Adds world `.zip` export/import, resource and texture pack import/remove, Gallery screenshot export, and reference-counted storage cleanup.

### Performance

- Builds R8-minified, resource-shrunk, symbol-stripped `arm64-v8a` APK (`~14.5 MB`) with 16 KB ELF alignment.  
- Configures G1GC flags and persistent GLSL / Vulkan pipeline caching.

### Requirements

- Android 10 (API 29\) or newer  
- `arm64-v8a` (64-bit ARM)

&nbsp;