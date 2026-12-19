cmake_minimum_required(VERSION 3.22.1)
project(nexor_jvmbridge LANGUAGES C CXX)

include(FetchContent)

# Build OpenAL Soft for Android and require the platform's OpenSL ES backend.
# The official LWJGL 3.3.1 OpenAL JNI wrappers are compiled into this same
# libopenal.so below, matching the library name requested by Minecraft.
set(LIBTYPE SHARED CACHE STRING "OpenAL library type" FORCE)
set(ALSOFT_UTILS OFF CACHE BOOL "" FORCE)
set(ALSOFT_EXAMPLES OFF CACHE BOOL "" FORCE)
set(ALSOFT_TESTS OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_CONFIG OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_HRTF_DATA OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_AMBDEC_PRESETS OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_EXAMPLES OFF CACHE BOOL "" FORCE)
set(ALSOFT_INSTALL_UTILS OFF CACHE BOOL "" FORCE)
set(ALSOFT_BACKEND_OPENSL ON CACHE BOOL "" FORCE)
set(ALSOFT_REQUIRE_OPENSL ON CACHE BOOL "" FORCE)
FetchContent_Declare(
    openal_soft
    GIT_REPOSITORY https://github.com/kcat/openal-soft.git
    GIT_TAG 1.25.2
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(openal_soft)

# GLFW 3.3.8 headers are used only to compile the official LWJGL 3.3.1 JNI
# wrappers. NEXOR supplies its own Android EGL-backed GLFW implementation.
FetchContent_Declare(
    glfw_headers
    GIT_REPOSITORY https://github.com/glfw/glfw.git
    GIT_TAG 3.3.8
    GIT_SHALLOW TRUE
)
FetchContent_GetProperties(glfw_headers)
if(NOT glfw_headers_POPULATED)
    FetchContent_Populate(glfw_headers)
endif()

set(LWJGL_GENERATED_DIR "${CMAKE_CURRENT_SOURCE_DIR}/lwjgl-generated")
set(LWJGL_GLFW_JNI "${LWJGL_GENERATED_DIR}/glfw/org_lwjgl_glfw_GLFW.c")
file(GLOB_RECURSE LWJGL_OPENAL_JNI CONFIGURE_DEPENDS
    "${LWJGL_GENERATED_DIR}/openal/*.c")
set(LWJGL_CORE_HEADERS "${LWJGL_GENERATED_DIR}/core")
set(LWJGL_CORE_LINUX_HEADERS "${LWJGL_GENERATED_DIR}/core/linux")
set(LWJGL_CORE_GENERATED_HEADERS "${LWJGL_GENERATED_DIR}/core/linux")

if(NOT EXISTS "${LWJGL_GLFW_JNI}")
    message(FATAL_ERROR "LWJGL GLFW JNI sources are missing. Run scripts/build-lwjgl3-android.sh.")
endif()
if(NOT LWJGL_OPENAL_JNI)
    message(FATAL_ERROR "LWJGL OpenAL JNI sources are missing. Run scripts/build-lwjgl3-android.sh.")
endif()

# Android implementation of the GLFW 3 window/input API used by LWJGL 3.
# The source is based on Mobilix's EGL-only GLFW subset; all OSMesa/Pojav
# conditional code was excluded. See README and THIRD_PARTY_NOTICES.
add_library(lwjgl_core SHARED IMPORTED GLOBAL)
set_target_properties(lwjgl_core PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a/liblwjgl.so"
)

add_library(glfw SHARED android_glfw.c ${LWJGL_GLFW_JNI})
set_target_properties(glfw PROPERTIES C_STANDARD 99 C_STANDARD_REQUIRED ON)
target_compile_options(glfw PRIVATE -fvisibility=hidden)
target_compile_definitions(glfw PRIVATE LWJGL_LINUX)
target_include_directories(glfw PRIVATE
    "${LWJGL_CORE_HEADERS}"
    "${LWJGL_CORE_LINUX_HEADERS}"
    "${LWJGL_CORE_GENERATED_HEADERS}"
    "${glfw_headers_SOURCE_DIR}/include"
)
find_library(glfw-log-lib log)
find_library(glfw-egl-lib EGL)
find_library(glfw-android-lib android)
target_link_libraries(glfw PRIVATE
    lwjgl_core
    ${glfw-log-lib}
    ${glfw-egl-lib}
    ${glfw-android-lib}
    ${CMAKE_DL_LIBS}
)
target_link_options(glfw PRIVATE "-Wl,--no-undefined")

add_library(nexor_jvmbridge SHARED
    jvm_bridge.cpp
    android_egl_bridge.cpp
    android_openal_bridge.cpp
    android_glfw_bridge.cpp
)
target_compile_features(nexor_jvmbridge PRIVATE cxx_std_17)

find_library(log-lib log)
find_library(egl-lib EGL)
find_library(android-lib android)
# OpenAL Soft must export both the OpenAL API and the JNI entry points used by
# Minecraft's org.lwjgl.openal classes.
target_sources(OpenAL PRIVATE ${LWJGL_OPENAL_JNI})
target_compile_definitions(OpenAL PRIVATE LWJGL_LINUX)
target_link_libraries(OpenAL PRIVATE lwjgl_core)
target_link_options(OpenAL PRIVATE "-Wl,--no-undefined")
target_include_directories(OpenAL PRIVATE
    "${LWJGL_CORE_HEADERS}"
    "${LWJGL_CORE_LINUX_HEADERS}"
    "${LWJGL_CORE_GENERATED_HEADERS}"
)

target_link_libraries(
    nexor_jvmbridge
    PRIVATE
    OpenAL::OpenAL
    glfw
    ${log-lib}
    ${egl-lib}
    ${android-lib}
    ${CMAKE_DL_LIBS}
)
