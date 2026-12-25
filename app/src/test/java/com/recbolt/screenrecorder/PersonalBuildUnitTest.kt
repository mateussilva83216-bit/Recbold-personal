package com.recbolt.screenrecorder

import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.audio.AudioTimeScaleProcessor
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.data.model.LimitActionMode
import com.recbolt.screenrecorder.data.model.RecordingDurationLimit
import com.recbolt.screenrecorder.data.model.RecordingSizeLimit
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import com.recbolt.screenrecorder.data.model.VideoQualityProfile
import com.recbolt.screenrecorder.memories.LiveMemory
import com.recbolt.screenrecorder.memories.LiveMemoryJsonCodec
import com.recbolt.screenrecorder.streaming.LivePlatform
import com.recbolt.screenrecorder.streaming.StreamProtocol
import com.recbolt.screenrecorder.streaming.StreamUrlValidator
import com.recbolt.screenrecorder.update.UpdateChecker
import com.recbolt.screenrecorder.util.DisplayUtils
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
        assertEquals(0, UpdateChecker.compareVersions("v0.0.0.02", "0.0.0.02"))
        assertTrue(UpdateChecker.compareVersions("0.0.0.01", "0.0.0.05") < 0)
        assertTrue(UpdateChecker.compareVersions("1.0", "0.0.0.02") > 0)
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

    @Test
    fun qualityProfilesEstimateStorageAndIncludeNative() {
        assertEquals("native", VideoQualityProfile.NATIVE_DEVICE.resolution)
        assertEquals(VideoQualityProfile.BALANCED_ECO, VideoQualityProfile.fromId("balanced_eco"))

        val h264Mb = VideoQualityProfile.estimateMbPerHour(3_500_000, isHevc = false)
        val hevcMb = VideoQualityProfile.estimateMbPerHour(3_500_000, isHevc = true)
        assertTrue("HEVC should estimate smaller size than H.264", hevcMb < h264Mb)
        assertTrue(VideoQualityProfile.formatGbPerHour(h264Mb).contains("GB/h"))
    }

    @Test
    fun displayDimensionsPreserveNativeAndScaleAspect() {
        val nativePortrait = DisplayUtils.computeRecordingDimensions("native", "Auto", 1080, 2400)
        assertEquals(1080 to 2400, nativePortrait)

        val nativeLandscape = DisplayUtils.computeRecordingDimensions("native", "Landscape", 1080, 2400)
        assertEquals(2400 to 1080, nativeLandscape)

        val scaled720 = DisplayUtils.computeRecordingDimensions("720p", "Auto", 1080, 2400)
        assertEquals(720, scaled720.first)
        assertEquals(1600, scaled720.second)
    }

    @Test
    fun limitsAndStorageModesMapCorrectly() {
        assertEquals(RecordingDurationLimit.HOUR_1, RecordingDurationLimit.fromMinutes(60))
        assertEquals(RecordingSizeLimit.GB_2, RecordingSizeLimit.fromMb(2048))
        assertEquals(LimitActionMode.ROTATE_OLDEST, LimitActionMode.fromId("rotate"))
        assertEquals(StorageLocationMode.SD_CARD, StorageLocationMode.fromId("sd_card"))
    }

    @Test
    fun liveMemoryJsonRoundTripPreservesFields() {
        val original = listOf(
            LiveMemory(
                id = "mem-1",
                title = "Clutch na Live",
                platform = "Kick",
                note = "Momento épico",
                createdAtMillis = 1700000000000L,
                recordingTimestampMillis = 125_000L,
                linkedVideoUri = "content://media/external/video/1"
            ),
            LiveMemory(
                id = "mem-2",
                title = "Só marcador",
                platform = "Twitch",
                note = "",
                createdAtMillis = 1700000050000L
            )
        )
        val encoded = LiveMemoryJsonCodec.encode(original)
        val decoded = LiveMemoryJsonCodec.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("Clutch na Live", decoded[0].title)
        assertEquals(125_000L, decoded[0].recordingTimestampMillis)
        assertEquals("02:05", decoded[0].formattedRecordingOffset())
        assertFalse(decoded[1].isLinkedToVideo)
    }
}
