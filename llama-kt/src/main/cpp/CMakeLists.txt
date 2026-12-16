cmake_minimum_required(VERSION 3.22.1)
project("gguf_lib")

# Force release-grade optimizations even in debug APK builds — debug llama.cpp
# is too slow to be usable on-device.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

# Use add_compile_options() (not CMAKE_CXX_FLAGS_RELEASE) — the NDK toolchain
# overrides the latter after our CMakeLists.txt runs.
#
# -ffp-contract=fast       fuse a*b+c into a single FMA (ARM has native fmla)
# -fno-math-errno          skip setting errno after libm calls (Android ignores it)
# -fno-signed-zeros        treat -0.0 as +0.0
# -fno-trapping-math       FP ops never trap on ARM
# -fvisibility=hidden      hide all symbols, no PLT overhead, smaller .so
# -fomit-frame-pointer     free x29 for general use
# -ffunction-sections /
# -fdata-sections          enable --gc-sections dead-code stripping
#
# Do NOT add -ffast-math — it implies -fassociative-math, which reorders FP
# accumulation and breaks quantized inference accuracy.
# Do NOT add -fno-exceptions or -fno-rtti — gguf_lib.cpp has try/catch and
# nlohmann::json needs RTTI.
add_compile_options(
    -finput-charset=UTF-8
    -fexec-charset=UTF-8
    -ffile-prefix-map=${CMAKE_SOURCE_DIR}=.
    -ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.
    -ffile-prefix-map=${CMAKE_BINARY_DIR}=.
    -fmacro-prefix-map=${CMAKE_SOURCE_DIR}=.
    -fmacro-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.
    -fmacro-prefix-map=${CMAKE_BINARY_DIR}=.
    -fdebug-prefix-map=${CMAKE_SOURCE_DIR}=.
    -fdebug-prefix-map=${CMAKE_BINARY_DIR}=.
    -ffp-contract=fast
    -fno-math-errno
    -fno-signed-zeros
    -fno-trapping-math
    -fomit-frame-pointer
    -ffunction-sections
    -fdata-sections
    # Release-grade optimization for every configuration (including Debug):
    # debug llama.cpp is unusable on-device. add_compile_options() wins over
    # the NDK toolchain's per-config flag manipulation.
    -O3
    -DNDEBUG
)
add_compile_options($<$<NOT:$<CONFIG:Debug>>:-flto=thin>)

set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

# Path to the upstream llama.cpp checkout. Update this if you relocate llama.cpp.
set(LLAMA_DIR "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp")

set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON   ON  CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL        OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP          OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS    ON  CACHE BOOL "" FORCE)
set(LLAMA_MULTIMODAL     ON  CACHE BOOL "" FORCE)
set(GGML_CPU             ON  CACHE BOOL "" FORCE)
set(GGML_LTO             OFF CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK      ON  CACHE BOOL "" FORCE)

# GPU backend — Vulkan only.
# Headers and libvulkan.so are bundled in the NDK sysroot, so it builds
# out of the box. Used selectively for VLM vision encode (mtmd's use_gpu
# flag) — LLM decode stays on CPU because batch=1 loses on Adreno 810
# (see DEVICE.md for the bench numbers).
#
# OpenCL is intentionally OFF: it needs a vendor OpenCL SDK that isn't
# in the NDK. If you ever need OpenCL alongside, vendor in OpenCL-Headers
# from Khronos and point `-DOpenCL_INCLUDE_DIR` + `-DOpenCL_LIBRARY` at
# them, and re-enable here.
# Vulkan disabled: Adreno 810 (Snapdragon 7s Gen 3) cannot sustain ML compute
# without TDR'ing the queue (~6 s watchdog kill). Even with 0 layers offloaded
# the backend still allocates ~489 MB Vulkan_Host pinned memory and inserts
# itself into the scheduler, costing per-graph overhead. CPU-only is faster
# in practice on every device we've measured. Re-enable per-device only when
# the GPU has been validated for sustained sgemm.
set(GGML_VULKAN          OFF CACHE BOOL "" FORCE)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    # KleidiAI dispatches dotprod/i8mm/SVE per-device at runtime.
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
    # NOTE: GGML_CPU_ARM_ARCH must stay unset — it is a fatal error combined
    # with GGML_CPU_ALL_VARIANTS=ON. The android_armv8.0_1..armv9.2_2 variants
    # pick dotprod / MATMUL_INT8 (i8mm) / SVE at runtime via getauxval instead.
else()
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
endif()

# --gc-sections          strip unreferenced functions/data
# --icf=safe             merge identical code (only when addresses aren't taken)
# -z,max-page-size=16384 16KB page size support for Android 15+
add_link_options(
    -Wl,--gc-sections
    -Wl,--icf=safe
    -Wl,-Bsymbolic
    -Wl,--exclude-libs,ALL
    -Wl,-z,max-page-size=16384
    -Wl,--build-id=none
)
add_link_options($<$<NOT:$<CONFIG:Debug>>:-flto=thin>)

# ── Reproducible build: override git-derived values with fixed strings ──
# llama.cpp's cmake/build-info.cmake and cmake/git-vars.cmake run git commands
# that embed commit hashes, dates, and counts into the binary. These differ
# between build environments (F-Droid vs local) and break reproducibility.
set(BUILD_NUMBER       0         CACHE STRING "" FORCE)
set(BUILD_COMMIT       "unknown" CACHE STRING "" FORCE)
set(GIT_SHA1           "unknown" CACHE STRING "" FORCE)
set(GIT_DATE           ""        CACHE STRING "" FORCE)
set(GIT_COMMIT_SUBJECT ""        CACHE STRING "" FORCE)

