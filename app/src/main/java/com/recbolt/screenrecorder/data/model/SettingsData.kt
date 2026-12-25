package com.recbolt.screenrecorder.data.model

import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.util.Constants

data class SettingsData(
    val videoEngineMode: String = VideoEngineMode.COMPAT_MEDIA_RECORDER.id,
    val qualityProfileId: String = VideoQualityProfile.BALANCED_ECO.id,
    val resolution: String = VideoQualityProfile.BALANCED_ECO.resolution,
    val frameRate: Int = VideoQualityProfile.BALANCED_ECO.frameRate,
    val bitrate: Int = VideoQualityProfile.BALANCED_ECO.bitrate,
    val isBubbleEnabled: Boolean = true,
    val orientation: String = "Auto",
    val videoCodec: String = "H.264 (Default)",
    val bubbleStyle: String = "Enhanced",
    val bubbleBackgroundOpacity: Float = 0.9f,
    val bubbleOverallOpacity: Float = 1.0f,
    val audioSource: String = AudioCaptureDefaults.SOURCE_MICROPHONE,

    // Storage & Memory limits (SD Card + 1h default)
    val storageLocation: String = StorageLocationMode.INTERNAL.id,
    val sdCardTreeUri: String = "",
    val durationLimitMinutes: Int = RecordingDurationLimit.HOUR_1.minutes,
    val sizeLimitMb: Int = RecordingSizeLimit.GB_2.maxMb,
    val limitActionMode: String = LimitActionMode.STOP_AND_SAVE.id,

    // Call / Game mode & Accessibility draft
    val callGameModeEnabled: Boolean = true,

    // Quick recovery & anti-bug audio settings
    val micAudioSource: String = MicAudioSourceOption.MIC.id,
    val audioChannelCount: Int = 1,
    val audioSampleRate: Int = 44100,
    val separateAudioTracks: Boolean = true,
    val keepRawAudioFallback: Boolean = true,

    // 7 speed/tempo presets (0.75x .. 1.25x)
    val audioSpeedPreset: Float = AudioSpeedPreset.DEFAULT.factor,

    // Updates endpoint
    val updateEndpointUrl: String = Constants.DEFAULT_UPDATE_ENDPOINT_URL
)