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
#include <stdexcept>
#include <cstdlib>

extern "C" {
void smc_push_event(int type, double a, double b, int c);
int smc_cursor_mode(void);
}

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
        if (name == "." || name == ".." || name == "libjvm.so") continue;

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

std::vector<std::string> fromJavaArray(JNIEnv* env, jobjectArray values) {
    std::vector<std::string> result;
    if (values == nullptr) return result;
    const jsize count = env->GetArrayLength(values);
    result.reserve(static_cast<size_t>(count));
    for (jsize index = 0; index < count; ++index) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(values, index));
        result.push_back(fromJava(env, value));
        if (value != nullptr) env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            throw std::runtime_error("Could not read JVM launch arguments");
        }
    }
    return result;
}

std::string throwableText(JNIEnv* env) {
    if (!env->ExceptionCheck()) return {};
    jthrowable throwable = env->ExceptionOccurred();
    env->ExceptionClear();
    if (throwable == nullptr) return "unknown Java exception";
    jclass throwableClass = env->GetObjectClass(throwable);
    jmethodID toString = throwableClass == nullptr
            ? nullptr
            : env->GetMethodID(throwableClass, "toString", "()Ljava/lang/String;");
    if (env->ExceptionCheck()) env->ExceptionClear();
    std::string result = "Java exception";
    if (toString != nullptr) {
        auto text = static_cast<jstring>(env->CallObjectMethod(throwable, toString));
        if (!env->ExceptionCheck() && text != nullptr) {
            result = fromJava(env, text);
            env->DeleteLocalRef(text);
        } else {
            env->ExceptionClear();
        }
    }
    if (throwableClass != nullptr) env->DeleteLocalRef(throwableClass);
    env->DeleteLocalRef(throwable);
    return result;
}

std::string resolveJvmLibraryPath(const std::string& javaHome) {
    const std::vector<std::string> candidates = {
            javaHome + "/lib/server/libjvm.so",
            javaHome + "/lib/aarch64/server/libjvm.so",
            javaHome + "/lib/arm64/server/libjvm.so",
            javaHome + "/jre/lib/aarch64/server/libjvm.so",
            javaHome + "/jre/lib/arm64/server/libjvm.so"
    };
    for (const auto& candidate : candidates) {
        struct stat info{};
        if (stat(candidate.c_str(), &info) == 0 && S_ISREG(info.st_mode)) {
            return candidate;
        }
    }
    return {};
}

std::string runtimeNativeSearchPath(const std::string& javaHome) {
    const std::vector<std::string> candidates = {
            javaHome + "/lib/server",
            javaHome + "/lib/aarch64/server",
            javaHome + "/lib/arm64/server",
            javaHome + "/jre/lib/aarch64/server",
            javaHome + "/jre/lib/arm64/server",
            javaHome + "/lib",
            javaHome + "/jre/lib"
    };
    std::ostringstream result;
    bool first = true;
    for (const auto& candidate : candidates) {
        struct stat info{};
        if (stat(candidate.c_str(), &info) == 0 && S_ISDIR(info.st_mode)) {
            if (!first) result << ":";
            result << candidate;
            first = false;
        }
    }
    return result.str();
}

std::string eglHandleText(uintptr_t handle) {
    std::ostringstream stream;
    stream << "0x" << std::hex << handle;
    return stream.str();
}
}

// C ABI consumed by NEXOR's Android GLFW/window compatibility layer.
extern "C" int nexor_android_egl_make_current() {
    if (gEglDisplay == EGL_NO_DISPLAY ||
        gEglContext == EGL_NO_CONTEXT ||
        gEglSurface == EGL_NO_SURFACE) {
        return 0;
    }
    if (eglGetCurrentDisplay() == gEglDisplay &&
        eglGetCurrentContext() == gEglContext &&
        eglGetCurrentSurface(EGL_DRAW) == gEglSurface) {
        return 1;
    }
    return eglMakeCurrent(gEglDisplay, gEglSurface, gEglSurface, gEglContext) == EGL_TRUE ? 1 : 0;
}

extern "C" int nexor_android_egl_swap_buffers() {
    if (gEglDisplay == EGL_NO_DISPLAY || gEglSurface == EGL_NO_SURFACE) return 0;
    return eglSwapBuffers(gEglDisplay, gEglSurface) == EGL_TRUE ? 1 : 0;
}

extern "C" int nexor_android_egl_get_surface_size(int* width, int* height) {
    if (width == nullptr || height == nullptr ||
        gEglDisplay == EGL_NO_DISPLAY || gEglSurface == EGL_NO_SURFACE) return 0;
    EGLint currentWidth = 0;
    EGLint currentHeight = 0;
    if (eglQuerySurface(gEglDisplay, gEglSurface, EGL_WIDTH, &currentWidth) != EGL_TRUE ||
        eglQuerySurface(gEglDisplay, gEglSurface, EGL_HEIGHT, &currentHeight) != EGL_TRUE) {
        return 0;
    }
    *width = currentWidth;
    *height = currentHeight;
    return 1;
}

