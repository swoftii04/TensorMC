PENDING MOJANG APPROVAL

# <img src="media/tensormc-icon.svg" width="36" height="36" alt="TensorMC icon" align="absmiddle" /> TensorMC

An Android (`arm64-v8a`) Minecraft: Java Edition launcher for versions `1.0 – 26.4.1` that's exclusive for Pixel Tensor devices.

> [!IMPORTANT]
> A Microsoft account is required to use TensorMC. TensorMC requires signing in directly with a Microsoft account that owns a valid copy of Minecraft: Java Edition. We do not condone, support, or enable piracy.

### Features

- Runs Minecraft `1.0 – 26.4.1` via embedded ARM64 JREs (`8`, `17`, `21`, `25`), LWJGL 2→3/GLFW bridge (`1.0 – 1.12.2`), Caciocavallo AWT bridge (`1.0 – 1.5.2`), 16 KB page-aligned GL4ES and MobileGlues, and Vulkan 1.4 / SDL3 (`26.1 – 26.4.1`).  
- Provides Microsoft OAuth sign-in (verifies Minecraft: Java Edition ownership directly with Xbox Live and Mojang services) plus optional offline profiles unlocked only after signing in, with `.png` (`64x64` / `64x32`) skin import, public Mojang API username skin fetch, Classic/Slim toggle, and version-matched resource/texture pack sync.  
- Provides touch controls: 8-way virtual joystick with auto-sprint, sneak toggle, 9-slot hotbar tap/slide strip, contextual `SHIFT` / `R-CLK` / `ESC` pills, F3 clean-HUD mode, and HUD opacity slider.  
- Supports Xbox, PlayStation, and Switch controllers.  
- Tracks instance storage sizes and runs reference-counted cleanup on delete.  
- Exports/imports worlds (`.zip`), imports/removes resource and texture packs (`.zip`), and exports screenshots to Gallery.

### Launcher Preview

Recorded on a Pixel 10 Pro XL (`TensorMC Test` build — skips Microsoft sign-in only in the internal pre-approval test build; release builds require a verified Microsoft account owning Minecraft: Java Edition before launching or adding offline profiles):

| First-time setup | Account & skin fetch | Controls & touch layout |
| :---: | :---: | :---: |
| <img src="media/01-first-time-setup.gif" width="250" alt="First-time setup and instance creation" /> | <img src="media/02-account-and-skin.gif" width="250" alt="Account creation and Mojang skin fetch" /> | <img src="media/03-navigation-and-controls.gif" width="250" alt="Instances, controller bindings, and draggable touch layout" /> |
| [Full 60 fps MP4 (18s)](media/01-first-time-setup.mp4) | [Full 60 fps MP4 (10s)](media/02-account-and-skin.mp4) | [Full 60 fps MP4 (14s)](media/03-navigation-and-controls.mp4) |

| Settings & 3D device preview | Welcome back splash |
| :---: | :---: |
| <img src="media/04-settings-and-3d-phone.gif" width="250" alt="Settings, Easter egg, and 3D Pixel device preview" /> | <img src="media/05-welcome-back-splash.gif" width="250" alt="Welcome back splash screen" /> |
| [Full 60 fps MP4 (21s)](media/04-settings-and-3d-phone.mp4) | [Full 60 fps MP4 (2s)](media/05-welcome-back-splash.mp4) |

### Gameplay Preview

<p align="center">
  <img src="media/gameplay-pixel10proxl.gif" width="760" alt="Pixel 10 Pro XL gameplay clip at Display Hz (120)" /><br />
  <a href="media/gameplay-pixel10proxl.mp4">Full 60 fps MP4 (28s, 1280×576)</a>
</p>

> This gameplay was captured directly on a Pixel 10 Pro XL. It was running at Display Hz (120) and at 100% screen resolution. Ram was set to 4096 MB.
>
> Default in-game settings are used (see screenshots):

| Display | Quality & Performance | Quality & Preferences |
| :---: | :---: | :---: |
| <img src="media/gameplay-settings-1.jpg" width="260" alt="Video Settings: Display" /> | <img src="media/gameplay-settings-2.jpg" width="260" alt="Video Settings: Quality & Performance" /> | <img src="media/gameplay-settings-3.jpg" width="260" alt="Video Settings: Quality & Preferences" /> |

### Performance

- Builds R8-minified, resource-shrunk, 16 KB ELF-aligned `arm64-v8a` release APK.  
- Uses tuned G1GC flags, persistent MobileGlues GLSL and Vulkan `VkPipelineCache` caching, and lock-free event paths.

## Repository Layout

| Path | Description |
| :---- | :---- |
| `source/` | Android Gradle project (`AndroidMC-Source`, excludes build artifacts and local secrets) |
| `ports/` | Patches and notes for modified upstream dependencies (`MobileGlues`, `gl4es`) |
| `media/` | Trimmed launcher & gameplay preview GIFs, `60 fps` MP4 clips, and settings screenshots |
| `build/` | Pre-built application binaries |

## Building from Source

1. Open `source/` in Android Studio or run Gradle from the command line.  
2. Set the Android SDK path in `local.properties` with NDK 27+ and `arm64-v8a`.  
3. Provide a signing keystore for release builds; do not commit `*.jks`, `*.keystore`, or `keystore.properties`.  
4. Build:

```sh
cd source
./gradlew assembleRelease
```

> Release builds are signed separately (`TensorMC-Keystore/` is excluded from this repository). Provide your own signing keystore to distribute builds compiled from source.

## Credits

MultiMC, PojavLauncher, EclipseJRE/OpenJDK, Caciocavallo, MobileGlues (LGPL-2.1), GL4ES (MIT), LWJGL 3, GLFW, SDL3, OpenAL Soft, Shaderc/SPIRV-Tools, SPIRV-Cross, FreeType, JNA, XZ Embedded, zlib, Kotlin/Coroutines, OkHttp.

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.

Minecraft is a trademark of Mojang AB and Microsoft Corporation.
