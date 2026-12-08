package com.corejbh.coradian.voice

import kotlin.math.abs
import kotlin.math.max

/**
 * The arithmetic between a decoded audio stream and whisper's input.
 *
 * whisper wants 16 kHz mono float samples; a phone recording is 44.1 or 48 kHz
 * and often stereo, and a decoder hands back interleaved 16-bit little-endian
 * bytes. These are plain functions with no Android types, so the conversions are
 * unit-tested rather than only exercised on a device.
 */
object Pcm {

    const val WHISPER_RATE = 16_000

    /** Longest audio kept: ten minutes is far more than a voice memo needs. */
    const val MAX_SECONDS = 10 * 60

    fun maxSamples(rate: Int = WHISPER_RATE): Int = rate * MAX_SECONDS

    /** Averages interleaved channels into one channel. */
    fun toMono(samples: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return samples
        val frames = samples.size / channels
        val out = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0f
            for (channel in 0 until channels) sum += samples[frame * channels + channel]
            out[frame] = sum / channels
        }
        return out
    }

    /** 16-bit little-endian PCM (what MediaCodec produces) to floats in [-1, 1]. */
    fun decodePcm16(bytes: ByteArray, channels: Int = 1, limit: Int = maxSamples()): FloatArray {
        val samples = bytes.size / 2
        val out = FloatArray(samples)
        for (index in 0 until samples) {
            val low = bytes[index * 2].toInt() and 0xFF
            val high = bytes[index * 2 + 1].toInt()
            val value = (high shl 8) or low
            out[index] = value.coerceIn(-32768, 32767) / 32768f
        }
        val mono = toMono(out, channels)
        return if (mono.size > limit) mono.copyOf(limit) else mono
    }

    /** 32-bit float PCM (some decoders emit this) to mono floats. */
    fun decodeFloat32(bytes: ByteArray, channels: Int = 1, limit: Int = maxSamples()): FloatArray {
        val count = bytes.size / 4
        val out = FloatArray(count)
        for (index in 0 until count) {
            val bits = (bytes[index * 4].toInt() and 0xFF) or
                ((bytes[index * 4 + 1].toInt() and 0xFF) shl 8) or
                ((bytes[index * 4 + 2].toInt() and 0xFF) shl 16) or
                ((bytes[index * 4 + 3].toInt() and 0xFF) shl 24)
            out[index] = Float.fromBits(bits)
        }
        val mono = toMono(out, channels)
        return if (mono.size > limit) mono.copyOf(limit) else mono
    }

    /**
     * Linear-interpolation resampler. Good enough for speech at these rates, and
     * cheap enough to run on a phone without a native dependency.
     */
    fun resample(input: FloatArray, fromRate: Int, toRate: Int = WHISPER_RATE): FloatArray {
        if (fromRate == toRate || input.isEmpty()) return input
        val ratio = toRate.toDouble() / fromRate
        val outSize = max(1, (input.size * ratio).toInt())
        val out = FloatArray(outSize)
        for (index in 0 until outSize) {
            val position = index / ratio
            val left = position.toInt()
            val right = minOf(left + 1, input.size - 1)
            if (left >= input.size) {
                out[index] = 0f
                continue
            }
            val fraction = (position - left).toFloat()
            out[index] = input[left] * (1f - fraction) + input[right] * fraction
        }
        return out
    }

    /** Scales the whole clip when it is too quiet for whisper to hear. */
    fun normalize(samples: FloatArray, targetPeak: Float = 0.95f): FloatArray {
        var peak = 0f
        for (sample in samples) peak = max(peak, abs(sample))
        if (peak < 1e-4f || peak >= targetPeak) return samples
        val gain = targetPeak / peak
        return FloatArray(samples.size) { (samples[it] * gain).coerceIn(-1f, 1f) }
    }

    /** Peak level, shown next to the transcription while it runs. */
    fun peak(samples: FloatArray): Float {
        var peak = 0f
        samples.forEach { peak = max(peak, abs(it)) }
        return peak
    }

    /** mm:ss for an audio duration in samples. */
    fun clock(samples: Int, rate: Int = WHISPER_RATE): String {
        val seconds = samples / rate
        return String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60)
    }
}
