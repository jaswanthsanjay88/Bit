cmake_minimum_required(VERSION 3.22.1)
project(cactus_whistle LANGUAGES CXX)

add_library(cactus_whistle SHARED cactus_whistle_jni.cpp)

find_library(log-lib log)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(PREBUILT_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/arm64-v8a")
    add_library(cactus STATIC IMPORTED)
    set_target_properties(cactus PROPERTIES
        IMPORTED_LOCATION "${PREBUILT_DIR}/libcactus.a"
    )
    target_include_directories(cactus_whistle PRIVATE "${PREBUILT_DIR}")
    target_compile_definitions(cactus_whistle PRIVATE CACTUS_WHISTLE_SUPPORTED=1)
    target_link_libraries(cactus_whistle cactus ${log-lib} m dl)
else()
    target_compile_definitions(cactus_whistle PRIVATE CACTUS_WHISTLE_SUPPORTED=0)
    target_link_libraries(cactus_whistle ${log-lib})
endif()
