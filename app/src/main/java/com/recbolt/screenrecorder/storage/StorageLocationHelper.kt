package com.recbolt.screenrecorder.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class OutputVideoTarget(
    val uri: Uri,
    val displayName: String,
    val isMediaStore: Boolean,
    val usedFallbackToInternal: Boolean,
    val storageLabel: String
)

object StorageLocationHelper {

    fun hasRemovableSdCard(context: Context): Boolean {
        val dirs = context.getExternalFilesDirs(null)
        return dirs.size > 1 && dirs.drop(1).any { it != null && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
    }

    fun getFreeSpaceMbInternal(): Long {
        return runCatching {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        }.getOrDefault(-1L)
    }

    fun getFreeSpaceLabel(context: Context, mode: StorageLocationMode, sdTreeUri: String): String {
        return if (mode == StorageLocationMode.SD_CARD && sdTreeUri.isNotBlank()) {
            val sdDir = context.getExternalFilesDirs(null).drop(1).firstOrNull {
                it != null && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
            }
            if (sdDir != null) {
                val freeMb = runCatching {
                    val stat = StatFs(sdDir.absolutePath)
                    (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
                }.getOrDefault(-1L)
                if (freeMb >= 0) "Cartão SD (${formatMb(freeMb)} livres)" else "Cartão SD configurado"
            } else {
                "Cartão SD selecionado (SAF)"
            }
        } else {
            val freeMb = getFreeSpaceMbInternal()
            if (freeMb >= 0) "Interno (${formatMb(freeMb)} livres)" else "Armazenamento interno"
        }
    }

    fun createOutputVideo(
        context: Context,
        preferredMode: StorageLocationMode,
        sdCardTreeUri: String
    ): OutputVideoTarget? {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val fileName = "RecBolt_$timestamp.mp4"

        if (preferredMode == StorageLocationMode.SD_CARD && sdCardTreeUri.isNotBlank()) {
            val safUri = createSafVideoFile(context, sdCardTreeUri, fileName)
            if (safUri != null) {
                AudioDiagnostics.log("STORAGE", "Salvando no Cartão SD (SAF): $fileName")
                return OutputVideoTarget(
                    uri = safUri,
                    displayName = fileName,
                    isMediaStore = false,
                    usedFallbackToInternal = false,
                    storageLabel = "Cartão SD"
                )
            } else {
                AudioDiagnostics.log(
                    "STORAGE",
                    "Cartão SD indisponível ou sem permissão; fallback automático para Armazenamento Interno"
                )
            }
        }

        val mediaUri = createMediaStoreVideoFile(context, fileName) ?: return null
        return OutputVideoTarget(
            uri = mediaUri,
            displayName = fileName,
            isMediaStore = true,
            usedFallbackToInternal = preferredMode == StorageLocationMode.SD_CARD,
            storageLabel = "Interno"
        )
    }

    fun getFallbackAudioDir(context: Context, preferredMode: StorageLocationMode): File {
        if (preferredMode == StorageLocationMode.SD_CARD) {
            val sdDir = context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC)
                .drop(1)
                .firstOrNull { it != null && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
            if (sdDir != null) {
                return File(sdDir, "RecBoltFallback").apply { mkdirs() }
            }
        }
        return File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, "RecBoltFallback")
            .apply { mkdirs() }
    }

    /**
     * Deletes oldest RecBolt recordings from MediaStore when rotation mode exceeds [maxTotalMb].
     */
    fun rotateOldRecordingsIfNeeded(context: Context, maxTotalMb: Int, keepUri: Uri?) {
        if (maxTotalMb <= 0) return
        val maxBytes = maxTotalMb.toLong() * 1024L * 1024L
        val cr = context.contentResolver

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DISPLAY_NAME
        )
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Video.Media.RELATIVE_PATH} = ?"
        } else {
            "${MediaStore.Video.Media.DATA} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("${Environment.DIRECTORY_MOVIES}/RecBolt/")
        } else {
            arrayOf("%Movies/RecBolt%")
        }

        val items = mutableListOf<Triple<Uri, Long, String>>()
        var totalBytes = 0L
        runCatching {
            cr.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idCol))
                    val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val name = cursor.getString(nameCol) ?: "video.mp4"
                    totalBytes += size
                    items.add(Triple(uri, size, name))
                }
            }
        }

        for ((uri, size, name) in items) {
            if (totalBytes <= maxBytes) break
            if (keepUri != null && uri == keepUri) continue
            val deleted = runCatching { cr.delete(uri, null, null) }.getOrDefault(0)
            if (deleted > 0) {
                totalBytes -= size
                AudioDiagnostics.log("ROTATE", "Rotação removeu gravação antiga: $name")
            }
        }
    }

    private fun createSafVideoFile(context: Context, treeUriString: String, fileName: String): Uri? {
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            DocumentsContract.createDocument(context.contentResolver, parentUri, "video/mp4", fileName)
        }.getOrNull()
    }

    private fun createMediaStoreVideoFile(context: Context, fileName: String): Uri? {
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/RecBolt")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        return runCatching {
            context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
        }.getOrNull()
    }

    fun formatMb(mb: Long): String {
        return if (mb >= 1024) {
            String.format(Locale.US, "%.1f GB", mb / 1024.0)
        } else {
            "$mb MB"
        }
    }
}
