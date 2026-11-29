cmake_minimum_required(VERSION 3.22.1)
project(psxbridge LANGUAGES CXX)

add_library(psxbridge SHARED psx_bridge.cpp)
target_compile_features(psxbridge PRIVATE cxx_std_17)
target_compile_options(psxbridge PRIVATE -Wall -Wextra)
target_link_libraries(psxbridge PRIVATE android log dl)

add_library(ps2bridge SHARED ps2_bridge.cpp)
target_compile_features(ps2bridge PRIVATE cxx_std_17)
target_compile_options(ps2bridge PRIVATE -Wall -Wextra)
target_link_libraries(ps2bridge PRIVATE android log dl EGL GLESv3)

# Experimental PS3 PowerPC/PPU interpreter foundation.
add_library(ps3core SHARED
    ps3_bridge.cpp
    ../../../../core/src/ppu.cpp
    ../../../../core/src/pkg.cpp
)
target_include_directories(ps3core PRIVATE ../../../../core/include)
target_compile_features(ps3core PRIVATE cxx_std_17)
target_compile_options(ps3core PRIVATE -Wall -Wextra)
target_link_libraries(ps3core PRIVATE android log)
