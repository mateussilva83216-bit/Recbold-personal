package com.recbolt.screenrecorder.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Lightweight 16-bit PCM time/rate compensator used to counter sped-up voice or
 * clock-drift artifacts in dual-microphone recording setups.
 *
 * Explicit behavior:
 * - Factor = 1.00f -> pass-through (zero CPU overhead, zero alteration).
 * - Factor < 1.00f (e.g. 0.85x) -> slows playback down / stretches samples.
 * - Factor > 1.00f (e.g. 1.15x) -> speeds playback up / compresses samples.
 *
 * Because real-time resampling is a linear interpolation pass (which can shift pitch),
 * callers should pair it with [RawWavFallbackWriter] so the unmodified raw audio
 * track is always preserved if glitches or robotic artifacts happen.
 */
object AudioTimeScaleProcessor {

    fun resamplePcm16(
        input: ByteArray,
        bytesRead: Int,
        channelCount: Int,
        speedFactor: Float
    ): ByteArray {
        val safeChannels = channelCount.coerceAtLeast(1)
        val frameBytes = safeChannels * 2
        val usableBytes = (bytesRead / frameBytes) * frameBytes
        if (usableBytes <= 0) return ByteArray(0)

        if (kotlin.math.abs(speedFactor - 1.0f) < 0.005f) {
            return input.copyOf(usableBytes)
        }

        val inputFrames = usableBytes / frameBytes
        val outputFrames = (inputFrames / speedFactor).roundToInt().coerceAtLeast(1)
        val output = ByteArray(outputFrames * frameBytes)

        val inBuf = ByteBuffer.wrap(input, 0, usableBytes).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.wrap(output).order(ByteOrder.LITTLE_ENDIAN)

        for (outFrame in 0 until outputFrames) {
            val srcPos = outFrame * speedFactor
            val idx0 = srcPos.toInt().coerceIn(0, inputFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, inputFrames - 1)
            val frac = srcPos - idx0

            for (ch in 0 until safeChannels) {
                val s0 = inBuf.getShort((idx0 * safeChannels + ch) * 2).toInt()
                val s1 = inBuf.getShort((idx1 * safeChannels + ch) * 2).toInt()
                val interpolated = (s0 + (s1 - s0) * frac).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                outBuf.putShort(interpolated.toShort())
            }
        }
        return output
    }
}

/**
 * Streams raw unmodified 16-bit PCM into a standard WAV container and patches
 * RIFF/data sizes on close. Acts as a reliable fallback track when voice mods
 * or clock drift corrupt the muxed AAC track.
 */
class RawWavFallbackWriter(
    val file: File,
    private val sampleRate: Int,
    private val channelCount: Int
) {
    private var raf: RandomAccessFile? = null
    private var totalAudioBytes: Long = 0L

    fun open() {
        file.parentFile?.mkdirs()
        raf = RandomAccessFile(file, "rw").apply {
            setLength(0)
            write(ByteArray(44)) // Placeholder for WAV header
        }
    }

    @Synchronized
    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size) {
        if (length <= 0) return
        val writer = raf ?: return
        writer.write(data, offset, length)
        totalAudioBytes += length
    }

    @Synchronized
    fun close() {
        val writer = raf ?: return
        try {
            val header = buildWavHeader(
                dataLength = totalAudioBytes,
                sampleRate = sampleRate,
                channels = channelCount,
                bitsPerSample = 16
            )
            writer.seek(0)
            writer.write(header)
        } finally {
            try {
                writer.close()
            } catch (_: Exception) {
            }
            raf = null
        }
    }

    private fun buildWavHeader(
        dataLength: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val totalDataLen = dataLength + 36
        val byteRate = sampleRate.toLong() * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8).toShort()
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate.toInt())
            putShort(blockAlign)
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLength.toInt())
        }.array()
    }
}
