package `in`.vickyapp.mnemo.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** The recognizer's languages, for the voice-language picker (spec §4.4). */
object SupportedLocales {
    /** Always offered when the recognizer cannot tell us what it supports. */
    val FALLBACK = listOf("en-IN", "en-US", "ta-IN", "hi-IN")

    /**
     * Asks the recognizer which languages it can do. If it will not say, offer the four languages the
     * spec names plus the device language, so the picker is never empty. The current choice is always
     * kept in the list so the setting never points at something invisible.
     */
    suspend fun load(context: Context, current: String): List<String> {
        val reported = withTimeoutOrNull(3_000) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) queryModern(context) else queryLegacy(context)
        }.orEmpty()
        val base = reported.ifEmpty { FALLBACK + Locale.getDefault().toLanguageTag() }
        return (base + current)
            .map { normalize(it) }
            .distinct()
            .sortedBy { displayName(it).lowercase() }
    }

    fun displayName(tag: String): String =
        Locale.forLanguageTag(tag).getDisplayName(Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }

    /** The platform sometimes reports `en_IN`; Locale.forLanguageTag wants `en-IN`. */
    private fun normalize(tag: String): String = tag.replace('_', '-')

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun queryModern(context: Context): List<String> {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return emptyList()
        return suspendCancellableCoroutine { cont ->
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            cont.invokeOnCancellation { runCatching { recognizer.destroy() } }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            recognizer.checkRecognitionSupport(
                intent,
                context.mainExecutor,
                object : RecognitionSupportCallback {
                    override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                        val all = recognitionSupport.supportedOnDeviceLanguages +
                            recognitionSupport.installedOnDeviceLanguages +
                            recognitionSupport.onlineLanguages
                        runCatching { recognizer.destroy() }
                        if (cont.isActive) cont.resume(all)
                    }

                    override fun onError(error: Int) {
                        runCatching { recognizer.destroy() }
                        if (cont.isActive) cont.resume(emptyList())
                    }
                },
            )
        }
    }

    // Below API 33 the only way to ask is a broadcast that the speech service answers.
    private suspend fun queryLegacy(context: Context): List<String> = suspendCancellableCoroutine { cont ->
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val languages = getResultExtras(true).getStringArrayList(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES).orEmpty()
                if (cont.isActive) cont.resume(languages)
            }
        }
        runCatching {
            context.sendOrderedBroadcast(RecognizerIntent.getVoiceDetailsIntent(context), null, receiver, null, 0, null, null)
        }.onFailure { if (cont.isActive) cont.resume(emptyList()) }
    }
}
