package com.recbolt.screenrecorder.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.window.layout.WindowMetricsCalculator
import com.recbolt.screenrecorder.MainActivity
import com.recbolt.screenrecorder.R
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.util.Constants
import com.recbolt.screenrecorder.util.RecordingState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Main foreground recording service.
 * Note: fixed upstream file swap where SettingsScreen.kt and RecordingService.kt
 * had swapped contents.
 */
class RecordingService : LifecycleService() {

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private var mediaProjection: MediaProjection? = null
    private var screenDensity: Int = 0
    private var displayWidth: Int = 0
    private var displayHeight: Int = 0
    private var videoUri: Uri? = null
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var currentSettings: SettingsData
    private lateinit var floatingBubbleManager: FloatingBubbleManager

    private var timerJob: Job? = null
    private var recordingEngine: RecordingEngine? = null
    private var legacyMediaRecorder: MediaRecorder? = null
    private var audioRecordingCallback: AudioManager.AudioRecordingCallback? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val label = when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> "GAIN"
            AudioManager.AUDIOFOCUS_LOSS -> "LOSS (outro app assumiu)"
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> "LOSS_TRANSIENT (chamada/mod)"
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> "LOSS_CAN_DUCK"
            else -> "CODE_$focusChange"
        }
        AudioDiagnostics.setAudioFocusState(label)
    }

    override fun onCreate() {
        super.onCreate()
        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        settingsRepository = SettingsRepository(this)
        floatingBubbleManager = FloatingBubbleManager(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            Constants.ACTION_START_RECORDING -> {
                val resultCode = intent.getIntExtra(Constants.EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Constants.EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Constants.EXTRA_RESULT_DATA)
                }

                if (resultCode == Activity.RESULT_OK && data != null) {
                    lifecycleScope.launch {
                        currentSettings = settingsRepository.settingsFlow.first()
                        startForegroundCompat()
                        startRecording(resultCode, data)
                    }
                }
            }
            Constants.ACTION_STOP_RECORDING -> stopRecording()
            Constants.ACTION_PAUSE_RECORDING -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) pauseRecording()
            Constants.ACTION_RESUME_RECORDING -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) resumeRecording()
            Constants.ACTION_RESTART_AUDIO -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    recordingEngine?.restartAudioCapture("Botão rápido (1 toque)")
                    updateNotification()
                }
            }
            Constants.ACTION_CYCLE_AUDIO_SOURCE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.cycleMicAudioSource()
                    if (next != null) {
                        lifecycleScope.launch { settingsRepository.updateMicAudioSource(next.id) }
                    }
                    updateNotification()
                }
            }
            Constants.ACTION_TOGGLE_AUDIO_CHANNELS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.toggleChannelCount()
                    if (next != null) {
                        lifecycleScope.launch { settingsRepository.updateAudioChannelCount(next) }
                    }
                    updateNotification()
                }
            }
            Constants.ACTION_TOGGLE_SAMPLE_RATE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.toggleSampleRate()
                    if (next != null) {
                        lifecycleScope.launch { settingsRepository.updateAudioSampleRate(next) }
                    }
                    updateNotification()
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val notification = createNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var serviceType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            val hasRecordPermission = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val wantsAudio = currentSettings.audioSource != AudioCaptureDefaults.SOURCE_MUTED
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasRecordPermission && wantsAudio) {
                serviceType = serviceType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(Constants.NOTIFICATION_ID, notification, serviceType)
        } else {
            startForeground(Constants.NOTIFICATION_ID, notification)
        }
    }

    private fun startRecording(resultCode: Int, data: Intent) {
        if (RecordingState.isRecording.value) return

        val metrics = WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(this)
        val nativeWidth = metrics.bounds.width()
        val nativeHeight = metrics.bounds.height()
        screenDensity = resources.displayMetrics.densityDpi

        val dimensions = getDimensions(currentSettings.resolution, nativeWidth, nativeHeight)
        displayWidth = dimensions.first
        displayHeight = dimensions.second

        mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (RecordingState.isRecording.value) {
                    AudioDiagnostics.log("PROJECTION", "MediaProjection encerrada pelo sistema")
                    stopRecording()
                }
            }
        }, null)

        videoUri = createVideoFile()
        if (videoUri == null) {
            stopRecording()
            return
        }

        if (currentSettings.callGameModeEnabled) {
            registerCallGameMonitors()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fallbackDir = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir, "RecBoltFallback")
            recordingEngine = RecordingEngine(
                scope = lifecycleScope,
                contentResolver = contentResolver,
                mediaProjection = mediaProjection!!,
                settings = currentSettings,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                displayDensity = screenDensity,
                fallbackOutputDir = fallbackDir
            )
            try {
                recordingEngine?.prepare(videoUri!!)
                recordingEngine?.start()
            } catch (e: Exception) {
                AudioDiagnostics.log("ERROR", "Falha ao iniciar RecordingEngine: ${e.message}")
                e.printStackTrace()
                stopRecording()
                return
            }
        } else {
            try {
                setupLegacyMediaRecorder()
            } catch (e: Exception) {
                AudioDiagnostics.log("ERROR", "Falha ao iniciar MediaRecorder legado: ${e.message}")
                e.printStackTrace()
                stopRecording()
                return
            }
        }

        RecordingState.onStart()
        startTimer()

        if (currentSettings.isBubbleEnabled && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
            floatingBubbleManager.show()
        }
    }

    private fun registerCallGameMonitors() {
        AudioDiagnostics.log(
            "CALL_GAME",
            "Modo Call/Jogo ativo | mode=${RecBoltAccessibilityService.audioModeLabel(audioManager.mode)} | a11y=${AudioDiagnostics.state.value.accessibilityConnected}"
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    super.onRecordingConfigChanged(configs)
                    AudioDiagnostics.log(
                        "AUDIO_CFG",
                        "RecordingConfigs ativos=${configs.size} | mode=${RecBoltAccessibilityService.audioModeLabel(audioManager.mode)}"
                    )
                }
            }
            audioRecordingCallback = callback
            audioManager.registerAudioRecordingCallback(callback, null)
        }

        @Suppress("DEPRECATION")
        audioManager.requestAudioFocus(
            audioFocusListener,
            AudioManager.STREAM_MUSIC,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
        )
    }

    private fun unregisterCallGameMonitors() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            audioRecordingCallback?.let {
                try { audioManager.unregisterAudioRecordingCallback(it) } catch (_: Exception) {}
            }
            audioRecordingCallback = null
        }
        try {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        } catch (_: Exception) {}
    }

    private fun stopRecording() {
        if (!RecordingState.isRecording.value && mediaProjection == null) return
        RecordingState.onStop()
        stopTimer()
        floatingBubbleManager.hide()
        unregisterCallGameMonitors()

        recordingEngine?.stop()
        recordingEngine = null

        try {
            legacyMediaRecorder?.stop()
            legacyMediaRecorder?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        legacyMediaRecorder = null

        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null

        videoUri?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                try { contentResolver.update(it, contentValues, null, null) } catch (_: Exception) {}
            }
        }
        videoUri = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    @RequiresApi(Build.VERSION_CODES.N)
    fun pauseRecording() {
        AudioDiagnostics.log("SESSION", "Pausa ainda pendente no MediaMuxer; use Reiniciar Áudio para glitches")
    }

    @RequiresApi(Build.VERSION_CODES.N)
    fun resumeRecording() {
        // Placeholder kept compatible with upstream service actions.
    }

    @Suppress("DEPRECATION")
    private fun setupLegacyMediaRecorder() {
        legacyMediaRecorder = MediaRecorder().apply {
            if (currentSettings.audioSource == AudioCaptureDefaults.SOURCE_MICROPHONE) {
                setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            val pfd = contentResolver.openFileDescriptor(videoUri!!, "w")
                ?: throw IOException("Failed to get file descriptor for legacy recorder.")
            setOutputFile(pfd.fileDescriptor)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (currentSettings.audioSource == AudioCaptureDefaults.SOURCE_MICROPHONE) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            }
            setVideoEncodingBitRate(currentSettings.bitrate)
            setVideoFrameRate(currentSettings.frameRate)
            setVideoSize(displayWidth, displayHeight)
            prepare()
        }
        mediaProjection?.createVirtualDisplay(
            "Legacy-VD",
            displayWidth,
            displayHeight,
            screenDensity,
            0,
            legacyMediaRecorder!!.surface,
            null,
            null
        )
        legacyMediaRecorder!!.start()
    }

    private fun startTimer() {
        timerJob?.cancel()
        val startTime = System.currentTimeMillis() - RecordingState.recordingTimeMillis.value
        timerJob = lifecycleScope.launch {
            while (true) {
                val elapsedTime = System.currentTimeMillis() - startTime
                RecordingState.updateTime(elapsedTime)
                delay(1000)
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun getDimensions(resolution: String, nativeWidth: Int, nativeHeight: Int): Pair<Int, Int> {
        var (baseWidth, baseHeight) = when (resolution) {
            "1080p" -> 1920 to 1080
            "720p" -> 1280 to 720
            "480p" -> 854 to 480
            else -> nativeWidth to nativeHeight
        }
        when (currentSettings.orientation) {
            "Auto" -> {
                if (nativeHeight > nativeWidth) {
                    if (baseWidth > baseHeight) {
                        val temp = baseWidth; baseWidth = baseHeight; baseHeight = temp
                    }
                } else {
                    if (baseHeight > baseWidth) {
                        val temp = baseWidth; baseWidth = baseHeight; baseHeight = temp
                    }
                }
            }
            "Portrait" -> {
                if (baseWidth > baseHeight) {
                    val temp = baseWidth; baseWidth = baseHeight; baseHeight = temp
                }
            }
            "Landscape" -> {
                if (baseHeight > baseWidth) {
                    val temp = baseWidth; baseWidth = baseHeight; baseHeight = temp
                }
            }
        }
        return (baseWidth / 2 * 2) to (baseHeight / 2 * 2)
    }

    private fun createNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) createNotificationChannel()
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, RecordingService::class.java).apply { action = Constants.ACTION_STOP_RECORDING }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val restartAudioIntent = Intent(this, RecordingService::class.java).apply { action = Constants.ACTION_RESTART_AUDIO }
        val restartAudioPendingIntent = PendingIntent.getService(
            this,
            3,
            restartAudioIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snap = AudioDiagnostics.state.value
        val contentText = "Rota: ${snap.activeMicSource.shortLabel} | ${AudioCaptureDefaults.channelLabel(snap.channelCount)} | ${snap.sampleRate}Hz"

        return NotificationCompat.Builder(this, Constants.NOTIFICATION_CHANNEL_ID)
            .setContentTitle("RecBolt gravando${if (currentSettings.callGameModeEnabled) " • Call/Jogo" else ""}")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(R.drawable.ic_launcher_foreground, "REINICIAR ÁUDIO", restartAudioPendingIntent)
            .addAction(R.drawable.ic_launcher_foreground, "PARAR", stopPendingIntent)
            .build()
    }

    private fun updateNotification() {
        notificationManager.notify(Constants.NOTIFICATION_ID, createNotification())
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            Constants.NOTIFICATION_CHANNEL_ID,
            Constants.NOTIFICATION_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private fun createVideoFile(): Uri? {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val fileName = "Record_$timestamp.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/RecBolt")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        return contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopRecording()
    }

    override fun onBind(intent: Intent): IBinder? = null
}