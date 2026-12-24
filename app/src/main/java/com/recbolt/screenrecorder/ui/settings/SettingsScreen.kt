package com.recbolt.screenrecorder.ui.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.recbolt.screenrecorder.BuildConfig
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.audio.AudioSpeedPreset
import com.recbolt.screenrecorder.audio.MicAudioSourceOption
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.service.RecBoltAccessibilityService
import com.recbolt.screenrecorder.update.UpdateCheckResult
import kotlin.math.roundToInt

/**
 * Settings screen (fixed upstream file swap where RecordingService.kt and SettingsScreen.kt
 * had swapped contents).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModelFactory(LocalContext.current.applicationContext as Application)
    )
) {
    val settings by settingsViewModel.settings.collectAsState(initial = SettingsData())
    val isHevcSupported by settingsViewModel.isHevcSupported.collectAsState()
    val supportedFrameRates by settingsViewModel.supportedFrameRates.collectAsState()
    val showHighFpsWarning by settingsViewModel.showHighFpsWarning.collectAsState()
    val updateState by settingsViewModel.updateState.collectAsState()
    val telemetry by AudioDiagnostics.state.collectAsState()
    val context = LocalContext.current

    var endpointInput by remember { mutableStateOf(settings.updateEndpointUrl) }
    LaunchedEffect(settings.updateEndpointUrl) {
        if (endpointInput != settings.updateEndpointUrl && settings.updateEndpointUrl.isNotBlank()) {
            endpointInput = settings.updateEndpointUrl
        }
    }

    val isA11yEnabled = remember(telemetry.accessibilityConnected) {
        RecBoltAccessibilityService.isEnabledInSettings(context) || telemetry.accessibilityConnected
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(context)) {
            settingsViewModel.updateBubbleEnabled(true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configurações") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
            // === MODO CALL / JOGO & ACESSIBILIDADE ===
            item {
                SettingsGroup(title = "Modo Call / Jogo & Acessibilidade (Teste)") {
                    SwitchSetting(
                        title = "Modo Call / Jogo",
                        subtitle = "Mantém monitoramento de foco de áudio e registra eventos quando o jogo/mod abre rota de voz (ex.: Brasil Roleplay).",
                        checked = settings.callGameModeEnabled,
                        onCheckedChange = { settingsViewModel.updateCallGameModeEnabled(it) }
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isA11yEnabled) {
                                "AccessibilityService: ATIVO (monitorando trocas de app/modo de áudio)"
                            } else {
                                "AccessibilityService: INATIVO (opcional para logs de janela/foco)"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isA11yEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                context.startActivity(intent)
                            }
                        ) {
                            Text("Abrir configurações de Acessibilidade")
                        }

                        if (telemetry.logs.isNotEmpty()) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Últimos eventos (áudio/foco):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    telemetry.logs.take(5).forEach { entry ->
                                        Text(
                                            text = "${entry.timestamp} [${entry.tag}] ${entry.message}",
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
            }

            // === ÁUDIO AVANÇADO & 7 PRESETS ===
            item {
                SettingsGroup(title = "Áudio Avançado & Anti-Bug (Mod / 2 Mics)") {
                    DropdownSetting(
                        title = "Modo de captura de áudio",
                        currentValue = settings.audioSource,
                        options = remember {
                            mutableListOf(
                                AudioCaptureDefaults.SOURCE_MUTED,
                                AudioCaptureDefaults.SOURCE_MICROPHONE
                            ).apply {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    add(AudioCaptureDefaults.SOURCE_INTERNAL)
                                    add(AudioCaptureDefaults.SOURCE_DUAL_ISOLATED)
                                }
                            }
                        },
                        onValueChange = { settingsViewModel.updateAudioSource(it) },
                        subtitle = when (settings.audioSource) {
                            AudioCaptureDefaults.SOURCE_DUAL_ISOLATED ->
                                "Abre Mic e Áudio Interno em streams separados e salva faixas WAV isoladas quando o driver permitir."
                            AudioCaptureDefaults.SOURCE_INTERNAL ->
                                "Captura áudio de outros apps (Android 10+). Alguns jogos/chamadas bloqueiam via flag."
                            else -> null
                        }
                    )

                    val activeMicOption = MicAudioSourceOption.fromId(settings.micAudioSource)
                    DropdownSetting(
                        title = "AudioSource do Microfone (fallback rápido)",
                        currentValue = activeMicOption.label,
                        options = MicAudioSourceOption.entries.map { it.label },
                        onValueChange = { label ->
                            val selected = MicAudioSourceOption.entries.firstOrNull { it.label == label }
                                ?: MicAudioSourceOption.MIC
                            settingsViewModel.updateMicAudioSource(selected.id)
                        },
                        subtitle = "Também alternável em 1 toque na bolha/overlay durante a gravação."
                    )

                    DropdownSetting(
                        title = "Canais de áudio",
                        currentValue = AudioCaptureDefaults.channelLabel(settings.audioChannelCount),
                        options = listOf("Mono", "Estéreo"),
                        onValueChange = { label ->
                            settingsViewModel.updateAudioChannelCount(if (label == "Estéreo") 2 else 1)
                        }
                    )

                    DropdownSetting(
                        title = "Sample Rate forçado",
                        currentValue = "${settings.audioSampleRate} Hz",
                        options = listOf("44100 Hz", "48000 Hz"),
                        onValueChange = { rateStr ->
                            val rate = if (rateStr.startsWith("48000")) 48000 else 44100
                            settingsViewModel.updateAudioSampleRate(rate)
                        },
                        subtitle = "Se o driver rejeitar a taxa/canal selecionado, o app faz fallback automático e registra no log."
                    )

                    SwitchSetting(
                        title = "Isolar faixa interna (WAV separado)",
                        subtitle = "Quando em modo Dual, grava uma cópia WAV só do áudio interno para evitar contaminação por glitch no mic/mod.",
                        checked = settings.separateAudioTracks,
                        onCheckedChange = { settingsViewModel.updateSeparateAudioTracks(it) }
                    )

                    SwitchSetting(
                        title = "Manter faixa bruta WAV de fallback",
                        subtitle = "Salva o PCM original sem alteração caso haja efeito robô ou clock drift após compensação.",
                        checked = settings.keepRawAudioFallback,
                        onCheckedChange = { settingsViewModel.updateKeepRawAudioFallback(it) }
                    )

                    // 7 presets de velocidade/ritmo
                    val currentPreset = AudioSpeedPreset.fromFactor(settings.audioSpeedPreset)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Velocidade / Ritmo do áudio (7 presets): ${currentPreset.label}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Modo: Reamostragem PCM no fluxo antes do muxing AAC (tempo real no encoder). A faixa bruta WAV é mantida como fallback quando ativada.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AudioSpeedPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = currentPreset == preset,
                                    onClick = { settingsViewModel.updateAudioSpeedPreset(preset.factor) },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        Text(
                            text = currentPreset.hint,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                HorizontalDivider()
            }

            // === CONTROLS ===
            item {
                SettingsGroup(title = "Controles e Overlay") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        SwitchSetting(
                            title = "Bolha Flutuante de Controle",
                            subtitle = "Inclui Reiniciar Áudio, troca de rota, Mono/Estéreo, 44.1/48kHz e contador de underrun/overrun.",
                            checked = settings.isBubbleEnabled,
                            onCheckedChange = { isEnabled ->
                                if (isEnabled) {
                                    if (!Settings.canDrawOverlays(context)) {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            "package:${context.packageName}".toUri()
                                        )
                                        overlayPermissionLauncher.launch(intent)
                                    } else {
                                        settingsViewModel.updateBubbleEnabled(true)
                                    }
                                } else {
                                    settingsViewModel.updateBubbleEnabled(false)
                                }
                            }
                        )
                        if (settings.isBubbleEnabled) {
                            DropdownSetting(
                                title = "Estilo da Bolha",
                                currentValue = settings.bubbleStyle,
                                options = listOf("Classic", "Enhanced"),
                                onValueChange = { settingsViewModel.updateBubbleStyle(it) }
                            )
                            SliderSetting(
                                title = "Opacidade do Fundo",
                                value = settings.bubbleBackgroundOpacity,
                                onValueChange = { settingsViewModel.updateBubbleBackgroundOpacity(it) }
                            )
                            SliderSetting(
                                title = "Opacidade Geral",
                                value = settings.bubbleOverallOpacity,
                                onValueChange = { settingsViewModel.updateBubbleOverallOpacity(it) }
                            )
                        }
                    }
                }
                HorizontalDivider()
            }

            // === VIDEO SETTINGS ===
            item {
                SettingsGroup(title = "Vídeo") {
                    DropdownSetting(
                        title = "Codec de Vídeo",
                        currentValue = settings.videoCodec,
                        options = remember(isHevcSupported) {
                            mutableListOf("H.264 (Default)").apply {
                                if (isHevcSupported) add("H.265 (HEVC)")
                            }
                        },
                        onValueChange = { settingsViewModel.updateVideoCodec(it) }
                    )
                    DropdownSetting(
                        title = "Resolução",
                        currentValue = settings.resolution.let { if (it == "native") "Nativa do aparelho" else it },
                        options = listOf("Nativa do aparelho", "1080p", "720p", "480p"),
                        onValueChange = { selectedValue ->
                            val valueToStore = if (selectedValue == "Nativa do aparelho") "native" else selectedValue
                            settingsViewModel.updateResolution(valueToStore)
                        }
                    )
                    DropdownSetting(
                        title = "Orientação",
                        currentValue = settings.orientation,
                        options = listOf("Auto", "Portrait", "Landscape"),
                        onValueChange = { settingsViewModel.updateOrientation(it) }
                    )
                    DropdownSetting(
                        title = "Taxa de quadros (FPS)",
                        currentValue = "${settings.frameRate} fps",
                        options = remember(supportedFrameRates) {
                            supportedFrameRates.map { "$it fps" }
                        },
                        onValueChange = { fpsString ->
                            val fps = fpsString.removeSuffix(" fps").toInt()
                            settingsViewModel.updateFrameRate(fps)
                        },
                        subtitle = if (showHighFpsWarning && settings.frameRate > 60) {
                            "Taxas acima de 60 fps dependem do desempenho do aparelho."
                        } else null
                    )
                    DropdownSetting(
                        title = "Bitrate",
                        currentValue = "${settings.bitrate / 1_000_000} Mbps",
                        options = listOf(
                            "24 Mbps (Ultra)",
                            "16 Mbps (Very High)",
                            "12 Mbps (Very High)",
                            "10 Mbps (High)",
                            "8 Mbps (High)",
                            "5 Mbps (Medium)",
                            "2 Mbps (Low)"
                        ),
                        onValueChange = { bitrateString ->
                            val bitrate = bitrateString.split(" ")[0].toInt() * 1_000_000
                            settingsViewModel.updateBitrate(bitrate)
                        }
                    )
                }
                HorizontalDivider()
            }

            // === SOBRE & UPDATES ===
            item {
                SettingsGroup(title = "Sobre & Updates") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Versão pessoal: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Build voltada para uso próprio (sem foco em Play Store), jogos com chamada/rádio e diagnóstico de áudio.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = endpointInput,
                            onValueChange = { endpointInput = it },
                            label = { Text("Endpoint JSON / Releases do GitHub") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = { settingsViewModel.checkForUpdates(endpointInput) },
                            enabled = updateState !is UpdateCheckResult.Checking,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (updateState is UpdateCheckResult.Checking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Verificando...")
                            } else {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Verificar atualização")
                            }
                        }

                        when (val result = updateState) {
                            is UpdateCheckResult.Idle -> Unit
                            is UpdateCheckResult.Checking -> {
                                Text("Consultando servidor de releases...", fontSize = 12.sp)
                            }
                            is UpdateCheckResult.UpToDate -> {
                                Text(
                                    text = "Você já está atualizado (local: ${result.currentVersion}, remoto: ${result.remoteVersion}).",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            is UpdateCheckResult.UpdateAvailable -> {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Nova versão disponível: ${result.latestVersion}",
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(result.releaseNotes, fontSize = 12.sp)
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(result.downloadUrl))
                                                    )
                                                }
                                            }
                                        ) {
                                            Text("Abrir release / download")
                                        }
                                    }
                                }
                            }
                            is UpdateCheckResult.Error -> {
                                Text(
                                    text = result.message,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        content()
    }
}

@Composable
fun DropdownSetting(
    title: String,
    currentValue: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    subtitle: String? = null
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = true }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(currentValue, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (subtitle != null) {
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun SwitchSetting(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = subtitle,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}

@Composable
fun SliderSetting(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${(value * 100).roundToInt()}%",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0.2f..1.0f,
            steps = 7
        )
    }
}