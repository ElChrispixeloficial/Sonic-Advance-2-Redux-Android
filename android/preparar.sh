#!/bin/sh
# Uso: android/preparar.sh ruta/a/tu_rom.gba   (Sonic Advance 2 USA, volcada de tu cartucho)
set -e
[ -f "$1" ] || { echo "Uso: $0 tu_rom.gba"; exit 1; }
ROM=$(realpath "$1")
cd "$(dirname "$0")/.."
echo "7bcd6a07af7c894746fa28073fe0c0e34408022d  $ROM" | sha1sum -c - || { echo "ROM incorrecta (se necesita la USA)"; exit 1; }
if [ ! -d android/SDL2 ]; then
    curl -fL https://github.com/libsdl-org/SDL/releases/download/release-2.30.3/SDL2-2.30.3.tar.gz | tar xz -C android
    mv android/SDL2-2.30.3 android/SDL2
fi
make -C tools/preproc
make -C tools/redux_extract
make -C tools/gbagfx
tools/redux_extract/redux_extract "$ROM" tools/redux_extract/data .

SENSOR=android/SDL2/src/sensor/android/SDL_androidsensor.c
if grep -q 'ALooper_pollAll' "$SENSOR"; then
    sed -i 's/ALooper_pollAll/ALooper_pollOnce/g' "$SENSOR"
fi

GBA=tools/gbagfx/gbagfx
for name in credits_sa2_logo_en credits_sa2_logo_jp sa2_logo_en sa2_logo_jp sa2_title_logo_jp; do
    "$GBA" "data/sa2/tilemaps/$name/tiles.png" "data/sa2/tilemaps/$name/tiles.4bpp" -ignore_trailing
done
"$GBA" graphics/sa2/tilesets/debug_ascii.png graphics/sa2/tilesets/debug_ascii.4bpp -ignore_trailing
"$GBA" graphics/sa2/obj_tiles/4bpp/anim_logos/f000.png graphics/sa2/obj_tiles/4bpp/anim_logos/f000.4bpp -split_into_oam_shapes
"$GBA" graphics/sa2/obj_tiles/4bpp/anim_logos/f001.png graphics/sa2/obj_tiles/4bpp/anim_logos/f001.4bpp -split_into_oam_shapes

[ -f multi_boot/subgame_bootstrap/subgame_bootstrap.gba ] || printf '1' > multi_boot/subgame_bootstrap/subgame_bootstrap.gba
printf '1' > multi_boot/programs/subgame_loader/subgame_loader.bin
printf '1' > multi_boot/collect_rings/mb_signed_collect_rings.gba
"$GBA" multi_boot/programs/subgame_loader/subgame_loader.bin multi_boot/programs/subgame_loader/subgame_loader.bin.lz
"$GBA" multi_boot/collect_rings/mb_signed_collect_rings.gba multi_boot/collect_rings/mb_signed_collect_rings.gba.lz

echo "Listo. Ahora: cd android && gradle assembleDebug"
