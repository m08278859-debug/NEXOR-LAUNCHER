#include <jni.h>
#include <EGL/egl.h>
#include <cstdint>

namespace {
jlong asLong(EGLDisplay value) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(value));
}
jlong asLong(EGLContext value) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(value));
}
jlong asLong(EGLSurface value) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(value));
}
}

extern "C"
JNIEXPORT jlongArray JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_currentEglHandles(
        JNIEnv* env,
        jobject /* receiver */) {
    const EGLDisplay display = eglGetCurrentDisplay();
    const EGLContext context = eglGetCurrentContext();
    const EGLSurface surface = eglGetCurrentSurface(EGL_DRAW);

    EGLint width = 0;
    EGLint height = 0;
    if (display != EGL_NO_DISPLAY && surface != EGL_NO_SURFACE) {
        eglQuerySurface(display, surface, EGL_WIDTH, &width);
        eglQuerySurface(display, surface, EGL_HEIGHT, &height);
    }

    const jlong values[5] = {
            asLong(display),
            asLong(context),
            asLong(surface),
            static_cast<jlong>(width),
            static_cast<jlong>(height)
    };
    jlongArray result = env->NewLongArray(5);
    if (result != nullptr) {
        env->SetLongArrayRegion(result, 0, 5, values);
    }
    return result;
}
