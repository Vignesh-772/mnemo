package `in`.vickyapp.mnemo.voice.whisper

/** whisper.cpp through `libmnemo_whisper.so` (src/main/cpp). Every call blocks; keep them off the main thread. */
internal object WhisperNative {
    fun interface ProgressListener {
        /** 0..100 for the samples of the current call. */
        fun onProgress(percent: Int)
    }

    /** False if the library cannot load (an ABI left out of the build): such a phone cannot transcribe at all. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("mnemo_whisper") }.isSuccess }

    /** A session handle, or 0 if the model could not be read. */
    external fun load(modelPath: String): Long

    external fun free(handle: Long)

    /** Makes the running [transcribe] give up at its next check; it then returns null. */
    external fun abort(handle: Long)

    external fun isLanguage(code: String): Boolean

    /** 16 kHz mono samples in −1..1. NUL-separated UTF-8 segments, or null on failure or abort. */
    external fun transcribe(handle: Long, samples: FloatArray, language: String, threads: Int, listener: ProgressListener?): ByteArray?

    external fun suggestedThreads(): Int
}
