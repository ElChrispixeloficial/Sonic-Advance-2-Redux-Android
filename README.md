# Sonic Advance 2 Redux — Android

<div align="center">

**A native ARM64 Android adaptation of Sonic Advance 2 Redux**

[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)](#)
[![Architecture](https://img.shields.io/badge/Architecture-ARM64-blue)](#)
[![Engine](https://img.shields.io/badge/Native%20Engine-C%2FC%2B%2B-orange)](#)
[![Status](https://img.shields.io/badge/Status-Functional-success)](#)

Developed by **Chrispixel Development**

</div>

## 🎮 About the project

**Sonic Advance 2 Redux Android** is an independent community project that adapts [Sonic Advance 2 Redux](https://github.com/KillerBunny12/Sonic-Advance-2-Redux) to run natively on Android devices.

**We are the first functional project to make Sonic Advance 2 Redux work correctly on Android**: native ARM64 execution with functional menus, gameplay, audio and touch/gamepad controls, without a Game Boy Advance emulator, desktop compatibility layer or game-streaming service.

The project combines a native Android application with an adapted game engine and SDL2 platform integration.

## ✨ Highlights

- Native ARM64-v8a execution
- Android application integration
- SDL2 platform integration
- Touchscreen controls with an interactive layout editor (drag, pinch/resize, reset and save)
- Functional menus and gameplay
- Native audio support
- On-device builder with on-demand compiler pack download
- First functional Android port of Sonic Advance 2 Redux
- Tested on Android 15

## 📦 Official release

Download the latest APKs from the [Releases page](https://github.com/ElChrispixeloficial/Sonic-Advance-2-Redux-Android/releases/latest).

The lightweight **SA2 Redux Builder** APK does not include the compiler or the game. On first use it asks for all-files access and uses `/storage/emulated/0/Sonic compilation/` with `pack/`, `work/` and `output/` folders. It downloads the compilation pack from the release (or imports a local ZIP), copies the executable toolchain into internal app storage because external storage is `noexec`, then asks for your own **Sonic Advance 2 (USA)** ROM. It extracts the assets, builds and signs a playable APK, and saves both the APK and `juego.sar` in `output/`. When finished, it asks whether to keep or delete the compilation folder and launches the APK installer.

No ROM, compiled game or extracted game assets are included in the builder or in the pack. You must own and dump your own cartridge.

## 🏗️ Technical architecture

| Component | Technology |
|---|---|
| Game engine | Original C/C++ source |
| Platform integration | SDL2 |
| Native architecture | ARM64-v8a |
| Android build system | Gradle |
| Native build system | CMake |
| Native interface | JNI |

## 🔧 Building from source

### Requirements

- Android device with ARM64 support
- Android Studio or the Android SDK
- Android NDK
- CMake
- JDK 17 or newer
- A legally obtained copy of **Sonic Advance 2 (USA)**

### ROM and game data

The project does **not** distribute commercial ROMs or copyrighted game assets.

The user must provide their own compatible game data and add it through the application's supported setup process. No generated game files are included in this repository.

Exact build steps will be expanded in [`BUILDING.md`](BUILDING.md).

## 🐛 Development milestone

A significant AArch64 issue was identified in the `gMPlayTable` structure. Using `.align 8` produced 256-byte alignment instead of the intended 8-byte alignment, which caused an incorrect table stride and a crash during audio initialization.

The directive was corrected to `.align 3`, restoring the intended 24-byte entry spacing and allowing the native engine to proceed through initialization.

## 📱 Compatibility

- Successfully launched and tested on a **Nubia Neo 3 5G**
- Android 15 tested
- Other devices and Android versions are still under testing

## 🗺️ Roadmap

- [ ] Improve the touch interface
- [ ] Expand device compatibility testing
- [ ] Continue Android UI modernization
- [x] Prepare signed release builds
- [x] Add on-device APK builder
- [x] Add interactive touch control layout editor
- [x] Document the complete build process

## 📄 Credits

- **SAT-R / the original Sonic Advance 2 decompilation team** — for the base engine
- **Sonic Advance 2 Redux developers** — for the Redux project
- **SDL developers** — for the SDL platform library
- **Chrispixel Development** — for the Android ARM64 adaptation

## ⚖️ Legal notice

This is an independent, unofficial community project. It is not affiliated with, endorsed by or sponsored by SEGA or the original Sonic Advance 2 Redux developers.

**Sonic the Hedgehog**, **Sonic Advance 2** and all related characters and assets are trademarks and copyright of their respective owners.

The licensing of this repository and its components is described in [`THIRD_PARTY_LICENSES.md`](THIRD_PARTY_LICENSES.md). No commercial ROM or copyrighted game assets are distributed in this repository.

---

<div align="center">

**Built with native code, curiosity and a lot of debugging.**

</div>
