#include <jni.h>
#include <AL/alc.h>

#include <sstream>
#include <string>

namespace {
jstring result(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_nexor_launcher_JavaRuntimeBridge_probeOpenAlOutput(
        JNIEnv* env,
        jobject /* receiver */) {
    ALCdevice* device = alcOpenDevice(nullptr);
    if (device == nullptr) {
        const ALCenum error = alcGetError(nullptr);
        std::ostringstream message;
        message << "ERROR: OpenAL could not open the default Android output device (ALC error 0x"
                << std::hex << error << ")";
        return result(env, message.str());
    }

    ALCcontext* context = alcCreateContext(device, nullptr);
    if (context == nullptr) {
        const ALCenum error = alcGetError(device);
        alcCloseDevice(device);
        std::ostringstream message;
        message << "ERROR: OpenAL could not create an audio context (ALC error 0x"
                << std::hex << error << ")";
        return result(env, message.str());
    }

    if (alcMakeContextCurrent(context) != ALC_TRUE) {
        const ALCenum error = alcGetError(device);
        alcDestroyContext(context);
        alcCloseDevice(device);
        std::ostringstream message;
        message << "ERROR: OpenAL could not activate the audio context (ALC error 0x"
                << std::hex << error << ")";
        return result(env, message.str());
    }

    const ALCchar* deviceName = alcGetString(device, ALC_DEVICE_SPECIFIER);
    const ALCchar* version = alcGetString(device, ALC_VERSION);
    const ALCchar* vendor = alcGetString(device, ALC_VENDOR);
    std::ostringstream message;
    message << "OK: OpenAL context created; device="
            << (deviceName == nullptr ? "unknown" : deviceName)
            << "; version=" << (version == nullptr ? "unknown" : version)
            << "; vendor=" << (vendor == nullptr ? "unknown" : vendor);

    alcMakeContextCurrent(nullptr);
    alcDestroyContext(context);
    alcCloseDevice(device);
    return result(env, message.str());
}
