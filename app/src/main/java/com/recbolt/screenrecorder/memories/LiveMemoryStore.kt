package com.recbolt.screenrecorder.memories

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class LiveMemory(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val platform: String,
    val note: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val recordingTimestampMillis: Long? = null,
    val linkedVideoUri: String? = null
) {
    val isLinkedToVideo: Boolean
        get() = !linkedVideoUri.isNullOrBlank() || recordingTimestampMillis != null

    fun formattedDate(): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(createdAtMillis))

    fun formattedRecordingOffset(): String? {
        val ms = recordingTimestampMillis ?: return null
        val totalSec = ms / 1000
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    fun toShareText(): String = buildString {
        appendLine("Memória RecBolt: $title")
        appendLine("Plataforma: $platform")
        appendLine("Data: ${formattedDate()}")
        formattedRecordingOffset()?.let { appendLine("Marcação no vídeo: $it") }
        if (note.isNotBlank()) appendLine("Nota: $note")
    }
}

object LiveMemoryJsonCodec {
    fun encode(memories: List<LiveMemory>): String {
        val sb = StringBuilder("[")
        memories.forEachIndexed { idx, m ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":\"").append(escape(m.id)).append("\",")
            sb.append("\"title\":\"").append(escape(m.title)).append("\",")
            sb.append("\"platform\":\"").append(escape(m.platform)).append("\",")
            sb.append("\"note\":\"").append(escape(m.note)).append("\",")
            sb.append("\"createdAtMillis\":").append(m.createdAtMillis)
            if (m.recordingTimestampMillis != null) {
                sb.append(",\"recordingTimestampMillis\":").append(m.recordingTimestampMillis)
            }
            if (!m.linkedVideoUri.isNullOrBlank()) {
                sb.append(",\"linkedVideoUri\":\"").append(escape(m.linkedVideoUri)).append("\"")
            }
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    fun decode(raw: String): List<LiveMemory> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith('[')) return emptyList()
        return runCatching {
            val objects = splitTopLevelObjects(trimmed)
            objects.mapNotNull { objStr ->
                val map = parseFlatJsonObject(objStr)
                if (map.isEmpty()) return@mapNotNull null
                LiveMemory(
                    id = map["id"]?.ifBlank { null } ?: UUID.randomUUID().toString(),
                    title = map["title"] ?: "Momento da Live",
                    platform = map["platform"] ?: "Live",
                    note = map["note"] ?: "",
                    createdAtMillis = map["createdAtMillis"]?.toLongOrNull() ?: System.currentTimeMillis(),
                    recordingTimestampMillis = map["recordingTimestampMillis"]?.toLongOrNull(),
                    linkedVideoUri = map["linkedVideoUri"]?.ifBlank { null }
                )
            }
        }.getOrElse { emptyList() }
    }

    private fun escape(value: String): String = buildString(value.length) {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun unescape(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    '"' -> append('"')
                    '\\' -> append('\\')
                    else -> append(next)
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    private fun splitTopLevelObjects(arrayJson: String): List<String> {
        val result = mutableListOf<String>()
        var inQuotes = false
        var escaped = false
        var depth = 0
        var start = -1

        for (i in arrayJson.indices) {
            val c = arrayJson[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inQuotes) {
                escaped = true
                continue
            }
            if (c == '"') {
                inQuotes = !inQuotes
                continue
            }
            if (!inQuotes) {
                if (c == '{') {
                    if (depth == 0) start = i
                    depth++
                } else if (c == '}') {
                    depth--
                    if (depth == 0 && start >= 0) {
                        result.add(arrayJson.substring(start, i + 1))
                        start = -1
                    }
                }
            }
        }
        return result
    }

    private fun parseFlatJsonObject(obj: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        var i = 0
        val len = obj.length

        fun skipWsAndComma() {
            while (i < len && (obj[i].isWhitespace() || obj[i] == ',' || obj[i] == '{' || obj[i] == '}')) i++
        }

        fun readQuoted(): String? {
            if (i >= len || obj[i] != '"') return null
            i++
            val sb = StringBuilder()
            var escaped = false
            while (i < len) {
                val c = obj[i]
                if (escaped) {
                    sb.append('\\').append(c)
                    escaped = false
                    i++
                    continue
                }
                if (c == '\\') {
                    escaped = true
                    i++
                    continue
                }
                if (c == '"') {
                    i++
                    return unescape(sb.toString())
                }
                sb.append(c)
                i++
            }
            return null
        }

        while (i < len) {
            skipWsAndComma()
            if (i >= len || obj[i] == '}') break
            val key = readQuoted() ?: break
            while (i < len && (obj[i].isWhitespace() || obj[i] == ':')) i++
            if (i >= len) break
            val value = if (obj[i] == '"') {
                readQuoted() ?: ""
            } else {
                val start = i
                while (i < len && obj[i] != ',' && obj[i] != '}') i++
                obj.substring(start, i).trim()
            }
            map[key] = value
        }
        return map
    }
}

/**
 * Persistent local store for Live Memories (works even when screen recording is NOT active).
 * Stores a compact JSON file inside app filesDir — zero database overhead, very light on battery & RAM.
 */
object LiveMemoryStore {
    private const val FILE_NAME = "recbolt_live_memories.json"
    private val _memories = MutableStateFlow<List<LiveMemory>>(emptyList())
    val memories = _memories.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            val content = runCatching { if (file.exists()) file.readText() else "" }.getOrDefault("")
            _memories.value = LiveMemoryJsonCodec.decode(content).sortedByDescending { it.createdAtMillis }
            loaded = true
        }
    }

    fun addMemory(
        context: Context,
        title: String,
        platform: String,
        note: String = "",
        recordingTimestampMillis: Long? = null,
        linkedVideoUri: String? = null
    ): LiveMemory {
        ensureLoaded(context)
        val cleanTitle = title.trim().ifBlank {
            val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            if (recordingTimestampMillis != null) "Momento em vídeo ($time)" else "Memória da Live ($time)"
        }
        val entry = LiveMemory(
            title = cleanTitle,
            platform = platform.ifBlank { "Live" },
            note = note.trim(),
            createdAtMillis = System.currentTimeMillis(),
            recordingTimestampMillis = recordingTimestampMillis,
            linkedVideoUri = linkedVideoUri
        )
        val updated = listOf(entry) + _memories.value
        persist(context, updated)
        return entry
    }

    fun renameMemory(context: Context, id: String, newTitle: String, newNote: String? = null) {
        ensureLoaded(context)
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return
        val updated = _memories.value.map { m ->
            if (m.id == id) m.copy(title = cleanTitle, note = newNote?.trim() ?: m.note) else m
        }
        persist(context, updated)
    }

    fun deleteMemory(context: Context, id: String) {
        ensureLoaded(context)
        val updated = _memories.value.filterNot { it.id == id }
        persist(context, updated)
    }

    @Synchronized
    private fun persist(context: Context, list: List<LiveMemory>) {
        _memories.value = list
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(LiveMemoryJsonCodec.encode(list))
        }
    }
}
