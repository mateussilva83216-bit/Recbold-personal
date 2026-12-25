package com.recbolt.screenrecorder.util

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import kotlin.math.roundToInt

data class RealDisplayInfo(
    val width: Int,
    val height: Int,
    val densityDpi: Int
)

object DisplayUtils {

    private val STANDARD_FPS_OPTIONS = listOf(120, 90, 60, 30, 24)

    fun getSupportedFrameRates(context: Context): List<Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            val supportedRefreshRates = display?.supportedModes
                ?.map { it.refreshRate.roundToInt() }
                ?.toSet()
                .orEmpty()
            STANDARD_FPS_OPTIONS.filter { it in supportedRefreshRates }.sortedDescending()
                .ifEmpty { listOf(60, 30, 24) }
        } else {
            listOf(60, 30, 24)
        }
    }

    /**
     * Reads the device's real physical screen resolution safely from both Activity
     * and Service contexts (fixes WindowMetricsCalculator returning stale/0 values in Services).
     */
    fun getRealDisplayInfo(context: Context): RealDisplayInfo {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densityDpi = context.resources.displayMetrics.densityDpi.coerceAtLeast(160)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                val realMetrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                display.getRealMetrics(realMetrics)
                if (realMetrics.widthPixels > 0 && realMetrics.heightPixels > 0) {
                    return RealDisplayInfo(realMetrics.widthPixels, realMetrics.heightPixels, realMetrics.densityDpi)
                }
            }
            val bounds = windowManager.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return RealDisplayInfo(bounds.width(), bounds.height(), densityDpi)
            }
        }

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
            return RealDisplayInfo(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }

        val fallback = context.resources.displayMetrics
        return RealDisplayInfo(
            width = fallback.widthPixels.coerceAtLeast(720),
            height = fallback.heightPixels.coerceAtLeast(1280),
            densityDpi = densityDpi
        )
    }

    /**
     * Computes target capture dimensions preserving the phone's true aspect ratio
     * for "native" and aligning safely to even / codec-friendly multiples.
     */
    fun computeRecordingDimensions(
        resolution: String,
        orientation: String,
        nativeWidth: Int,
        nativeHeight: Int
    ): Pair<Int, Int> {
        val safeNativeW = nativeWidth.coerceAtLeast(2)
        val safeNativeH = nativeHeight.coerceAtLeast(2)
        val isNativePortrait = safeNativeH >= safeNativeW

        var (w, h) = when (resolution) {
            "1080p" -> scaleToShortSide(safeNativeW, safeNativeH, 1080)
            "720p" -> scaleToShortSide(safeNativeW, safeNativeH, 720)
            "480p" -> scaleToShortSide(safeNativeW, safeNativeH, 480)
            else -> safeNativeW to safeNativeH // "native"
        }

        when (orientation) {
            "Portrait" -> if (w > h) { val t = w; w = h; h = t }
            "Landscape" -> if (h > w) { val t = w; w = h; h = t }
            else -> { // Auto follows current native display orientation
                if (isNativePortrait && w > h) { val t = w; w = h; h = t }
                if (!isNativePortrait && h > w) { val t = w; w = h; h = t }
            }
        }

        // Align to multiples of 2 (and CodecUtils refines to hardware encoder alignment).
        return (w / 2 * 2).coerceAtLeast(2) to (h / 2 * 2).coerceAtLeast(2)
    }

    private fun scaleToShortSide(nativeW: Int, nativeH: Int, targetShortSide: Int): Pair<Int, Int> {
        val shortSide = minOf(nativeW, nativeH).toFloat()
        if (shortSide <= targetShortSide) return nativeW to nativeH
        val scale = targetShortSide / shortSide
        return (nativeW * scale).roundToInt() to (nativeH * scale).roundToInt()
    }
}