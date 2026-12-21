cmake_minimum_required(VERSION 3.22.1)

project(Osiris)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")

add_subdirectory(OpenXR-SDK)
add_subdirectory(adrenotools)

# ZeroFG: the Vulkan compute frame generator (Apache-2.0 OR GPL-2.0-or-later), with Osiris's changes for Vulkan 1.1 drivers
# (see zerofg/ATTRIBUTION.md and docs/framegen). Its shaders are the SPIR-V 1.3 set in zerofg/shaders/prebuilt/rc3.
add_library(zerofg STATIC
        zerofg/src/zerofg.cc
        zerofg/src/df/df_context.cc
        zerofg/src/rc7/rc7_context.cc
        zerofg/src/hud/hud_layer.cc
)
target_include_directories(zerofg PUBLIC zerofg/include PRIVATE zerofg/src zerofg/shaders/prebuilt/rc3)
target_compile_features(zerofg PUBLIC cxx_std_20)
target_compile_options(zerofg PRIVATE -O2 -fvisibility=hidden)

# Add Winlator shared library
add_library(osiris SHARED
        xr/engine.c
        xr/framebuffer.c
        xr/input.c
        xr/main.c
        xr/math.c
        xr/renderer.c
        osiris/cpu_map.c
        osiris/drawable.c
        osiris/gpu_image.c
        osiris/sysvshared_memory.c
        osiris/xconnector_epoll.c
        osiris/xinput_stream.c
        osiris/xoutput_stream.c
        osiris/arrays.c
        osiris/perfboost.c
        osiris/mali_counters.cpp
        osiris/kgsl_busy.cpp
        osiris/accel_probe.cpp
        osiris/framegen_selftest.cpp
        osiris/framegen_device.cpp
        osiris/renderer/frame_gen.cpp
        osiris/vulkan.c
        osiris/renderer/egl.cpp
        osiris/renderer/renderer_jni.cpp
        osiris/renderer/shader.cpp
        osiris/renderer/window.cpp
        osiris/renderer/cursor.cpp
        osiris/renderer/xform.cpp
        osiris/renderer/view_transformation.cpp
)

target_compile_options(osiris PRIVATE -Wall -Wextra)
target_include_directories(osiris PRIVATE osiris/renderer osiris/include zerofg/shaders/prebuilt/rc3)

target_link_libraries(osiris
        log
        android
        jnigraphics
        openxr_loader
        aaudio
        EGL
        GLESv2
        GLESv3
        adrenotools
        vulkan
        zerofg
)

# Fake evdev devices for controller emulation (loaded via LD_PRELOAD into the guest)
add_library(fakeinput SHARED
        osiris/fakeinput.cpp
)

target_compile_options(fakeinput PRIVATE -Wall -Wextra -fvisibility=hidden)

target_link_libraries(fakeinput
        log
        dl
)

# A cache for directory reads on Android shared storage (FUSE), loaded with LD_PRELOAD into the guest: a case-insensitive or missing-name lookup of Wine reads the whole directory,
# which costs tens of milliseconds a time through the storage daemon (DIRSHIM_OFF=1 turns it off)
add_library(dirshim SHARED
        osiris/dirshim.c
)

target_link_libraries(dirshim
        dl
)
# Native Android port runtime (Re:3 Recom). Skipped by itself when its prebuilt pieces are not present.
add_subdirectory(re3)
