# Building for Android

## Requirements

- ARM64 Android device
- JDK 17
- Android SDK 34
- CMake 3.22.1
- Android NDK `26.3.11579264`
- A legally obtained **Sonic Advance 2 (USA)** cartridge dump

For a Linux build environment, install GCC, G++, Make, Curl, SHA-1 utilities and Unzip.

## Prepare the source

Run the preparation script with the ROM you dumped from your own cartridge:

```bash
sh android/preparar.sh /path/to/your-rom.gba
```

The script verifies that the ROM SHA-1 is
`7bcd6a07af7c894746fa28073fe0c0e34408022d`, downloads SDL2 2.30.3,
builds the required extraction tools and prepares the game data.

## Build the APK

```bash
cd android
./gradlew assembleDebug
```

If Gradle Wrapper is unavailable in your environment, Gradle 8.9 can be used:

```bash
cd android
gradle assembleDebug
```

The debug APK is generated at:

```text
android/app/build/outputs/apk/debug/app-debug.apk
```

## On-device builder

The `android/builder` module produces the lightweight builder APK. It does not
embed the compiler, the game or the ROM. Build it with:

```bash
cd android
gradle :builder:assembleRelease
```

By default it downloads the compiler pack from the `v1.0.0` GitHub release.
For development or local hosting, override the URL and SHA-256 at build time:

```bash
gradle :builder:assembleDebug \
  -Psa2PackUrl=https://example.com/sa2-builder-pack-arm64.zip \
  -Psa2PackSha256=<sha256>
```

The pack layout is:

```text
toolchain/ tools/ libs/ source/
player-template.apk signing.properties signing.p12
```

The pack contains no ROM, no `libmain.so` and no `juego.sar`; the builder
extracts the game assets from the user's own ROM.

## Important

- Do not publish the ROM or extracted commercial game assets.
- Do not publish signing keys or `android/local.properties`.
- The project targets `arm64-v8a` and has a minimum Android SDK of 24.
