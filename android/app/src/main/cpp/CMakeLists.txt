cmake_minimum_required(VERSION 3.22)
project(sa2redux C CXX ASM)

get_filename_component(ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
set(PREPROC "${ROOT}/tools/preproc/preproc")
if(NOT EXISTS "${PREPROC}" OR NOT EXISTS "${ROOT}/android/SDL2/CMakeLists.txt")
  message(FATAL_ERROR "Falta preparar el proyecto: ejecuta android/preparar.sh tu_rom.gba")
endif()

set(SDL_STATIC OFF CACHE BOOL "" FORCE)
add_subdirectory("${ROOT}/android/SDL2" SDL2)

file(GLOB_RECURSE GAME_C RELATIVE "${ROOT}" CONFIGURE_DEPENDS "${ROOT}/src/*.c")
list(FILTER GAME_C EXCLUDE REGEX "platform/(win32|ps2)/|/sa1/|\\.inc\\.c$|compressed/roms\\.c$")
file(GLOB GAME_S RELATIVE "${ROOT}" CONFIGURE_DEPENDS
     "${ROOT}/data/sa2/*.s" "${ROOT}/sound/sa2/songs/*.s" "${ROOT}/sound/sa2/songs/midi/*.s")

set(CFLAGS --target=${CMAKE_C_COMPILER_TARGET} --sysroot=${CMAKE_SYSROOT}
    -O2 -fPIC -fsigned-char -fno-strict-aliasing -fwrapv -w
    -Wno-error=implicit-function-declaration -Wno-error=int-conversion
    -Wno-error=incompatible-function-pointer-types -Wno-error=return-type
    -I${ROOT}/android/SDL2/include)

set(OBJS)
foreach(src IN LISTS GAME_C GAME_S)
  set(obj "${CMAKE_CURRENT_BINARY_DIR}/obj/${src}.o")
  add_custom_command(OUTPUT "${obj}"
    COMMAND sh "${CMAKE_CURRENT_SOURCE_DIR}/compile.sh" "${PREPROC}" "${src}" "${obj}" "${CMAKE_C_COMPILER}" ${CFLAGS}
    DEPENDS "${ROOT}/${src}" "${CMAKE_CURRENT_SOURCE_DIR}/compile.sh"
    WORKING_DIRECTORY "${ROOT}" VERBATIM)
  list(APPEND OBJS "${obj}")
endforeach()

set(CPP_SRC src/platform/shared/video/gpsp_renderer.cc)
set(CPP_OBJ "${CMAKE_CURRENT_BINARY_DIR}/obj/${CPP_SRC}.o")
add_custom_command(OUTPUT "${CPP_OBJ}"
  COMMAND "${CMAKE_CXX_COMPILER}" --target=${CMAKE_CXX_COMPILER_TARGET} --sysroot=${CMAKE_SYSROOT}
          -O2 -fPIC -fsigned-char -fno-strict-aliasing -fwrapv -w
          -fno-rtti -fno-exceptions -std=c++11 -iquote "${ROOT}/include"
          -DUSA -DGAME=GAME_SA2 -DPLATFORM_GBA=0 -DPLATFORM_SDL=1 -DPLATFORM_WIN32=0
          -DCPU_ARCH_X86=0 -DCPU_ARCH_ARM=0 -DDEBUG=0 -DPORTABLE=1 -DTAS_TESTING=0
          -DENABLE_DECOMP_CREDITS=1
          -c "${ROOT}/${CPP_SRC}" -o "${CPP_OBJ}"
  DEPENDS "${ROOT}/${CPP_SRC}" VERBATIM)
list(APPEND OBJS "${CPP_OBJ}")

set(SYSCALLS IntrWait RegisterRamReset Sqrt MusicPlayerOpen SoundBiasReset SoundDriverVSyncOn Mod VBlankIntrWait MusicPlayerStart SoundDriverVSyncOff HuffUnComp SoftResetExram MusicPlayerFadeOut LZ77UnCompWram SoundDriverMain SoundBiasChange LZ77UnCompVram ArcTan2 MusicPlayerStop DivArm ModArm SoundDriverVSync SoundDriverInit BgAffineSet Diff8bitUnFilterWram MultiBoot MidiKey2Freq Div Diff8bitUnFilterVram ArcTan ObjAffineSet SoftResetRom SoundDriverMode RLUnCompWram BitUnPack SoundChannelClear CpuFastSet CpuSet Diff16bitUnFilter SoundBiasSet MusicPlayerContinue SoftReset RLUnCompVram)
set(SYSCALL_OBJS)
foreach(call IN LISTS SYSCALLS)
  set(obj "${CMAKE_CURRENT_BINARY_DIR}/obj/syscall/${call}.o")
  add_custom_command(OUTPUT "${obj}"
    COMMAND ${CMAKE_COMMAND} -E make_directory "${CMAKE_CURRENT_BINARY_DIR}/obj/syscall"
    COMMAND "${CMAKE_C_COMPILER}" ${CFLAGS} -iquote "${ROOT}/include" -DPORTABLE=1 -DCPU_ARCH_X86=0 -DL_${call}
            -c "${ROOT}/libagbsyscall/libagbsyscall.c" -o "${obj}"
    DEPENDS "${ROOT}/libagbsyscall/libagbsyscall.c" VERBATIM)
  list(APPEND SYSCALL_OBJS "${obj}")
endforeach()
set(SYSCALL_LIB "${CMAKE_CURRENT_BINARY_DIR}/obj/syscall/libagbsyscall.a")
add_custom_command(OUTPUT "${SYSCALL_LIB}"
  COMMAND ${CMAKE_AR} rcs "${SYSCALL_LIB}" ${SYSCALL_OBJS}
  DEPENDS ${SYSCALL_OBJS} VERBATIM)
add_custom_target(agbsyscall DEPENDS "${SYSCALL_LIB}")

add_library(main SHARED android_main.cpp ${OBJS})
add_dependencies(main agbsyscall)
set_target_properties(main PROPERTIES LINKER_LANGUAGE CXX)
target_link_options(main PRIVATE -Wl,-Bsymbolic)
target_link_libraries(main PRIVATE "${SYSCALL_LIB}" SDL2 log android m dl)
