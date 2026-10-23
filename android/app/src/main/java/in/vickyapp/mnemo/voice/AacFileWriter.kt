package `in`.vickyapp.mnemo.voice

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/** The one capture format of spec §4.4: 16 kHz, mono, 16-bit PCM. */
object VoiceFormat {
    const val SAMPLE_RATE = 16_000
    const val BYTES_PER_SAMPLE = 2
}

/**
 * Encodes PCM16 into an AAC-LC `.m4a` (MediaCodec + MediaMuxer, spec §4.4). It is used from a
 * single thread, the capture thread, which feeds it and finishes it, so it needs no locking.
 */
class AacFileWriter(private val file: File, bitRate: Int = 48_000) {
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var trackIndex = -1
    private var muxerStarted = false
    private var samplesQueued = 0L
    private var finished = false

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, VoiceFormat.SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (e: Exception) {
            codec.release()
            throw e
        }
    }

    val durationMs: Long get() = samplesQueued * 1000 / VoiceFormat.SAMPLE_RATE

    /** Feeds [length] bytes of little-endian PCM16. */
    fun write(pcm: ByteArray, length: Int = pcm.size) {
        var offset = 0
        var idleRounds = 0
        while (offset < length) {
            val index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US)
            if (index >= 0) {
                idleRounds = 0
                val buffer = codec.getInputBuffer(index) ?: continue
                buffer.clear()
                val count = minOf(buffer.remaining(), length - offset)
                buffer.put(pcm, offset, count)
                val presentationUs = samplesQueued * 1_000_000L / VoiceFormat.SAMPLE_RATE
                codec.queueInputBuffer(index, 0, count, presentationUs, 0)
                samplesQueued += count / VoiceFormat.BYTES_PER_SAMPLE
                offset += count
            } else if (++idleRounds > MAX_IDLE_ROUNDS) {
                throw IllegalStateException("The AAC encoder stopped accepting input")
            }
            drain(waitForEnd = false)
        }
    }

    /** Flushes the encoder and closes the file. Idempotent. Returns the recorded duration. */
    fun finish(): Long {
        if (finished) return durationMs
        finished = true
        try {
            var queued = false
            repeat(MAX_IDLE_ROUNDS) {
                if (queued) return@repeat
                val index = codec.dequeueInputBuffer(INPUT_TIMEOUT_US)
                if (index >= 0) {
                    val presentationUs = samplesQueued * 1_000_000L / VoiceFormat.SAMPLE_RATE
                    codec.queueInputBuffer(index, 0, 0, presentationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    queued = true
                } else {
                    drain(waitForEnd = false)
                }
            }
            if (queued) drain(waitForEnd = true)
        } finally {
            runCatching { codec.stop() }
            codec.release()
            // MediaMuxer.stop() throws if no sample was ever written; the file is useless then anyway.
            if (muxerStarted) runCatching { muxer.stop() }
            muxer.release()
        }
        return durationMs
    }

    /** Abandons the file without finishing it, for a recording that is being thrown away. */
    fun abort() {
        if (finished) return
        finished = true
        runCatching { codec.stop() }
        codec.release()
        runCatching { muxer.release() }
        file.delete()
    }

    private fun drain(waitForEnd: Boolean) {
        var idleRounds = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (waitForEnd) OUTPUT_TIMEOUT_US else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!waitForEnd || ++idleRounds > MAX_IDLE_ROUNDS) return
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    trackIndex = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)
                    // The codec-config blob is already in the track's format; writing it again corrupts the file.
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (buffer != null && info.size > 0 && muxerStarted) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, buffer, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private companion object {
        const val INPUT_TIMEOUT_US = 10_000L
        const val OUTPUT_TIMEOUT_US = 10_000L
        const val MAX_IDLE_ROUNDS = 300
    }
}
