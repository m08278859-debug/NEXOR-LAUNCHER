#include <jni.h>
#include <jni.h> // Keep JNI version constants available across NDK headers

#include <dirent.h>
#include <dlfcn.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

namespace {

using CreateJavaVmFn = jint (JNICALL *)(JavaVM**, void**, void*);

struct HostArguments {
    std::string javaHome;
    std::string dependencyDirectory;
    std::string mainClass;
    std::vector<std::string> vmOptions;
    std::vector<std::string> gameArguments;
};

void printUsage() {
    std::fprintf(stderr,
        "NEXOR game host usage:\n"
        "  --java-home <dir> --dependency-directory <dir> --main-class <class>\n"
        "  [--vm-option <option> ...] -- [Minecraft arguments ...]\n");
}

bool readOption(int argc, char** argv, int& index, std::string& value) {
    if (index + 1 >= argc) return false;
    value = argv[++index];
    return true;
}

bool parseArguments(int argc, char** argv, HostArguments& output) {
    int index = 1;
    bool gameArgumentsStarted = false;
    while (index < argc) {
        const std::string argument(argv[index]);
        if (gameArgumentsStarted) {
            output.gameArguments.emplace_back(argument);
            ++index;
            continue;
        }
        if (argument == "--") {
            gameArgumentsStarted = true;
            ++index;
            continue;
        }
        if (argument == "--java-home") {
            if (!readOption(argc, argv, index, output.javaHome)) return false;
        } else if (argument == "--dependency-directory") {
            if (!readOption(argc, argv, index, output.dependencyDirectory)) return false;
        } else if (argument == "--main-class") {
            if (!readOption(argc, argv, index, output.mainClass)) return false;
        } else if (argument == "--vm-option") {
            std::string option;
            if (!readOption(argc, argv, index, option)) return false;
            output.vmOptions.push_back(std::move(option));
        } else {
            std::fprintf(stderr, "Unknown NEXOR host argument: %s\n", argument.c_str());
            return false;
        }
        ++index;
    }
    return gameArgumentsStarted &&
        !output.javaHome.empty() &&
        !output.mainClass.empty() &&
        !output.vmOptions.empty();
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

void preloadRuntimeDependencies(const std::string& directory,
                                std::vector<void*>& loadedLibraries) {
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
                loadedLibraries.push_back(library);
                it = pending.erase(it);
                loadedAtLeastOne = true;
            } else {
                ++it;
            }
        }
        if (!loadedAtLeastOne) break;
        ++passes;
    }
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

void describeJavaException(JNIEnv* env, const char* stage) {
    if (env == nullptr || !env->ExceptionCheck()) return;
    std::fprintf(stderr, "[NEXOR-JVM] Java exception during %s:\n", stage);
    env->ExceptionDescribe();
    env->ExceptionClear();
}

std::string toInternalClassName(std::string className) {
    std::replace(className.begin(), className.end(), '.', '/');
    return className;
}

