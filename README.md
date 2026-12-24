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

The goal is to run the original game engine on Android ARM64 without a Game Boy Advance emulator, desktop compatibility layer or game-streaming service.

The project combines a native Android application with an adapted game engine and SDL2 platform integration.

## ✨ Highlights

- Native ARM64-v8a execution
- Android application integration
- SDL2 platform integration
- Touchscreen controls
- Functional menus and gameplay
- Native audio support
- Tested on Android 15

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
- [ ] Prepare signed release builds
- [ ] Document the complete build process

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
