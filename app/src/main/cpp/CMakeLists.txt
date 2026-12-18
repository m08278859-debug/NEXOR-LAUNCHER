cmake_minimum_required(VERSION 3.22.1)
project(nexor_jvmbridge LANGUAGES CXX)

include(FetchContent)

# Build OpenAL Soft for Android and require the platform's OpenSL ES backend.
# LWJGL's Android OpenAL JNI binding will still need to be added separately;
# packaging this shared library alone does not make Minecraft audio operational.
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

add_library(nexor_jvmbridge SHARED jvm_bridge.cpp android_egl_bridge.cpp android_openal_bridge.cpp)
target_compile_features(nexor_jvmbridge PRIVATE cxx_std_17)

find_library(log-lib log)
find_library(egl-lib EGL)
find_library(android-lib android)
target_link_libraries(
    nexor_jvmbridge
    PRIVATE
    OpenAL::OpenAL
    ${log-lib}
    ${egl-lib}
    ${android-lib}
    ${CMAKE_DL_LIBS}
)
