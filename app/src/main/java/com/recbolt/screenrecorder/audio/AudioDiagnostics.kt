package com.recbolt.screenrecorder.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AudioLogEntry(
    val timestamp: String,
    val tag: String,
    val message: String
)

data class AudioTelemetrySnapshot(
    val activeMicSource: MicAudioSourceOption = MicAudioSourceOption.MIC,
    val channelCount: Int = 1,
    val sampleRate: Int = 44100,
    val captureMode: String = AudioCaptureDefaults.SOURCE_MICROPHONE,
    val isolationStatus: String = "Aguardando gravação",
    val activeSpeedPreset: AudioSpeedPreset = AudioSpeedPreset.DEFAULT,
    val speedProcessingModeLabel: String = "Compensação de áudio (reamostragem PCM + faixa bruta fallback)",
    val underrunCount: Int = 0,
    val overrunCount: Int = 0,
    val droppedFrameCount: Int = 0,
    val videoFramesWritten: Long = 0L,
    val activeVideoResolutionLabel: String = "-",
    val activeVideoEngineLabel: String = "Compatível (MediaRecorder)",
    val lastSavedVideoStatus: String? = null,
    val lastSavedHasVideo: Boolean? = null,
    val restartCount: Int = 0,
    val isRestartingAudio: Boolean = false,
    val rawFallbackPath: String? = null,
    val separateInternalTrackPath: String? = null,
    val accessibilityConnected: Boolean = false,
    val callGameModeActive: Boolean = false,
    val lastAudioFocusState: String = "Desconhecido",
    val lastForegroundPackage: String = "-",
    val logs: List<AudioLogEntry> = emptyList()
)

object AudioDiagnostics {
    private const val MAX_LOGS = 80
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(AudioTelemetrySnapshot())
    val state = _state.asStateFlow()

    fun resetSession(
        captureMode: String,
        micSource: MicAudioSourceOption,
        channelCount: Int,
        sampleRate: Int,
        speedPreset: AudioSpeedPreset,
        callGameModeActive: Boolean
    ) {
        _state.update { current ->
            current.copy(
                captureMode = captureMode,
                activeMicSource = micSource,
                channelCount = channelCount,
                sampleRate = sampleRate,
                activeSpeedPreset = speedPreset,
                callGameModeActive = callGameModeActive,
                isolationStatus = "Inicializando captura...",
                underrunCount = 0,
                overrunCount = 0,
                droppedFrameCount = 0,
                videoFramesWritten = 0L,
                restartCount = 0,
                isRestartingAudio = false,
                rawFallbackPath = null,
                separateInternalTrackPath = null
            )
        }
        log(
            "SESSION",
            "Iniciado: $captureMode | src=${micSource.id} | ${AudioCaptureDefaults.channelLabel(channelCount)} | ${sampleRate}Hz | vel=${speedPreset.label}"
        )
    }

    fun updateVideoStatus(
        engineLabel: String? = null,
        resolutionLabel: String? = null,
        framesWritten: Long? = null
    ) {
        _state.update { current ->
            current.copy(
                activeVideoEngineLabel = engineLabel ?: current.activeVideoEngineLabel,
                activeVideoResolutionLabel = resolutionLabel ?: current.activeVideoResolutionLabel,
                videoFramesWritten = framesWritten ?: current.videoFramesWritten
            )
        }
    }

    fun setLastSavedVideoStatus(hasVideo: Boolean, statusMessage: String) {
        _state.update {
            it.copy(
                lastSavedHasVideo = hasVideo,
                lastSavedVideoStatus = statusMessage
            )
        }
        log(if (hasVideo) "VIDEO_OK" else "VIDEO_WARN", statusMessage)
    }

    fun updateActiveConfig(
        micSource: MicAudioSourceOption? = null,
        channelCount: Int? = null,
        sampleRate: Int? = null,
        speedPreset: AudioSpeedPreset? = null,
        isolationStatus: String? = null,
        callGameModeActive: Boolean? = null
    ) {
        _state.update { current ->
            current.copy(
                activeMicSource = micSource ?: current.activeMicSource,
                channelCount = channelCount ?: current.channelCount,
                sampleRate = sampleRate ?: current.sampleRate,
                activeSpeedPreset = speedPreset ?: current.activeSpeedPreset,
                isolationStatus = isolationStatus ?: current.isolationStatus,
                callGameModeActive = callGameModeActive ?: current.callGameModeActive
            )
        }
    }

    fun setRestarting(restarting: Boolean) {
        _state.update { current ->
            current.copy(
                isRestartingAudio = restarting,
                restartCount = if (restarting) current.restartCount + 1 else current.restartCount
            )
        }
    }

    fun recordUnderrun(reason: String? = null) {
        _state.update { it.copy(underrunCount = it.underrunCount + 1) }
        if (reason != null) log("UNDERRUN", reason)
    }

    fun recordOverrun(reason: String? = null) {
        _state.update { it.copy(overrunCount = it.overrunCount + 1) }
        if (reason != null) log("OVERRUN", reason)
    }

    fun recordDroppedFrame(reason: String? = null) {
        _state.update { it.copy(droppedFrameCount = it.droppedFrameCount + 1) }
        if (reason != null) log("DROP", reason)
    }

    fun setRawFallbackPath(path: String?) {
        _state.update { it.copy(rawFallbackPath = path) }
    }

    fun setSeparateInternalTrackPath(path: String?) {
        _state.update { it.copy(separateInternalTrackPath = path) }
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _state.update { it.copy(accessibilityConnected = connected) }
        log("A11Y", if (connected) "AccessibilityService conectado" else "AccessibilityService desconectado")
    }

    fun setAudioFocusState(label: String) {
        _state.update { it.copy(lastAudioFocusState = label) }
        log("FOCUS", "Foco de áudio: $label")
    }

    fun setForegroundPackage(pkg: String) {
        _state.update { current ->
            if (current.lastForegroundPackage == pkg) current
            else current.copy(lastForegroundPackage = pkg)
        }
    }

    fun log(tag: String, message: String) {
        val entry = AudioLogEntry(
            timestamp = timeFormat.format(Date()),
            tag = tag,
            message = message
        )
        _state.update { current ->
            val updated = (listOf(entry) + current.logs).take(MAX_LOGS)
            current.copy(logs = updated)
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }
}
