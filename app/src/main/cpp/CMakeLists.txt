# Coradian's native engines.
#
# llama.cpp and whisper.cpp both define targets named `ggml`, and both need
# their own ggml because they were released months apart against different ggml
# APIs. CMake target names are global, so the two engines cannot be
# add_subdirectory()'d into one project: each is configured and built as its own
# CMake project, and each produces exactly one shared library (engine + static
# ggml + JNI glue) into the directory Gradle packages from.
#
# The builds are serialised (-j2 each) because the build host has 4 GB of RAM.
cmake_minimum_required(VERSION 3.22)
project(coradian_native C CXX)

include(ExternalProject)

if (NOT CMAKE_LIBRARY_OUTPUT_DIRECTORY)
    set(CMAKE_LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/out")
endif()
file(MAKE_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")

set(_engine_args
    -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
    -DCMAKE_BUILD_TYPE=${CMAKE_BUILD_TYPE}
    -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
    -DCMAKE_LIBRARY_OUTPUT_DIRECTORY=${CMAKE_LIBRARY_OUTPUT_DIRECTORY}
)
if (ANDROID_ABI)
    list(APPEND _engine_args -DANDROID_ABI=${ANDROID_ABI})
endif()
if (ANDROID_PLATFORM)
    list(APPEND _engine_args -DANDROID_PLATFORM=${ANDROID_PLATFORM})
endif()
if (ANDROID_NDK)
    list(APPEND _engine_args -DANDROID_NDK=${ANDROID_NDK})
endif()
if (ANDROID_STL)
    list(APPEND _engine_args -DANDROID_STL=${ANDROID_STL})
endif()

ExternalProject_Add(coradian_llama_engine
    PREFIX "${CMAKE_CURRENT_BINARY_DIR}/llama-engine"
    SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/llama-jni"
    BINARY_DIR "${CMAKE_CURRENT_BINARY_DIR}/llama-engine/build"
    CMAKE_GENERATOR Ninja
    CMAKE_ARGS ${_engine_args}
    BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target coradian_llama -- -j2
    BUILD_BYPRODUCTS "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libcoradian_llama.so"
    INSTALL_COMMAND ""
    UPDATE_COMMAND ""
    # The engine's own tree is a dependency, not a one-time step: a Gradle
    # native build re-enters `cmake --build` every time, and Ninja inside then
    # rebuilds only what changed. With this OFF, editing llama/ or whisper/
    # left the stamp file in place and the packaging step reused the previous
    # libcoradian_*.so, which is exactly how a stale engine gets shipped.
    BUILD_ALWAYS ON
)

ExternalProject_Add(coradian_whisper_engine
    PREFIX "${CMAKE_CURRENT_BINARY_DIR}/whisper-engine"
    SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/whisper-jni"
    BINARY_DIR "${CMAKE_CURRENT_BINARY_DIR}/whisper-engine/build"
    CMAKE_GENERATOR Ninja
    CMAKE_ARGS ${_engine_args}
    BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target coradian_whisper -- -j2
    BUILD_BYPRODUCTS "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libcoradian_whisper.so"
    INSTALL_COMMAND ""
    UPDATE_COMMAND ""
    BUILD_ALWAYS ON
)

add_custom_target(coradian_native ALL
    DEPENDS coradian_llama_engine coradian_whisper_engine)

# The engines are built by the ExternalProjects above and land in the same
# output directory Gradle packages. Declaring them as imported targets is what
# makes the packaging step pick them up (AGP only packages libraries it knows
# about as targets, not every file it finds in the output folder), and the
# dependency edge keeps the order: engines first, packaging second.
add_library(coradian_llama SHARED IMPORTED)
set_target_properties(coradian_llama PROPERTIES
    IMPORTED_LOCATION "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libcoradian_llama.so")

add_library(coradian_whisper SHARED IMPORTED)
set_target_properties(coradian_whisper PROPERTIES
    IMPORTED_LOCATION "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libcoradian_whisper.so")

# The library Gradle describes (and packages) for this project. It reports the
# JNI ABI the Kotlin side was compiled against, which is how a stale engine .so
# is caught instead of crashing at the first question, and it links both engines
# so their files are part of this build's graph.
add_library(coradian_abi SHARED coradian_abi.c)
target_link_libraries(coradian_abi PRIVATE coradian_llama coradian_whisper log)
add_dependencies(coradian_abi coradian_llama_engine coradian_whisper_engine)
