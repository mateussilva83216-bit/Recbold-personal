package com.recbolt.screenrecorder.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.data.model.LimitActionMode
import com.recbolt.screenrecorder.data.model.RecordingDurationLimit
import com.recbolt.screenrecorder.data.model.RecordingSizeLimit
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import com.recbolt.screenrecorder.data.model.VideoEngineMode
import com.recbolt.screenrecorder.data.model.VideoQualityProfile
import com.recbolt.screenrecorder.util.Constants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {

    private val dataStore = context.dataStore

    private object PreferencesKeys {
        val VIDEO_ENGINE_MODE = stringPreferencesKey("video_engine_mode")
        val QUALITY_PROFILE_ID = stringPreferencesKey("quality_profile_id")
        val RESOLUTION = stringPreferencesKey("resolution")
        val FRAME_RATE = intPreferencesKey("frame_rate")
        val BITRATE = intPreferencesKey("bitrate")
        val BUBBLE_ENABLED = booleanPreferencesKey("bubble_enabled")
        val ORIENTATION = stringPreferencesKey("orientation")
        val VIDEO_CODEC = stringPreferencesKey("video_codec")
        val BUBBLE_STYLE = stringPreferencesKey("bubble_style")
        val BUBBLE_BACKGROUND_OPACITY = floatPreferencesKey("bubble_background_opacity")
        val BUBBLE_OVERALL_OPACITY = floatPreferencesKey("bubble_overall_opacity")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")

        val STORAGE_LOCATION = stringPreferencesKey("storage_location")
        val SD_CARD_TREE_URI = stringPreferencesKey("sd_card_tree_uri")
        val DURATION_LIMIT_MINUTES = intPreferencesKey("duration_limit_minutes")
        val SIZE_LIMIT_MB = intPreferencesKey("size_limit_mb")
        val LIMIT_ACTION_MODE = stringPreferencesKey("limit_action_mode")

        val CALL_GAME_MODE_ENABLED = booleanPreferencesKey("call_game_mode_enabled")
        val MIC_AUDIO_SOURCE = stringPreferencesKey("mic_audio_source")
        val AUDIO_CHANNEL_COUNT = intPreferencesKey("audio_channel_count")
        val AUDIO_SAMPLE_RATE = intPreferencesKey("audio_sample_rate")
        val SEPARATE_AUDIO_TRACKS = booleanPreferencesKey("separate_audio_tracks")
        val KEEP_RAW_AUDIO_FALLBACK = booleanPreferencesKey("keep_raw_audio_fallback")
        val AUDIO_SPEED_PRESET = floatPreferencesKey("audio_speed_preset")
        val UPDATE_ENDPOINT_URL = stringPreferencesKey("update_endpoint_url")
    }

    val settingsFlow: Flow<SettingsData> = dataStore.data.map { preferences ->
        SettingsData(
            videoEngineMode = preferences[PreferencesKeys.VIDEO_ENGINE_MODE]
                ?: VideoEngineMode.COMPAT_MEDIA_RECORDER.id,
            qualityProfileId = preferences[PreferencesKeys.QUALITY_PROFILE_ID] ?: VideoQualityProfile.BALANCED_ECO.id,
            resolution = preferences[PreferencesKeys.RESOLUTION] ?: VideoQualityProfile.BALANCED_ECO.resolution,
            frameRate = preferences[PreferencesKeys.FRAME_RATE] ?: VideoQualityProfile.BALANCED_ECO.frameRate,
            bitrate = preferences[PreferencesKeys.BITRATE] ?: VideoQualityProfile.BALANCED_ECO.bitrate,
            isBubbleEnabled = preferences[PreferencesKeys.BUBBLE_ENABLED] ?: true,
            orientation = preferences[PreferencesKeys.ORIENTATION] ?: "Auto",
            videoCodec = preferences[PreferencesKeys.VIDEO_CODEC] ?: "H.264 (Default)",
            bubbleStyle = preferences[PreferencesKeys.BUBBLE_STYLE] ?: "Enhanced",
            bubbleBackgroundOpacity = preferences[PreferencesKeys.BUBBLE_BACKGROUND_OPACITY] ?: 0.9f,
            bubbleOverallOpacity = preferences[PreferencesKeys.BUBBLE_OVERALL_OPACITY] ?: 1.0f,
            audioSource = preferences[PreferencesKeys.AUDIO_SOURCE] ?: AudioCaptureDefaults.SOURCE_MICROPHONE,
            storageLocation = preferences[PreferencesKeys.STORAGE_LOCATION] ?: StorageLocationMode.INTERNAL.id,
            sdCardTreeUri = preferences[PreferencesKeys.SD_CARD_TREE_URI] ?: "",
            durationLimitMinutes = preferences[PreferencesKeys.DURATION_LIMIT_MINUTES] ?: RecordingDurationLimit.HOUR_1.minutes,
            sizeLimitMb = preferences[PreferencesKeys.SIZE_LIMIT_MB] ?: RecordingSizeLimit.GB_2.maxMb,
            limitActionMode = preferences[PreferencesKeys.LIMIT_ACTION_MODE] ?: LimitActionMode.STOP_AND_SAVE.id,
            callGameModeEnabled = preferences[PreferencesKeys.CALL_GAME_MODE_ENABLED] ?: true,
            micAudioSource = preferences[PreferencesKeys.MIC_AUDIO_SOURCE] ?: MicAudioSourceOption.MIC.id,
            audioChannelCount = preferences[PreferencesKeys.AUDIO_CHANNEL_COUNT] ?: 1,
            audioSampleRate = preferences[PreferencesKeys.AUDIO_SAMPLE_RATE] ?: 44100,
            separateAudioTracks = preferences[PreferencesKeys.SEPARATE_AUDIO_TRACKS] ?: true,
            keepRawAudioFallback = preferences[PreferencesKeys.KEEP_RAW_AUDIO_FALLBACK] ?: true,
            audioSpeedPreset = preferences[PreferencesKeys.AUDIO_SPEED_PRESET] ?: AudioSpeedPreset.DEFAULT.factor,
            updateEndpointUrl = preferences[PreferencesKeys.UPDATE_ENDPOINT_URL] ?: Constants.DEFAULT_UPDATE_ENDPOINT_URL
        )
    }

    suspend fun updateVideoEngineMode(mode: VideoEngineMode) {
        dataStore.edit { it[PreferencesKeys.VIDEO_ENGINE_MODE] = mode.id }
    }

    suspend fun applyQualityProfile(profile: VideoQualityProfile, hevcSupported: Boolean) {
        dataStore.edit { prefs ->
            prefs[PreferencesKeys.QUALITY_PROFILE_ID] = profile.id
            if (profile != VideoQualityProfile.CUSTOM) {
                prefs[PreferencesKeys.RESOLUTION] = profile.resolution
                prefs[PreferencesKeys.FRAME_RATE] = profile.frameRate
                prefs[PreferencesKeys.BITRATE] = profile.bitrate
                prefs[PreferencesKeys.VIDEO_CODEC] =
                    if (profile.preferHevc && hevcSupported) "H.265 (HEVC)" else "H.264 (Default)"
            }
        }
    }

    suspend fun updateResolution(resolution: String) {
        dataStore.edit {
            it[PreferencesKeys.RESOLUTION] = resolution
            if (resolution == "native") {
                it[PreferencesKeys.QUALITY_PROFILE_ID] = VideoQualityProfile.NATIVE_DEVICE.id
            } else {
                it[PreferencesKeys.QUALITY_PROFILE_ID] = VideoQualityProfile.CUSTOM.id
            }
        }
    }

    suspend fun updateFrameRate(frameRate: Int) {
        dataStore.edit {
            it[PreferencesKeys.FRAME_RATE] = frameRate
            it[PreferencesKeys.QUALITY_PROFILE_ID] = VideoQualityProfile.CUSTOM.id
        }
    }

    suspend fun updateBitrate(bitrate: Int) {
        dataStore.edit {
            it[PreferencesKeys.BITRATE] = bitrate
            it[PreferencesKeys.QUALITY_PROFILE_ID] = VideoQualityProfile.CUSTOM.id
        }
    }

    suspend fun updateBubbleEnabled(isEnabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.BUBBLE_ENABLED] = isEnabled }
    }

    suspend fun updateOrientation(orientation: String) {
        dataStore.edit { it[PreferencesKeys.ORIENTATION] = orientation }
    }

    suspend fun updateVideoCodec(codec: String) {
        dataStore.edit { it[PreferencesKeys.VIDEO_CODEC] = codec }
    }

    suspend fun updateBubbleStyle(style: String) {
        dataStore.edit { it[PreferencesKeys.BUBBLE_STYLE] = style }
    }

    suspend fun updateBubbleBackgroundOpacity(opacity: Float) {
        dataStore.edit { it[PreferencesKeys.BUBBLE_BACKGROUND_OPACITY] = opacity }
    }

    suspend fun updateBubbleOverallOpacity(opacity: Float) {
        dataStore.edit { it[PreferencesKeys.BUBBLE_OVERALL_OPACITY] = opacity }
    }

    suspend fun updateAudioSource(source: String) {
        dataStore.edit { it[PreferencesKeys.AUDIO_SOURCE] = source }
    }

    suspend fun updateStorageLocation(mode: StorageLocationMode) {
        dataStore.edit { it[PreferencesKeys.STORAGE_LOCATION] = mode.id }
    }

    suspend fun updateSdCardTreeUri(uriString: String) {
        dataStore.edit { it[PreferencesKeys.SD_CARD_TREE_URI] = uriString }
    }

    suspend fun updateDurationLimitMinutes(minutes: Int) {
        dataStore.edit { it[PreferencesKeys.DURATION_LIMIT_MINUTES] = minutes }
    }

    suspend fun updateSizeLimitMb(maxMb: Int) {
        dataStore.edit { it[PreferencesKeys.SIZE_LIMIT_MB] = maxMb }
    }

    suspend fun updateLimitActionMode(mode: LimitActionMode) {
        dataStore.edit { it[PreferencesKeys.LIMIT_ACTION_MODE] = mode.id }
    }

    suspend fun updateCallGameModeEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.CALL_GAME_MODE_ENABLED] = enabled }
    }

    suspend fun updateMicAudioSource(sourceId: String) {
        dataStore.edit { it[PreferencesKeys.MIC_AUDIO_SOURCE] = sourceId }
    }

    suspend fun updateAudioChannelCount(channels: Int) {
        dataStore.edit { it[PreferencesKeys.AUDIO_CHANNEL_COUNT] = if (channels == 2) 2 else 1 }
    }

    suspend fun updateAudioSampleRate(sampleRate: Int) {
        dataStore.edit { it[PreferencesKeys.AUDIO_SAMPLE_RATE] = if (sampleRate == 48000) 48000 else 44100 }
    }

    suspend fun updateSeparateAudioTracks(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.SEPARATE_AUDIO_TRACKS] = enabled }
    }

    suspend fun updateKeepRawAudioFallback(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.KEEP_RAW_AUDIO_FALLBACK] = enabled }
    }

    suspend fun updateAudioSpeedPreset(factor: Float) {
        dataStore.edit { it[PreferencesKeys.AUDIO_SPEED_PRESET] = factor }
    }

    suspend fun updateUpdateEndpointUrl(url: String) {
        dataStore.edit { it[PreferencesKeys.UPDATE_ENDPOINT_URL] = url.trim() }
    }
}