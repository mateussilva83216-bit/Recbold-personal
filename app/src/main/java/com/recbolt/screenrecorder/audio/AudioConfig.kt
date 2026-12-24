package com.recbolt.screenrecorder.audio

import android.media.MediaRecorder

/**
 * Selectable AudioSource routes for 1-tap fallback switching when a game/call mod
 * locks or distorts the default microphone path.
 */
enum class MicAudioSourceOption(
    val id: String,
    val label: String,
    val shortLabel: String,
    val androidSource: Int
) {
    MIC("MIC", "MIC (Padrão)", "MIC", MediaRecorder.AudioSource.MIC),
    VOICE_COMMUNICATION(
        "VOICE_COMMUNICATION",
        "VOICE_COMMUNICATION (Call/VoIP)",
        "VOIP",
        MediaRecorder.AudioSource.VOICE_COMMUNICATION
    ),
    VOICE_RECOGNITION(
        "VOICE_RECOGNITION",
        "VOICE_RECOGNITION (Cru/Limpo)",
        "VREC",
        MediaRecorder.AudioSource.VOICE_RECOGNITION
    ),
    CAMCORDER(
        "CAMCORDER",
        "CAMCORDER (Vídeo/Externo)",
        "CAM",
        MediaRecorder.AudioSource.CAMCORDER
    );

    fun next(): MicAudioSourceOption {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromId(id: String): MicAudioSourceOption =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: MIC
    }
}

/**
 * 7 speed/tempo compensation presets to counter sped-up voice, chipmunk audio,
 * or robotic clock drift in dual-microphone / voice-mod scenarios.
 */
enum class AudioSpeedPreset(
    val factor: Float,
    val label: String,
    val hint: String
) {
    X0_75(0.75f, "0.75x", "Desacelera forte (voz muito acelerada)"),
    X0_85(0.85f, "0.85x", "Desacelera médio (mod/2 mics)"),
    X0_92(0.92f, "0.92x", "Desacelera leve (clock drift)"),
    X1_00(1.00f, "1.00x", "Original (sem compensação)"),
    X1_08(1.08f, "1.08x", "Acelera leve (áudio arrastado)"),
    X1_15(1.15f, "1.15x", "Acelera médio"),
    X1_25(1.25f, "1.25x", "Acelera forte");

    companion object {
        val DEFAULT = X1_00

        fun fromFactor(factor: Float): AudioSpeedPreset =
            entries.minByOrNull { kotlin.math.abs(it.factor - factor) } ?: DEFAULT
    }
}

object AudioCaptureDefaults {
    const val SOURCE_MUTED = "Muted"
    const val SOURCE_MICROPHONE = "Microphone"
    const val SOURCE_INTERNAL = "Internal Audio"
    const val SOURCE_DUAL_ISOLATED = "Dual (Mic + Interno Isolados)"

    val SAMPLE_RATES = listOf(44100, 48000)
    val CHANNEL_COUNTS = listOf(1, 2)

    fun toggleSampleRate(current: Int): Int = if (current == 44100) 48000 else 44100
    fun toggleChannelCount(current: Int): Int = if (current == 1) 2 else 1

    fun channelLabel(count: Int): String = if (count == 2) "Estéreo" else "Mono"
}
