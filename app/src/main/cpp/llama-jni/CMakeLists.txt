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
# off. Android has no OpenMP, no CUDA, no Metal. The CPU backend is always built;
# the Vulkan backend is added on top of it by CORADIAN_VULKAN below, because a
# phone's GPU is worth having when the driver is sane and harmless when it is not
# (the engine falls back to the CPU at load time, not at build time).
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
# No -march=fancy: an APK installs on every arm64 device from Android 8 up, and
# a dotprod/i8mm kernel would fault on the older cores. ggml's own NEON paths
# are used at the armv8-a baseline.
set(GGML_CPU_ARM_ARCH "" CACHE STRING "" FORCE)

# ------------------------------------------------------------------- Vulkan GPU
#
# GGML_VULKAN compiles ggml's Vulkan backend into this same library. Three things
# have to be supplied that an Android build does not have on its own:
#
#  1. The Vulkan headers. The NDK ships the C API but not `vulkan.hpp`, which the
#     backend is written against, so a matching set lives in third_party/vulkan.
#     It is the same tag as the NDK's own C headers (VK_HEADER_VERSION 335), so
#     the C++ and C views of the API cannot disagree.
#  2. SPIR-V headers, for reading the opcodes of a compiled shader. Carried in
#     third_party/spirv behind a package config of the same name upstream uses.
#  3. glslc. Compiling the compute shaders is done by the NDK's own shader-tools
#     at build time; the shaders are then embedded in the library as byte arrays.
#
# The shader compiler itself (vulkan-shaders-gen) is a host program, so it is
# built with a host toolchain — the one CMake was given, a g++/clang++ on the
# build machine, or a zig installation named by CORADIAN_ZIG.
option(CORADIAN_VULKAN "Build the Vulkan GPU backend into the engine" ON)

