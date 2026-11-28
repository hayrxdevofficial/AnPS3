cmake_minimum_required(VERSION 3.20)
project(anps3_core LANGUAGES CXX)

add_library(anps3_core STATIC src/ppu.cpp)
target_include_directories(anps3_core PUBLIC include)
target_compile_features(anps3_core PUBLIC cxx_std_17)
target_compile_options(anps3_core PRIVATE -Wall -Wextra -Wpedantic)

add_executable(anps3_core_tests tests/ppu_tests.cpp)
target_link_libraries(anps3_core_tests PRIVATE anps3_core)
enable_testing()
add_test(NAME anps3_core_tests COMMAND anps3_core_tests)
