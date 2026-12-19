cmake_minimum_required(VERSION 3.22.1)
project(nexor_jvmbridge LANGUAGES C CXX)

include(FetchContent)

# Build OpenAL Soft for Android and require the platform's OpenSL ES backend.
# LWJGL's shared JNI dispatcher calls the standard OpenAL C API in libopenal.so.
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

# Android implementation of the GLFW 3 window/input API used by LWJGL 3.
# The source is based on Mobilix's EGL-only GLFW subset; all OSMesa/Pojav
# conditional code was excluded. See README and THIRD_PARTY_NOTICES.
add_library(glfw SHARED android_glfw.c)
set_target_properties(glfw PROPERTIES C_STANDARD 99 C_STANDARD_REQUIRED ON)
target_compile_options(glfw PRIVATE -fvisibility=hidden)
find_library(glfw-log-lib log)
find_library(glfw-egl-lib EGL)
find_library(glfw-android-lib android)
target_link_libraries(glfw PRIVATE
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

# The downloaded JRE lives in writable app-private storage. Android 10+
# forbids exec() of binaries from that directory for apps targeting API 29+.
# Ship this small PIE executable inside the APK; it creates HotSpot in its own
# process by dlopen()'ing the selected runtime's libjvm.so.
add_executable(nexor_gamehost_bin game_host.cpp)
target_compile_features(nexor_gamehost_bin PRIVATE cxx_std_17)
target_link_libraries(nexor_gamehost_bin PRIVATE ${CMAKE_DL_LIBS})
set_target_properties(nexor_gamehost_bin PROPERTIES
    PREFIX ""
    OUTPUT_NAME "libnexor_gamehost"
    SUFFIX ".so"
)
target_link_options(nexor_gamehost_bin PRIVATE "-Wl,-z,relro" "-Wl,-z,now")
set(NEXOR_GAMEHOST_JNILIB_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a")
add_custom_command(TARGET nexor_gamehost_bin POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E make_directory "${NEXOR_GAMEHOST_JNILIB_DIR}"
    COMMAND ${CMAKE_COMMAND} -E copy "$<TARGET_FILE:nexor_gamehost_bin>" "${NEXOR_GAMEHOST_JNILIB_DIR}/libnexor_gamehost.so"
    COMMAND ${CMAKE_COMMAND} -E chmod 755 "${NEXOR_GAMEHOST_JNILIB_DIR}/libnexor_gamehost.so"
    COMMENT "Packaging APK-bundled ARM64 NEXOR JVM process host"
    VERBATIM
)

find_library(log-lib log)
find_library(egl-lib EGL)
find_library(android-lib android)
# OpenAL Soft provides the standard C API consumed by LWJGL's JNI dispatcher.
target_link_options(OpenAL PRIVATE "-Wl,--no-undefined")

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
