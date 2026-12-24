// File: app/src/main/java/com/recbolt/screenrecorder/util/Constants.kt

package com.recbolt.screenrecorder.util

object Constants {
    // Service Actions
    const val ACTION_START_RECORDING = "ACTION_START_RECORDING"
    const val ACTION_STOP_RECORDING = "ACTION_STOP_RECORDING"
    const val ACTION_PAUSE_RECORDING = "ACTION_PAUSE_RECORDING"
    const val ACTION_RESUME_RECORDING = "ACTION_RESUME_RECORDING"
    const val ACTION_TOGGLE_BUBBLE_CONTROLS = "ACTION_TOGGLE_BUBBLE_CONTROLS"

    // Quick Audio Recovery Actions (anti-bug de mod/2 microfones)
    const val ACTION_RESTART_AUDIO = "ACTION_RESTART_AUDIO"
    const val ACTION_CYCLE_AUDIO_SOURCE = "ACTION_CYCLE_AUDIO_SOURCE"
    const val ACTION_TOGGLE_AUDIO_CHANNELS = "ACTION_TOGGLE_AUDIO_CHANNELS"
    const val ACTION_TOGGLE_SAMPLE_RATE = "ACTION_TOGGLE_SAMPLE_RATE"

    // Service Data
    const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
    const val EXTRA_RESULT_DATA = "EXTRA_RESULT_DATA"

    // Notification
    const val NOTIFICATION_CHANNEL_ID = "RecBolt_Recording_Channel"
    const val NOTIFICATION_CHANNEL_NAME = "RecBolt Screen Recording"
    const val NOTIFICATION_ID = 101
    const val EXTRA_ACTION_START_RECORDING_FROM_TILE = "ACTION_START_FROM_TILE"

    // Personal Updates endpoint (configurable in Settings -> Updates)
    const val DEFAULT_UPDATE_ENDPOINT_URL =
        "https://api.github.com/repos/vanshtyagi001/RecBolt-Screen-Recorder-Android/releases/latest"
}