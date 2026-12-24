package com.recbolt.screenrecorder.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Checking : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val remoteVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseNotes: String,
        val downloadUrl: String
    ) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Checks a configurable GitHub Releases API endpoint or simple JSON manifest:
 * - GitHub Releases API: { "tag_name": "v0.0.0.02", "body": "...", "html_url": "..." }
 * - Custom JSON:         { "version": "0.0.0.02", "notes": "...", "url": "..." }
 */
object UpdateChecker {

    suspend fun checkForUpdate(
        endpointUrl: String,
        currentVersion: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val urlString = endpointUrl.trim()
        if (urlString.isEmpty() || (!urlString.startsWith("https://") && !urlString.startsWith("http://"))) {
            return@withContext UpdateCheckResult.Error("URL de atualização inválida. Use http:// ou https://.")
        }

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json, application/json")
                setRequestProperty("User-Agent", "RecBolt-Personal/$currentVersion")
            }

            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.UpToDate(
                    currentVersion = currentVersion,
                    remoteVersion = "$currentVersion (nenhuma release publicada)"
                )
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("Servidor retornou HTTP $code.")
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)

            val remoteVersionRaw = when {
                json.has("tag_name") -> json.optString("tag_name")
                json.has("version") -> json.optString("version")
                json.has("latest_version") -> json.optString("latest_version")
                else -> ""
            }.trim()

            if (remoteVersionRaw.isEmpty()) {
                return@withContext UpdateCheckResult.Error("Resposta JSON sem campo tag_name/version.")
            }

            val notes = when {
                json.has("body") -> json.optString("body")
                json.has("notes") -> json.optString("notes")
                else -> ""
            }.trim().ifEmpty { "Sem notas de versão informadas." }

            val downloadUrl = when {
                json.has("html_url") -> json.optString("html_url")
                json.has("download_url") -> json.optString("download_url")
                json.has("url") -> json.optString("url")
                else -> urlString
            }.trim()

            if (compareVersions(remoteVersionRaw, currentVersion) > 0) {
                UpdateCheckResult.UpdateAvailable(
                    currentVersion = currentVersion,
                    latestVersion = remoteVersionRaw,
                    releaseNotes = notes,
                    downloadUrl = downloadUrl
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = currentVersion,
                    remoteVersion = remoteVersionRaw
                )
            }
        } catch (_: IOException) {
            UpdateCheckResult.Error("Sem conexão ou timeout ao consultar o endpoint de updates.")
        } catch (e: Exception) {
            UpdateCheckResult.Error("Erro ao verificar atualização: ${e.message ?: "desconhecido"}")
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Compares dotted version strings including 4-part personal tags like "0.0.0.01" vs "v0.0.0.02".
     * Returns > 0 if [remote] is newer than [local], 0 if equal, < 0 if older.
     */
    fun compareVersions(remote: String, local: String): Int {
        val rParts = parseVersionParts(remote)
        val lParts = parseVersionParts(local)
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r.compareTo(l)
        }
        return 0
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        return cleaned.split('.', '-', '_')
            .mapNotNull { token -> token.takeWhile { it.isDigit() }.toIntOrNull() }
    }
}
