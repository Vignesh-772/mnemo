// JNI bridge for in.vickyapp.mnemo.voice.whisper.WhisperNative.
// Nothing here logs what was said: transcripts are diary content (spec §9).
#include <jni.h>
#include <atomic>
#include <string>
#include <thread>
#include "whisper.h"

namespace {

constexpr float kNoSpeechDrop = 0.6f;

struct Session {
    whisper_context *ctx = nullptr;
    std::atomic<bool> abort{false};
};

struct ProgressSink {
    JNIEnv *env;
    jobject listener;
    jmethodID onProgress;
};

void progress_cb(whisper_context *, whisper_state *, int progress, void *user) {
    auto *sink = static_cast<ProgressSink *>(user);
    if (sink == nullptr || sink->listener == nullptr) return;
    // whisper_full reports progress on the thread that called it, which is the JNI thread.
    sink->env->CallVoidMethod(sink->listener, sink->onProgress, progress);
    if (sink->env->ExceptionCheck()) sink->env->ExceptionClear();
}

bool abort_cb(void *user) {
    auto *session = static_cast<Session *>(user);
    return session->abort.load();
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_in_vickyapp_mnemo_voice_whisper_WhisperNative_load(JNIEnv *env, jobject, jstring modelPath) {
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(path, params);
    env->ReleaseStringUTFChars(modelPath, path);
    if (ctx == nullptr) return 0;
    auto *session = new Session();
    session->ctx = ctx;
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT void JNICALL
Java_in_vickyapp_mnemo_voice_whisper_WhisperNative_free(JNIEnv *, jobject, jlong handle) {
    auto *session = reinterpret_cast<Session *>(handle);
    if (session == nullptr) return;
    whisper_free(session->ctx);
    delete session;
}

extern "C" JNIEXPORT void JNICALL
Java_in_vickyapp_mnemo_voice_whisper_WhisperNative_abort(JNIEnv *, jobject, jlong handle) {
    auto *session = reinterpret_cast<Session *>(handle);
    if (session != nullptr) session->abort.store(true);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_in_vickyapp_mnemo_voice_whisper_WhisperNative_isLanguage(JNIEnv *env, jobject, jstring code) {
    const char *lang = env->GetStringUTFChars(code, nullptr);
    const int id = whisper_lang_id(lang);
    env->ReleaseStringUTFChars(code, lang);
    return id >= 0 ? JNI_TRUE : JNI_FALSE;
}

/**
 * Transcribes 16 kHz mono float samples. Returns each segment's UTF-8 text, NUL-separated, as bytes (a
 * segment boundary can split a multi-byte character, so Kotlin decodes it leniently), or null on failure or abort.
 */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_in_vickyapp_mnemo_voice_whisper_WhisperNative_transcribe(
        JNIEnv *env, jobject, jlong handle, jfloatArray samples, jstring language, jint threads, jobject listener) {
    auto *session = reinterpret_cast<Session *>(handle);
    if (session == nullptr) return nullptr;
    session->abort.store(false);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    const char *lang = env->GetStringUTFChars(language, nullptr);
    std::string langCopy(lang);
    env->ReleaseStringUTFChars(language, lang);
    params.language = langCopy.c_str();
    params.translate = false;
    params.n_threads = threads;
    params.no_timestamps = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_special = false;
    params.print_timestamps = false;
    params.suppress_blank = true;
    params.suppress_nst = true;

    ProgressSink sink{env, listener, nullptr};
    if (listener != nullptr) {
        jclass cls = env->GetObjectClass(listener);
        sink.onProgress = env->GetMethodID(cls, "onProgress", "(I)V");
        params.progress_callback = progress_cb;
        params.progress_callback_user_data = &sink;
    }
    params.abort_callback = abort_cb;
    params.abort_callback_user_data = session;

    const jsize count = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    const int rc = whisper_full(session->ctx, params, data, count);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    if (rc != 0 || session->abort.load()) return nullptr;

    std::string out;
    const int segments = whisper_full_n_segments(session->ctx);
    bool first = true;
    for (int i = 0; i < segments; ++i) {
        // On silence Whisper tends to invent a word ("you", "Thank you."); its own no-speech estimate gives
        // those away, and a diary must not gain words nobody said.
        if (whisper_full_get_segment_no_speech_prob(session->ctx, i) > kNoSpeechDrop) continue;
        if (!first) out.push_back('\0');
        first = false;
        out += whisper_full_get_segment_text(session->ctx, i);
    }
    jbyteArray result = env->NewByteArray(static_cast<jsize>(out.size()));
    env->SetByteArrayRegion(result, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_in_vickyapp_mnemo_voice_whisper_WhisperNative_suggestedThreads(JNIEnv *, jobject) {
    // Four is whisper.cpp's own default; more threads land on the slow little cores of a big.LITTLE phone.
    const unsigned cores = std::thread::hardware_concurrency();
    return static_cast<jint>(cores == 0 ? 2 : (cores < 4 ? cores : 4));
}
