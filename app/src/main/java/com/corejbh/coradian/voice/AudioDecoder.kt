package com.corejbh.coradian.voice

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Decodes a picked audio file to the 16 kHz mono float samples whisper needs.
 *
 * Android's own `MediaExtractor` + `MediaCodec` do the container and codec work,
 * so `.m4a`/AAC, `.mp3` and `.wav` all go through the same path with no extra
 * library. The decoder's output format decides the channel count and sample
 * rate; the conversion itself is in [Pcm]. Only the audio is read — the file is
 * never copied or uploaded.
 */
class AudioDecoder(private val context: Context) {

    data class Decoded(val samples: FloatArray, val sourceRate: Int, val channels: Int) {
        val durationSamples: Int get() = samples.size
    }

    fun decode(uri: Uri, targetRate: Int = Pcm.WHISPER_RATE): Decoded? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: return null

            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val limit = Pcm.maxSamples() * 4  // generous byte room; floats are capped below

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val raw = ByteArrayOutputStream()
            var inputDone = false
            var outputDone = false
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS

            while (!outputDone && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val buffer: ByteBuffer = codec.getInputBuffer(inputIndex) ?: continue
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        sampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val buffer: ByteBuffer = codec.getOutputBuffer(outputIndex) ?: continue
                        if (info.size > 0 && raw.size() < limit) {
                            val chunk = ByteArray(info.size)
                            buffer.position(info.offset)
                            buffer.get(chunk, 0, info.size)
                            raw.write(chunk)
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }

            val bytes = raw.toByteArray()
            if (bytes.isEmpty()) return null
            val encoding = format.getString(MediaFormat.KEY_PCM_ENCODING) ?: ""
            val floats = if (!encoding.isEmpty() && encoding.contains("float", true)) {
                Pcm.decodeFloat32(bytes, channels)
            } else {
                Pcm.decodePcm16(bytes, channels)
            }
            if (floats.isEmpty()) return null
            val mono = Pcm.toMono(floats, 1)
            val resampled = Pcm.resample(Pcm.normalize(mono), sampleRate, targetRate)
            return Decoded(resampled, sampleRate, channels)
        } catch (_: Exception) {
            return null
        } finally {
            try {
                codec?.stop()
                codec?.release()
            } catch (_: Exception) {
                // A decoder that was never started throws on release; nothing to do.
            }
            extractor.release()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
    }
}
