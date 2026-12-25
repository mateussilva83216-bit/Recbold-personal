package com.recbolt.screenrecorder.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recbolt.screenrecorder.BuildConfig
import com.recbolt.screenrecorder.data.model.LimitActionMode
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import com.recbolt.screenrecorder.data.model.VideoEngineMode
import com.recbolt.screenrecorder.data.model.VideoQualityProfile
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.update.UpdateCheckResult
import com.recbolt.screenrecorder.update.UpdateChecker
import com.recbolt.screenrecorder.util.CodecUtils
import com.recbolt.screenrecorder.util.DisplayUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)

    val settings: StateFlow<SettingsData> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsData()
    )

    private val _isHevcSupported = MutableStateFlow(false)
    val isHevcSupported = _isHevcSupported.asStateFlow()

    private val _supportedFrameRates = MutableStateFlow<List<Int>>(emptyList())
    val supportedFrameRates = _supportedFrameRates.asStateFlow()

    private val _showHighFpsWarning = MutableStateFlow(false)
    val showHighFpsWarning = _showHighFpsWarning.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateState = _updateState.asStateFlow()

    init {
        _isHevcSupported.value = CodecUtils.isHevcSupported()
        val supportedRates = DisplayUtils.getSupportedFrameRates(application)
        _supportedFrameRates.value = supportedRates
        _showHighFpsWarning.value = supportedRates.any { it > 60 }
    }

    fun updateVideoEngineMode(mode: VideoEngineMode) {
        viewModelScope.launch { settingsRepository.updateVideoEngineMode(mode) }
    }

    fun applyQualityProfile(profile: VideoQualityProfile) {
        viewModelScope.launch {
            settingsRepository.applyQualityProfile(profile, _isHevcSupported.value)
        }
    }

    fun updateResolution(resolution: String) {
        viewModelScope.launch { settingsRepository.updateResolution(resolution) }
    }

    fun updateFrameRate(frameRate: Int) {
        viewModelScope.launch { settingsRepository.updateFrameRate(frameRate) }
    }

    fun updateBitrate(bitrate: Int) {
        viewModelScope.launch { settingsRepository.updateBitrate(bitrate) }
    }

    fun updateAudioSource(source: String) {
        viewModelScope.launch { settingsRepository.updateAudioSource(source) }
    }

    fun updateBubbleEnabled(isEnabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateBubbleEnabled(isEnabled) }
    }

    fun updateOrientation(orientation: String) {
        viewModelScope.launch { settingsRepository.updateOrientation(orientation) }
    }

    fun updateVideoCodec(codec: String) {
        viewModelScope.launch { settingsRepository.updateVideoCodec(codec) }
    }

    fun updateBubbleStyle(style: String) {
        viewModelScope.launch { settingsRepository.updateBubbleStyle(style) }
    }

    fun updateBubbleBackgroundOpacity(opacity: Float) {
        viewModelScope.launch { settingsRepository.updateBubbleBackgroundOpacity(opacity) }
    }

    fun updateBubbleOverallOpacity(opacity: Float) {
        viewModelScope.launch { settingsRepository.updateBubbleOverallOpacity(opacity) }
    }

    fun updateStorageLocation(mode: StorageLocationMode) {
        viewModelScope.launch { settingsRepository.updateStorageLocation(mode) }
    }

    fun updateSdCardTreeUri(uriString: String) {
        viewModelScope.launch { settingsRepository.updateSdCardTreeUri(uriString) }
    }

    fun updateDurationLimitMinutes(minutes: Int) {
        viewModelScope.launch { settingsRepository.updateDurationLimitMinutes(minutes) }
    }

    fun updateSizeLimitMb(maxMb: Int) {
        viewModelScope.launch { settingsRepository.updateSizeLimitMb(maxMb) }
    }

    fun updateLimitActionMode(mode: LimitActionMode) {
        viewModelScope.launch { settingsRepository.updateLimitActionMode(mode) }
    }

    fun updateCallGameModeEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateCallGameModeEnabled(enabled) }
    }

    fun updateMicAudioSource(sourceId: String) {
        viewModelScope.launch { settingsRepository.updateMicAudioSource(sourceId) }
    }

    fun updateAudioChannelCount(channels: Int) {
        viewModelScope.launch { settingsRepository.updateAudioChannelCount(channels) }
    }

    fun updateAudioSampleRate(sampleRate: Int) {
        viewModelScope.launch { settingsRepository.updateAudioSampleRate(sampleRate) }
    }

    fun updateSeparateAudioTracks(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateSeparateAudioTracks(enabled) }
    }

    fun updateKeepRawAudioFallback(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateKeepRawAudioFallback(enabled) }
    }

    fun updateAudioSpeedPreset(factor: Float) {
        viewModelScope.launch { settingsRepository.updateAudioSpeedPreset(factor) }
    }

    fun updateUpdateEndpointUrl(url: String) {
        viewModelScope.launch { settingsRepository.updateUpdateEndpointUrl(url) }
    }

    fun checkForUpdates(endpointUrl: String) {
        viewModelScope.launch {
            settingsRepository.updateUpdateEndpointUrl(endpointUrl)
            _updateState.value = UpdateCheckResult.Checking
            _updateState.value = UpdateChecker.checkForUpdate(
                endpointUrl = endpointUrl,
                currentVersion = BuildConfig.VERSION_NAME
            )
        }
    }
}

class SettingsViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}