#!/bin/sh
# Compila la APK que pide la ROM. Uso (tras preparar.sh): sh android/compilar.sh
# GRADLE=ruta/a/gradle si no está en el PATH
set -e
cd "$(dirname "$0")"
G=${GRADLE:-gradle}
ROM=../baserom.gba
[ -f "$ROM" ] || { echo "Falta baserom.gba en la raíz del proyecto"; exit 1; }
rm -f app/src/main/assets/juego.sar
"$G" assembleDebug
LIB=$(find app/build/intermediates/stripped_native_libs -name libmain.so | head -1)
mkdir -p app/src/main/assets
java separar/Separar.java "$LIB" "$ROM" app/src/main/assets/juego.sar
"$G" assembleDebug
echo "APK: android/app/build/outputs/apk/debug/app-debug.apk"