extern "C" int nexor_android_input_poll(char* output, size_t capacity) {
    if (output == nullptr || capacity == 0) return 0;
    std::lock_guard<std::mutex> guard(gInputMutex);
    if (gInputEvents.empty()) return 0;
    const std::string event = std::move(gInputEvents.front());
    gInputEvents.pop_front();
    const size_t count = std::min(capacity - 1, event.size());
    std::copy_n(event.data(), count, output);
    output[count] = '\0';
    return static_cast<int>(count);
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_makeCapturedEglContextCurrent(
        JNIEnv* /* env */,
        jobject /* receiver */) {
    return nexor_android_egl_make_current() == 1 ? JNI_TRUE : JNI_FALSE;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_swapCapturedEglBuffers(
        JNIEnv* /* env */,
        jobject /* receiver */) {
    return nexor_android_egl_swap_buffers() == 1 ? JNI_TRUE : JNI_FALSE;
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
    smc_push_event(1, static_cast<double>(keyCode), 0.0, action);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pushMouseMotionEvent(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jfloat deltaX,
        jfloat deltaY,
        jfloat cursorX,
        jfloat cursorY) {
    std::ostringstream event;
    event << "MOUSE_MOVE|" << std::fixed << std::setprecision(2)
          << deltaX << "|" << deltaY << "|" << cursorX << "|" << cursorY;
    enqueueInputEvent(event.str());
    // GLFW_CURSOR_DISABLED expects cumulative relative motion; normal mode
    // expects absolute cursor positions inside the Android surface.
    if (smc_cursor_mode() == 0x00034003) {
        smc_push_event(7, deltaX, deltaY, 0);
    } else {
        smc_push_event(3, cursorX, cursorY, 0);
    }
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pushMouseButtonEvent(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jint button,
        jint action,
        jfloat x,
        jfloat y) {
    std::ostringstream event;
    event << "MOUSE_BUTTON|" << button << "|" << action << "|"
          << std::fixed << std::setprecision(2) << x << "|" << y;
    enqueueInputEvent(event.str());
    smc_push_event(4, static_cast<double>(button), 0.0, action);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pushScrollEvent(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jfloat horizontal,
        jfloat vertical) {
    std::ostringstream event;
    event << "SCROLL|" << std::fixed << std::setprecision(2)
          << horizontal << "|" << vertical;
    enqueueInputEvent(event.str());
    smc_push_event(5, horizontal, vertical, 0);
}

extern "C"
JNIEXPORT void JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_pushCharacterEvent(
        JNIEnv* /* env */,
        jobject /* receiver */,
        jint codePoint) {
    if (codePoint < 0x20 || codePoint > 0x10FFFF ||
        (codePoint >= 0xD800 && codePoint <= 0xDFFF)) return;
    std::ostringstream event;
    event << "CHAR|" << codePoint;
    enqueueInputEvent(event.str());
    smc_push_event(2, static_cast<double>(codePoint), 0.0, 0);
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
        preloadRuntimeDependencies(javaHome + "/lib");

        const std::string libraryPath = resolveJvmLibraryPath(javaHome);
        if (libraryPath.empty()) {
            return makeResult(env, "ERROR: no supported ARM64 libjvm.so layout found");
        }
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


extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_startMinecraft(
        JNIEnv* env,
        jobject /* receiver */,
        jstring javaHomeValue,
        jstring dependencyDirectoryValue,
        jstring nativeLibraryDirectoryValue,
        jstring mainClassValue,
        jobjectArray vmOptionsValue,
        jobjectArray gameArgumentsValue) {
    const std::string javaHome = fromJava(env, javaHomeValue);
    const std::string dependencyDirectory = fromJava(env, dependencyDirectoryValue);
    const std::string nativeLibraryDirectory = fromJava(env, nativeLibraryDirectoryValue);
    const std::string mainClass = fromJava(env, mainClassValue);
    if (javaHome.empty() || mainClass.empty() || nativeLibraryDirectory.empty()) {
        return makeResult(env, "ERROR: launch configuration has an empty required path or main class");
    }

    std::vector<std::string> vmOptions;
    std::vector<std::string> gameArguments;
    try {
        vmOptions = fromJavaArray(env, vmOptionsValue);
        gameArguments = fromJavaArray(env, gameArgumentsValue);
    } catch (const std::exception& error) {
        return makeResult(env, std::string("ERROR: ") + error.what());
    }

    std::unique_lock<std::mutex> guard(gMutex);
    if (gJavaVm != nullptr) {
        return makeResult(env, "ERROR: an embedded HotSpot VM has already been started in this process");
    }
    if (gJvmLibrary == nullptr || gCreateJavaVm == nullptr || gJavaHome != javaHome) {
        return makeResult(env, "ERROR: validateRuntime must succeed for this Java runtime before launch");
    }

    // The JDK's adjacent shared libraries were preloaded before libjvm.so
    // was opened by validateRuntime(). Do not reopen them while the VM starts.
    const char* existingLdPath = std::getenv("LD_LIBRARY_PATH");
    std::string ldPath = dependencyDirectory + ":" +
                         runtimeNativeSearchPath(javaHome) + ":" +
                         nativeLibraryDirectory;
    if (existingLdPath != nullptr && *existingLdPath != '\0') {
        ldPath += ":";
        ldPath += existingLdPath;
    }
    setenv("JAVA_HOME", javaHome.c_str(), 1);
    setenv("LD_LIBRARY_PATH", ldPath.c_str(), 1);

    std::vector<JavaVMOption> options(vmOptions.size());
    for (size_t index = 0; index < vmOptions.size(); ++index) {
        if (vmOptions[index].empty()) {
            return makeResult(env, "ERROR: empty HotSpot VM option");
        }
        options[index].optionString = const_cast<char*>(vmOptions[index].c_str());
        options[index].extraInfo = nullptr;
    }

    JavaVMInitArgs initArgs{};
    initArgs.version = kEmbeddedJniVersion18;
    initArgs.nOptions = static_cast<jint>(options.size());
    initArgs.options = options.empty() ? nullptr : options.data();
    initArgs.ignoreUnrecognized = JNI_FALSE;

    JavaVM* vm = nullptr;
    JNIEnv* gameEnv = nullptr;
    const jint createResult = gCreateJavaVm(&vm, reinterpret_cast<void**>(&gameEnv), &initArgs);
    if (createResult != JNI_OK || vm == nullptr || gameEnv == nullptr) {
        std::ostringstream message;
        message << "ERROR: JNI_CreateJavaVM failed with code " << createResult;
        return makeResult(env, message.str());
    }
    gJavaVm = vm;
    guard.unlock();

    std::string jniMainClass = mainClass;
    std::replace(jniMainClass.begin(), jniMainClass.end(), '.', '/');
    jclass mainClassObject = gameEnv->FindClass(jniMainClass.c_str());
    if (mainClassObject == nullptr || gameEnv->ExceptionCheck()) {
        const std::string error = throwableText(gameEnv);
        return makeResult(env, "ERROR: cannot load game main class " + mainClass + ": " + error);
    }

    jclass stringClass = gameEnv->FindClass("java/lang/String");
    if (stringClass == nullptr || gameEnv->ExceptionCheck()) {
        const std::string error = throwableText(gameEnv);
        gameEnv->DeleteLocalRef(mainClassObject);
        return makeResult(env, "ERROR: Java String class is unavailable: " + error);
    }
    jobjectArray arguments = gameEnv->NewObjectArray(
            static_cast<jsize>(gameArguments.size()), stringClass, nullptr);
    if (arguments == nullptr || gameEnv->ExceptionCheck()) {
        const std::string error = throwableText(gameEnv);
        gameEnv->DeleteLocalRef(stringClass);
        gameEnv->DeleteLocalRef(mainClassObject);
        return makeResult(env, "ERROR: cannot allocate Minecraft argument array: " + error);
    }
    for (size_t index = 0; index < gameArguments.size(); ++index) {
        jstring value = gameEnv->NewStringUTF(gameArguments[index].c_str());
        if (value == nullptr || gameEnv->ExceptionCheck()) {
            const std::string error = throwableText(gameEnv);
            gameEnv->DeleteLocalRef(arguments);
            gameEnv->DeleteLocalRef(stringClass);
            gameEnv->DeleteLocalRef(mainClassObject);
            return makeResult(env, "ERROR: cannot encode Minecraft argument: " + error);
        }
        gameEnv->SetObjectArrayElement(arguments, static_cast<jsize>(index), value);
        gameEnv->DeleteLocalRef(value);
        if (gameEnv->ExceptionCheck()) {
            const std::string error = throwableText(gameEnv);
            gameEnv->DeleteLocalRef(arguments);
            gameEnv->DeleteLocalRef(stringClass);
            gameEnv->DeleteLocalRef(mainClassObject);
            return makeResult(env, "ERROR: cannot store Minecraft argument: " + error);
        }
    }

    jmethodID mainMethod = gameEnv->GetStaticMethodID(
            mainClassObject, "main", "([Ljava/lang/String;)V");
    if (mainMethod == nullptr || gameEnv->ExceptionCheck()) {
        const std::string error = throwableText(gameEnv);
        gameEnv->DeleteLocalRef(arguments);
        gameEnv->DeleteLocalRef(stringClass);
        gameEnv->DeleteLocalRef(mainClassObject);
        return makeResult(env, "ERROR: game main(String[]) method not found: " + error);
    }

    gameEnv->CallStaticVoidMethod(mainClassObject, mainMethod, arguments);
    const std::string gameError = throwableText(gameEnv);
    gameEnv->DeleteLocalRef(arguments);
    gameEnv->DeleteLocalRef(stringClass);
    gameEnv->DeleteLocalRef(mainClassObject);
    if (!gameError.empty()) {
        return makeResult(env, "ERROR: Minecraft exited with Java exception: " + gameError);
    }
    return makeResult(env, "OK: Minecraft main method returned");
}
