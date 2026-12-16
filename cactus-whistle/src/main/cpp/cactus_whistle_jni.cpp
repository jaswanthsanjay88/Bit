#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cerrno>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#if CACTUS_WHISTLE_SUPPORTED
#include "cactus.h"
#endif

#define LOG_TAG "CactusWhistleJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex g_mutex;
std::string g_loaded_weights_path;
int g_threads = 2;

std::string jstringToStd(JNIEnv* env, jstring str) {
    if (!str) return "";
    const char* chars = env->GetStringUTFChars(str, nullptr);
    if (!chars) return "";
    std::string out(chars);
    env->ReleaseStringUTFChars(str, chars);
    return out;
}

std::string escapeJson(const std::string& raw) {
    std::string out;
    out.reserve(raw.size() + 8);
    for (unsigned char c : raw) {
        switch (c) {
            case '\"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
        }
    }
    return out;
}

std::string errorJson(const std::string& message) {
    return std::string("{\"error\":\"") + escapeJson(message) + "\"}";
}

#if CACTUS_WHISTLE_SUPPORTED
std::string currentError(const char* fallback) {
    const char* err = cactus_last_error();
    if (err && err[0] != '\0') return std::string(err);
    return std::string(fallback);
}

bool readFileBytes(const std::string& path, std::vector<unsigned char>& out, std::string& errOut) {
    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) {
        errOut = std::string("Failed to open weights file: ") + std::strerror(errno);
        return false;
    }
    if (std::fseek(f, 0, SEEK_END) != 0) {
        errOut = "Failed to seek weights file";
        std::fclose(f);
        return false;
    }
    long len = std::ftell(f);
    if (len <= 0) {
        errOut = "Weights file is empty";
        std::fclose(f);
        return false;
    }
    std::rewind(f);
    out.resize(static_cast<size_t>(len));
    size_t readBytes = std::fread(out.data(), 1, out.size(), f);
    std::fclose(f);
    if (readBytes != out.size()) {
        errOut = "Incomplete read of weights file";
        return false;
    }
    return true;
}
#endif

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeIsSupported(JNIEnv*, jobject) {
#if CACTUS_WHISTLE_SUPPORTED
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jboolean JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeLoadModel(
    JNIEnv* env,
    jobject,
    jstring jWeightsPath,
    jint threads
) {
#if !CACTUS_WHISTLE_SUPPORTED
    (void)env;
    (void)jWeightsPath;
    (void)threads;
    return JNI_FALSE;
#else
    std::lock_guard<std::mutex> lock(g_mutex);
    const std::string path = jstringToStd(env, jWeightsPath);
    if (path.empty()) return JNI_FALSE;

    const int safeThreads = std::max(1, std::min(8, static_cast<int>(threads)));
    if (g_loaded_weights_path == path) {
        if (g_threads != safeThreads) {
            cactus_set_threads(safeThreads);
            g_threads = safeThreads;
        }
        return JNI_TRUE;
    }

    std::vector<unsigned char> data;
    std::string readErr;
    if (!readFileBytes(path, data, readErr)) {
        LOGE("%s", readErr.c_str());
        return JNI_FALSE;
    }

    const int rc = cactus_load(data.data(), static_cast<unsigned long long>(data.size()));
    if (rc < 0) {
        LOGE("cactus_load failed (%d): %s", rc, currentError("unknown").c_str());
        g_loaded_weights_path.clear();
        return JNI_FALSE;
    }
    cactus_set_threads(safeThreads);
    g_threads = safeThreads;
    g_loaded_weights_path = path;
    LOGI("Loaded Cactus Whistle weights (%zu bytes, %d threads)", data.size(), safeThreads);
    return JNI_TRUE;
#endif
}

JNIEXPORT void JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeSetThreads(JNIEnv*, jobject, jint threads) {
#if CACTUS_WHISTLE_SUPPORTED
    std::lock_guard<std::mutex> lock(g_mutex);
    const int safeThreads = std::max(1, std::min(8, static_cast<int>(threads)));
    cactus_set_threads(safeThreads);
    g_threads = safeThreads;
#else
    (void)threads;
#endif
}

JNIEXPORT void JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeReset(JNIEnv*, jobject) {
#if CACTUS_WHISTLE_SUPPORTED
    std::lock_guard<std::mutex> lock(g_mutex);
    cactus_reset();
#endif
}

JNIEXPORT void JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeClearCache(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_loaded_weights_path.clear();
#if CACTUS_WHISTLE_SUPPORTED
    cactus_reset();
#endif
}

JNIEXPORT jstring JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeGetLastError(JNIEnv* env, jobject) {
#if CACTUS_WHISTLE_SUPPORTED
    return env->NewStringUTF(currentError("").c_str());
#else
    return env->NewStringUTF("Cactus Whistle requires an arm64-v8a device");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeTranscribe(
    JNIEnv* env,
    jobject,
    jfloatArray jPcm,
    jstring jLanguage,
    jstring jKeywords,
    jboolean wordTimestamps
) {
#if !CACTUS_WHISTLE_SUPPORTED
    (void)jPcm;
    (void)jLanguage;
    (void)jKeywords;
    (void)wordTimestamps;
    return env->NewStringUTF(errorJson("Cactus Whistle is unsupported on this CPU architecture").c_str());
#else
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_loaded_weights_path.empty()) {
        return env->NewStringUTF(errorJson("Whistle model not loaded").c_str());
    }
    if (!jPcm) {
        return env->NewStringUTF(errorJson("Empty audio buffer").c_str());
    }
    const jsize count = env->GetArrayLength(jPcm);
    if (count <= 0) {
        return env->NewStringUTF(errorJson("No audio samples").c_str());
    }

    std::vector<float> samples(static_cast<size_t>(count));
    env->GetFloatArrayRegion(jPcm, 0, count, samples.data());

    const std::string lang = jstringToStd(env, jLanguage);
    const std::string kw = jstringToStd(env, jKeywords);
    const char* langPtr = lang.empty() ? nullptr : lang.c_str();
    const char* kwPtr = kw.empty() ? nullptr : kw.c_str();

    std::vector<char> out(std::max<size_t>(65536, static_cast<size_t>((count / 16000 + 4) * 4096)), '\0');
    const int rc = cactus_transcribe(
        samples.data(),
        static_cast<int>(count),
        langPtr,
        kwPtr,
        wordTimestamps ? 1 : 0,
        out.data(),
        static_cast<int>(out.size())
    );
    if (rc < 0) {
        return env->NewStringUTF(errorJson(currentError("cactus_transcribe failed")).c_str());
    }
    return env->NewStringUTF(out.data());
#endif
}

JNIEXPORT jstring JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeStreamProcess(
    JNIEnv* env,
    jobject,
    jfloatArray jPcm,
    jstring jLanguage,
    jstring jKeywords
) {
#if !CACTUS_WHISTLE_SUPPORTED
    (void)jPcm;
    (void)jLanguage;
    (void)jKeywords;
    return env->NewStringUTF(errorJson("Cactus Whistle is unsupported on this CPU architecture").c_str());
#else
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_loaded_weights_path.empty()) {
        return env->NewStringUTF(errorJson("Whistle model not loaded").c_str());
    }
    if (!jPcm) {
        return env->NewStringUTF(errorJson("Empty audio chunk").c_str());
    }
    const jsize count = env->GetArrayLength(jPcm);
    if (count <= 0) {
        return env->NewStringUTF("{\"text\":\"\",\"pending\":\"\"}");
    }

    std::vector<float> samples(static_cast<size_t>(count));
    env->GetFloatArrayRegion(jPcm, 0, count, samples.data());

    const std::string lang = jstringToStd(env, jLanguage);
    const std::string kw = jstringToStd(env, jKeywords);
    const char* langPtr = lang.empty() ? nullptr : lang.c_str();
    const char* kwPtr = kw.empty() ? nullptr : kw.c_str();

    std::vector<char> out(65536, '\0');
    const int rc = cactus_stream_transcribe_process(
        samples.data(),
        static_cast<int>(count),
        langPtr,
        kwPtr,
        out.data(),
        static_cast<int>(out.size())
    );
    if (rc < 0) {
        return env->NewStringUTF(errorJson(currentError("cactus_stream_transcribe_process failed")).c_str());
    }
    return env->NewStringUTF(out.data());
#endif
}

JNIEXPORT jstring JNICALL
Java_com_bit_cactus_CactusWhistleNative_nativeStreamStop(JNIEnv* env, jobject) {
#if !CACTUS_WHISTLE_SUPPORTED
    return env->NewStringUTF(errorJson("Cactus Whistle is unsupported on this CPU architecture").c_str());
#else
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_loaded_weights_path.empty()) {
        return env->NewStringUTF("{\"text\":\"\",\"pending\":\"\"}");
    }
    std::vector<char> out(65536, '\0');
    const int rc = cactus_stream_transcribe_stop(out.data(), static_cast<int>(out.size()));
    if (rc < 0) {
        return env->NewStringUTF(errorJson(currentError("cactus_stream_transcribe_stop failed")).c_str());
    }
    return env->NewStringUTF(out.data());
#endif
}

}  // extern "C"