int runMinecraft(const HostArguments& arguments) {
    const std::string jvmPath = resolveJvmLibraryPath(arguments.javaHome);
    if (jvmPath.empty()) {
        std::fprintf(stderr, "[NEXOR-JVM] HotSpot libjvm.so was not found under JAVA_HOME.\n");
        return 20;
    }

    std::vector<void*> loadedLibraries;
    if (!arguments.dependencyDirectory.empty()) {
        preloadRuntimeDependencies(arguments.dependencyDirectory, loadedLibraries);
    }
    preloadRuntimeDependencies(arguments.javaHome + "/lib", loadedLibraries);

    dlerror();
    void* jvmLibrary = dlopen(jvmPath.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (jvmLibrary == nullptr) {
        const char* error = dlerror();
        std::fprintf(stderr, "[NEXOR-JVM] dlopen(%s) failed: %s\n",
                     jvmPath.c_str(), error == nullptr ? "unknown error" : error);
        return 21;
    }

    dlerror();
    auto createJavaVm = reinterpret_cast<CreateJavaVmFn>(
        dlsym(jvmLibrary, "JNI_CreateJavaVM"));
    if (createJavaVm == nullptr) {
        const char* error = dlerror();
        std::fprintf(stderr, "[NEXOR-JVM] JNI_CreateJavaVM is missing: %s\n",
                     error == nullptr ? "unknown error" : error);
        return 22;
    }

    std::vector<JavaVMOption> options(arguments.vmOptions.size());
    for (size_t index = 0; index < arguments.vmOptions.size(); ++index) {
        options[index].optionString = const_cast<char*>(arguments.vmOptions[index].c_str());
        options[index].extraInfo = nullptr;
    }

    JavaVMInitArgs vmArguments{};
    vmArguments.version = JNI_VERSION_1_6;
    vmArguments.nOptions = static_cast<jint>(options.size());
    vmArguments.options = options.empty() ? nullptr : options.data();
    vmArguments.ignoreUnrecognized = JNI_FALSE;

    JavaVM* vm = nullptr;
    JNIEnv* env = nullptr;
    const jint createResult = createJavaVm(&vm, reinterpret_cast<void**>(&env), &vmArguments);
    if (createResult != JNI_OK || vm == nullptr || env == nullptr) {
        std::fprintf(stderr, "[NEXOR-JVM] JNI_CreateJavaVM failed with code %d.\n",
                     static_cast<int>(createResult));
        return 23;
    }

    std::fprintf(stderr, "[NEXOR-JVM] HotSpot child VM created. Loading %s.\n",
                 arguments.mainClass.c_str());

    const std::string mainClassName = toInternalClassName(arguments.mainClass);
    jclass mainClass = env->FindClass(mainClassName.c_str());
    if (mainClass == nullptr || env->ExceptionCheck()) {
        describeJavaException(env, "FindClass(main)");
        vm->DestroyJavaVM();
        return 24;
    }

    jmethodID mainMethod = env->GetStaticMethodID(mainClass, "main", "([Ljava/lang/String;)V");
    if (mainMethod == nullptr || env->ExceptionCheck()) {
        describeJavaException(env, "GetStaticMethodID(main)");
        vm->DestroyJavaVM();
        return 25;
    }

    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr || env->ExceptionCheck()) {
        describeJavaException(env, "FindClass(String)");
        vm->DestroyJavaVM();
        return 26;
    }

    jobjectArray gameArguments = env->NewObjectArray(
        static_cast<jsize>(arguments.gameArguments.size()), stringClass, nullptr);
    if (gameArguments == nullptr || env->ExceptionCheck()) {
        describeJavaException(env, "NewObjectArray(game arguments)");
        vm->DestroyJavaVM();
        return 27;
    }

    for (jsize index = 0; index < static_cast<jsize>(arguments.gameArguments.size()); ++index) {
        const std::string& argument = arguments.gameArguments[static_cast<size_t>(index)];
        jstring value = env->NewStringUTF(argument.c_str());
        if (value == nullptr || env->ExceptionCheck()) {
            describeJavaException(env, "NewStringUTF(game argument)");
            vm->DestroyJavaVM();
            return 28;
        }
        env->SetObjectArrayElement(gameArguments, index, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) {
            describeJavaException(env, "SetObjectArrayElement(game argument)");
            vm->DestroyJavaVM();
            return 29;
        }
    }

    env->CallStaticVoidMethod(mainClass, mainMethod, gameArguments);
    const bool gameFailed = env->ExceptionCheck();
    if (gameFailed) describeJavaException(env, "Minecraft main()");
    env->DeleteLocalRef(gameArguments);
    env->DeleteLocalRef(stringClass);
    env->DeleteLocalRef(mainClass);

    const jint destroyResult = vm->DestroyJavaVM();
    if (destroyResult != JNI_OK) {
        std::fprintf(stderr, "[NEXOR-JVM] DestroyJavaVM returned %d.\n",
                     static_cast<int>(destroyResult));
    }

    return gameFailed ? 30 : 0;
}

} // namespace

int main(int argc, char** argv) {
    HostArguments arguments;
    if (!parseArguments(argc, argv, arguments)) {
        printUsage();
        return 2;
    }
    std::fprintf(stderr, "[NEXOR-HOST] Starting APK-bundled ARM64 JVM host.\n");
    return runMinecraft(arguments);
}
