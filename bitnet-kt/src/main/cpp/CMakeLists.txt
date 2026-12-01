cmake_minimum_required(VERSION 3.22.1)
project("bitnet_engine")

set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

set(BITNET_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../scratch/BitNet")
set(BITNET_BUILD_DIR "${BITNET_DIR}/build-android-arm64")

add_compile_options(
    -std=c++17
    -fvisibility=hidden
    -fvisibility-inlines-hidden
    -ffunction-sections
    -fdata-sections
    -O3
    -DNDEBUG
)

if (CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a" OR ANDROID_ABI STREQUAL "arm64-v8a")
    add_compile_options(-march=armv8.2-a+dotprod+fp16+i8mm)
endif()

find_package(OpenMP REQUIRED)

set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL -Wl,--gc-sections")

include_directories(
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${BITNET_DIR}/include
    ${BITNET_DIR}/3rdparty/llama.cpp/include
    ${BITNET_DIR}/3rdparty/llama.cpp/ggml/include
    ${BITNET_DIR}/3rdparty/llama.cpp/common
)

add_library(bitnet_engine SHARED
    bitnet_engine.cpp
)

set(BITNET_STATIC_LIBS
    ${BITNET_BUILD_DIR}/3rdparty/llama.cpp/src/libllama.a
    ${BITNET_BUILD_DIR}/3rdparty/llama.cpp/common/libllama-common.a
    ${BITNET_BUILD_DIR}/3rdparty/llama.cpp/ggml/src/libggml-cpu.a
    ${BITNET_BUILD_DIR}/3rdparty/llama.cpp/ggml/src/libggml.a
    ${BITNET_BUILD_DIR}/3rdparty/llama.cpp/ggml/src/libggml-base.a
)

target_link_libraries(bitnet_engine
    -Wl,--whole-archive
    ${BITNET_STATIC_LIBS}
    -Wl,--no-whole-archive
    OpenMP::OpenMP_CXX
    android
    log
)
