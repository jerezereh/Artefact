#include <jni.h>
#include <memory>
#include <string>
#include <vector>
#include <exception>
#include "whisper.h"
#include <sys/stat.h>
#include <mutex>
#include <chrono>
#include <android/log.h>

// Serialized context cache; atomic model replacement changes the inode.
static std::mutex cache_mutex;
static std::unique_ptr<whisper_context, decltype(&whisper_free)> cached(nullptr, whisper_free);
static std::string cached_path;
static struct stat cached_stat{};


static jbyteArray fail(JNIEnv *env, const char *message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls) env->ThrowNew(cls, message);
    return nullptr;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_chethan616_clearpdf_notes_WhisperTranscriber_infer(
    JNIEnv *env, jobject, jstring model, jfloatArray audio, jint threads) {
    try {
        std::lock_guard<std::mutex> lock(cache_mutex);
        const auto started = std::chrono::steady_clock::now();
        const char *path = env->GetStringUTFChars(model, nullptr);
        if (!path) return nullptr;
        std::string model_path(path);
        env->ReleaseStringUTFChars(model, path);
        struct stat info{};
        if (stat(model_path.c_str(), &info) != 0) return fail(env, "Cannot access Whisper model");
        if (!cached || cached_path != model_path || cached_stat.st_ino != info.st_ino ||
            cached_stat.st_dev != info.st_dev || cached_stat.st_size != info.st_size ||
            cached_stat.st_mtime != info.st_mtime) {
            cached.reset();
            auto cp = whisper_context_default_params();
            cp.use_gpu = false;
            cached.reset(whisper_init_from_file_with_params(model_path.c_str(), cp));
            if (!cached) return fail(env, "Cannot load Whisper model");
            cached_path = model_path;
            cached_stat = info;
        }
        auto &ctx = cached;
        const auto ready = std::chrono::steady_clock::now();
        whisper_reset_timings(ctx.get());
        const jsize n = env->GetArrayLength(audio);
        if (n <= 0) return fail(env, "Empty recording");
        std::vector<float> pcm(n);
        env->GetFloatArrayRegion(audio, 0, n, pcm.data());
        if (env->ExceptionCheck()) return nullptr;
        auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        p.n_threads = threads;
        p.language = "en";
        p.no_context = true;
        p.no_timestamps = true;
        p.print_progress = false;
        p.print_realtime = false;
        p.print_timestamps = false;
        p.print_special = false;
        if (whisper_full(ctx.get(), p, pcm.data(), n) != 0)
            return fail(env, "Whisper inference failed");
        const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - ready).count();
        const auto setup = std::chrono::duration_cast<std::chrono::milliseconds>(ready - started).count();
        __android_log_print(ANDROID_LOG_INFO, "ArtefactWhisper", "audio_ms=%lld setup_ms=%lld inference_ms=%lld threads=%d", static_cast<long long>(n) * 1000 / 16000, static_cast<long long>(setup), static_cast<long long>(elapsed), threads);
        whisper_print_timings(ctx.get());
        std::string text;
        for (int i = 0; i < whisper_full_n_segments(ctx.get()); ++i)
            text += whisper_full_get_segment_text(ctx.get(), i);
        auto result = env->NewByteArray(static_cast<jsize>(text.size()));
        if (result && !text.empty())
            env->SetByteArrayRegion(result, 0, static_cast<jsize>(text.size()),
                reinterpret_cast<const jbyte *>(text.data()));
        return result;
    } catch (const std::exception &) {
        return fail(env, "Native transcription failed");
    }
}
