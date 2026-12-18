#include <jni.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <dlfcn.h>
#include <dirent.h>
#include <sys/stat.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <deque>
#include <iomanip>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>

#define LOG_TAG "NEXOR-JVM"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

using CreateJavaVmFn = jint (JNICALL *)(JavaVM**, void**, void*);
constexpr jint kEmbeddedJniVersion18 = 0x00010008;
constexpr size_t kMaxInputEvents = 1024;

namespace {
std::mutex gMutex;
JavaVM* gJavaVm = nullptr;
CreateJavaVmFn gCreateJavaVm = nullptr;
void* gJvmLibrary = nullptr;
std::string gJavaHome;
std::vector<void*> gDependencyLibraries;

std::mutex gInputMutex;
std::deque<std::string> gInputEvents;
EGLDisplay gEglDisplay = EGL_NO_DISPLAY;
EGLContext gEglContext = EGL_NO_CONTEXT;
EGLSurface gEglSurface = EGL_NO_SURFACE;
std::atomic<int> gSurfaceWidth{0};
std::atomic<int> gSurfaceHeight{0};

jstring makeResult(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

std::string fromJava(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void enqueueInputEvent(const std::string& event) {
    std::lock_guard<std::mutex> guard(gInputMutex);
    if (gInputEvents.size() >= kMaxInputEvents) {
        gInputEvents.pop_front();
    }
    gInputEvents.push_back(event);
}

void collectSharedObjects(const std::string& directory, std::vector<std::string>& output) {
    DIR* handle = opendir(directory.c_str());
    if (handle == nullptr) return;

    while (dirent* entry = readdir(handle)) {
        const std::string name(entry->d_name);
        if (name == "." || name == "..") continue;

        const std::string fullPath = directory + "/" + name;
        struct stat info{};
        if (stat(fullPath.c_str(), &info) != 0) continue;

        if (S_ISDIR(info.st_mode)) {
            collectSharedObjects(fullPath, output);
        } else if (S_ISREG(info.st_mode) &&
                   name.size() >= 3 &&
                   name.compare(name.size() - 3, 3, ".so") == 0) {
            output.push_back(fullPath);
        }
    }
    closedir(handle);
}

// Some Android Java distributions carry non-system .so dependencies next to
// the JDK. Load them globally first so libjvm can resolve their SONAMEs.
void preloadRuntimeDependencies(const std::string& directory) {
    if (directory.empty()) return;

    std::vector<std::string> pending;
    collectSharedObjects(directory, pending);
    std::sort(pending.begin(), pending.end());

    size_t passes = 0;
    while (!pending.empty() && passes <= pending.size() + 1) {
        bool loadedAtLeastOne = false;
        for (auto it = pending.begin(); it != pending.end();) {
            dlerror();
            void* library = dlopen(it->c_str(), RTLD_NOW | RTLD_GLOBAL);
            if (library != nullptr) {
                gDependencyLibraries.push_back(library);
                it = pending.erase(it);
                loadedAtLeastOne = true;
            } else {
                const char* error = dlerror();
                LOGE("Optional runtime dependency failed to preload: %s (%s)",
                     it->c_str(), error == nullptr ? "unknown error" : error);
                ++it;
            }
        }
        if (!loadedAtLeastOne) break;
        ++passes;
    }
}

std::string eglHandleText(uintptr_t handle) {
    std::ostringstream stream;
    stream << "0x" << std::hex << handle;
    return stream.str();
}
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_captureCurrentEglContext(
        JNIEnv* env,
        jobject /* receiver */) {
    const EGLDisplay display = eglGetCurrentDisplay();
    const EGLContext context = eglGetCurrentContext();
    const EGLSurface surface = eglGetCurrentSurface(EGL_DRAW);

    if (display == EGL_NO_DISPLAY || context == EGL_NO_CONTEXT || surface == EGL_NO_SURFACE) {
        return makeResult(env, "ERROR: no current EGL display/context/surface on render thread");
    }

    gEglDisplay = display;
    gEglContext = context;
    gEglSurface = surface;

    EGLint clientVersion = 0;
    eglQueryContext(display, context, EGL_CONTEXT_CLIENT_VERSION, &clientVersion);
    std::ostringstream result;
    result << "OK: native EGL context captured; ES " << clientVersion
           << "; context=" << eglHandleText(reinterpret_cast<uintptr_t>(context));
    return makeResult(env, result.str());
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_updateGraphicsSurfaceSize(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jint width,
        jint height) {
    gSurfaceWidth.store(std::max(0, static_cast<int>(width)));
    gSurfaceHeight.store(std::max(0, static_cast<int>(height)));
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pushTouchEvent(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jint action,
        jfloat x,
        jfloat y,
        jint pointerId) {
    std::ostringstream event;
    event << "TOUCH|" << action << "|" << pointerId << "|"
          << std::fixed << std::setprecision(2) << x << "|" << y;
    enqueueInputEvent(event.str());
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pushKeyEvent(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jint keyCode,
        jint action) {
    std::ostringstream event;
    event << "KEY|" << keyCode << "|" << action;
    enqueueInputEvent(event.str());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pollInputEvent(
        JNIEnv* env,
        jobject /* receiver */) {
    std::lock_guard<std::mutex> guard(gInputMutex);
    if (gInputEvents.empty()) return nullptr;
    std::string event = std::move(gInputEvents.front());
    gInputEvents.pop_front();
    return makeResult(env, event);
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_validateRuntime(
        JNIEnv* env,
        jobject /* receiver */,
        jstring javaHomeValue,
        jstring dependencyDirectoryValue) {
    std::lock_guard<std::mutex> guard(gMutex);

    const std::string javaHome = fromJava(env, javaHomeValue);
    const std::string dependencyDirectory = fromJava(env, dependencyDirectoryValue);
    if (javaHome.empty()) {
        return makeResult(env, "ERROR: Java home is empty");
    }
    if (gJavaVm != nullptr) {
        return makeResult(env,
                "ERROR: an embedded JVM is already running; runtime cannot be switched");
    }
    if (gJvmLibrary != nullptr && gJavaHome != javaHome) {
        // The validation path has not created a VM, so it is safe to unload
        // the previously checked runtime before validating a different one.
        dlclose(gJvmLibrary);
        gJvmLibrary = nullptr;
        gCreateJavaVm = nullptr;
        gJavaHome.clear();
        for (auto it = gDependencyLibraries.rbegin();
             it != gDependencyLibraries.rend(); ++it) {
            dlclose(*it);
        }
        gDependencyLibraries.clear();
    }

    if (gJvmLibrary == nullptr) {
        preloadRuntimeDependencies(dependencyDirectory);

        const std::string libraryPath = javaHome + "/lib/server/libjvm.so";
        dlerror();
        gJvmLibrary = dlopen(libraryPath.c_str(), RTLD_NOW | RTLD_LOCAL);
        if (gJvmLibrary == nullptr) {
            const char* error = dlerror();
            return makeResult(env, std::string("ERROR: cannot load libjvm.so: ") +
                                      (error == nullptr ? "unknown linker error" : error));
        }
    }

    dlerror();
    gCreateJavaVm = reinterpret_cast<CreateJavaVmFn>(
            dlsym(gJvmLibrary, "JNI_CreateJavaVM"));
    if (gCreateJavaVm == nullptr) {
        const char* error = dlerror();
        return makeResult(env, std::string("ERROR: JNI_CreateJavaVM not found: ") +
                                  (error == nullptr ? "unknown symbol error" : error));
    }

    // Only validate the Android-native HotSpot library here. Do not create the
    // VM from a diagnostics button: the real game classpath and VM options must
    // be supplied together exactly once, when an actual launch is implemented.
    gJavaHome = javaHome;
    return makeResult(env,
            "OK: native HotSpot library validated; embedded JVM was not started");
}
