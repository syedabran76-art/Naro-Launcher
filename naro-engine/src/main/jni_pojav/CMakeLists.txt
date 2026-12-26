cmake_minimum_required(VERSION 3.22.1)
project("pojavexec" C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
add_link_options(-Wl,-z,max-page-size=16384)

find_package(bytehook REQUIRED CONFIG)

add_library(
    pojavexec
    SHARED
    bigcoreaffinity.c
    egl_bridge.c
    ctxbridges/loader_dlopen.c
    ctxbridges/gl_bridge.c
    ctxbridges/osm_bridge.c
    ctxbridges/egl_loader.c
    ctxbridges/osmesa_loader.c
    ctxbridges/swap_interval_no_egl.c
    environ/environ.c
    jvm_hooks/emui_iterator_fix_hook.c
    jvm_hooks/java_exec_hooks.c
    jvm_hooks/lwjgl_dlopen_hook.c
    input_bridge_v3.c
    jre_launcher.c
    utils.c
    stdio_is.c
)

target_include_directories(
    pojavexec
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/include
)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(pojavexec PRIVATE ADRENO_POSSIBLE)
endif()

target_link_libraries(
    pojavexec
    PRIVATE
    android
    log
    dl
)

add_library(
    exithook
    SHARED
    native_hooks/exit_hook.c
    native_hooks/chmod_hook.c
    native_hooks/sdl_hook.c
    native_hooks/dlopen_hook.c
)

target_include_directories(
    exithook
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_link_libraries(
    exithook
    PRIVATE
    bytehook::bytehook
    pojavexec
    log
    dl
)

add_library(
    glxshim
    SHARED
    driver_helper/glxshim/glxshim.c
)

target_include_directories(
    glxshim
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/include
)

target_link_libraries(
    glxshim
    PRIVATE
    pojavexec
    log
    dl
)

add_library(
    pojavexec_awt
    SHARED
    awt_bridge.c
)

target_include_directories(
    pojavexec_awt
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_link_libraries(
    pojavexec_awt
    PRIVATE
    log
)

add_library(
    awt_xawt
    SHARED
    awt_xawt/xawt_fake.c
)

target_include_directories(
    awt_xawt
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/awt_xawt
)
