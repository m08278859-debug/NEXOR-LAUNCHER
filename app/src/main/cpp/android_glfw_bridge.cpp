#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>

#include <mutex>
#include <string>

extern "C" {
void smc_set_surface(ANativeWindow* window, int width, int height);
void smc_surface_lost(void);
int smc_set_gl_lib(const char* path);
}

namespace {
std::mutex gSurfaceMutex;
ANativeWindow* gNativeWindow = nullptr;

jstring result(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_prepareAndroidGameGraphics(
        JNIEnv* env,
        jobject /* receiver */,
        jstring glLibraryPathValue) {
    if (glLibraryPathValue == nullptr) {
        return result(env, "ERROR: graphics library path is empty");
    }
    const char* path = env->GetStringUTFChars(glLibraryPathValue, nullptr);
    if (path == nullptr) {
        return result(env, "ERROR: could not read graphics library path");
    }
    const bool ready = smc_set_gl_lib(path) == 1;
    const std::string pathCopy(path);
    env->ReleaseStringUTFChars(glLibraryPathValue, path);
    if (!ready) {
        return result(env, "ERROR: could not load Android OpenGL provider: " + pathCopy);
    }
    return result(env, "OK: Android GLFW loaded the selected OpenGL/EGL provider");
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_setAndroidGameSurface(
        JNIEnv* env,
        jobject /* receiver */,
        jobject surfaceValue,
        jint width,
        jint height) {
    if (surfaceValue == nullptr || width <= 0 || height <= 0) {
        return result(env, "ERROR: Android game surface or dimensions are invalid");
    }

    ANativeWindow* nextWindow = ANativeWindow_fromSurface(env, surfaceValue);
    if (nextWindow == nullptr) {
        return result(env, "ERROR: ANativeWindow_fromSurface returned null");
    }
    const int geometry = ANativeWindow_setBuffersGeometry(
            nextWindow, width, height, WINDOW_FORMAT_RGBA_8888);
    if (geometry != 0) {
        ANativeWindow_release(nextWindow);
        return result(env, "ERROR: could not set Android window buffer geometry");
    }

    ANativeWindow* previousWindow = nullptr;
    {
        std::lock_guard<std::mutex> guard(gSurfaceMutex);
        previousWindow = gNativeWindow;
        gNativeWindow = nextWindow;
        smc_set_surface(nextWindow, width, height);
    }
    // EGL retains the native window used by an EGLSurface. Release only our
    // ANativeWindow_fromSurface reference; the GLFW shim recreates the EGL
    // surface on its render thread when it sees the new window pointer.
    if (previousWindow != nullptr) {
        ANativeWindow_release(previousWindow);
    }

    return result(env, "OK: Android ANativeWindow attached to the GLFW backend");
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_clearAndroidGameSurface(
        JNIEnv* /* env */,
        jobject /* receiver */) {
    ANativeWindow* previousWindow = nullptr;
    {
        std::lock_guard<std::mutex> guard(gSurfaceMutex);
        smc_surface_lost();
        previousWindow = gNativeWindow;
        gNativeWindow = nullptr;
    }
    if (previousWindow != nullptr) {
        ANativeWindow_release(previousWindow);
    }
}
