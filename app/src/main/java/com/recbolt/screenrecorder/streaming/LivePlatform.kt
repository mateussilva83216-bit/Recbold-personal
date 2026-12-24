package com.recbolt.screenrecorder.streaming

enum class LivePlatform(
    val id: String,
    val displayName: String,
    val defaultServerUrl: String,
    val protocolHint: String,
    val streamKeyHint: String
) {
    TWITCH(
        id = "twitch",
        displayName = "Twitch",
        defaultServerUrl = "rtmp://live.twitch.tv/app",
        protocolHint = "RTMP",
        streamKeyHint = "live_xxxx_xxxx..."
    ),
    YOUTUBE(
        id = "youtube",
        displayName = "YouTube",
        defaultServerUrl = "rtmp://a.rtmp.youtube.com/live2",
        protocolHint = "RTMP / RTMPS",
        streamKeyHint = "xxxx-xxxx-xxxx-xxxx-xxxx"
    ),
    FACEBOOK(
        id = "facebook",
        displayName = "Facebook",
        defaultServerUrl = "rtmps://live-api-s.facebook.com:443/rtmp/",
        protocolHint = "RTMPS",
        streamKeyHint = "FB-xxxx-xxxx..."
    ),
    KICK(
        id = "kick",
        displayName = "Kick",
        defaultServerUrl = "rtmps://fa723fc1b171.global-contribute.live-video.net/app/",
        protocolHint = "RTMPS",
        streamKeyHint = "sk_us-west-2_xxxx..."
    ),
    CUSTOM(
        id = "custom",
        displayName = "Personalizada",
        defaultServerUrl = "",
        protocolHint = "RTMP / RTMPS / SRT",
        streamKeyHint = "Chave ou passphrase (opcional em SRT)"
    );

    companion object {
        fun fromId(id: String): LivePlatform =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TWITCH
    }
}

enum class StreamProtocol(val label: String) {
    RTMP("RTMP"),
    RTMPS("RTMPS"),
    SRT("SRT"),
    UNSUPPORTED("Inválido");

    companion object {
        fun detect(url: String): StreamProtocol {
            val normalized = url.trim().lowercase()
            return when {
                normalized.startsWith("rtmps://") -> RTMPS
                normalized.startsWith("rtmp://") -> RTMP
                normalized.startsWith("srt://") -> SRT
                else -> UNSUPPORTED
            }
        }
    }
}

data class StreamEndpointValidation(
    val isValid: Boolean,
    val protocol: StreamProtocol,
    val message: String
)

object StreamUrlValidator {
    fun validate(serverUrl: String, streamKey: String): StreamEndpointValidation {
        val trimmedUrl = serverUrl.trim()
        if (trimmedUrl.isEmpty()) {
            return StreamEndpointValidation(false, StreamProtocol.UNSUPPORTED, "Informe a URL do servidor.")
        }
        val protocol = StreamProtocol.detect(trimmedUrl)
        if (protocol == StreamProtocol.UNSUPPORTED) {
            return StreamEndpointValidation(
                false,
                protocol,
                "Use uma URL começando com rtmp://, rtmps:// ou srt://."
            )
        }
        if (protocol != StreamProtocol.SRT && streamKey.isBlank()) {
            return StreamEndpointValidation(
                false,
                protocol,
                "Stream Key obrigatória para $protocol."
            )
        }
        return StreamEndpointValidation(true, protocol, "Endpoint $protocol válido e pronto.")
    }
}
