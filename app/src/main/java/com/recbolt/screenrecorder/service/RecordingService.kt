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
import android.hardware.display.VirtualDisplay
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.recbolt.screenrecorder.MainActivity
import com.recbolt.screenrecorder.R
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.data.model.LimitActionMode
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import com.recbolt.screenrecorder.data.model.VideoEngineMode
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.memories.LiveMemoryStore
import com.recbolt.screenrecorder.storage.OutputVideoTarget
import com.recbolt.screenrecorder.storage.StorageLocationHelper
import com.recbolt.screenrecorder.util.CodecUtils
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
    private var compatMediaRecorder: MediaRecorder? = null
    private var compatVirtualDisplay: VirtualDisplay? = null
    private var compatOutputPfd: ParcelFileDescriptor? = null
    private var usingCompatRecorder: Boolean = false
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
                if (usingCompatRecorder) {
                    AudioDiagnostics.log("RECOVERY", "Motor Compatível usa MediaRecorder nativo. Para reiniciar áudio sem parar vídeo, use o motor Avançado.")
                    showToast("Motor Compatível ativo. Troque para Avançado para reiniciar áudio ao vivo.")
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    recordingEngine?.restartAudioCapture("Botão rápido (1 toque)")
                    updateNotification()
                }
            }
            Constants.ACTION_CYCLE_AUDIO_SOURCE -> {
                if (usingCompatRecorder) {
                    val next = MicAudioSourceOption.fromId(currentSettings.micAudioSource).next()
                    lifecycleScope.launch { settingsRepository.updateMicAudioSource(next.id) }
                    showToast("Nova rota salva (${next.shortLabel}) para a próxima gravação.")
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.cycleMicAudioSource()
                    if (next != null) lifecycleScope.launch { settingsRepository.updateMicAudioSource(next.id) }
                    updateNotification()
                }
            }
            Constants.ACTION_TOGGLE_AUDIO_CHANNELS -> {
                if (!usingCompatRecorder && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val next = recordingEngine?.toggleChannelCount()
                    if (next != null) lifecycleScope.launch { settingsRepository.updateAudioChannelCount(next) }
                    updateNotification()
                }
            }
            Constants.ACTION_TOGGLE_SAMPLE_RATE -> {
                if (!usingCompatRecorder && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
                showToast("Memória salva na Galeria → Memórias!")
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
            AudioDiagnostics.log("ERROR", "Falha ao criar arquivo de saída MP4")
            showToast("Erro ao criar arquivo de vídeo.")
            stopRecording()
            return
        }

        mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
        if (mediaProjection == null) {
            AudioDiagnostics.log("ERROR", "MediaProjection retornou null")
            showToast("Permissão de gravação de tela não foi recebida.")
            stopRecording()
            return
        }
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

        val engineMode = VideoEngineMode.fromId(currentSettings.videoEngineMode)
        val needsAdvancedAudio = currentSettings.audioSource == AudioCaptureDefaults.SOURCE_INTERNAL ||
            currentSettings.audioSource == AudioCaptureDefaults.SOURCE_DUAL_ISOLATED
        val canUseCompat = (engineMode == VideoEngineMode.COMPAT_MEDIA_RECORDER && !needsAdvancedAudio) ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

        var started = false
        if (canUseCompat) {
            try {
                setupCompatMediaRecorder(outputUri)
                usingCompatRecorder = true
                started = true
            } catch (e: Exception) {
                AudioDiagnostics.log("FALLBACK", "MediaRecorder falhou (${e.message}), tentando MediaCodec...")
                releaseCompatMediaRecorder()
            }
        }

        if (!started && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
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
                recordingEngine?.prepare(outputUri)
                recordingEngine?.start()
                usingCompatRecorder = false
                started = true
            } catch (e: Exception) {
                AudioDiagnostics.log("ERROR", "Falha ao iniciar RecordingEngine: ${e.message}")
                showToast("Erro ao gravar tela: ${e.message}")
            }
        }

        if (!started) {
            stopRecording()
            return
        }

        RecordingState.onStart()
        startTimer()
        updateNotification()

        if (currentSettings.isBubbleEnabled && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
            floatingBubbleManager.show()
        }
    }

    private fun setupCompatMediaRecorder(outputUri: Uri) {
        val (alignedW, alignedH) = CodecUtils.getSupportedAlignedSize(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            displayWidth,
            displayHeight
        )
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val recordMic = currentSettings.audioSource == AudioCaptureDefaults.SOURCE_MICROPHONE && hasMicPerm
        val micOption = MicAudioSourceOption.fromId(currentSettings.micAudioSource)

        val pfd = runCatching { contentResolver.openFileDescriptor(outputUri, "rw") }.getOrNull()
            ?: contentResolver.openFileDescriptor(outputUri, "w")
            ?: throw IOException("Falha ao abrir FileDescriptor para o vídeo.")
        compatOutputPfd = pfd

        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        recorder.apply {
            if (recordMic) {
                setAudioSource(micOption.androidSource)
            }
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setOutputFile(pfd.fileDescriptor)
            setVideoSize(alignedW, alignedH)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setVideoEncodingBitRate(currentSettings.bitrate.coerceAtLeast(1_500_000))
            setVideoFrameRate(currentSettings.frameRate.coerceIn(15, 60))

            if (recordMic) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(if (currentSettings.audioSampleRate == 48000) 48000 else 44100)
                setAudioChannels(if (currentSettings.audioChannelCount == 2) 2 else 1)
            }

            if (currentSettings.durationLimitMinutes > 0) {
                setMaxDuration(currentSettings.durationLimitMinutes * 60_000)
            }
            if (currentSettings.sizeLimitMb > 0) {
                setMaxFileSize(currentSettings.sizeLimitMb.toLong() * 1024L * 1024L)
            }

            setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                    what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
                ) {
                    AudioDiagnostics.log("LIMIT", "Limite nativo atingido (code=$what); salvando vídeo.")
                    stopRecording()
                }
            }
            setOnErrorListener { _, what, extra ->
                AudioDiagnostics.log("ERROR", "MediaRecorder erro what=$what extra=$extra")
                stopRecording()
            }

            prepare()
        }

        val vd = mediaProjection?.createVirtualDisplay(
            "RecBolt-Compat-VD",
            alignedW,
            alignedH,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            recorder.surface,
            null,
            mainHandler
        ) ?: throw IllegalStateException("createVirtualDisplay retornou null no modo Compatível.")

        compatMediaRecorder = recorder
        compatVirtualDisplay = vd
        recorder.start()

        AudioDiagnostics.updateVideoStatus(
            engineLabel = "Compatível (MediaRecorder)",
            resolutionLabel = "${alignedW}x${alignedH}",
            framesWritten = 0L
        )
        AudioDiagnostics.log(
            "VIDEO",
            "MediaRecorder iniciado com AUTO_MIRROR em ${alignedW}x${alignedH} @ ${currentSettings.frameRate}fps (mic=$recordMic)"
        )
    }

    private fun releaseCompatMediaRecorder() {
        try { compatVirtualDisplay?.release() } catch (_: Exception) {}
        compatVirtualDisplay = null
        try { compatMediaRecorder?.stop() } catch (_: Exception) {}
        try { compatMediaRecorder?.reset() } catch (_: Exception) {}
        try { compatMediaRecorder?.release() } catch (_: Exception) {}
        compatMediaRecorder = null
        try { compatOutputPfd?.close() } catch (_: Exception) {}
        compatOutputPfd = null
    }

    private fun verifySavedVideo(uri: Uri) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)

            if (hasVideo.equals("yes", ignoreCase = true) || (w > 0 && h > 0)) {
                val msg = "Vídeo salvo: ${w}x${h} (áudio=${hasAudio ?: "?"})"
                AudioDiagnostics.setLastSavedVideoStatus(true, msg)
                showToast("✅ $msg")
            } else {
                val msg = "Aviso: arquivo salvo SEM faixa de vídeo! Use o motor Compatível."
                AudioDiagnostics.setLastSavedVideoStatus(false, msg)
                showToast("⚠️ $msg")
            }
        } catch (e: Exception) {
            AudioDiagnostics.log("VIDEO_WARN", "Não foi possível validar o MP4: ${e.message}")
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun registerCallGameMonitors() {
        AudioDiagnostics.log(
            "CALL_GAME",
            "Modo Call/Jogo ativo | mode=${RecBoltAccessibilityService.audioModeLabel(audioManager.mode)}"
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
        if (!RecordingState.isRecording.value && mediaProjection == null && compatMediaRecorder == null) return
        val savedTarget = currentOutputTarget
        RecordingState.onStop()
        stopTimer()
        floatingBubbleManager.hide()
        unregisterCallGameMonitors()

        recordingEngine?.stop()
        recordingEngine = null

        releaseCompatMediaRecorder()

        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null

        savedTarget?.let { target ->
            if (target.isMediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                try { contentResolver.update(target.uri, contentValues, null, null) } catch (_: Exception) {}
            }
            verifySavedVideo(target.uri)
        }
        currentOutputTarget = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    @RequiresApi(Build.VERSION_CODES.N)
    fun pauseRecording() {
        if (usingCompatRecorder) {
            runCatching { compatMediaRecorder?.pause(); RecordingState.onPause() }
        } else {
            AudioDiagnostics.log("SESSION", "Pausa pendente no MediaMuxer; use Reiniciar Áudio para glitches")
        }
    }

    @RequiresApi(Build.VERSION_CODES.N)
    fun resumeRecording() {
        if (usingCompatRecorder) {
            runCatching { compatMediaRecorder?.resume(); RecordingState.onResume() }
        }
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
                    AudioDiagnostics.log("LIMIT", "Limite de tempo (${currentSettings.durationLimitMinutes} min) atingido.")
                    stopRecording()
                    break
                }

                val writtenBytes = if (!usingCompatRecorder && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    recordingEngine?.estimatedBytesWritten ?: 0L
                } else 0L

                if (maxSizeBytes > 0 && writtenBytes >= maxSizeBytes) {
                    if (LimitActionMode.fromId(currentSettings.limitActionMode) == LimitActionMode.ROTATE_OLDEST) {
                        StorageLocationHelper.rotateOldRecordingsIfNeeded(
                            this@RecordingService,
                            currentSettings.sizeLimitMb,
                            keepUri = currentOutputTarget?.uri
                        )
                    }
                    AudioDiagnostics.log("LIMIT", "Limite de espaço (${currentSettings.sizeLimitMb} MB) atingido.")
                    stopRecording()
                    break
                }

                if ((elapsedTime / 1000L) % 15L == 0L) updateNotification()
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
        val memoryIntent = Intent(this, RecordingService::class.java).apply { action = Constants.ACTION_SAVE_MEMORY }
        val memoryPendingIntent = PendingIntent.getService(
            this, 4, memoryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val storageLabel = currentOutputTarget?.storageLabel ?: "Interno"
        val snap = AudioDiagnostics.state.value
        val contentText = "${snap.activeVideoEngineLabel} • ${snap.activeVideoResolutionLabel} • $storageLabel"

        return NotificationCompat.Builder(this, Constants.NOTIFICATION_CHANNEL_ID)
            .setContentTitle("RecBolt gravando tela")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .addAction(R.drawable.ic_launcher_foreground, "MEMÓRIA", memoryPendingIntent)
            .addAction(R.drawable.ic_launcher_foreground, "PARAR", stopPendingIntent)
            .build()
    }

    private fun updateNotification() {
        notificationManager.notify(Constants.NOTIFICATION_ID, createNotification())
    }

    private fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        }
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