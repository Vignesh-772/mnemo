package `in`.vickyapp.mnemo.voice.whisper

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder

/** Turns a kept clip back into the 16 kHz mono PCM Whisper reads. */
internal object AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    /**
     * Decodes [file] to 16-bit mono at [ChunkPlanner.SAMPLE_RATE]. Mnemo's own clips already are 16 kHz mono AAC;
     * anything else (a restored clip from an iPhone, say) is mixed down and resampled.
     */
    fun decode(file: File): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        try {
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val out = ShortBuilder()
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    when {
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        index >= 0 -> {
                            val buffer = codec.getOutputBuffer(index)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val frame = ShortArray(shorts.remaining())
                            shorts.get(frame)
                            out.addMixed(frame, channels)
                            codec.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            return Resampler.toTarget(out.toArray(), rate)
        } finally {
            extractor.release()
        }
    }

    private class ShortBuilder {
        private var data = ShortArray(16_000 * 60)
        private var size = 0

        fun addMixed(frame: ShortArray, channels: Int) {
            val frames = frame.size / maxOf(channels, 1)
            ensure(size + frames)
            if (channels <= 1) {
                System.arraycopy(frame, 0, data, size, frames)
            } else {
                for (i in 0 until frames) {
                    var sum = 0
                    for (c in 0 until channels) sum += frame[i * channels + c]
                    data[size + i] = (sum / channels).toShort()
                }
            }
            size += frames
        }

        private fun ensure(capacity: Int) {
            if (capacity > data.size) data = data.copyOf(maxOf(capacity, data.size * 2))
        }

        fun toArray(): ShortArray = data.copyOf(size)
    }
}

/** Linear resampling to 16 kHz. Good enough for speech recognition, which is all it is used for. */
object Resampler {
    fun toTarget(samples: ShortArray, rate: Int, target: Int = ChunkPlanner.SAMPLE_RATE): ShortArray {
        if (rate == target || rate <= 0 || samples.isEmpty()) return samples
        val outSize = (samples.size.toLong() * target / rate).toInt()
        val out = ShortArray(outSize)
        val step = rate.toDouble() / target
        for (i in 0 until outSize) {
            val pos = i * step
            val left = pos.toInt().coerceAtMost(samples.size - 1)
            val right = (left + 1).coerceAtMost(samples.size - 1)
            val frac = pos - left
            out[i] = (samples[left] * (1 - frac) + samples[right] * frac).toInt().toShort()
        }
        return out
    }

    fun toFloats(samples: ShortArray, from: Int, to: Int): FloatArray =
        FloatArray(to - from) { samples[from + it] / 32768f }
}