if (CORADIAN_VULKAN)
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)

    get_filename_component(_coradian_third_party "${CMAKE_CURRENT_SOURCE_DIR}/../third_party" ABSOLUTE)
    set(Vulkan_INCLUDE_DIR "${_coradian_third_party}/vulkan/include" CACHE PATH "" FORCE)
    set(Vulkan_GLSLC_EXECUTABLE "${ANDROID_NDK}/shader-tools/linux-x86_64/glslc"
        CACHE FILEPATH "" FORCE)
    list(APPEND CMAKE_PREFIX_PATH "${_coradian_third_party}/spirv")
    # find_package in config mode looks for a *directory layout* under a prefix,
    # not for a config file sitting in the prefix itself, so the package's own
    # directory is named directly.
    set(SPIRV-Headers_DIR "${_coradian_third_party}/spirv" CACHE PATH "" FORCE)

    if (NOT EXISTS "${Vulkan_GLSLC_EXECUTABLE}")
        message(FATAL_ERROR
            "glslc was not found at ${Vulkan_GLSLC_EXECUTABLE}. It ships with the "
            "NDK (shader-tools/); point ANDROID_NDK at an NDK that has it, or "
            "configure with -DCORADIAN_VULKAN=OFF for a CPU-only engine.")
    endif()

    # The host compiler for vulkan-shaders-gen. It runs on the build machine, not
    # on the phone, so it must not be the Android compiler: a toolchain file with
    # the host compilers in it is generated here, and when the build machine has
    # no g++/clang++ a zig installation is used instead (zig carries its own libc
    # and libc++, which is what makes it usable on a machine with no system
    # headers at all).
    set(CORADIAN_HOST_TOOLCHAIN_FILE "" CACHE FILEPATH
        "CMake toolchain file for the host compiler that builds the Vulkan shader generator")
    set(CORADIAN_ZIG "" CACHE FILEPATH "Path to a zig binary, used as the host compiler when no g++/clang++ exists")
    if (NOT CORADIAN_HOST_TOOLCHAIN_FILE)
        set(_coradian_zig_compiler FALSE)
        if (NOT CORADIAN_ZIG AND DEFINED ENV{ZIG})
            set(CORADIAN_ZIG "$ENV{ZIG}")
        endif()
        set(_coradian_host_cxx "")
        if (CORADIAN_ZIG AND EXISTS "${CORADIAN_ZIG}")
            set(_coradian_zig_compiler TRUE)
        else()
            # A compiler on PATH is the normal case. The NDK's own clang is
            # rejected explicitly: it is a cross compiler for Android, and a
            # tool built with it would not run on the machine doing the build.
            find_program(_coradian_host_cxx NAMES g++ c++ clang++
                NO_CMAKE_FIND_ROOT_PATH NO_SYSTEM_ENVIRONMENT_PATH)
            if (_coradian_host_cxx AND _coradian_host_cxx MATCHES "^${ANDROID_NDK}/")
                set(_coradian_host_cxx "")
            endif()
            if (NOT _coradian_host_cxx)
                message(FATAL_ERROR
                    "The Vulkan backend needs a host C++ compiler for its shader generator, "
                    "and this machine has neither g++/clang++ on PATH nor a zig binary. Set "
                    "-DCORADIAN_ZIG=/path/to/zig (or -DCORADIAN_HOST_TOOLCHAIN_FILE=...), "
                    "or configure with -DCORADIAN_VULKAN=OFF for a CPU-only engine.")
            endif()
        endif()

        set(_coradian_host_toolchain "${CMAKE_CURRENT_BINARY_DIR}/coradian-host-toolchain.cmake")
        if (_coradian_zig_compiler)
            # CMake invokes a compiler by path; zig takes the language as a
            # subcommand, so two two-line wrappers stand in for cc and c++.
            foreach(_lang cc cxx)
                set(_script "${CMAKE_CURRENT_BINARY_DIR}/zig-${_lang}")
                if (_lang STREQUAL "cc")
                    file(WRITE "${_script}" "#!/bin/sh\nexec \"${CORADIAN_ZIG}\" cc \"$@\"\n")
                else()
                    file(WRITE "${_script}" "#!/bin/sh\nexec \"${CORADIAN_ZIG}\" c++ \"$@\"\n")
                endif()
                execute_process(COMMAND chmod +x "${_script}")
            endforeach()
            file(WRITE "${_coradian_host_toolchain}"
                "set(CMAKE_SYSTEM_NAME Linux)\n"
                "set(CMAKE_BUILD_TYPE Release)\n"
                "set(CMAKE_C_COMPILER \"${CMAKE_CURRENT_BINARY_DIR}/zig-cc\")\n"
                "set(CMAKE_CXX_COMPILER \"${CMAKE_CURRENT_BINARY_DIR}/zig-cxx\")\n"
                "set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)\n"
                "set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY NEVER)\n"
                "set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE NEVER)\n")
        else()
            file(WRITE "${_coradian_host_toolchain}"
                "set(CMAKE_SYSTEM_NAME Linux)\n"
                "set(CMAKE_BUILD_TYPE Release)\n"
                "set(CMAKE_C_FLAGS -O2)\n"
                "set(CMAKE_CXX_FLAGS -O2)\n"
                "set(CMAKE_C_COMPILER \"${_coradian_host_cxx}\")\n"
                "set(CMAKE_CXX_COMPILER \"${_coradian_host_cxx}\")\n"
                "set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)\n"
                "set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY NEVER)\n"
                "set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE NEVER)\n")
        endif()
        set(CORADIAN_HOST_TOOLCHAIN_FILE "${_coradian_host_toolchain}")
    endif()
    set(GGML_VULKAN_SHADERS_GEN_TOOLCHAIN "${CORADIAN_HOST_TOOLCHAIN_FILE}"
        CACHE FILEPATH "" FORCE)
    message(STATUS "Coradian: Vulkan backend on, shader generator host toolchain ${CORADIAN_HOST_TOOLCHAIN_FILE}")
endif()

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../llama ${CMAKE_CURRENT_BINARY_DIR}/llama)

# ggml-vulkan.cpp is one translation unit of ~19k lines of templates. At -O3 the
# Android compiler needs more memory than this build host has for a single
# process; -O2 keeps the kernels it generates the same and the compile bounded.
if (TARGET ggml-vulkan)
    target_compile_options(ggml-vulkan PRIVATE -O2)
endif()

add_library(coradian_llama SHARED coradian_llama.cpp)

target_link_libraries(coradian_llama PRIVATE llama ggml)
target_link_libraries(coradian_llama PRIVATE android log)

target_link_options(coradian_llama PRIVATE
    -Wl,--exclude-libs,ALL
    -Wl,-Bsymbolic
    -Wl,--gc-sections
    -Wl,--no-undefined)
