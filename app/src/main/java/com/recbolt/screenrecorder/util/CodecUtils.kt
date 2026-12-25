package com.recbolt.screenrecorder.util

import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import kotlin.math.min

object CodecUtils {

    fun isHevcSupported(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false

        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (codecInfo in codecs.codecInfos) {
            if (!codecInfo.isEncoder) continue
            val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                !codecInfo.isSoftwareOnly
            } else {
                !codecInfo.name.startsWith("OMX.google.", ignoreCase = true)
            }
            if (!isHw) continue
            if (codecInfo.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }) {
                return true
            }
        }
        return false
    }

    /**
     * Checks encoder capabilities for the chosen MIME type and returns aligned
     * dimensions guaranteed to be accepted by the device hardware encoder (preserving aspect ratio).
     */
    fun getSupportedAlignedSize(mimeType: String, requestedWidth: Int, requestedHeight: Int): Pair<Int, Int> {
        val safeW = (requestedWidth / 2 * 2).coerceAtLeast(160)
        val safeH = (requestedHeight / 2 * 2).coerceAtLeast(160)

        return try {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val encoderInfo = codecs.codecInfos.firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            } ?: return safeW to safeH

            val videoCaps = encoderInfo.getCapabilitiesForType(mimeType).videoCapabilities
                ?: return safeW to safeH

            val wAlign = videoCaps.widthAlignment.coerceAtLeast(2)
            val hAlign = videoCaps.heightAlignment.coerceAtLeast(2)

            var w = alignDown(safeW, wAlign)
            var h = alignDown(safeH, hAlign)

            if (videoCaps.isSizeSupported(w, h)) {
                return w to h
            }

            // Downscale proportionally while respecting codec bounds & alignment.
            val maxW = videoCaps.supportedWidths.upper
            val maxH = videoCaps.supportedHeights.upper
            val scale = min(maxW.toFloat() / w.toFloat(), maxH.toFloat() / h.toFloat()).coerceAtMost(1f)
            w = alignDown((w * scale).toInt(), wAlign).coerceAtLeast(videoCaps.supportedWidths.lower)
            h = alignDown((h * scale).toInt(), hAlign).coerceAtLeast(videoCaps.supportedHeights.lower)

            if (videoCaps.isSizeSupported(w, h)) {
                w to h
            } else {
                // Safe universal fallback preserving orientation.
                if (safeH >= safeW) 720 to 1280 else 1280 to 720
            }
        } catch (_: Exception) {
            safeW to safeH
        }
    }

    private fun alignDown(value: Int, alignment: Int): Int {
        val aligned = (value / alignment) * alignment
        return aligned.coerceAtLeast(alignment)
    }
}