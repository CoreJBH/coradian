package com.corejbh.coradian.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmTest {

    @Test
    fun `averages stereo into mono`() {
        val mono = Pcm.toMono(floatArrayOf(1f, 0f, 0f, 1f), channels = 2)
        assertEquals(2, mono.size)
        assertEquals(0.5f, mono[0], 0.0001f)
        assertEquals(0.5f, mono[1], 0.0001f)
    }

    @Test
    fun `leaves mono untouched`() {
        val input = floatArrayOf(0.1f, 0.2f)
        assertEquals(input, Pcm.toMono(input, 1))
    }

    @Test
    fun `decodes little endian pcm16`() {
        val bytes = byteArrayOf(
            0x00, 0x40, // 16384
            0x00, 0xC0.toByte()  // -16384
        )
        val samples = Pcm.decodePcm16(bytes)
        assertEquals(2, samples.size)
        assertEquals(0.5f, samples[0], 0.001f)
        assertEquals(-0.5f, samples[1], 0.001f)
    }

    @Test
    fun `decodes float32 pcm`() {
        val value = 0.25f
        val bits = java.lang.Float.floatToIntBits(value)
        val bytes = byteArrayOf(
            (bits and 0xFF).toByte(),
            ((bits shr 8) and 0xFF).toByte(),
            ((bits shr 16) and 0xFF).toByte(),
            ((bits shr 24) and 0xFF).toByte()
        )
        assertEquals(0.25f, Pcm.decodeFloat32(bytes)[0], 0.0001f)
    }

    @Test
    fun `downsamples 48k to 16k by a third`() {
        val input = FloatArray(48_000) { 0.5f }
        val output = Pcm.resample(input, 48_000)
        assertEquals(16_000, output.size)
        assertTrue(output.all { kotlin.math.abs(it - 0.5f) < 0.01f })
    }

    @Test
    fun `upsamples 8k to 16k by a factor of two`() {
        val input = FloatArray(8_000) { 1f }
        assertEquals(16_000, Pcm.resample(input, 8_000).size)
    }

    @Test
    fun `keeps the same rate unchanged`() {
        val input = floatArrayOf(0.1f, 0.2f, 0.3f)
        assertEquals(input.size, Pcm.resample(input, 16_000).size)
    }

    @Test
    fun `normalises a quiet clip`() {
        val normalised = Pcm.normalize(floatArrayOf(0.01f, -0.02f, 0.01f))
        assertEquals(0.95f, Pcm.peak(normalised), 0.001f)
    }

    @Test
    fun `leaves a loud clip alone`() {
        val input = floatArrayOf(0.99f, -0.5f)
        assertEquals(input.toList(), Pcm.normalize(input).toList())
    }

    @Test
    fun `caps the length of a long recording`() {
        val tooLong = ByteArray(Pcm.maxSamples() * 2 + 100)
        assertEquals(Pcm.maxSamples(), Pcm.decodePcm16(tooLong).size)
    }

    @Test
    fun `formats a clock`() {
        assertEquals("0:00", Pcm.clock(0))
        assertEquals("0:05", Pcm.clock(16_000 * 5))
        assertEquals("2:00", Pcm.clock(16_000 * 120))
    }

    @Test
    fun `an empty clip stays empty`() {
        assertTrue(Pcm.resample(FloatArray(0), 44_100).isEmpty())
        assertTrue(Pcm.decodePcm16(ByteArray(0)).isEmpty())
    }
}
