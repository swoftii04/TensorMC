## TensorMC v1.0.0-rc1

> [!IMPORTANT]
> A Microsoft account is required to use TensorMC. TensorMC requires signing in directly with a Microsoft account that owns a valid copy of Minecraft: Java Edition. We do not condone, support, or enable piracy.

### Features

- Adds Microsoft OAuth device-code sign-in with Xbox Live, XSTS, and Mojang entitlement verification (`com.tensormc.release`). Offline profiles can only be added after signing in with a verified Microsoft account, and game launch is gated natively in C++.
- Adds embedded ARM64 JREs (`8`, `17`, `21`, `25`), LWJGL 2→3 bridge, Caciocavallo AWT bridge, 16 KB page-aligned GL4ES and MobileGlues, and SDL3 / Vulkan 1.4 shim for Minecraft `1.0 – 26.4.1`.
- Adds first-time setup flow, `Welcome back` startup splash, Pixel-categorized Settings with device-matched RAM defaults, custom instances folder picker, and 3D voxel Pixel device previews (Pixel 6–11, Fold, and Tablet).
- Adds skin changer with `.png` (`64x64` / `64x32`) import, public Mojang API username skin fetch, Classic/Slim toggle, and version-matched skin pack sync.
- Adds controller remapping (Xbox, PlayStation, Switch), draggable/resizable touch layout editor, `Display Hz` / `60 FPS` / `Uncapped` frame pacing, and mouse scroll support.
- Adds world `.zip` export/import, resource and texture pack import/remove, Gallery screenshot export, and reference-counted storage cleanup.

### Performance

- Builds R8-minified, resource-shrunk, symbol-stripped `arm64-v8a` APK (`~14.5 MB`) with 16 KB ELF alignment.
- Configures G1GC flags, ADPF performance hints, Game Mode support, and persistent GLSL / Vulkan pipeline caching.

### Requirements

- Android 10 (API 29) or newer
- `arm64-v8a` (64-bit ARM) — tuned for Google Pixel Tensor devices

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
