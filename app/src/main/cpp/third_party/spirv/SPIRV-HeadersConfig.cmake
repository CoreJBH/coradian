# The SPIR-V headers, as the package ggml-vulkan asks for.
#
# Upstream SPIRV-Headers installs a config of this name next to its headers; the
# Vulkan backend's `find_package(SPIRV-Headers CONFIG REQUIRED)` exists to locate
# `spirv/unified1/spirv.hpp`, which ggml-vulkan includes to read the opcodes of a
# compiled shader. This project carries that one header under third_party/ so an
# Android build needs no Vulkan SDK installed, and this file is the package the
# find_package call resolves to. It defines the same imported target, with the
# same interface, so nothing downstream can tell the difference.
if(NOT TARGET SPIRV-Headers::SPIRV-Headers)
    add_library(SPIRV-Headers::SPIRV-Headers INTERFACE IMPORTED)
    set_target_properties(SPIRV-Headers::SPIRV-Headers PROPERTIES
        INTERFACE_INCLUDE_DIRECTORIES "${CMAKE_CURRENT_LIST_DIR}/include")
endif()

set(SPIRV-Headers_FOUND TRUE)
set(SPIRV-Headers_VERSION "vulkan-sdk-1.4.335.0")
