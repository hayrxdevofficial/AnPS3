cmake_minimum_required(VERSION 3.22.1)
project(psxbridge LANGUAGES CXX)

add_library(psxbridge SHARED psx_bridge.cpp)
target_compile_features(psxbridge PRIVATE cxx_std_17)
target_compile_options(psxbridge PRIVATE -Wall -Wextra)
target_link_libraries(psxbridge PRIVATE android log dl)
