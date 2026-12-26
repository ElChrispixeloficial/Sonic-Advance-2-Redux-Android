# SA2 Redux en Android (arm64)

Estado: **primer proyecto funcional en hacer que Sonic Advance 2 Redux funcione correctamente en Android** (menús, jugabilidad, audio y controles táctiles en ARM64 nativo, sin emulador ni capa de compatibilidad). Verificado en Android 15 (Nubia Neo 3 5G); `gradle assembleDebug` genera `app-debug.apk` con `libmain.so` + `libSDL2.so` para `arm64-v8a`.

## Qué es
El juego se compila tal cual (C, más `gpsp_renderer.cc`) con el NDK; el arranque de Android es C++ y los botones táctiles son Java.
No se reescribió la decompilación a C++.

## Requisitos
- ROM propia de **Sonic Advance 2 (USA)**, volcada de tu cartucho: `SHA1 7bcd6a07af7c894746fa28073fe0c0e34408022d`.
- JDK 17, Gradle 8.9, Android SDK 34 (con CMake 3.22.1 y Ninja), NDK `26.3.11579264`.
- En PC Linux x86_64: `gcc`, `g++`, `make`, `curl`, `sha1sum`, `unzip`.

## Compilar en PC con Linux

    cp tu_rom.gba baserom.gba
    sh android/preparar.sh baserom.gba
    cd android && gradle assembleDebug

`android/preparar.sh` hace todo lo necesario antes de Gradle:
1. Verifica el SHA1 de la ROM.
2. Descarga SDL2 2.30.3 a `android/SDL2` y sustituye `ALooper_pollAll` por `ALooper_pollOnce` (obsoleto en NDK nuevos).
3. Compila `tools/preproc`, `tools/redux_extract` y `tools/gbagfx`.
4. Extrae los gráficos, sonidos y datos de la ROM con `redux_extract`.
5. Genera los `.4bpp` derivados de los PNG de Redux con `gbagfx` y los `.lz` de los marcadores de multiboot.

El APK resultante está en `android/app/build/outputs/apk/debug/app-debug.apk` (instalable en Android 7.0+ arm64, `minSdk 24`). Incluye controles táctiles y soporte de mando.

## Permisos, diagnóstico y crashlogs
- Al arrancar se solicita **"Permiso a todos los archivos"** (`MANAGE_EXTERNAL_STORAGE`, Android 11+; solo `WRITE_EXTERNAL_STORAGE` en Android 10, necesario para escribir fuera del sandbox). No se piden permisos de multimedia ni de lectura de almacenamiento.
- Con ese permiso se crea `/storage/emulated/0/Redux/CrashLogs/` y se guardan ahí `crashlog.txt` y `crash_AAAAMMDD_HHMMSS.txt`. Siempre se guarda copia automática en el almacenamiento privado (`/data/user/0/com.chrispixel.sa2redux/files/crashlog.txt`).
- Captura de fallos sin ocultar el error: excepciones Java (con cadena de `caused by` y `logcat`) y señales fatales nativas (`SIGSEGV`, `SIGABRT`, `SIGBUS`, `SIGFPE`, `SIGILL`, `SIGSYS`) mediante `sigaction` + `sigaltstack`, usando solo escrituras atómicas seguras (`open`/`write`/`close`) en el manejador. El backtrace con símbolos (`dladdr`) y el `logcat` se resuelven en el siguiente arranque, fuera de la señal.
- Se mantiene un buffer circular de los últimos 80 eventos de java y 96 del nativo (etapas de arranque, errores de SDL, latidos), volcado al producirse el cierre.
- Botón **⚙ Diag** en pantalla (o `adb shell am start -n com.chrispixel.sa2redux/.DiagnosticsActivity`): permite ver los registros, conceder el permiso, **exportar mediante el selector de archivos de Android**, compartir o borrar los logs. Si hubo un crash nativo, esta pantalla se abre automáticamente al relanzar.

Si tu NDK no es `26.3.11579264`, indícalo:

    gradle -p android -Pandroid.ndkVersion=TU_VERSION assembleDebug

## Compilar desde el teléfono (Termux)
Compila localmente con un entorno compatible. El NDK oficial x86_64 no corre directamente en Termux; en arm64 hace falta un NDK arm64 y adaptar AAPT2/llvm-strip (ver abajo).

## Solución de problemas (entornos aarch64)
- Si los binarios del entorno fallan con `libc.so`/`libdl.so: invalid ELF header`, ejecuta `unset LD_LIBRARY_PATH` antes de compilar.
- AGP usa `aapt2` x86_64: en aarch64 se puede usar el de Debian con `-Pandroid.aapt2FromMavenOverride=/usr/lib/android-sdk/build-tools/debian/aapt2`.
- AGP invoca `llvm-strip` desde `toolchains/llvm/prebuilt/linux-x86_64`: en un NDK arm64, enlaza esa carpeta a `linux-arm64`.
- NDK r31 eliminó `sources/android/cpufeatures`: cópialo del NDK r26 para SDL2 2.30.3, o usa NDK 26.3.

## Editor de layout de controles
En **Ajustes → EDITAR LAYOUT DE CONTROLES** (también desde el botón ⚙ dentro del juego) se abre el editor táctil de la cruceta y los botones A, B, L, R, START y SELECT. Arrastra cualquier control para moverlo; pellizca sobre un control seleccionado o usa **TAMAÑO −/+** para redimensionarlo; **RESTABLECER** vuelve a la disposición original y **GUARDAR** conserva el layout en las preferencias privadas de la app. Los cambios se aplican al volver al juego y se mantienen entre reinicios.

## Builder en el teléfono (release oficial)

El APK ligero **SA2 Redux Builder** se descarga desde
[Releases](https://github.com/ElChrispixeloficial/Sonic-Advance-2-Redux-Android/releases/latest).
La primera vez pide acceso a todos los archivos y trabaja en
`/storage/emulated/0/Sonic compilation/` con carpetas `pack/`, `work/` y
`output/`. Descarga el pack de compilación desde el release (o importa un ZIP
local), copia el toolchain ejecutable al almacenamiento interno de la app porque
el almacenamiento externo es `noexec`, pide una ROM propia de **Sonic Advance 2
(USA)** y genera en `output/` una APK firmada y `juego.sar`, sin incluir la ROM
ni assets extraídos en el repositorio. Al terminar pregunta si conservar o borrar
la carpeta de compilación y lanza la instalación de la APK.

Módulo: `android/builder`. Compilar con `gradle :builder:assembleRelease`.
La URL y SHA-256 del pack se pueden cambiar con `-Psa2PackUrl=` y
`-Psa2PackSha256=`. El pack no contiene ROM, `libmain.so` ni `juego.sar`.

## No publiques
La ROM, los assets extraídos ni la APK jugable compilada: contienen material de SEGA.
