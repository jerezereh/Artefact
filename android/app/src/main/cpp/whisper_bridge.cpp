#include <jni.h>
#include <memory>
#include <string>
#include <vector>
#include <exception>
#include "whisper.h"

static jbyteArray fail(JNIEnv *env, const char *message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls) env->ThrowNew(cls, message);
    return nullptr;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_chethan616_clearpdf_notes_WhisperTranscriber_infer(
    JNIEnv *env, jobject, jstring model, jfloatArray audio, jint threads) {
    try {
        const char *path = env->GetStringUTFChars(model, nullptr);
        if (!path) return nullptr;
        auto cp = whisper_context_default_params();
        cp.use_gpu = false;
        auto *raw = whisper_init_from_file_with_params(path, cp);
        env->ReleaseStringUTFChars(model, path);
        std::unique_ptr<whisper_context, decltype(&whisper_free)> ctx(raw, whisper_free);
        if (!ctx) return fail(env, "Cannot load Whisper model");
        const jsize n = env->GetArrayLength(audio);
        if (n <= 0) return fail(env, "Empty recording");
        std::vector<float> pcm(n);
        env->GetFloatArrayRegion(audio, 0, n, pcm.data());
        if (env->ExceptionCheck()) return nullptr;
        auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        p.n_threads = threads;
        p.language = "en";
        p.print_progress = false;
        p.print_realtime = false;
        p.print_timestamps = false;
        p.print_special = false;
        if (whisper_full(ctx.get(), p, pcm.data(), n) != 0)
            return fail(env, "Whisper inference failed");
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
