cmake_minimum_required(VERSION 3.22.1)
project("naroengine" C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

add_library(
    naroengine
    SHARED
    naro_surface_bridge.c
    naro_input_bridge.c
    naro_egl_bridge.c
    naro_glfw_bridge.c
    naro_jre_bridge.c
)

target_include_directories(
    naroengine
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_link_libraries(
    naroengine
    PRIVATE
    android
    EGL
    GLESv2
    log
    dl
)
