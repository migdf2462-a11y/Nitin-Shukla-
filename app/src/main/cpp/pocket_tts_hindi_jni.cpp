#ifndef PTT_SHARED_LIB
#define PTT_SHARED_LIB
#endif
#ifndef ORT_API_MANUAL_INIT
#define ORT_API_MANUAL_INIT
#endif
#include "pocket_tts.cpp"

#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

namespace {

constexpr const char* kLogTag = "PocketTtsHindiJNI";

std::mutex g_ortInitMutex;
std::mutex g_errMutex;
std::string g_lastError;
std::string g_ortVersion;
bool g_ortInitialized = false;

void setLastError(const std::string& msg) {
    std::lock_guard<std::mutex> lock(g_errMutex);
    g_lastError = msg;
    __android_log_print(ANDROID_LOG_ERROR, kLogTag, "%s", msg.c_str());
}

void clearLastError() {
    std::lock_guard<std::mutex> lock(g_errMutex);
    g_lastError.clear();
}

std::string getLastError() {
    std::lock_guard<std::mutex> lock(g_errMutex);
    return g_lastError;
}

bool ensureOrtApiInitialized() {
    std::lock_guard<std::mutex> lock(g_ortInitMutex);
    if (g_ortInitialized && Ort::Global<void>::api_ != nullptr) {
        return true;
    }

    void* handle = dlopen("libonnxruntime.so", RTLD_NOLOAD | RTLD_NOW);
    if (!handle) {
        handle = dlopen("libonnxruntime.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (!handle) {
        const char* dlErr = dlerror();
        setLastError(std::string("Failed to load libonnxruntime.so: ") + (dlErr ? dlErr : "unknown error"));
        return false;
    }

    using GetApiBaseFn = const OrtApiBase* (*)(void);
    auto getApiBase = reinterpret_cast<GetApiBaseFn>(dlsym(handle, "OrtGetApiBase"));
    if (!getApiBase) {
        const char* dlErr = dlerror();
        setLastError(std::string("OrtGetApiBase symbol missing in libonnxruntime.so: ") + (dlErr ? dlErr : "unknown error"));
        return false;
    }

    const OrtApiBase* base = getApiBase();
    if (!base) {
        setLastError("OrtGetApiBase() returned null");
        return false;
    }

    const char* verStr = base->GetVersionString ? base->GetVersionString() : "unknown";
    g_ortVersion = verStr ? verStr : "unknown";

    const OrtApi* api = nullptr;
    for (uint32_t ver = ORT_API_VERSION; ver >= 17; --ver) {
        api = base->GetApi(ver);
        if (api != nullptr) {
            __android_log_print(ANDROID_LOG_INFO, kLogTag,
                                "Initialized ONNX Runtime C API v%u (libonnxruntime.so=%s)",
                                ver, g_ortVersion.c_str());
            break;
        }
    }

    if (!api) {
        setLastError("No compatible ORT C API version (17.." + std::to_string(ORT_API_VERSION) +
                     ") found in libonnxruntime.so (" + g_ortVersion + ")");
        return false;
    }

    Ort::InitApi(api);
    g_ortInitialized = true;
    return true;
}

std::string jstringToStd(JNIEnv* env, jstring jstr) {
    if (!jstr) return {};
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

bool writePcm16Wav(const std::string& path, const std::vector<float>& samples, int sampleRate) {
    if (samples.empty() || sampleRate <= 0) return false;
    std::vector<int16_t> pcm16(samples.size());
    for (size_t i = 0; i < samples.size(); ++i) {
        float clamped = std::max(-1.0f, std::min(1.0f, samples[i]));
        int v = static_cast<int>(std::lrintf(clamped * 32767.0f));
        pcm16[i] = static_cast<int16_t>(std::max(-32768, std::min(32767, v)));
    }

    drwav wav;
    drwav_data_format fmt;
    fmt.container = drwav_container_riff;
    fmt.format = DR_WAVE_FORMAT_PCM;
    fmt.channels = 1;
    fmt.sampleRate = static_cast<drwav_uint32>(sampleRate);
    fmt.bitsPerSample = 16;

    if (!drwav_init_file_write(&wav, path.c_str(), &fmt, nullptr)) {
        return false;
    }
    const drwav_uint64 written = drwav_write_pcm_frames(&wav, pcm16.size(), pcm16.data());
    drwav_uninit(&wav);
    return written == pcm16.size();
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_voice_offline_PocketTtsHindiNative_nativeGetOrtVersion(
    JNIEnv* env,
    jclass /* clazz */
) {
    if (!ensureOrtApiInitialized()) {
        return env->NewStringUTF("");
    }
    return env->NewStringUTF(g_ortVersion.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_voice_offline_PocketTtsHindiNative_nativeGetLastError(
    JNIEnv* env,
    jclass /* clazz */
) {
    const std::string err = getLastError();
    return env->NewStringUTF(err.c_str());
}

JNIEXPORT jlong JNICALL
Java_com_example_voice_offline_PocketTtsHindiNative_nativeCreate(
    JNIEnv* env,
    jclass /* clazz */,
    jstring jModelsDir,
    jstring jVoicesDir,
    jstring jTokenizerPath,
    jstring jPrecision,
    jfloat temperature,
    jint lsdSteps,
    jint numThreads,
    jfloat eosThreshold,
    jboolean appendTerminalPunctuation,
    jlong seed
) {
    clearLastError();
    if (!ensureOrtApiInitialized()) {
        return 0L;
    }
    try {
        pocket_tts::Config cfg;
        cfg.models_dir = jstringToStd(env, jModelsDir);
        cfg.voices_dir = jstringToStd(env, jVoicesDir);
        cfg.tokenizer_path = jstringToStd(env, jTokenizerPath);
        cfg.precision = jstringToStd(env, jPrecision);
        if (cfg.precision.empty()) cfg.precision = "int8";
        cfg.temperature = temperature;
        cfg.lsd_steps = std::max(1, static_cast<int>(lsdSteps));
        cfg.num_threads = std::max(1, static_cast<int>(numThreads));
        cfg.eos_threshold = eosThreshold;
        cfg.append_terminal_punctuation = (appendTerminalPunctuation == JNI_TRUE);
        cfg.seed = seed > 0 ? static_cast<uint64_t>(seed) : 0ULL;
        cfg.voice_cache = true;
        cfg.verbose = false;

        auto* engine = new pocket_tts::PocketTTS(cfg);
        return reinterpret_cast<jlong>(engine);
    } catch (const std::exception& e) {
        setLastError(std::string("PocketTTS init failed: ") + e.what());
        return 0L;
    } catch (...) {
        setLastError("PocketTTS init failed with unknown C++ exception");
        return 0L;
    }
}

JNIEXPORT jint JNICALL
Java_com_example_voice_offline_PocketTtsHindiNative_nativeGenerateWavPcm16(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handle,
    jstring jText,
    jstring jVoice,
    jstring jOutWavPath,
    jint maxFrames
) {
    clearLastError();
    if (handle == 0L) {
        setLastError("Invalid PocketTTS handle (0)");
        return -1;
    }
    try {
        auto* engine = reinterpret_cast<pocket_tts::PocketTTS*>(handle);
        const std::string text = jstringToStd(env, jText);
        const std::string voice = jstringToStd(env, jVoice);
        const std::string outPath = jstringToStd(env, jOutWavPath);
        if (text.empty() || voice.empty() || outPath.empty()) {
            setLastError("Empty text, voice, or output path passed to PocketTTS");
            return -2;
        }
        const int cappedFrames = std::max(50, std::min(1500, static_cast<int>(maxFrames)));
        pocket_tts::AudioData audio = engine->generate(text, voice, cappedFrames);
        if (audio.samples.empty()) {
            setLastError("PocketTTS generated 0 audio samples");
            return -3;
        }
        if (!writePcm16Wav(outPath, audio.samples, audio.sample_rate)) {
            setLastError("Failed writing PCM16 WAV to " + outPath);
            return -4;
        }
        return static_cast<jint>(audio.samples.size());
    } catch (const std::exception& e) {
        setLastError(std::string("PocketTTS synthesis failed: ") + e.what());
        return -5;
    } catch (...) {
        setLastError("PocketTTS synthesis failed with unknown C++ exception");
        return -6;
    }
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_voice_offline_PocketTtsHindiNative_nativeSynthesizePcmFloat(
    JNIEnv* env,
    jclass /* clazz */,
    jlong handle,
    jstring jText,
    jstring jVoice,
    jint maxFrames
) {
    clearLastError();
    if (handle == 0L) {
        setLastError("Invalid PocketTTS handle (0)");
        return nullptr;
    }
    try {
        auto* engine = reinterpret_cast<pocket_tts::PocketTTS*>(handle);
        const std::string text = jstringToStd(env, jText);
        const std::string voice = jstringToStd(env, jVoice);
        if (text.empty() || voice.empty()) {
            setLastError("Empty text or voice passed to PocketTTS");
            return nullptr;
        }
        const int cappedFrames = std::max(50, std::min(1500, static_cast<int>(maxFrames)));
        pocket_tts::AudioData audio = engine->generate(text, voice, cappedFrames);
        if (audio.samples.empty()) {
            setLastError("PocketTTS generated 0 audio samples");
            return nullptr;
        }
        jfloatArray result = env->NewFloatArray(static_cast<jsize>(audio.samples.size()));
        if (!result) {
            setLastError("Failed allocating jfloatArray for PocketTTS output");
            return nullptr;
        }
        env->SetFloatArrayRegion(
            result,
            0,
            static_cast<jsize>(audio.samples.size()),
            audio.samples.data()
        );
        return result;
    } catch (const std::exception& e) {
        setLastError(std::string("PocketTTS float synthesis failed: ") + e.what());
        return nullptr;
    } catch (...) {
        setLastError("PocketTTS float synthesis failed with unknown C++ exception");
        return nullptr;
    }
}

JNIEXPORT void JNICALL
Java_com_example_voice_offline_PocketTtsHindiNative_nativeDestroy(
    JNIEnv* /* env */,
    jclass /* clazz */,
    jlong handle
) {
    if (handle != 0L) {
        delete reinterpret_cast<pocket_tts::PocketTTS*>(handle);
    }
}

}  // extern "C"
