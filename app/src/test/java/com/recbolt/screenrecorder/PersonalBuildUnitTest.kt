package com.recbolt.screenrecorder

import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.audio.AudioTimeScaleProcessor
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.streaming.LivePlatform
import com.recbolt.screenrecorder.streaming.StreamProtocol
import com.recbolt.screenrecorder.streaming.StreamUrlValidator
import com.recbolt.screenrecorder.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PersonalBuildUnitTest {

    @Test
    fun versionComparisonHandlesFourPartPersonalVersions() {
        assertTrue(UpdateChecker.compareVersions("0.0.0.02", "0.0.0.01") > 0)
        assertTrue(UpdateChecker.compareVersions("v0.0.0.02", "0.0.0.01") > 0)
        assertEquals(0, UpdateChecker.compareVersions("v0.0.0.01", "0.0.0.01"))
        assertTrue(UpdateChecker.compareVersions("0.0.0.01", "0.0.0.05") < 0)
        assertTrue(UpdateChecker.compareVersions("1.0", "0.0.0.01") > 0)
    }

    @Test
    fun micAudioSourceCyclesThroughAllFourOptions() {
        val start = MicAudioSourceOption.MIC
        val second = start.next()
        val third = second.next()
        val fourth = third.next()
        val back = fourth.next()

        assertEquals(MicAudioSourceOption.VOICE_COMMUNICATION, second)
        assertEquals(MicAudioSourceOption.VOICE_RECOGNITION, third)
        assertEquals(MicAudioSourceOption.CAMCORDER, fourth)
        assertEquals(MicAudioSourceOption.MIC, back)
    }

    @Test
    fun hasSevenSpeedPresetsIncludingDefault() {
        assertEquals(7, AudioSpeedPreset.entries.size)
        assertEquals(AudioSpeedPreset.X1_00, AudioSpeedPreset.fromFactor(1.00f))
        assertEquals(AudioSpeedPreset.X0_75, AudioSpeedPreset.fromFactor(0.75f))
        assertEquals(AudioSpeedPreset.X1_25, AudioSpeedPreset.fromFactor(1.25f))
    }

    @Test
    fun pcmResamplerRespectsSpeedFactor() {
        val inputFrames = 100
        val input = ByteArray(inputFrames * 2)
        val buf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until inputFrames) {
            buf.putShort((i * 100).toShort())
        }

        val passthrough = AudioTimeScaleProcessor.resamplePcm16(input, input.size, 1, 1.0f)
        assertEquals(input.size, passthrough.size)

        val slowed = AudioTimeScaleProcessor.resamplePcm16(input, input.size, 1, 0.85f)
        assertTrue("Slowed buffer should be longer than input", slowed.size > input.size)

        val faster = AudioTimeScaleProcessor.resamplePcm16(input, input.size, 1, 1.25f)
        assertTrue("Faster buffer should be shorter than input", faster.size < input.size)
    }

    @Test
    fun channelAndSampleRateTogglesWork() {
        assertEquals(2, AudioCaptureDefaults.toggleChannelCount(1))
        assertEquals(1, AudioCaptureDefaults.toggleChannelCount(2))
        assertEquals(48000, AudioCaptureDefaults.toggleSampleRate(44100))
        assertEquals(44100, AudioCaptureDefaults.toggleSampleRate(48000))
    }

    @Test
    fun streamValidationCoversAllPlatformsAndProtocols() {
        assertEquals(5, LivePlatform.entries.size)
        assertEquals(StreamProtocol.RTMP, StreamProtocol.detect("rtmp://live.twitch.tv/app"))
        assertEquals(StreamProtocol.RTMPS, StreamProtocol.detect("rtmps://live-api-s.facebook.com:443/rtmp/"))
        assertEquals(StreamProtocol.SRT, StreamProtocol.detect("srt://example.com:9000?mode=caller"))

        assertFalse(StreamUrlValidator.validate("rtmp://live.twitch.tv/app", "").isValid)
        assertTrue(StreamUrlValidator.validate("rtmp://live.twitch.tv/app", "live_key").isValid)
        assertTrue(StreamUrlValidator.validate("srt://example.com:9000", "").isValid)
        assertFalse(StreamUrlValidator.validate("https://invalid.example.com", "key").isValid)
    }
}
