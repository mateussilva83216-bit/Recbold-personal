package com.recbolt.screenrecorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.data.model.RecordingDurationLimit
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.model.StorageLocationMode
import com.recbolt.screenrecorder.data.model.VideoQualityProfile
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.memories.LiveMemoryStore
import com.recbolt.screenrecorder.service.RecordingService
import com.recbolt.screenrecorder.ui.components.ActiveRecordingControlsCard
import com.recbolt.screenrecorder.ui.live.LiveScreen
import com.recbolt.screenrecorder.ui.recordings.RecordingsScreen
import com.recbolt.screenrecorder.ui.settings.SettingsScreen
import com.recbolt.screenrecorder.ui.theme.BrightViolet
import com.recbolt.screenrecorder.ui.theme.DarkVioletCard
import com.recbolt.screenrecorder.ui.theme.DeepPurple
import com.recbolt.screenrecorder.ui.theme.ElectricPurple
import com.recbolt.screenrecorder.ui.theme.ElevatedViolet
import com.recbolt.screenrecorder.ui.theme.ErrorRed
import com.recbolt.screenrecorder.ui.theme.MidnightSurface
import com.recbolt.screenrecorder.ui.theme.ObsidianBlack
import com.recbolt.screenrecorder.ui.theme.PurpleGlow
import com.recbolt.screenrecorder.ui.theme.RecBoltScreenRecorderTheme
import com.recbolt.screenrecorder.ui.theme.SoftLavender
import com.recbolt.screenrecorder.ui.theme.SubtleVioletBorder
import com.recbolt.screenrecorder.util.CodecUtils
import com.recbolt.screenrecorder.util.Constants
import com.recbolt.screenrecorder.util.DisplayUtils
import com.recbolt.screenrecorder.util.RecordingState
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    private lateinit var mediaProjectionManager: MediaProjectionManager

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val serviceIntent = Intent(this, RecordingService::class.java).apply {
                action = Constants.ACTION_START_RECORDING
                putExtra(Constants.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(Constants.EXTRA_RESULT_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        LiveMemoryStore.ensureLoaded(this)

        setContent {
            RecBoltScreenRecorderTheme {
                AppNavigation(
                    startRecording = {
                        mediaProjectionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
                    },
                    stopRecording = { sendServiceAction(Constants.ACTION_STOP_RECORDING) },
                    sendAudioAction = { action -> sendServiceAction(action) }
                )
            }
        }
    }

    private fun sendServiceAction(action: String) {
        val serviceIntent = Intent(this, RecordingService::class.java).apply {
            this.action = action
        }
        startService(serviceIntent)
    }
}

@Composable
fun AppNavigation(
    startRecording: () -> Unit,
    stopRecording: () -> Unit,
    sendAudioAction: (String) -> Unit
) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "home") {
        composable("home") {
            HomeScreen(
                navController = navController,
                startRecording = startRecording,
                stopRecording = stopRecording,
                sendAudioAction = sendAudioAction
            )
        }
        composable(
            route = "recordings?tab={tab}",
            arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })
        ) { backStackEntry ->
            val tab = backStackEntry.arguments?.getInt("tab") ?: 0
            RecordingsScreen(
                onNavigateBack = { navController.popBackStack() },
                initialTab = tab
            )
        }
        composable("settings") {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable("live") {
            LiveScreen(onNavigateBack = { navController.popBackStack() })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    startRecording: () -> Unit,
    stopRecording: () -> Unit,
    sendAudioAction: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsRepository = remember { SettingsRepository(context) }
    val settings by settingsRepository.settingsFlow.collectAsState(initial = SettingsData())
    val memories by LiveMemoryStore.memories.collectAsState()
    val telemetry by com.recbolt.screenrecorder.audio.AudioDiagnostics.state.collectAsState()
    val isRecording by RecordingState.isRecording.collectAsState()
    val recordingTimeMillis by RecordingState.recordingTimeMillis.collectAsState()
    val hevcSupported = remember { CodecUtils.isHevcSupported() }
    val realDisplay = remember(context) { DisplayUtils.getRealDisplayInfo(context) }
    var showHelpSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { LiveMemoryStore.ensureLoaded(context) }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) {
            startRecording()
        } else {
            Toast.makeText(context, "Permissões necessárias não concedidas.", Toast.LENGTH_SHORT).show()
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            navController.navigate("recordings?tab=0")
        } else {
            Toast.makeText(context, "Permissão de armazenamento necessária para ver vídeos.", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerRecordToggle() {
        if (isRecording) {
            stopRecording()
        } else {
            val permissionsToRequest = mutableListOf<String>()
            if (settings.audioSource != AudioCaptureDefaults.SOURCE_MUTED) {
                permissionsToRequest.add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            val allGranted = permissionsToRequest.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
            if (allGranted || permissionsToRequest.isEmpty()) {
                startRecording()
            } else {
                recordPermissionLauncher.launch(permissionsToRequest.toTypedArray())
            }
        }
    }

    fun openGallery(tab: Int) {
        if (tab == 1) {
            navController.navigate("recordings?tab=1")
            return
        }
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            navController.navigate("recordings?tab=0")
        } else {
            storagePermissionLauncher.launch(permission)
        }
    }

    val activeProfile = VideoQualityProfile.fromId(settings.qualityProfileId)
    val storageMode = StorageLocationMode.fromId(settings.storageLocation)
    val durationLimit = RecordingDurationLimit.fromMinutes(settings.durationLimitMinutes)
    val isHevcActive = settings.videoCodec.contains("H.265", ignoreCase = true) ||
        settings.videoCodec.contains("HEVC", ignoreCase = true)
    val estText = VideoQualityProfile.formatGbPerHour(
        VideoQualityProfile.estimateMbPerHour(settings.bitrate, isHevc = isHevcActive)
    )
    val resLabel = if (settings.resolution == "native") {
        "Nativa ${realDisplay.width}x${realDisplay.height}"
    } else {
        settings.resolution
    }

    val formattedTimer = remember(recordingTimeMillis) {
        val totalSec = TimeUnit.MILLISECONDS.toSeconds(recordingTimeMillis)
        String.format(Locale.US, "%02d:%02d:%02d", totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF130E24), ObsidianBlack, ObsidianBlack)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = 86.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            // === TOP BAR (inspired by reference: brand left, sleek pills right) ===
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "RecBolt",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SoftLavender,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(ElevatedViolet)
                            .border(1.dp, SubtleVioletBorder, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TopPillButton(
                        icon = { Icon(Icons.Default.Cast, contentDescription = null, tint = SoftLavender, modifier = Modifier.size(16.dp)) },
                        label = "Live",
                        onClick = { navController.navigate("live") }
                    )
                    TopPillButton(
                        icon = { Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, tint = BrightViolet, modifier = Modifier.size(16.dp)) },
                        label = "Ajuda",
                        onClick = { showHelpSheet = true }
                    )
                }
            }

            // === SLEEK STATUS PILL (inspired by "Eu preciso de ajuda >", zero ads) ===
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(DarkVioletCard)
                    .border(1.dp, SubtleVioletBorder, RoundedCornerShape(18.dp))
                    .clickable { navController.navigate("settings") }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(ElevatedViolet),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                    }
                    Column {
                        Text(
                            text = if (settings.callGameModeEnabled) "Modo Call/Jogo ativo" else "Modo Call/Jogo pausado",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "${activeProfile.label} • ${storageMode.shortLabel} • Limite ${durationLimit.shortLabel}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = SoftLavender)
            }

            Spacer(Modifier.height(10.dp))

            // === CENTER HERO SECTION (exact clean layout from reference, NO ads!) ===
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isRecording) "Gravando agora" else "Grave seu vídeo",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = if (isRecording) {
                        "$formattedTimer • Limite: ${durationLimit.shortLabel} • ${storageMode.shortLabel}"
                    } else {
                        "Configure o gravador, áudio e memória conforme sua preferência e comece a gravar"
                    },
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                Text(
                    text = "$resLabel • ${settings.frameRate} fps • $estText",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SoftLavender,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(ElevatedViolet.copy(alpha = 0.85f))
                        .border(1.dp, SubtleVioletBorder, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )

                Spacer(Modifier.height(4.dp))

                // Big rounded purple gradient CTA button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .shadow(16.dp, RoundedCornerShape(16.dp), ambientColor = PurpleGlow, spotColor = PurpleGlow)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isRecording) {
                                Brush.horizontalGradient(listOf(ErrorRed, Color(0xFFBE123C)))
                            } else {
                                Brush.horizontalGradient(listOf(DeepPurple, ElectricPurple, BrightViolet))
                            }
                        )
                        .clickable { triggerRecordToggle() },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Settings,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = if (isRecording) "Parar gravação" else "Comece a gravar",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                telemetry.lastSavedVideoStatus?.let { status ->
                    Text(
                        text = if (telemetry.lastSavedHasVideo == true) "✅ $status" else "⚠️ $status",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (telemetry.lastSavedHasVideo == true) SoftLavender else ErrorRed,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // === QUICK QUALITY CHIPS (including NATIVA DO CELULAR!) ===
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoQualityProfile.entries.filter { it != VideoQualityProfile.CUSTOM }.forEach { profile ->
                    FilterChip(
                        selected = activeProfile == profile,
                        onClick = {
                            scope.launch { settingsRepository.applyQualityProfile(profile, hevcSupported) }
                        },
                        label = { Text(profile.label, fontSize = 12.sp) }
                    )
                }
            }

            // === ACTIVE RECOVERY PANEL (only when recording) ===
            if (isRecording) {
                ActiveRecordingControlsCard(
                    onRestartAudio = { sendAudioAction(Constants.ACTION_RESTART_AUDIO) },
                    onCycleAudioSource = { sendAudioAction(Constants.ACTION_CYCLE_AUDIO_SOURCE) },
                    onToggleChannels = { sendAudioAction(Constants.ACTION_TOGGLE_AUDIO_CHANNELS) },
                    onToggleSampleRate = { sendAudioAction(Constants.ACTION_TOGGLE_SAMPLE_RATE) }
                )
            }

            // === MEMÓRIAS DAS LIVES CARD (works even without recording!) ===
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = DarkVioletCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SubtleVioletBorder, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Memórias das Lives (${memories.size})", color = Color.White, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Salve momentos mesmo sem estar gravando a tela.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            text = "Ver todas",
                            color = SoftLavender,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { openGallery(1) }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val ts = if (isRecording) recordingTimeMillis else null
                            LiveMemoryStore.addMemory(
                                context = context,
                                title = "",
                                platform = if (isRecording) "Gravação / Live" else "Live (sem gravar)",
                                note = if (isRecording) "Marcado pela tela inicial" else "Salvo sem gravação ativa",
                                recordingTimestampMillis = ts
                            )
                            Toast.makeText(context, "Memória salva em Galeria → Memórias!", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Salvar memória agora (1 toque)")
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }

        // === BOTTOM NAVIGATION BAR WITH GLOWING FLOATING PURPLE RECORD BUTTON ===
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .background(MidnightSurface)
                    .border(width = 1.dp, color = SubtleVioletBorder.copy(alpha = 0.6f))
                    .padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomNavItem(
                    label = "Galeria",
                    selected = true,
                    icon = { Icon(Icons.Default.VideoLibrary, contentDescription = "Galeria", tint = Color.White, modifier = Modifier.size(20.dp)) },
                    onClick = { openGallery(0) }
                )

                Spacer(Modifier.width(72.dp))

                BottomNavItem(
                    label = "Ajustes",
                    selected = false,
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Ajustes", tint = SoftLavender, modifier = Modifier.size(20.dp)) },
                    onClick = { navController.navigate("settings") }
                )
            }

            // Floating glowing center circular purple button
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-24).dp)
                    .size(72.dp)
                    .shadow(18.dp, CircleShape, ambientColor = PurpleGlow, spotColor = BrightViolet)
                    .clip(CircleShape)
                    .background(
                        if (isRecording) {
                            Brush.radialGradient(listOf(ErrorRed, Color(0xFF9F1239)))
                        } else {
                            Brush.radialGradient(listOf(BrightViolet, ElectricPurple, DeepPurple))
                        }
                    )
                    .border(3.dp, SoftLavender.copy(alpha = 0.55f), CircleShape)
                    .clickable { triggerRecordToggle() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.RadioButtonChecked,
                    contentDescription = if (isRecording) "Parar" else "Gravar",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
    }

    if (showHelpSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHelpSheet = false },
            containerColor = MidnightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Ajuda rápida — RecBolt v${BuildConfig.VERSION_NAME}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                HelpLine("Tela gravando só áudio (corrigido):", "Ativamos VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, realinhamento de resolução nativa para o encoder e sincronização de timestamp (PTS) de vídeo e áudio em 00:00.")
                HelpLine("Resolução Nativa do celular:", "Selecione o chip 'Nativa do celular' na Home ou em Ajustes para gravar na resolução real da sua tela.")
                HelpLine("Memórias das Lives:", "Use 'Salvar memória agora' (ou Mem+ na bolha) para marcar momentos mesmo sem gravar vídeo.")
                HelpLine("Cartão SD & Limite de 1h:", "Em Ajustes → Armazenamento, escolha Cartão SD (SAF), limite de tempo (1h padrão) e limite de espaço (2 GB padrão).")
                HelpLine("Modo Call/Jogo & Anti-bug de áudio:", "Use 'Reiniciar stream de áudio' na bolha se o mod de voz/rádio travar o microfone sem precisar parar o vídeo.")
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TopPillButton(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(ElevatedViolet)
            .border(1.dp, SubtleVioletBorder, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        icon()
        Text(text = label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BottomNavItem(
    label: String,
    selected: Boolean,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (selected) ElectricPurple else Color.Transparent)
                .padding(horizontal = 18.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else SoftLavender
        )
    }
}

@Composable
private fun HelpLine(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = SoftLavender, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}