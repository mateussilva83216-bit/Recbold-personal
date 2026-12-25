package com.recbolt.screenrecorder.service

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import androidx.annotation.RequiresApi
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.audio.AudioTimeScaleProcessor
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.audio.RawWavFallbackWriter
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.util.CodecUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt

@RequiresApi(Build.VERSION_CODES.Q)
class RecordingEngine(
    private val scope: CoroutineScope,
    private val contentResolver: ContentResolver,
    private val mediaProjection: MediaProjection,
    private val settings: SettingsData,
    private val displayWidth: Int,
    private val displayHeight: Int,
    private val displayDensity: Int,
    private val fallbackOutputDir: File? = null
) {
    private val tag = "RecordingEngine"

    private var muxer: MediaMuxer? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var inputSurface: Surface? = null

    private var videoDrainJob: Job? = null
    private var audioDrainJob: Job? = null
    private var audioFeedJob: Job? = null

    private val audioLock = Any()
    private val muxerLock = Any()
    @Volatile private var micAudioRecord: AudioRecord? = null
    @Volatile private var internalAudioRecord: AudioRecord? = null
    @Volatile private var isAudioPausedForRestart = false

    private var rawMicWriter: RawWavFallbackWriter? = null
    private var rawInternalWriter: RawWavFallbackWriter? = null

    @Volatile private var isRunning = false
    @Volatile private var isStopping = false
    @Volatile private var muxerStarted = false
    @Volatile private var audioTrackRequired = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1

    // Video PTS rebasing to 0L (fixes Surface uptime PTS vs 0-based audio PTS!)
    private var firstVideoPtsUs: Long = -1L
    private var lastVideoPtsUs: Long = -1L
    private var lastAudioPtsUs: Long = -1L
    @Volatile private var awaitingFirstVideoKeyFrame: Boolean = true
    private val videoFramesWrittenCounter = AtomicLong(0L)
    private val mainHandler = Handler(Looper.getMainLooper())

    // Approximate bytes written to MP4 so RecordingService can enforce size limits.
    private val writtenBytesCounter = AtomicLong(0L)
    val estimatedBytesWritten: Long
        get() = writtenBytesCounter.get()
    val videoFramesWritten: Long
        get() = videoFramesWrittenCounter.get()

    var actualVideoWidth: Int = displayWidth
        private set
    var actualVideoHeight: Int = displayHeight
        private set

    private val videoBufferInfo = MediaCodec.BufferInfo()
    private val audioBufferInfo = MediaCodec.BufferInfo()

    private var encoderSampleRate: Int = normalizeSampleRate(settings.audioSampleRate)
    private var encoderChannelCount: Int = normalizeChannelCount(settings.audioChannelCount)

    @Volatile private var activeMicSource: MicAudioSourceOption = MicAudioSourceOption.fromId(settings.micAudioSource)
    @Volatile private var activeCaptureSampleRate: Int = encoderSampleRate
    @Volatile private var activeCaptureChannels: Int = encoderChannelCount
    @Volatile private var activeSpeedPreset: AudioSpeedPreset = AudioSpeedPreset.fromFactor(settings.audioSpeedPreset)
    @Volatile private var totalEncodedAudioFrames: Long = 0L

    private val isAudioEnabled: Boolean
        get() = settings.audioSource != AudioCaptureDefaults.SOURCE_MUTED

    fun prepare(outputUri: Uri) {
        outputPfd = runCatching { contentResolver.openFileDescriptor(outputUri, "rw") }.getOrNull()
            ?: contentResolver.openFileDescriptor(outputUri, "w")
            ?: throw IllegalStateException("Não foi possível abrir FileDescriptor para o vídeo.")

        muxer = MediaMuxer(outputPfd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        writtenBytesCounter.set(0L)
        firstVideoPtsUs = -1L
        lastVideoPtsUs = -1L
        lastAudioPtsUs = -1L
        awaitingFirstVideoKeyFrame = true
        videoFramesWrittenCounter.set(0L)
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false
        audioTrackRequired = false

        AudioDiagnostics.resetSession(
            captureMode = settings.audioSource,
            micSource = activeMicSource,
            channelCount = activeCaptureChannels,
            sampleRate = activeCaptureSampleRate,
            speedPreset = activeSpeedPreset,
            callGameModeActive = settings.callGameModeEnabled
        )

        setupVideoEncoder()

        if (isAudioEnabled) {
            openAudioRecords(reason = "Inicialização")
            if (micAudioRecord != null || internalAudioRecord != null) {
                setupAudioEncoder()
                audioTrackRequired = true
                prepareFallbackWriters()
            } else {
                AudioDiagnostics.log(
                    "AUDIO",
                    "Nenhum AudioRecord abriu; gravando apenas vídeo para não perder a captura de tela."
                )
                audioTrackRequired = false
            }
        } else {
            AudioDiagnostics.updateActiveConfig(isolationStatus = "Áudio mutado")
        }
    }

    fun start() {
        if (!isRunning) {
            isRunning = true
            isStopping = false
            totalEncodedAudioFrames = 0L

            videoEncoder?.start()
            audioEncoder?.start()
            startAudioRecords()

            videoDrainJob = scope.launch(Dispatchers.IO) { drainVideoEncoder() }
            if (audioEncoder != null && audioTrackRequired) {
                audioDrainJob = scope.launch(Dispatchers.IO) { drainAudioEncoder() }
                audioFeedJob = scope.launch(Dispatchers.IO) { feedAudioEncoder() }
            }
            AudioDiagnostics.log(
                "VIDEO",
                "VirtualDisplay AUTO_MIRROR ativo em ${actualVideoWidth}x${actualVideoHeight} @ ${settings.frameRate}fps"
            )
        }
    }

    fun stop() {
        if (!isRunning && muxer == null) return
        isStopping = true

        // Signal clean end of video stream so final frames & keyframe flush properly.
        try {
            videoEncoder?.signalEndOfInputStream()
        } catch (_: Exception) {
        }

        // Brief wait so drainVideoEncoder captures EOS before releasing codecs.
        val waitStart = System.currentTimeMillis()
        while (videoDrainJob?.isActive == true && System.currentTimeMillis() - waitStart < 500L) {
            try { Thread.sleep(20) } catch (_: InterruptedException) { break }
        }

        isRunning = false

        synchronized(audioLock) {
            releaseAudioRecords()
        }

        try { audioFeedJob?.cancel() } catch (_: Exception) {}
        try { audioDrainJob?.cancel() } catch (_: Exception) {}
        try { videoDrainJob?.cancel() } catch (_: Exception) {}

        try { videoEncoder?.stop() } catch (e: Exception) { Log.e(tag, "VideoEncoder stop failed", e) }
        try { audioEncoder?.stop() } catch (e: Exception) { Log.e(tag, "AudioEncoder stop failed", e) }

        synchronized(muxerLock) {
            try {
                if (muxerStarted) {
                    muxer?.stop()
                    AudioDiagnostics.log(
                        "MUXER",
                        "MP4 salvo (~${writtenBytesCounter.get() / (1024 * 1024)} MB | vídeo=$videoTrackIndex | áudio=$audioTrackIndex)"
                    )
                }
            } catch (e: Exception) {
                Log.e(tag, "Muxer stop failed", e)
                AudioDiagnostics.log("ERROR", "Falha ao finalizar MP4: ${e.message}")
            }
            muxerStarted = false
        }

        closeFallbackWriters()

        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { inputSurface?.release() } catch (_: Exception) {}
        try { videoEncoder?.release() } catch (_: Exception) {}
        try { audioEncoder?.release() } catch (_: Exception) {}
        try { muxer?.release() } catch (_: Exception) {}
        try { outputPfd?.close() } catch (_: Exception) {}

        videoEncoder = null
        audioEncoder = null
        muxer = null
        outputPfd = null
        virtualDisplay = null
        inputSurface = null
        AudioDiagnostics.log("SESSION", "Gravação finalizada com segurança")
    }

    fun restartAudioCapture(reason: String = "Reinício manual (1 toque)") {
        if (!isRunning || !isAudioEnabled) return
        scope.launch(Dispatchers.IO) {
            AudioDiagnostics.setRestarting(true)
            AudioDiagnostics.log("RECOVERY", "Reiniciando stream de áudio: $reason")
            isAudioPausedForRestart = true
            try {
                synchronized(audioLock) {
                    releaseAudioRecords()
                    Thread.sleep(60)
                    openAudioRecords(reason = reason)
                    startAudioRecords()
                }
                AudioDiagnostics.log(
                    "RECOVERY",
                    "Áudio reaberto (src=${activeMicSource.shortLabel}, ${AudioCaptureDefaults.channelLabel(activeCaptureChannels)}, ${activeCaptureSampleRate}Hz)"
                )
            } catch (e: Exception) {
                AudioDiagnostics.log("ERROR", "Falha ao reiniciar áudio: ${e.message}")
                Log.e(tag, "restartAudioCapture failed", e)
            } finally {
                isAudioPausedForRestart = false
                AudioDiagnostics.setRestarting(false)
            }
        }
    }

    fun cycleMicAudioSource(): MicAudioSourceOption {
        activeMicSource = activeMicSource.next()
        AudioDiagnostics.updateActiveConfig(micSource = activeMicSource)
        AudioDiagnostics.log("ROUTE", "AudioSource alterado para ${activeMicSource.label}")
        restartAudioCapture(reason = "Troca AudioSource -> ${activeMicSource.id}")
        return activeMicSource
    }

    fun toggleChannelCount(): Int {
        activeCaptureChannels = AudioCaptureDefaults.toggleChannelCount(activeCaptureChannels)
        AudioDiagnostics.updateActiveConfig(channelCount = activeCaptureChannels)
        AudioDiagnostics.log(
            "ROUTE",
            "Canais alterados para ${AudioCaptureDefaults.channelLabel(activeCaptureChannels)} (encoder=${AudioCaptureDefaults.channelLabel(encoderChannelCount)})"
        )
        restartAudioCapture(reason = "Troca canais -> ${AudioCaptureDefaults.channelLabel(activeCaptureChannels)}")
        return activeCaptureChannels
    }

    fun toggleSampleRate(): Int {
        activeCaptureSampleRate = AudioCaptureDefaults.toggleSampleRate(activeCaptureSampleRate)
        AudioDiagnostics.updateActiveConfig(sampleRate = activeCaptureSampleRate)
        AudioDiagnostics.log(
            "ROUTE",
            "Sample rate forçado para ${activeCaptureSampleRate}Hz (encoder=${encoderSampleRate}Hz)"
        )
        restartAudioCapture(reason = "Troca sample rate -> ${activeCaptureSampleRate}Hz")
        return activeCaptureSampleRate
    }

    private fun setupVideoEncoder() {
        val preferredMime = getMimeType(settings.videoCodec)
        val mimeCandidates = if (preferredMime == MediaFormat.MIMETYPE_VIDEO_HEVC) {
            listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)
        } else {
            listOf(MediaFormat.MIMETYPE_VIDEO_AVC)
        }

        var lastError: Exception? = null
        for (mime in mimeCandidates) {
            try {
                val (alignedW, alignedH) = CodecUtils.getSupportedAlignedSize(mime, displayWidth, displayHeight)
                val format = MediaFormat.createVideoFormat(mime, alignedW, alignedH).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, settings.bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, settings.frameRate)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    // Keeps emitting frames even when the screen is static!
                    setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                    }
                }

                val codec = MediaCodec.createEncoderByType(mime)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surface = codec.createInputSurface()
                val vd = mediaProjection.createVirtualDisplay(
                    "RecBolt-VD",
                    alignedW,
                    alignedH,
                    displayDensity,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    surface,
                    null,
                    mainHandler
                ) ?: throw IllegalStateException("createVirtualDisplay retornou null.")

                videoEncoder = codec
                inputSurface = surface
                virtualDisplay = vd
                actualVideoWidth = alignedW
                actualVideoHeight = alignedH
                AudioDiagnostics.updateVideoStatus(
                    engineLabel = "Avançado (MediaCodec)",
                    resolutionLabel = "${alignedW}x${alignedH}",
                    framesWritten = 0L
                )

                AudioDiagnostics.log(
                    "VIDEO",
                    "Encoder pronto: $mime (${alignedW}x${alignedH}, ${settings.bitrate / 1_000_000f} Mbps, ${settings.frameRate}fps)"
                )
                return
            } catch (e: Exception) {
                lastError = e
                AudioDiagnostics.log("FALLBACK", "Codec $mime falhou (${e.message}), tentando fallback H.264...")
                try { videoEncoder?.release() } catch (_: Exception) {}
                try { inputSurface?.release() } catch (_: Exception) {}
                videoEncoder = null
                inputSurface = null
            }
        }
        throw lastError ?: IllegalStateException("Falha ao configurar encoder de vídeo.")
    }

    private fun getMimeType(codecName: String): String {
        return if (codecName.contains("H.265", ignoreCase = true) || codecName.contains("HEVC", ignoreCase = true)) {
            MediaFormat.MIMETYPE_VIDEO_HEVC
        } else {
            MediaFormat.MIMETYPE_VIDEO_AVC
        }
    }

    private fun setupAudioEncoder() {
        val audioBitrate = if (encoderChannelCount == 2) 192 * 1024 else 128 * 1024
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            encoderSampleRate,
            encoderChannelCount
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, audioBitrate)
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384 * 4)
        }

        audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        audioEncoder?.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    }

    private fun prepareFallbackWriters() {
        val dir = fallbackOutputDir ?: return
        val needsRaw = settings.keepRawAudioFallback || settings.separateAudioTracks
        if (!needsRaw) return

        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        try {
            when (settings.audioSource) {
                AudioCaptureDefaults.SOURCE_MICROPHONE -> {
                    val file = File(dir, "mic_raw_$stamp.wav")
                    rawMicWriter = RawWavFallbackWriter(file, encoderSampleRate, encoderChannelCount).also { it.open() }
                    AudioDiagnostics.setRawFallbackPath(file.absolutePath)
                }
                AudioCaptureDefaults.SOURCE_INTERNAL -> {
                    val file = File(dir, "internal_raw_$stamp.wav")
                    rawInternalWriter = RawWavFallbackWriter(file, encoderSampleRate, encoderChannelCount).also { it.open() }
                    AudioDiagnostics.setSeparateInternalTrackPath(file.absolutePath)
                }
                AudioCaptureDefaults.SOURCE_DUAL_ISOLATED -> {
                    if (settings.keepRawAudioFallback) {
                        val micFile = File(dir, "mic_raw_$stamp.wav")
                        rawMicWriter = RawWavFallbackWriter(micFile, encoderSampleRate, encoderChannelCount).also { it.open() }
                        AudioDiagnostics.setRawFallbackPath(micFile.absolutePath)
                    }
                    if (settings.separateAudioTracks) {
                        val intFile = File(dir, "internal_isolated_$stamp.wav")
                        rawInternalWriter = RawWavFallbackWriter(intFile, encoderSampleRate, encoderChannelCount).also { it.open() }
                        AudioDiagnostics.setSeparateInternalTrackPath(intFile.absolutePath)
                    }
                }
            }
        } catch (e: Exception) {
            AudioDiagnostics.log("TRACK", "Aviso WAV fallback: ${e.message}")
        }
    }

    private fun closeFallbackWriters() {
        try { rawMicWriter?.close() } catch (_: Exception) {}
        try { rawInternalWriter?.close() } catch (_: Exception) {}
        rawMicWriter = null
        rawInternalWriter = null
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecords(reason: String) {
        val wantMic = settings.audioSource == AudioCaptureDefaults.SOURCE_MICROPHONE ||
            settings.audioSource == AudioCaptureDefaults.SOURCE_DUAL_ISOLATED
        val wantInternal = settings.audioSource == AudioCaptureDefaults.SOURCE_INTERNAL ||
            settings.audioSource == AudioCaptureDefaults.SOURCE_DUAL_ISOLATED

        if (wantMic) {
            micAudioRecord = buildMicAudioRecordWithFallback(activeMicSource, activeCaptureSampleRate, activeCaptureChannels)
        }
        if (wantInternal) {
            internalAudioRecord = buildInternalAudioRecordWithFallback(activeCaptureSampleRate, activeCaptureChannels)
        }

        val status = when {
            wantMic && wantInternal && micAudioRecord != null && internalAudioRecord != null ->
                "Isolado: 2 streams independentes (Mic + Interno)"
            wantMic && wantInternal && micAudioRecord != null ->
                "Fallback driver: apenas Mic (Interno bloqueado)"
            wantMic && wantInternal && internalAudioRecord != null ->
                "Fallback driver: apenas Interno (Mic bloqueado)"
            wantMic && micAudioRecord != null -> "Mic ativo (${activeMicSource.shortLabel})"
            wantInternal && internalAudioRecord != null -> "Áudio interno ativo (PlaybackCapture)"
            else -> "Falha ao abrir captura de áudio"
        }
        AudioDiagnostics.updateActiveConfig(isolationStatus = status)
        AudioDiagnostics.log("AUDIO", "($reason) $status")
    }

    @SuppressLint("MissingPermission")
    private fun buildMicAudioRecordWithFallback(
        sourceOption: MicAudioSourceOption,
        requestedSampleRate: Int,
        requestedChannels: Int
    ): AudioRecord? {
        val candidateChannels = listOf(requestedChannels, 1).distinct()
        val candidateRates = listOf(requestedSampleRate, 44100, 48000).distinct()

        for (ch in candidateChannels) {
            val mask = if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            for (rate in candidateRates) {
                try {
                    val minBuf = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
                    if (minBuf <= 0) continue
                    val record = AudioRecord.Builder()
                        .setAudioSource(sourceOption.androidSource)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate)
                                .setChannelMask(mask)
                                .build()
                        )
                        .setBufferSizeInBytes(max(minBuf * 2, 4096))
                        .build()
                    if (record.state == AudioRecord.STATE_INITIALIZED) return record else record.release()
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun buildInternalAudioRecordWithFallback(
        requestedSampleRate: Int,
        requestedChannels: Int
    ): AudioRecord? {
        val candidateChannels = listOf(requestedChannels, 1).distinct()
        val candidateRates = listOf(requestedSampleRate, 48000, 44100).distinct()
        val config = try {
            AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
        } catch (_: Exception) {
            return null
        }

        for (ch in candidateChannels) {
            val mask = if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            for (rate in candidateRates) {
                try {
                    val minBuf = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
                    if (minBuf <= 0) continue
                    val record = AudioRecord.Builder()
                        .setAudioPlaybackCaptureConfig(config)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(rate)
                                .setChannelMask(mask)
                                .build()
                        )
                        .setBufferSizeInBytes(max(minBuf * 2, 4096))
                        .build()
                    if (record.state == AudioRecord.STATE_INITIALIZED) return record else record.release()
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    private fun startAudioRecords() {
        try { micAudioRecord?.startRecording() } catch (e: Exception) {
            AudioDiagnostics.log("ERROR", "startRecording Mic: ${e.message}")
        }
        try { internalAudioRecord?.startRecording() } catch (e: Exception) {
            AudioDiagnostics.log("ERROR", "startRecording Interno: ${e.message}")
        }
    }

    private fun releaseAudioRecords() {
        try { micAudioRecord?.stop() } catch (_: Exception) {}
        try { micAudioRecord?.release() } catch (_: Exception) {}
        micAudioRecord = null
        try { internalAudioRecord?.stop() } catch (_: Exception) {}
        try { internalAudioRecord?.release() } catch (_: Exception) {}
        internalAudioRecord = null
    }

    private fun drainVideoEncoder() {
        while (isRunning || isStopping) {
            val encoder = videoEncoder ?: break
            try {
                val index = encoder.dequeueOutputBuffer(videoBufferInfo, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    synchronized(muxerLock) {
                        if (videoTrackIndex == -1) {
                            videoTrackIndex = muxer?.addTrack(encoder.outputFormat) ?: -1
                            AudioDiagnostics.log("MUXER", "Track de vídeo registrada: #$videoTrackIndex")
                            startMuxerIfReady()
                        }
                    }
                } else if (index >= 0) {
                    val encodedData = encoder.getOutputBuffer(index)
                    val isConfig = (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isKeyFrame = (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                    val isEos = (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                    if (!isConfig && encodedData != null && videoBufferInfo.size > 0 && muxerStarted) {
                        if (awaitingFirstVideoKeyFrame) {
                            if (!isKeyFrame) {
                                encoder.releaseOutputBuffer(index, false)
                                if (isEos) break
                                continue
                            }
                            awaitingFirstVideoKeyFrame = false
                            AudioDiagnostics.log("VIDEO", "Primeiro keyframe (I-frame) gravado no MP4!")
                        }

                        encodedData.position(videoBufferInfo.offset)
                        encodedData.limit(videoBufferInfo.offset + videoBufferInfo.size)

                        // Rebase Surface uptime PTS to 0L so video aligns with audio!
                        if (firstVideoPtsUs < 0L) {
                            firstVideoPtsUs = videoBufferInfo.presentationTimeUs
                        }
                        val rebasedPts = (videoBufferInfo.presentationTimeUs - firstVideoPtsUs).coerceAtLeast(0L)
                        val monotonicPts = if (lastVideoPtsUs >= 0L && rebasedPts <= lastVideoPtsUs) {
                            lastVideoPtsUs + 1L
                        } else {
                            rebasedPts
                        }
                        lastVideoPtsUs = monotonicPts
                        videoBufferInfo.presentationTimeUs = monotonicPts

                        synchronized(muxerLock) {
                            muxer?.writeSampleData(videoTrackIndex, encodedData, videoBufferInfo)
                        }
                        val count = videoFramesWrittenCounter.incrementAndGet()
                        if (count == 1L || count % 30L == 0L) {
                            AudioDiagnostics.updateVideoStatus(framesWritten = count)
                        }
                        writtenBytesCounter.addAndGet(videoBufferInfo.size.toLong())
                    }
                    encoder.releaseOutputBuffer(index, false)
                    if (isEos) break
                }
            } catch (e: Exception) {
                if (isRunning && !isStopping) {
                    AudioDiagnostics.recordDroppedFrame("Video drain: ${e.message}")
                }
                if (isStopping) break
            }
        }
    }

    private fun drainAudioEncoder() {
        while (isRunning) {
            val encoder = audioEncoder ?: break
            try {
                val index = encoder.dequeueOutputBuffer(audioBufferInfo, 10_000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    synchronized(muxerLock) {
                        if (audioTrackIndex == -1) {
                            audioTrackIndex = muxer?.addTrack(encoder.outputFormat) ?: -1
                            AudioDiagnostics.log("MUXER", "Track de áudio registrada: #$audioTrackIndex")
                            startMuxerIfReady()
                        }
                    }
                } else if (index >= 0) {
                    val encodedData = encoder.getOutputBuffer(index)
                    val isConfig = (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && encodedData != null && audioBufferInfo.size > 0 && muxerStarted) {
                        encodedData.position(audioBufferInfo.offset)
                        encodedData.limit(audioBufferInfo.offset + audioBufferInfo.size)

                        val pts = if (lastAudioPtsUs >= 0L && audioBufferInfo.presentationTimeUs <= lastAudioPtsUs) {
                            lastAudioPtsUs + 1L
                        } else {
                            audioBufferInfo.presentationTimeUs.coerceAtLeast(0L)
                        }
                        lastAudioPtsUs = pts
                        audioBufferInfo.presentationTimeUs = pts

                        synchronized(muxerLock) {
                            muxer?.writeSampleData(audioTrackIndex, encodedData, audioBufferInfo)
                        }
                        writtenBytesCounter.addAndGet(audioBufferInfo.size.toLong())
                    }
                    encoder.releaseOutputBuffer(index, false)
                }
            } catch (e: Exception) {
                if (isRunning && !isStopping) {
                    AudioDiagnostics.recordDroppedFrame("Audio drain: ${e.message}")
                }
            }
        }
    }

    private fun feedAudioEncoder() {
        val readChunkSize = 2048 * encoderChannelCount
        val micBuf = ByteArray(readChunkSize)
        val internalBuf = ByteArray(readChunkSize)
        var consecutiveZeroReads = 0

        while (isRunning) {
            if (isAudioPausedForRestart) {
                Thread.sleep(15)
                continue
            }

            var micBytes = 0
            var internalBytes = 0
            val micRef = micAudioRecord
            val intRef = internalAudioRecord

            if (micRef != null) {
                micBytes = try { micRef.read(micBuf, 0, micBuf.size) } catch (_: Exception) { AudioRecord.ERROR_INVALID_OPERATION }
                if (micBytes < 0) {
                    AudioDiagnostics.recordUnderrun("Mic AudioRecord erro=$micBytes")
                    micBytes = 0
                }
            }

            if (intRef != null) {
                internalBytes = try { intRef.read(internalBuf, 0, internalBuf.size) } catch (_: Exception) { AudioRecord.ERROR_INVALID_OPERATION }
                if (internalBytes < 0) {
                    AudioDiagnostics.recordUnderrun("Interno AudioRecord erro=$internalBytes")
                    internalBytes = 0
                }
            }

            if (micBytes == 0 && internalBytes == 0) {
                consecutiveZeroReads++
                if (consecutiveZeroReads == 20) {
                    AudioDiagnostics.recordUnderrun("Leitura zerada repetida (possível lock do mod/driver)")
                    consecutiveZeroReads = 0
                }
                Thread.sleep(10)
                continue
            }
            consecutiveZeroReads = 0

            val normMic = if (micBytes > 0 && micRef != null) {
                normalizePcmToEncoder(micBuf, micBytes, micRef.sampleRate, micRef.channelCount)
            } else null

            val normInternal = if (internalBytes > 0 && intRef != null) {
                normalizePcmToEncoder(internalBuf, internalBytes, intRef.sampleRate, intRef.channelCount)
            } else null

            if (normMic != null) rawMicWriter?.write(normMic)
            if (normInternal != null) rawInternalWriter?.write(normInternal)

            val mixedPcm = when {
                normMic != null && normInternal != null -> mixPcm16(normMic, normInternal)
                normMic != null -> normMic
                normInternal != null -> normInternal
                else -> continue
            }

            val processedPcm = AudioTimeScaleProcessor.resamplePcm16(
                input = mixedPcm,
                bytesRead = mixedPcm.size,
                channelCount = encoderChannelCount,
                speedFactor = activeSpeedPreset.factor
            )

            queuePcmToEncoder(processedPcm)
        }
    }

    private fun queuePcmToEncoder(pcm: ByteArray) {
        if (pcm.isEmpty()) return
        val frameBytes = encoderChannelCount * 2
        var offset = 0

        while (offset < pcm.size && isRunning) {
            val encoder = audioEncoder ?: return
            val index = try { encoder.dequeueInputBuffer(10_000) } catch (_: Exception) { -1 }
            if (index >= 0) {
                val inputBuffer = encoder.getInputBuffer(index) ?: return
                inputBuffer.clear()
                val chunk = minOf(inputBuffer.remaining(), pcm.size - offset)
                val alignedChunk = (chunk / frameBytes) * frameBytes
                if (alignedChunk <= 0) break
                inputBuffer.put(pcm, offset, alignedChunk)
                val ptsMicros = (totalEncodedAudioFrames * 1_000_000L) / encoderSampleRate
                encoder.queueInputBuffer(index, 0, alignedChunk, ptsMicros, 0)
                totalEncodedAudioFrames += (alignedChunk / frameBytes)
                offset += alignedChunk
            } else {
                AudioDiagnostics.recordOverrun("Buffer AAC cheio (overrun)")
                break
            }
        }
    }

    private fun normalizePcmToEncoder(src: ByteArray, bytesRead: Int, srcRate: Int, srcChannels: Int): ByteArray {
        val channelAdjusted = if (srcChannels != encoderChannelCount) {
            convertChannelsPcm16(src, bytesRead, srcChannels, encoderChannelCount)
        } else {
            src.copyOf(bytesRead)
        }
        return if (srcRate != encoderSampleRate) {
            AudioTimeScaleProcessor.resamplePcm16(
                input = channelAdjusted,
                bytesRead = channelAdjusted.size,
                channelCount = encoderChannelCount,
                speedFactor = srcRate.toFloat() / encoderSampleRate.toFloat()
            )
        } else {
            channelAdjusted
        }
    }

    private fun convertChannelsPcm16(src: ByteArray, bytesRead: Int, srcChannels: Int, dstChannels: Int): ByteArray {
        if (srcChannels == dstChannels) return src.copyOf(bytesRead)
        val inBuf = ByteBuffer.wrap(src, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN)
        return if (srcChannels == 1 && dstChannels == 2) {
            val frames = bytesRead / 2
            val out = ByteArray(frames * 4)
            val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frames) {
                val sample = inBuf.getShort(i * 2)
                outBuf.putShort(sample)
                outBuf.putShort(sample)
            }
            out
        } else {
            val frames = bytesRead / 4
            val out = ByteArray(frames * 2)
            val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frames) {
                val left = inBuf.getShort(i * 4).toInt()
                val right = inBuf.getShort(i * 4 + 2).toInt()
                outBuf.putShort(((left + right) / 2).toShort())
            }
            out
        }
    }

    private fun mixPcm16(a: ByteArray, b: ByteArray): ByteArray {
        val len = max(a.size, b.size)
        val alignedLen = (len / 2) * 2
        val out = ByteArray(alignedLen)
        val bufA = ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN)
        val bufB = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        var i = 0
        while (i < alignedLen) {
            val sA = if (i + 1 < a.size) bufA.getShort(i).toInt() else 0
            val sB = if (i + 1 < b.size) bufB.getShort(i).toInt() else 0
            val mixed = ((sA + sB) * 0.72f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outBuf.putShort(mixed.toShort())
            i += 2
        }
        return out
    }

    private fun startMuxerIfReady() {
        val audioReady = !audioTrackRequired || audioTrackIndex != -1
        val videoReady = videoTrackIndex != -1

        if (audioReady && videoReady && !muxerStarted) {
            muxer?.start()
            muxerStarted = true
            // Request an immediate keyframe so playback starts cleanly with video right at 00:00!
            try {
                val params = Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                }
                videoEncoder?.setParameters(params)
            } catch (_: Exception) {
            }
            AudioDiagnostics.log("MUXER", "MediaMuxer iniciado (vídeo=$videoTrackIndex, áudio=$audioTrackIndex)")
        }
    }

    private fun normalizeSampleRate(rate: Int): Int = if (rate == 48000) 48000 else 44100
    private fun normalizeChannelCount(channels: Int): Int = if (channels == 2) 2 else 1
}