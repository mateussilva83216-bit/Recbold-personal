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
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.recbolt.screenrecorder.MainActivity
import com.recbolt.screenrecorder.R
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.data.model.LimitActionMode
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.memories.LiveMemoryStore
import com.recbolt.screenrecorder.storage.OutputVideoTarget
import com.recbolt.screenrecorder.storage.StorageLocationHelper
import com.recbolt.screenrecorder.util.Constants
import com.recbolt.screenrecorder.util.DisplayUtils
import com.recbolt.screenrecorder.util.RecordingState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

class RecordingService : LifecycleService() {

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private var mediaProjection: MediaProjection? = null
    private var screenDensity: Int = 0
    private var displayWidth: Int = 0
    private var displayHeight: Int = 0
    private var currentOutputTarget: OutputVideoTarget? = null
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var currentSettings: SettingsData
    private lateinit var floatingBubbleManager: FloatingBubbleManager

    private var timerJob: Job? = null
    private var recordingEngine: RecordingEngine? = null
    private var legacyMediaRecorder: MediaRecorder? = null
    private var audioRecordingCallback: AudioManager.AudioRecordingCallback? = null
    private val mainHandler = Handler(Looper.getMainLooper())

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
        LiveMemoryStore.ensureLoaded(this)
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
                    if (next != null) lifecycleScope.launch { settingsRepository.updateMicAudioSource(next.id) }
                    updateNotification()
                }
            }
            Constants.ACTION_TOGGLE_AUDIO_CHANNELS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.toggleChannelCount()
                    if (next != null) lifecycleScope.launch { settingsRepository.updateAudioChannelCount(next) }
                    updateNotification()
                }
            }
            Constants.ACTION_TOGGLE_SAMPLE_RATE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.toggleSampleRate()
                    if (next != null) lifecycleScope.launch { settingsRepository.updateAudioSampleRate(next) }
                    updateNotification()
                }
            }
            Constants.ACTION_SAVE_MEMORY -> {
                val timestamp = if (RecordingState.isRecording.value) RecordingState.recordingTimeMillis.value else null
                val linkedUri = currentOutputTarget?.uri?.toString()
                LiveMemoryStore.addMemory(
                    context = this,
                    title = "",
                    platform = "Overlay / Live",
                    note = if (timestamp != null) "Marcado durante gravação ativa" else "Salvo sem gravação de tela",
                    recordingTimestampMillis = timestamp,
                    linkedVideoUri = linkedUri
                )
                AudioDiagnostics.log("MEMORY", "Memória salva via overlay/ação rápida")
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

        // Use real physical display metrics safe for Service context!
        val displayInfo = DisplayUtils.getRealDisplayInfo(this)
        screenDensity = displayInfo.densityDpi
        val (w, h) = DisplayUtils.computeRecordingDimensions(
            resolution = currentSettings.resolution,
            orientation = currentSettings.orientation,
            nativeWidth = displayInfo.width,
            nativeHeight = displayInfo.height
        )
        displayWidth = w
        displayHeight = h

        val storageMode = StorageLocationMode.fromId(currentSettings.storageLocation)
        val limitMode = LimitActionMode.fromId(currentSettings.limitActionMode)
        if (limitMode == LimitActionMode.ROTATE_OLDEST && currentSettings.sizeLimitMb > 0) {
            StorageLocationHelper.rotateOldRecordingsIfNeeded(this, currentSettings.sizeLimitMb, keepUri = null)
        }

        currentOutputTarget = StorageLocationHelper.createOutputVideo(
            context = this,
            preferredMode = storageMode,
            sdCardTreeUri = currentSettings.sdCardTreeUri
        )
        val outputUri = currentOutputTarget?.uri
        if (outputUri == null) {
            AudioDiagnostics.log("ERROR", "Falha ao criar arquivo de saída")
            stopRecording()
            return
        }

        mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (RecordingState.isRecording.value) {
                    AudioDiagnostics.log("PROJECTION", "MediaProjection encerrada pelo sistema")
                    stopRecording()
                }
            }
        }, mainHandler)

        if (currentSettings.callGameModeEnabled) {
            registerCallGameMonitors()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fallbackDir = StorageLocationHelper.getFallbackAudioDir(this, storageMode)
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
                recordingEngine?.prepare(outputUri)
                recordingEngine?.start()
            } catch (e: Exception) {
                AudioDiagnostics.log("ERROR", "Falha ao iniciar RecordingEngine: ${e.message}")
                e.printStackTrace()
                stopRecording()
                return
            }
        } else {
            try {
                setupLegacyMediaRecorder(outputUri)
            } catch (e: Exception) {
                AudioDiagnostics.log("ERROR", "Falha ao iniciar MediaRecorder legado: ${e.message}")
                e.printStackTrace()
                stopRecording()
                return
            }
        }

        RecordingState.onStart()
        startTimer()
        updateNotification()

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
                        "RecordingConfigs=${configs.size} | mode=${RecBoltAccessibilityService.audioModeLabel(audioManager.mode)}"
                    )
                }
            }
            audioRecordingCallback = callback
            audioManager.registerAudioRecordingCallback(callback, mainHandler)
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

        currentOutputTarget?.let { target ->
            if (target.isMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                try { contentResolver.update(target.uri, contentValues, null, null) } catch (_: Exception) {}
            }
        }
        currentOutputTarget = null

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
    private fun setupLegacyMediaRecorder(outputUri: Uri) {
        legacyMediaRecorder = MediaRecorder().apply {
            if (currentSettings.audioSource == AudioCaptureDefaults.SOURCE_MICROPHONE) {
                setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            val pfd = contentResolver.openFileDescriptor(outputUri, "rw")
                ?: contentResolver.openFileDescriptor(outputUri, "w")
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
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            legacyMediaRecorder!!.surface,
            null,
            null
        )
        legacyMediaRecorder!!.start()
    }

    private fun startTimer() {
        timerJob?.cancel()
        val startTime = System.currentTimeMillis() - RecordingState.recordingTimeMillis.value
        val maxDurationMs = currentSettings.durationLimitMinutes.toLong() * 60_000L
        val maxSizeBytes = currentSettings.sizeLimitMb.toLong() * 1024L * 1024L

        timerJob = lifecycleScope.launch {
            while (RecordingState.isRecording.value) {
                val elapsedTime = System.currentTimeMillis() - startTime
                RecordingState.updateTime(elapsedTime)

                if (maxDurationMs > 0 && elapsedTime >= maxDurationMs) {
                    AudioDiagnostics.log(
                        "LIMIT",
                        "Limite de tempo (${currentSettings.durationLimitMinutes} min) atingido; encerrando e salvando."
                    )
                    stopRecording()
                    break
                }

                val writtenBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    recordingEngine?.estimatedBytesWritten ?: 0L
                } else 0L

                if (maxSizeBytes > 0 && writtenBytes >= maxSizeBytes) {
                    val limitMode = LimitActionMode.fromId(currentSettings.limitActionMode)
                    if (limitMode == LimitActionMode.ROTATE_OLDEST) {
                        StorageLocationHelper.rotateOldRecordingsIfNeeded(
                            this@RecordingService,
                            currentSettings.sizeLimitMb,
                            keepUri = currentOutputTarget?.uri
                        )
                    }
                    AudioDiagnostics.log(
                        "LIMIT",
                        "Limite de espaço (${currentSettings.sizeLimitMb} MB) atingido; encerrando e salvando."
                    )
                    stopRecording()
                    break
                }

                if ((elapsedTime / 1000L) % 15L == 0L) {
                    updateNotification()
                }
                delay(1000)
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun createNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) createNotificationChannel()
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, RecordingService::class.java).apply { action = Constants.ACTION_STOP_RECORDING }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val restartAudioIntent = Intent(this, RecordingService::class.java).apply { action = Constants.ACTION_RESTART_AUDIO }
        val restartAudioPendingIntent = PendingIntent.getService(
            this, 3, restartAudioIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val memoryIntent = Intent(this, RecordingService::class.java).apply { action = Constants.ACTION_SAVE_MEMORY }
        val memoryPendingIntent = PendingIntent.getService(
            this, 4, memoryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val storageLabel = currentOutputTarget?.storageLabel ?: "Interno"
        val limitText = if (::currentSettings.isInitialized && currentSettings.durationLimitMinutes > 0) {
            " • Limite ${currentSettings.durationLimitMinutes}m"
        } else ""
        val snap = AudioDiagnostics.state.value
        val contentText = "$storageLabel$limitText • ${snap.activeMicSource.shortLabel} ${snap.sampleRate}Hz"

        return NotificationCompat.Builder(this, Constants.NOTIFICATION_CHANNEL_ID)
            .setContentTitle("RecBolt gravando${if (::currentSettings.isInitialized && currentSettings.callGameModeEnabled) " • Call/Jogo" else ""}")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(R.drawable.ic_launcher_foreground, "MEMÓRIA", memoryPendingIntent)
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

    override fun onDestroy() {
        super.onDestroy()
        stopRecording()
    }

    override fun onBind(intent: Intent): IBinder? = null
}