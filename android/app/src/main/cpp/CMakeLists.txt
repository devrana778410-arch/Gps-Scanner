cmake_minimum_required(VERSION 3.22.1)
project("vtcore" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(vtcore SHARED vtcore.cpp)

target_include_directories(vtcore PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${VT_NATIVE_GEN_DIR}"
)

target_compile_options(vtcore PRIVATE
    -O3
    -fvisibility=hidden
    -fvisibility-inlines-hidden
    -ffunction-sections
    -fdata-sections
    -fno-exceptions
    -fno-rtti
    -Wall
    -Wextra
)

target_link_options(vtcore PRIVATE
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
    -s
)
