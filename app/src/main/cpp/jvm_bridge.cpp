#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>

#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "NEXOR-JVM"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

using CreateJavaVmFn = jint (JNICALL *)(JavaVM**, void**, void*);
constexpr jint kEmbeddedJniVersion18 = 0x00010008;

namespace {
std::mutex gMutex;
JavaVM* gJavaVm = nullptr;
void* gJvmLibrary = nullptr;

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
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_probe(
        JNIEnv* env,
        jobject /* receiver */,
        jstring javaHomeValue,
        jstring temporaryDirectoryValue) {
    std::lock_guard<std::mutex> guard(gMutex);

    const std::string javaHome = fromJava(env, javaHomeValue);
    const std::string temporaryDirectory = fromJava(env, temporaryDirectoryValue);
    if (javaHome.empty() || temporaryDirectory.empty()) {
        return makeResult(env, "ERROR: Java home or temporary directory is empty");
    }

    JNIEnv* embeddedEnv = nullptr;
    bool attachedHere = false;

    if (gJavaVm == nullptr) {
        const std::string libraryPath = javaHome + "/lib/server/libjvm.so";
        gJvmLibrary = dlopen(libraryPath.c_str(), RTLD_NOW | RTLD_LOCAL);
        if (gJvmLibrary == nullptr) {
            const char* error = dlerror();
            return makeResult(env, std::string("ERROR: cannot load libjvm.so: ") +
                                      (error == nullptr ? "unknown linker error" : error));
        }

        auto createVm = reinterpret_cast<CreateJavaVmFn>(
                dlsym(gJvmLibrary, "JNI_CreateJavaVM"));
        if (createVm == nullptr) {
            const char* error = dlerror();
            return makeResult(env, std::string("ERROR: JNI_CreateJavaVM not found: ") +
                                      (error == nullptr ? "unknown symbol error" : error));
        }

        std::vector<std::string> optionStrings = {
                "-Djava.home=" + javaHome,
                "-Djava.io.tmpdir=" + temporaryDirectory,
                "-Duser.home=" + temporaryDirectory,
                "-Djava.awt.headless=true",
                "-Djava.library.path=" + javaHome + "/lib",
                "-Dfile.encoding=UTF-8"
        };
        std::vector<JavaVMOption> options(optionStrings.size());
        for (size_t i = 0; i < optionStrings.size(); ++i) {
            options[i].optionString = const_cast<char*>(optionStrings[i].c_str());
            options[i].extraInfo = nullptr;
        }

        JavaVMInitArgs arguments{};
        arguments.version = kEmbeddedJniVersion18;
        arguments.nOptions = static_cast<jint>(options.size());
        arguments.options = options.data();
        arguments.ignoreUnrecognized = JNI_TRUE;

        void* rawVmEnvironment = nullptr;
        JavaVM* createdVm = nullptr;
        const jint result = createVm(&createdVm, &rawVmEnvironment, &arguments);
        if (result != JNI_OK || createdVm == nullptr || rawVmEnvironment == nullptr) {
            LOGE("JNI_CreateJavaVM failed with code %d", result);
            return makeResult(env, "ERROR: embedded OpenJDK failed to initialize (code " +
                                      std::to_string(result) + ")");
        }
        gJavaVm = createdVm;
        embeddedEnv = static_cast<JNIEnv*>(rawVmEnvironment);
        attachedHere = true;
    } else {
        const jint status = gJavaVm->GetEnv(
                reinterpret_cast<void**>(&embeddedEnv), kEmbeddedJniVersion18);
        if (status == JNI_EDETACHED) {
            if (gJavaVm->AttachCurrentThread(&embeddedEnv, nullptr) != JNI_OK) {
                return makeResult(env, "ERROR: could not attach thread to OpenJDK");
            }
            attachedHere = true;
        } else if (status != JNI_OK || embeddedEnv == nullptr) {
            return makeResult(env, "ERROR: embedded OpenJDK thread is unavailable");
        }
    }

    jclass systemClass = embeddedEnv->FindClass("java/lang/System");
    if (systemClass == nullptr || embeddedEnv->ExceptionCheck()) {
        embeddedEnv->ExceptionDescribe();
        embeddedEnv->ExceptionClear();
        if (attachedHere) gJavaVm->DetachCurrentThread();
        return makeResult(env, "ERROR: OpenJDK could not load java.lang.System");
    }

    jmethodID getProperty = embeddedEnv->GetStaticMethodID(
            systemClass, "getProperty", "(Ljava/lang/String;)Ljava/lang/String;");
    jstring key = embeddedEnv->NewStringUTF("java.version");
    if (getProperty == nullptr || key == nullptr) {
        if (embeddedEnv->ExceptionCheck()) embeddedEnv->ExceptionClear();
        if (attachedHere) gJavaVm->DetachCurrentThread();
        return makeResult(env, "ERROR: OpenJDK property API is unavailable");
    }

    auto value = static_cast<jstring>(
            embeddedEnv->CallStaticObjectMethod(systemClass, getProperty, key));
    if (embeddedEnv->ExceptionCheck() || value == nullptr) {
        embeddedEnv->ExceptionDescribe();
        embeddedEnv->ExceptionClear();
        if (attachedHere) gJavaVm->DetachCurrentThread();
        return makeResult(env, "ERROR: OpenJDK started but java.version could not be read");
    }

    const char* versionChars = embeddedEnv->GetStringUTFChars(value, nullptr);
    const std::string version = versionChars == nullptr ? "unknown" : versionChars;
    if (versionChars != nullptr) {
        embeddedEnv->ReleaseStringUTFChars(value, versionChars);
    }
    if (attachedHere) gJavaVm->DetachCurrentThread();

    return makeResult(env, "OK: OpenJDK " + version + " started");
}
