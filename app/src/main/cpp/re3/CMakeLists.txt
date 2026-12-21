# Native Android port runtime (Resident Evil 3 / Re:3 Recom, vendored from the Re-3-Recom project).
#
# Builds libre3main.so, which SDL3 loads for com.osiris.emu.nativeport.NativePortActivity. This is optional: the
# runtime needs third-party sources and two prebuilt pieces that are never committed (see tools/fetch_deps.sh and
# tools/build_dxvk.sh). When any of them is missing the whole subdirectory is skipped with a message, and Osiris
# builds as it did before (the "Native Android" screen then reports that the runtime is not in this build).
#
#   sh app/src/main/cpp/re3/tools/fetch_deps.sh      -> re3/third_party/{SDL3-3.2.12,libadrenotools,turnip,stb}
#   sh app/src/main/cpp/re3/tools/build_dxvk.sh      -> re3/build/dxvk-src (prepared DXVK-native 1.9.2b)
#   (cd re3/jit && cargo build --release --target aarch64-linux-android)   -> libre2jit.a (Cranelift ARM64 Lazy JIT)
cmake_minimum_required(VERSION 3.22.1)

set(RE3_ROOT ${CMAKE_CURRENT_SOURCE_DIR})
set(RE3_SDL    ${RE3_ROOT}/third_party/SDL3-3.2.12)
set(RE3_DXVK   ${RE3_ROOT}/build/dxvk-src)
set(RE3_JIT    ${RE3_ROOT}/jit/target/aarch64-linux-android/release/libre2jit.a)
set(RE3_STB    ${RE3_ROOT}/third_party/stb)

if(NOT EXISTS ${RE3_SDL}/CMakeLists.txt OR NOT EXISTS ${RE3_DXVK}/PINNED_REVISION
   OR NOT EXISTS ${RE3_JIT} OR NOT EXISTS ${RE3_STB}/stb_vorbis.c)
  message(STATUS "re3: native port runtime skipped (third_party / DXVK / libre2jit.a not prepared; see re3/CMakeLists.txt)")
  return()
endif()
message(STATUS "re3: building the native port runtime (libre3main.so)")

# Every shared library of the port must be 16-KiB ELF page aligned for Android 15+.
add_link_options("-Wl,-z,max-page-size=16384")

set(SDL_SHARED ON CACHE BOOL "" FORCE)
set(SDL_STATIC OFF CACHE BOOL "" FORCE)
set(SDL_TEST_LIBRARY OFF CACHE BOOL "" FORCE)
set(SDL_TESTS OFF CACHE BOOL "" FORCE)
set(SDL_EXAMPLES OFF CACHE BOOL "" FORCE)
add_subdirectory(${RE3_SDL} sdl3)

set(DXVK_SOURCE ${RE3_DXVK} CACHE PATH "DXVK prepared by gfx/dxvk/prepare.py + shaders.py" FORCE)
add_subdirectory(${RE3_ROOT}/gfx/dxvk dxvk)

# Osiris already builds libadrenotools (target "adrenotools"); reuse it instead of adding the same target twice.
set(RE3_ADRENO OFF)
if(TARGET adrenotools)
  set(RE3_ADRENO ON)
elseif(EXISTS ${RE3_ROOT}/third_party/libadrenotools/CMakeLists.txt)
  add_subdirectory(${RE3_ROOT}/third_party/libadrenotools adrenotools_re3)
  set(RE3_ADRENO ON)
endif()

file(GLOB RT_SOURCES CONFIGURE_DEPENDS ${RE3_ROOT}/runtime/src/*.c)
add_library(re3main SHARED ${RE3_ROOT}/android/android_main.c ${RE3_ROOT}/android/vk_driver.cpp
    ${RT_SOURCES} ${RE3_ROOT}/runtime/include/eh64.c ${RE3_ROOT}/gfx/hp_d3d11.cpp)
target_include_directories(re3main PRIVATE ${RE3_ROOT}/runtime/include ${RE3_ROOT}/runtime/src ${RE3_STB})
target_compile_definitions(re3main PRIVATE W64_LAZY_JIT=1)
if(RE3_ADRENO)
  target_compile_definitions(re3main PRIVATE RE2_ADRENOTOOLS=1)
  target_link_libraries(re3main PRIVATE adrenotools)
endif()
target_compile_options(re3main PRIVATE
    $<$<COMPILE_LANGUAGE:C>:-O2 -g -fwrapv -fno-strict-aliasing -ffp-contract=off -fsigned-char -Wno-unused-function>
    $<$<COMPILE_LANGUAGE:CXX>:-O2 -std=c++17 -w>)
target_link_libraries(re3main PRIVATE SDL3::SDL3-shared hp_dxvk vulkan log android m "${RE3_JIT}" dl)
set_target_properties(re3main PROPERTIES LINKER_LANGUAGE CXX)
