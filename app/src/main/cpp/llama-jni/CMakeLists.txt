# Coradian's llama.cpp engine.
#
# One shared library that contains the JNI glue, libllama and a static ggml.
# ggml is linked statically so the APK carries exactly one .so for this engine
# (the whisper engine has its own copy in its own library), and `--exclude-libs`
# keeps every statically linked symbol out of the dynamic symbol table, so the
# two engines cannot interpose on each other at load time.
cmake_minimum_required(VERSION 3.22)
project(coradian_llama C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

# llama.cpp / ggml build switches: everything that is not the inference core is
# off. Android has no OpenMP, no CUDA, no Metal, and since v1.1.9 no Vulkan
# either: the GPU backend was measured on a Galaxy device and was slower than
# the CPU, ran the phone hot, and turned a small model's logits into repeated
# tokens. This is a CPU engine, on purpose.
#
# GGML_VULKAN is forced OFF rather than left at its default, because a build
# directory configured by v1.1.8 still carries `GGML_VULKAN:BOOL=ON` in its
# CMake cache; a plain default would be overridden by that stale entry and the
# backend would come back without anyone asking.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
# The APK installs on every arm64 device from Android 8 up, and a dotprod or i8mm
# kernel would fault on the older cores. So this project is built once per kind of
# processor, and the app loads the build its phone can run (CpuProfile.kt).
# CORADIAN_ARM_ARCH is the -march for ggml's kernels, empty for the armv8-a baseline;
# CORADIAN_ENGINE_SUFFIX names the library. Only the kernels are compiled for it: the
# bridge and libllama stay at the baseline.
set(CORADIAN_ARM_ARCH "" CACHE STRING "-march for the ggml CPU kernels")
set(CORADIAN_ENGINE_SUFFIX "" CACHE STRING "suffix of the library name")
set(GGML_CPU_ARM_ARCH "${CORADIAN_ARM_ARCH}" CACHE STRING "" FORCE)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../llama ${CMAKE_CURRENT_BINARY_DIR}/llama)

add_library(coradian_llama SHARED coradian_llama.cpp)
set_target_properties(coradian_llama PROPERTIES
    OUTPUT_NAME "coradian_llama${CORADIAN_ENGINE_SUFFIX}")

target_link_libraries(coradian_llama PRIVATE llama ggml)
target_link_libraries(coradian_llama PRIVATE android log)

target_link_options(coradian_llama PRIVATE
    -Wl,--exclude-libs,ALL
    -Wl,-Bsymbolic
    -Wl,--gc-sections
    -Wl,--no-undefined)
