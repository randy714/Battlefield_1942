<p align="center">
  <img src="logo.png" width="160" alt="Battlefield 1942 Launcher (B42) Logo" />
</p>

<h1 align="center">Battlefield 1942 Launcher (B42)</h1>

<p align="center">
  <b>A standalone Android launcher powered by Wine &amp; Box86/Box64 to run <i>Battlefield 1942</i> with a custom UI, automated Linux setup, low-end memory optimization, and multiplayer master server support.</b>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Platform Android" />
  <img src="https://img.shields.io/badge/Engine-Wine%20%2B%20Box86%2FBox64-red?style=for-the-badge" alt="Engine" />
  <img src="https://img.shields.io/badge/Renderer-OpenGL%20%7C%20Vulkan-blue?style=for-the-badge" alt="Renderer" />
  <img src="https://img.shields.io/badge/Build-GitHub%20Actions-2088FF?style=for-the-badge&logo=github-actions&logoColor=white" alt="Build" />
</p>

---

## Table of Contents

- [Overview](#overview)
- [Key Features](#key-features)
- [System Requirements](#system-requirements)
- [Installation & First-Time Setup](#installation--first-time-setup)
- [Game Folder Structure](#game-folder-structure)
- [Performance & Renderer Optimization](#performance--renderer-optimization)
- [Multiplayer & Master Server Fix](#multiplayer--master-server-fix)
- [Building the APK](#building-the-apk)
- [Troubleshooting](#troubleshooting)
- [Disclaimer & License](#disclaimer--license)
- [Credits & Third-Party Projects](#credits--third-party-projects)

---

## Overview

**Battlefield 1942 Launcher (B42)** is a heavily customized Android fork based on [Winlator](https://github.com/brunodev85/winlator) designed specifically for **Battlefield 1942**. Instead of forcing users to navigate the generic Winlator desktop, configure containers manually, or tweak environment variables by hand, B42 replaces the main UI with a dedicated launcher (`DeckLauncherActivity`) that automates everything from storage permissions to launching the game directly into fullscreen (`XServerDisplayActivity`).

> **Note:** This repository only provides the **launcher APK source code and optimization configs**. You must provide your own legally owned copy of **Battlefield 1942** game files.

---

## Key Features

- **Custom Standalone UI (`DeckLauncherActivity`)**
  - Completely hides the default Winlator `MainActivity` (`android:exported="false"`).
  - Dedicated landscape launcher interface featuring custom B42 branding (Android soldier helmet icon).
  - Frees WebView RAM (`finish()`) immediately upon launching the game to maximize available memory for Box64 & Wine.
- **Automated First-Run Setup**
  - Requests **All Files Access** (`MANAGE_EXTERNAL_STORAGE`) on first launch (Android 11+).
  - Automatically handles Linux rootfs extraction (`rootfs`, `pulseaudio`, `container_pattern`) directly inside the launcher UI.
  - Creates and configures **Container #1** automatically in the background without opening Winlator's menu.
- **Automatic Game Folder Detection & Drive Mapping**
  - Automatically creates and scans `/storage/emulated/0/BF1942/`.
  - Maps Android internal storage root to Wine drive **`D:\`** and `Downloads` to **`E:\`**, so the game executable is always detected at `D:\BF1942\BF1942.exe`.
- **Native Fullscreen + Low Graphics Preset**
  - Keeps sharp fullscreen resolution (`1280×720` default) instead of downscaling the display.
  - Boosts FPS by lowering shadows, lightmaps, effects, view distance, LOD radius, environment mapping, and detail textures via `Settings/VideoDefault.con`.
- **`Lowerd-RAM` Mode for Low-End Devices**
  - Built specifically for **2GB+ RAM** Android devices (such as MediaTek Helio A22/P22 and entry-level Snapdragon).
  - Applies aggressive memory-saving tweaks (`MALLOC_TRIM_THRESHOLD_`, `MALLOC_MMAP_THRESHOLD_`, `WINE_LARGE_ADDRESS_AWARE=0`, `MESA_GLSL_CACHE_MAX_SIZE=64M`, `DXVK_STATE_CACHE=0`).
- **Dual Renderer Support (OpenGL & Vulkan)**
  - **OpenGL (`VirGL` + `WineD3D`)** — Recommended for MediaTek, Mali, and PowerVR GPUs.
  - **Vulkan (`Turnip` + `DXVK`)** — Recommended for Qualcomm Snapdragon / Adreno GPUs.
- **Multiplayer Master Server Fix**
  - Enables `directplay=1` inside the Wine container.
  - Automatically patches `imagefs/etc/hosts` to redirect legacy GameSpy domains to community master servers (**OpenSpy / bflist**).
  - Includes `CHANGE_WIFI_MULTICAST_STATE` and `usesCleartextTraffic="true"` in `AndroidManifest.xml` for server browser compatibility.

---

## System Requirements

| Component | Minimum (Low-End Target) | Recommended |
| :--- | :--- | :--- |
| **OS** | Android 8.0 (API 26) | Android 11.0+ (API 30+) |
| **RAM** | 2 GB (with `Lowerd-RAM` enabled) | 4 GB or higher |
| **Processor** | Quad-core ARM64 (e.g., Helio A22/P22) | Snapdragon 6xx / 7xx / 8xx |
| **GPU / Renderer** | Mali / PowerVR (`OpenGL / VirGL`) | Adreno (`Vulkan / Turnip + DXVK`) |
| **Storage** | ~2.5 GB free space | 4 GB+ free space |

---

## Installation & First-Time Setup

1. Download the latest **APK** from the **Actions** tab (artifact: `BF1942-Winlator-Deck-APK`).
2. Install the APK on your Android device (enable *Install from unknown sources* if prompted).
3. Launch **B42 Launcher** and grant **All Files Access** (`MANAGE_EXTERNAL_STORAGE`) when prompted.
4. Wait for the **Linux extraction** and **Container #1** setup progress bar to reach **100%** directly on the main screen.
5. Copy your **Battlefield 1942** game files into:
   ```text
   /storage/emulated/0/BF1942/
   ```
6. Open the **Engine Box64** tab inside the launcher to choose your renderer (**OpenGL** or **Vulkan**), preset, and **Lowerd-RAM** options.
7. Tap **MAIN SEKARANG** (Play) to launch **Battlefield 1942** directly into fullscreen.

---

## Game Folder Structure

Make sure your `/storage/emulated/0/BF1942/` directory contains the core files below so the launcher scanner can verify and boot the game properly:

```text
/storage/emulated/0/BF1942/
├── BF1942.exe
├── BF1942.ico
├── Mods/
│   └── bf1942/
│       ├── init.con
│       └── Archives/
│           ├── standardMesh.rfa
│           └── texture.rfa
├── Settings/
│   ├── VideoDefault.con   (auto-managed by launcher)
│   └── Network.con        (auto-generated by launcher)
└── Screenshots/
```

---

## Performance & Renderer Optimization

### 1. OpenGL Profile (`VirGL` + `WineD3D`) — MediaTek / Mali / PowerVR
```env
BOX64_DYNAREC_FASTMATH=1
BOX64_DYNAREC_SAFEFLAGS=0
BOX64_DYNAREC_BIGBLOCK=2
BOX64_DYNAREC_STRONGMEM=0
MESA_GL_VERSION_OVERRIDE=3.3COMPAT
MESA_EXTENSION_MAX_YEAR=2003
MESA_NO_ERROR=1
MESA_SHADER_CACHE_DISABLE=false
LIBGL_ALWAYS_SOFTWARE=0
GALLIUM_THREAD=1
vblank_mode=0
WINEESYNC=0
WINEDEBUG=-all
PULSE_LATENCY_MSEC=90
```

### 2. Vulkan Profile (`Turnip` + `DXVK`) — Snapdragon / Adreno
```env
BOX64_DYNAREC_FASTMATH=1
BOX64_DYNAREC_SAFEFLAGS=0
BOX64_DYNAREC_BIGBLOCK=2
BOX64_DYNAREC_STRONGMEM=0
DXVK_ASYNC=1
DXVK_LOG_LEVEL=none
DXVK_HUD=0
ZINK_DESCRIPTORS=lazy
ZINK_DEBUG=compact
MESA_SHADER_CACHE_DISABLE=false
TU_DEBUG=noconform
vblank_mode=0
WINEESYNC=0
WINEDEBUG=-all
PULSE_LATENCY_MSEC=60
```

### 3. `Lowerd-RAM` Add-on (for 2GB+ RAM Devices)
```env
BOX64_DYNAREC_FASTROUND=1
BOX64_DYNAREC_CALLRET=1
MALLOC_TRIM_THRESHOLD_=65536
MALLOC_MMAP_THRESHOLD_=65536
WINE_LARGE_ADDRESS_AWARE=0
MESA_GLSL_CACHE_MAX_SIZE=64M
DXVK_STATE_CACHE=0
```

### 4. In-Game Tips for Low-End Devices
- When playing **Singleplayer / Co-op**, lower the **bot count to 8–12 bots** to prevent CPU bottlenecks.
- Keep **Shadows**, **Lightmaps**, and **Effects** set to Low/Off inside `VideoDefault.con`.
- Close background apps before launching so Wine + Box64 have maximum free RAM.

---

## Multiplayer & Master Server Fix

Because the original **GameSpy** master servers were shut down, the launcher automatically appends community master server redirection entries to `imagefs/etc/hosts` and sets `directplay=1` inside the Wine container:

```text
157.90.159.136 master.gamespy.com
157.90.159.136 ms5.gamespy.com
157.90.159.136 bfield1942.ms5.gamespy.com
157.90.159.136 bfield1942.available.gamespy.com
157.90.159.136 bfield1942.master.gamespy.com
157.90.159.136 bfield1942.natneg1.gamespy.com
157.90.159.136 bfield1942.natneg2.gamespy.com
```

Default port configuration (`Settings/Network.con`):
```con
game.setServerPort 14567
game.setConnectionType 4
```

---

## Building the APK

This repository uses **GitHub Actions** (`.github/workflows/build-apk.yml`) to build the debug APK automatically on every push to `main` or `master` (or manually via `workflow_dispatch`).

1. Open the **Actions** tab on GitHub.
2. Select **Build BF1942 Winlator APK**.
3. Wait for the `build` job to finish (green checkmark).
4. Download the compiled APK from the **Artifacts** section (`BF1942-Winlator-Deck-APK`).

---

## Troubleshooting

- **Game executable not found:** Verify that `BF1942.exe` is placed directly inside `/storage/emulated/0/BF1942/` (not inside an extra nested subfolder).
- **Audio crackling on low-end CPUs:** Increase `PULSE_LATENCY_MSEC` to `90`–`120` in the launcher audio settings.
- **Black screen or crash on MediaTek/Mali GPUs:** Switch renderer to **OpenGL (`VirGL` + `WineD3D`)** instead of Vulkan.
- **Server list not loading:** Ensure you have an active internet connection and that **All Files Access** was granted so the launcher could apply the `etc/hosts` master server patch.
- **Build fails with `cannot find symbol: ImageFsInstaller`:** Use the reflection-based `DeckLauncherActivity.java` from the latest clean patch so it stays compatible with this fork's internal package structure.

---

## Disclaimer & License

- **Battlefield 1942** is a trademark of **Electronic Arts (EA) / DICE**. This project is an unofficial community launcher and is not affiliated with or endorsed by EA or DICE.
- No copyrighted game assets are distributed in this repository.
- See the [LICENSE](LICENSE) file for the open-source license governing this repository.

---

## Credits & Third-Party Projects

This project is made possible by the following open-source projects and communities:

- [Winlator](https://github.com/brunodev85/winlator) by brunodev85
- [Wine](https://www.winehq.org/)
- [Box86 / Box64](https://github.com/ptitSeb/box64) by ptitSeb
- [Mesa (Turnip / Zink / VirGL)](https://mesa3d.org/)
- [DXVK](https://github.com/doitsujin/dxvk)
- [VKD3D](https://gitlab.winehq.org/wine/vkd3d)
- [CNC DDraw](https://github.com/FunkyFr3sh/cnc-ddraw)
- **OpenSpy / bflist** community for keeping Battlefield 1942 multiplayer alive
