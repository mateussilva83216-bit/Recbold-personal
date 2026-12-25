package com.recbolt.screenrecorder.data.model

import android.net.Uri

data class VideoFile(
    val uri: Uri,
    val name: String,
    val duration: Long, // in milliseconds
    val size: Long, // in bytes
    val dateAdded: Long, // in seconds since epoch
    val width: Int = 0,
    val height: Int = 0
) {
    val hasVideoTrack: Boolean
        get() = width > 0 && height > 0
}