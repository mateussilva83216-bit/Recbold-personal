package com.recbolt.screenrecorder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.repository.SettingsRepository
import com.recbolt.screenrecorder.service.RecBoltAccessibilityService
import com.recbolt.screenrecorder.service.RecordingService
import com.recbolt.screenrecorder.ui.components.ActiveRecordingControlsCard
import com.recbolt.screenrecorder.ui.live.LiveScreen
import com.recbolt.screenrecorder.ui.recordings.RecordingsScreen
import com.recbolt.screenrecorder.ui.settings.SettingsScreen
import com.recbolt.screenrecorder.ui.theme.RecBoltScreenRecorderTheme
import com.recbolt.screenrecorder.util.Constants
import com.recbolt.screenrecorder.util.RecordingState
import kotlinx.coroutines.launch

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
        composable("recordings") {
            RecordingsScreen(onNavigateBack = { navController.popBackStack() })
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
    val telemetry by AudioDiagnostics.state.collectAsState()

    val isRecording by RecordingState.isRecording.collectAsState()

    val isA11yEnabled = remember(telemetry.accessibilityConnected) {
        RecBoltAccessibilityService.isEnabledInSettings(context) || telemetry.accessibilityConnected
    }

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
            navController.navigate("recordings")
        } else {
            Toast.makeText(context, "Permissão de armazenamento necessária para ver gravações.", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("RecBolt Screen Recorder")
                        Text(
                            text = "Versão pessoal v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { navController.navigate("live") }) {
                        Icon(Icons.Default.Cast, contentDescription = "Live RTMP/SRT")
                    }
                    IconButton(onClick = { navController.navigate("settings") }) {
                        Icon(Icons.Default.Settings, contentDescription = "Configurações")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_VIDEO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }

                if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
                    navController.navigate("recordings")
                } else {
                    storagePermissionLauncher.launch(permission)
                }
            }) {
                Icon(Icons.Default.VideoLibrary, contentDescription = "Ver gravações")
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Primary record button
            Button(
                onClick = {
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
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            ) {
                Text(
                    text = if (isRecording) "Parar gravação" else "Iniciar gravação",
                    style = MaterialTheme.typography.titleLarge
                )
            }

            // Active recording recovery panel
            if (isRecording) {
                ActiveRecordingControlsCard(
                    onRestartAudio = { sendAudioAction(Constants.ACTION_RESTART_AUDIO) },
                    onCycleAudioSource = { sendAudioAction(Constants.ACTION_CYCLE_AUDIO_SOURCE) },
                    onToggleChannels = { sendAudioAction(Constants.ACTION_TOGGLE_AUDIO_CHANNELS) },
                    onToggleSampleRate = { sendAudioAction(Constants.ACTION_TOGGLE_SAMPLE_RATE) }
                )
            }

            // Call / Game mode card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Modo Call / Jogo", fontWeight = FontWeight.Bold)
                            Text(
                                text = "Mantém monitoramento de áudio/foco quando o mod abre chamada/rádio.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.callGameModeEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { settingsRepository.updateCallGameModeEnabled(enabled) }
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isA11yEnabled) "Acessibilidade: Ativa" else "Acessibilidade: Opcional (inativa)",
                            fontSize = 12.sp,
                            color = if (isA11yEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) {
                            Text("Configurar", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Quick 7-preset speed/tempo card
            val currentPreset = AudioSpeedPreset.fromFactor(settings.audioSpeedPreset)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Compensação de áudio (7 presets): ${currentPreset.label}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Atua via reamostragem PCM antes do muxing AAC. Faixa bruta WAV salva como fallback: ${if (settings.keepRawAudioFallback) "Ligado" else "Desligado"}.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AudioSpeedPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = currentPreset == preset,
                                onClick = {
                                    scope.launch { settingsRepository.updateAudioSpeedPreset(preset.factor) }
                                },
                                label = { Text(preset.label, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }

            // Live RTMP/SRT shortcut card
            OutlinedButton(
                onClick = { navController.navigate("live") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Cast, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Live (Twitch, Facebook, Kick, YouTube, Personalizada)")
            }

            // Compact summary footer
            Text(
                text = "Áudio: ${settings.audioSource} • ${settings.micAudioSource} • ${AudioCaptureDefaults.channelLabel(settings.audioChannelCount)} • ${settings.audioSampleRate} Hz",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(48.dp))
        }
    }
}