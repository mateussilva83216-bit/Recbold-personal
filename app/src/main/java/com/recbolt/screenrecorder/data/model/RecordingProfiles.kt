package com.recbolt.screenrecorder.data.model

import kotlin.math.roundToInt

/**
 * Balanced video quality & battery presets designed to look sharp while keeping
 * file sizes and battery usage low — including explicit Native device resolution.
 */
enum class VideoQualityProfile(
    val id: String,
    val label: String,
    val badge: String,
    val description: String,
    val resolution: String,
    val frameRate: Int,
    val bitrate: Int,
    val preferHevc: Boolean
) {
    NATIVE_DEVICE(
        id = "native_device",
        label = "Nativa do celular",
        badge = "Tela cheia",
        description = "Grava na resolução real nativa do seu aparelho com bitrate otimizado e leve.",
        resolution = "native",
        frameRate = 30,
        bitrate = 6_000_000,
        preferHevc = true
    ),
    BALANCED_ECO(
        id = "balanced_eco",
        label = "Equilibrado (Bateria)",
        badge = "Recomendado",
        description = "Imagem bonita e leve em 720p/30fps com baixo consumo de bateria e memória.",
        resolution = "720p",
        frameRate = 30,
        bitrate = 3_500_000,
        preferHevc = true
    ),
    ULTRA_LIGHT(
        id = "ultra_light",
        label = "Ultra Leve",
        badge = "Economia máx.",
        description = "Ideal para gravar por horas gastando pouca bateria e pouco espaço.",
        resolution = "480p",
        frameRate = 24,
        bitrate = 2_000_000,
        preferHevc = true
    ),
    SHARP_LIGHT(
        id = "sharp_light",
        label = "Bonito & Leve (HD+)",
        badge = "Boa nitidez",
        description = "Mais detalhe em jogos rápidos mantendo o arquivo compacto.",
        resolution = "720p",
        frameRate = 30,
        bitrate = 5_000_000,
        preferHevc = true
    ),
    FULL_HD(
        id = "full_hd",
        label = "Full HD (1080p)",
        badge = "Alta qualidade",
        description = "Máxima nitidez para clipes curtos e destaques.",
        resolution = "1080p",
        frameRate = 30,
        bitrate = 8_000_000,
        preferHevc = false
    ),
    CUSTOM(
        id = "custom",
        label = "Personalizado",
        badge = "Manual",
        description = "Usa exatamente a resolução, FPS e bitrate escolhidos manualmente.",
        resolution = "native",
        frameRate = 30,
        bitrate = 5_000_000,
        preferHevc = false
    );

    companion object {
        fun fromId(id: String): VideoQualityProfile =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BALANCED_ECO

        fun estimateMbPerHour(
            videoBitrateBps: Int,
            audioBitrateBps: Int = 128_000,
            isHevc: Boolean = false
        ): Int {
            val effectiveVideo = if (isHevc) (videoBitrateBps * 0.72f) else videoBitrateBps.toFloat()
            val totalBps = effectiveVideo + audioBitrateBps
            val bytesPerHour = (totalBps / 8.0) * 3600.0
            return (bytesPerHour / (1024.0 * 1024.0)).roundToInt().coerceAtLeast(1)
        }

        fun formatGbPerHour(mbPerHour: Int): String {
            return if (mbPerHour >= 1000) {
                String.format(java.util.Locale.US, "~%.1f GB/h", mbPerHour / 1024.0)
            } else {
                "~$mbPerHour MB/h"
            }
        }
    }
}

enum class RecordingDurationLimit(
    val minutes: Int,
    val label: String,
    val shortLabel: String
) {
    MIN_15(15, "15 minutos", "15 min"),
    MIN_30(30, "30 minutos", "30 min"),
    HOUR_1(60, "1 hora (Recomendado)", "1h"),
    HOURS_2(120, "2 horas", "2h"),
    UNLIMITED(0, "Sem limite de tempo", "Livre");

    companion object {
        fun fromMinutes(minutes: Int): RecordingDurationLimit =
            entries.firstOrNull { it.minutes == minutes } ?: HOUR_1
    }
}

enum class RecordingSizeLimit(
    val maxMb: Int,
    val label: String,
    val shortLabel: String
) {
    MB_500(500, "500 MB", "500 MB"),
    GB_1(1024, "1 GB", "1 GB"),
    GB_2(2048, "2 GB (Recomendado)", "2 GB"),
    GB_4(4096, "4 GB", "4 GB"),
    UNLIMITED(0, "Sem limite de espaço", "Livre");

    companion object {
        fun fromMb(mb: Int): RecordingSizeLimit =
            entries.firstOrNull { it.maxMb == mb } ?: GB_2
    }
}

enum class LimitActionMode(
    val id: String,
    val label: String,
    val description: String
) {
    STOP_AND_SAVE(
        id = "stop",
        label = "Parar e salvar",
        description = "Encerra com segurança ao atingir o limite de tempo ou espaço."
    ),
    ROTATE_OLDEST(
        id = "rotate",
        label = "Rotacionar (apagar mais antigo)",
        description = "Mantém um loop de gravações recentes dentro do limite (estilo memória)."
    );

    companion object {
        fun fromId(id: String): LimitActionMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: STOP_AND_SAVE
    }
}

enum class StorageLocationMode(
    val id: String,
    val label: String,
    val shortLabel: String
) {
    INTERNAL("internal", "Armazenamento interno", "Interno"),
    SD_CARD("sd_card", "Cartão SD (externo)", "Cartão SD");

    companion object {
        fun fromId(id: String): StorageLocationMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: INTERNAL
    }
}

/**
 * Recording engine selector.
 * COMPAT_MEDIA_RECORDER uses Android's native Stagefright MediaRecorder (most reliable
 * video+audio MP4 screen recording across Samsung/Xiaomi/Motorola devices).
 * ADVANCED_MEDIACODEC enables Dual isolated audio, hot AudioRecord restart, and 7 speed presets.
 */
enum class VideoEngineMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    COMPAT_MEDIA_RECORDER(
        id = "compat_mediarecorder",
        label = "Compatível — Tela Garantida (Recomendado)",
        shortLabel = "Compatível",
        description = "Usa o MediaRecorder nativo do Android (H.264/MP4 + AUTO_MIRROR). Ideal para garantir vídeo real em qualquer celular."
    ),
    ADVANCED_MEDIACODEC(
        id = "advanced_mediacodec",
        label = "Avançado — Dual Áudio / Anti-Bug",
        shortLabel = "Avançado",
        description = "Usa MediaCodec + MediaMuxer com áudio interno/dual isolado, reinício em 1 toque e 7 presets de velocidade."
    );

    companion object {
        fun fromId(id: String): VideoEngineMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: COMPAT_MEDIA_RECORDER
    }
}
