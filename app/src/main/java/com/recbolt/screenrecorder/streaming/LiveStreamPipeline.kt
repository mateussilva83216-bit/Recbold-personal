package com.recbolt.screenrecorder.streaming

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LiveStreamStatus(val label: String) {
    IDLE("Parada"),
    VALIDATING("Validando"),
    PIPELINE_READY("Pipeline pronto (sem transporte nativo)"),
    ERROR("Erro")
}

data class LiveStreamConfig(
    val platform: LivePlatform,
    val serverUrl: String,
    val streamKey: String,
    val videoBitrateKbps: Int = 4500,
    val audioBitrateKbps: Int = 128,
    val fps: Int = 30
)

data class LiveStreamUiState(
    val status: LiveStreamStatus = LiveStreamStatus.IDLE,
    val activeProtocol: StreamProtocol? = null,
    val statusMessage: String = "Configure a plataforma e a Stream Key. A gravação local permanece totalmente isolada.",
    val logs: List<String> = emptyList()
)

/**
 * Decoupled modular Live streaming pipeline contract so future RTMP/RTMPS/SRT
 * transport engines (e.g. RootEncoder / HaishinKit / FFmpeg / libsrt) can be
 * plugged in without touching local [com.recbolt.screenrecorder.service.RecordingEngine].
 */
interface LiveStreamTransport {
    fun supports(protocol: StreamProtocol): Boolean
    fun prepare(config: LiveStreamConfig)
    fun pushVideoFrame(data: ByteArray, presentationTimeUs: Long, isKeyFrame: Boolean)
    fun pushAudioFrame(data: ByteArray, presentationTimeUs: Long)
    fun stop()
}

object LiveStreamManager {
    private const val MAX_LOGS = 25
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(LiveStreamUiState())
    val state = _state.asStateFlow()

    private var registeredTransport: LiveStreamTransport? = null

    fun registerTransport(transport: LiveStreamTransport?) {
        registeredTransport = transport
        appendLog(
            if (transport != null) "Transporte externo registrado no pipeline"
            else "Transporte externo removido (modo base modular)"
        )
    }

    fun startSession(config: LiveStreamConfig) {
        _state.update { it.copy(status = LiveStreamStatus.VALIDATING) }
        val validation = StreamUrlValidator.validate(config.serverUrl, config.streamKey)
        if (!validation.isValid) {
            _state.update {
                it.copy(
                    status = LiveStreamStatus.ERROR,
                    activeProtocol = validation.protocol,
                    statusMessage = validation.message
                )
            }
            appendLog("Validação falhou: ${validation.message}")
            return
        }

        val transport = registeredTransport
        if (transport != null && transport.supports(validation.protocol)) {
            try {
                transport.prepare(config)
                _state.update {
                    it.copy(
                        status = LiveStreamStatus.PIPELINE_READY,
                        activeProtocol = validation.protocol,
                        statusMessage = "Transporte ${validation.protocol.label} preparado para ${config.platform.displayName}."
                    )
                }
                appendLog("Sessão preparada em ${config.platform.displayName} (${validation.protocol.label})")
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        status = LiveStreamStatus.ERROR,
                        activeProtocol = validation.protocol,
                        statusMessage = "Erro no transporte: ${e.message}"
                    )
                }
                appendLog("Erro no transporte: ${e.message}")
            }
        } else {
            // Honest base architecture behavior: no fake "live" claim when no native RTMP/SRT lib is linked.
            _state.update {
                it.copy(
                    status = LiveStreamStatus.PIPELINE_READY,
                    activeProtocol = validation.protocol,
                    statusMessage = "Arquitetura base validada (${config.platform.displayName} • ${validation.protocol.label}). Para transmitir de fato, conecte um LiveStreamTransport (RTMP/SRT nativo) sem alterar a gravação local."
                )
            }
            appendLog(
                "Pipeline validado: ${config.platform.displayName} | ${validation.protocol.label} | ${config.videoBitrateKbps}kbps @ ${config.fps}fps (chave ocultada)"
            )
        }
    }

    fun stopSession() {
        try {
            registeredTransport?.stop()
        } catch (_: Exception) {
        }
        _state.update {
            it.copy(
                status = LiveStreamStatus.IDLE,
                statusMessage = "Sessão de Live encerrada. Gravação local não foi afetada."
            )
        }
        appendLog("Sessão de Live parada")
    }

    private fun appendLog(message: String) {
        val entry = "[${timeFormat.format(Date())}] $message"
        _state.update { it.copy(logs = (listOf(entry) + it.logs).take(MAX_LOGS)) }
    }
}
