package com.recbolt.screenrecorder.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.util.RecordingState

/**
 * Draft configurable AccessibilityService for Call/Game mode testing.
 *
 * Scope is intentionally minimal and privacy-safe (canRetrieveWindowContent=false):
 * it only logs foreground app/window switches and audio mode transitions while
 * recording is active so you can diagnose when a game/mod (e.g. Brasil Roleplay)
 * opens a voice/call route.
 */
class RecBoltAccessibilityService : AccessibilityService() {

    private var lastAudioMode: Int = AudioManager.MODE_NORMAL
    private var lastPackage: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        AudioDiagnostics.setAccessibilityConnected(true)
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
            lastAudioMode = audioManager.mode
            AudioDiagnostics.log("A11Y", "AudioManager mode inicial: ${audioModeLabel(lastAudioMode)}")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != lastPackage) {
            lastPackage = pkg
            AudioDiagnostics.setForegroundPackage(pkg)
            if (RecordingState.isRecording.value) {
                AudioDiagnostics.log("WINDOW", "App em foco: $pkg")
            }
        }

        if (RecordingState.isRecording.value) {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null && audioManager.mode != lastAudioMode) {
                val previous = audioModeLabel(lastAudioMode)
                val current = audioModeLabel(audioManager.mode)
                lastAudioMode = audioManager.mode
                AudioDiagnostics.log("ROUTE", "AudioMode mudou: $previous -> $current (pkg=$pkg)")
                Log.d(TAG, "AudioMode mudou: $previous -> $current (pkg=$pkg)")
            }
        }
    }

    override fun onInterrupt() {
        AudioDiagnostics.log("A11Y", "Serviço de acessibilidade interrompido pelo sistema")
    }

    override fun onDestroy() {
        super.onDestroy()
        AudioDiagnostics.setAccessibilityConnected(false)
    }

    companion object {
        private const val TAG = "RecBoltA11y"

        fun isEnabledInSettings(context: Context): Boolean {
            val expectedComponent = ComponentName(context, RecBoltAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val componentNameString = splitter.next()
                val enabledComponent = ComponentName.unflattenFromString(componentNameString)
                if (enabledComponent != null && enabledComponent == expectedComponent) {
                    return true
                }
            }
            return false
        }

        fun audioModeLabel(mode: Int): String = when (mode) {
            AudioManager.MODE_NORMAL -> "NORMAL"
            AudioManager.MODE_RINGTONE -> "RINGTONE"
            AudioManager.MODE_IN_CALL -> "IN_CALL"
            AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION (VoIP/Call)"
            AudioManager.MODE_CALL_SCREENING -> "CALL_SCREENING"
            else -> "MODE_$mode"
        }
    }
}