add_subdirectory(${LLAMA_DIR} ${CMAKE_CURRENT_BINARY_DIR}/llama)
if (NOT TARGET cpp-httplib)
    add_subdirectory(${LLAMA_DIR}/vendor/cpp-httplib ${CMAKE_CURRENT_BINARY_DIR}/cpp-httplib)
endif()
# Since BUILD_SHARED_LIBS is ON, internal llama.cpp / ggml shared libraries
# must keep default ELF visibility so cross-library symbols (e.g. ggml_backend_window_*)
# remain visible to libllama.so and libgguf_lib.so.
foreach(_upstream_tgt IN ITEMS llama llama-common ggml ggml-base ggml-cpu)
    if(TARGET ${_upstream_tgt})
        set_target_properties(${_upstream_tgt} PROPERTIES
            CXX_VISIBILITY_PRESET default
            C_VISIBILITY_PRESET default)
    endif()
endforeach()

set(RAG_INGEST_DIR ${CMAKE_CURRENT_SOURCE_DIR}/rag_ingest)
set(PDFIUM_DIR     ${RAG_INGEST_DIR}/third_party/pdfium)

set(MINIZ_SOURCES ${RAG_INGEST_DIR}/third_party/miniz/miniz.c)
set_source_files_properties(${MINIZ_SOURCES} PROPERTIES LANGUAGE C COMPILE_FLAGS "-D_FILE_OFFSET_BITS=64 -Wno-\\#pragma-messages")

set(RAG_INGEST_SOURCES
    ${RAG_INGEST_DIR}/rag_ingest.cpp
    ${RAG_INGEST_DIR}/rag_ingest_html.cpp
    ${RAG_INGEST_DIR}/rag_ingest_zip.cpp
    ${RAG_INGEST_DIR}/rag_ingest_pdf.cpp
    ${MINIZ_SOURCES})

set(TEXT_DIGEST_DIR     ${CMAKE_CURRENT_SOURCE_DIR}/text_digest)
set(TEXT_DIGEST_SOURCES ${TEXT_DIGEST_DIR}/text_digest.cpp)

set(VLM_DIR ${LLAMA_DIR}/engine/vlm)
set(VLM_SOURCES
    ${VLM_DIR}/clip.cpp
    ${VLM_DIR}/mtmd.cpp
    ${VLM_DIR}/mtmd-helper.cpp
    ${VLM_DIR}/mtmd-audio.cpp
    ${VLM_DIR}/models/cogvlm.cpp
    ${VLM_DIR}/models/conformer.cpp
    ${VLM_DIR}/models/glm4v.cpp
    ${VLM_DIR}/models/internvl.cpp
    ${VLM_DIR}/models/kimik25.cpp
    ${VLM_DIR}/models/kimivl.cpp
    ${VLM_DIR}/models/llama4.cpp
    ${VLM_DIR}/models/llava.cpp
    ${VLM_DIR}/models/minicpmv.cpp
    ${VLM_DIR}/models/mobilenetv5.cpp
    ${VLM_DIR}/models/nemotron-v2-vl.cpp
    ${VLM_DIR}/models/paddleocr.cpp
    ${VLM_DIR}/models/pixtral.cpp
    ${VLM_DIR}/models/qwen2vl.cpp
    ${VLM_DIR}/models/qwen3vl.cpp
    ${VLM_DIR}/models/siglip.cpp
    ${VLM_DIR}/models/whisper-enc.cpp
    ${VLM_DIR}/models/youtuvl.cpp
)

add_library(${CMAKE_PROJECT_NAME} SHARED
    gguf_lib.cpp
    error_tracker.cpp
    edge0_provider.cpp
    bitnet/bitnet_lut.cpp
    ${LLAMA_DIR}/engine/tn-log.cpp
    ${LLAMA_DIR}/engine/thread-engine.cpp
    ${LLAMA_DIR}/engine/power-engine.cpp
    ${LLAMA_DIR}/engine/rag-engine.cpp
    ${LLAMA_DIR}/engine/vt_cache.cpp
    ${LLAMA_DIR}/engine/vlm_kv_cache.cpp
    ${RAG_INGEST_SOURCES}
    ${TEXT_DIGEST_SOURCES}
    ${VLM_SOURCES})

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
    ${LLAMA_DIR}/include
    ${LLAMA_DIR}/common
    ${LLAMA_DIR}/ggml/include
    ${LLAMA_DIR}/vendor
    ${LLAMA_DIR}/engine
    ${LLAMA_DIR}/engine/vlm
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/bitnet
    ${RAG_INGEST_DIR}
    ${TEXT_DIGEST_DIR}
)

# Tell gguf_lib.cpp that CPU backends are dynamic (.so variants) and must be
# discovered with ggml_backend_load_all_from_path() at init time.
if(GGML_BACKEND_DL)
    target_compile_definitions(${CMAKE_PROJECT_NAME} PRIVATE GGUF_BACKEND_DL=1)
endif()

# -Wno-cast-qual silences vendored stb_image / miniaudio warnings used by VLM.
# -Wno-format silences the size_t/int64_t printf warnings in clip.cpp.
target_compile_options(${CMAKE_PROJECT_NAME} PRIVATE -O3 -DNDEBUG -Wno-cast-qual -Wno-format)

find_package(OpenMP QUIET)
if (OpenMP_CXX_FOUND)
    target_link_libraries(${CMAKE_PROJECT_NAME} OpenMP::OpenMP_CXX)
endif()

target_link_libraries(${CMAKE_PROJECT_NAME}
    llama
    llama-common
    ${CMAKE_DL_LIBS}
    android
    log)
