cmake_minimum_required(VERSION 3.22.1)
project(nexor_jvmbridge LANGUAGES CXX)

add_library(nexor_jvmbridge SHARED jvm_bridge.cpp android_egl_bridge.cpp)
target_compile_features(nexor_jvmbridge PRIVATE cxx_std_17)

find_library(log-lib log)
find_library(egl-lib EGL)
find_library(android-lib android)
target_link_libraries(nexor_jvmbridge PRIVATE ${log-lib} ${egl-lib} ${android-lib} ${CMAKE_DL_LIBS})
