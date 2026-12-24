#!/bin/sh
# Compila un .c o .s del juego:  compile.sh <preproc> <src> <obj> <cc> [flags...]
set -e
PREPROC=$1; SRC=$2; OBJ=$3; CC=$4; shift 4
DEFS="-DUSA -DGAME=GAME_SA2 -DPLATFORM_GBA=0 -DPLATFORM_SDL=1 -DPLATFORM_WIN32=0 -DCPU_ARCH_X86=0 -DCPU_ARCH_ARM=0 -DDEBUG=0 -DPORTABLE=1 -DTAS_TESTING=0 -DENABLE_DECOMP_CREDITS=1 -DTITLE_BAR=sa2.android -iquote include"
mkdir -p "$(dirname "$OBJ")"
case "$SRC" in
*.c)
    MAIN=""
    case "$SRC" in */pret_sdl/sdl2.c) MAIN="-DSDL_MAIN_HANDLED -Dmain=sa2_main" ;; esac
    "$CC" "$@" $DEFS $MAIN -E "$SRC" -o "$OBJ.i"
    "$PREPROC" "$OBJ.i" sdl "" > "$OBJ.pp"
    "$CC" "$@" -x c -c "$OBJ.pp" -o "$OBJ"
    ;;
*.s)
    "$PREPROC" "$SRC" sdl "" > "$OBJ.pp"
    "$CC" "$@" $DEFS -E -P -x assembler-with-cpp "$OBJ.pp" -o "$OBJ.i"
    # Android prohíbe relocalizaciones en .rodata: las tablas de punteros van a .data.rel.ro
    sed 's/\.section[ \t]*\.rodata.*$/.section .data.rel.ro,"aw",%progbits/' "$OBJ.i" > "$OBJ.s"
    "$CC" "$@" -I. -Isound -c -x assembler "$OBJ.s" -o "$OBJ"
    ;;
esac
rm -f "$OBJ.i" "$OBJ.pp" "$OBJ.s"
