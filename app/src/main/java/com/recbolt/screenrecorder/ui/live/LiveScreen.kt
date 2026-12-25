package com.recbolt.screenrecorder.ui.live

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recbolt.screenrecorder.streaming.LivePlatform
import com.recbolt.screenrecorder.streaming.LiveStreamConfig
import com.recbolt.screenrecorder.streaming.LiveStreamManager
import com.recbolt.screenrecorder.streaming.LiveStreamStatus
import com.recbolt.screenrecorder.streaming.SecureStreamKeyStorage
import com.recbolt.screenrecorder.streaming.StreamProtocol
import com.recbolt.screenrecorder.streaming.StreamUrlValidator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val storage = remember { SecureStreamKeyStorage(context) }
    val liveState by LiveStreamManager.state.collectAsState()

    var selectedPlatform by remember { mutableStateOf(storage.loadSelectedPlatform()) }
    var serverUrl by remember { mutableStateOf(storage.loadServerUrl(selectedPlatform)) }
    var streamKey by remember { mutableStateOf(storage.loadStreamKey(selectedPlatform)) }
    var showStreamKey by remember { mutableStateOf(false) }
    var savedNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedPlatform) {
        serverUrl = storage.loadServerUrl(selectedPlatform)
        streamKey = storage.loadStreamKey(selectedPlatform)
        savedNotice = null
    }

    val validation = remember(serverUrl, streamKey) {
        StreamUrlValidator.validate(serverUrl, streamKey)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Transmissão ao vivo (RTMP/SRT)") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Architecture notice card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Pipeline modular isolado (base de testes)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "A configuração de Live fica separada do RecordingEngine para não afetar a gravação local. As chaves são armazenadas localmente com criptografia Android Keystore (AES-GCM) e nunca vão para logs.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = {
                            com.recbolt.screenrecorder.memories.LiveMemoryStore.addMemory(
                                context = context,
                                title = "Momento • ${selectedPlatform.displayName}",
                                platform = selectedPlatform.displayName,
                                note = "Salvo direto da aba Live (mesmo sem gravação de tela)."
                            )
                            savedNotice = "Memória da live salva na Galeria → Memórias!"
                        }
                    ) {
                        Text("+ Salvar memória desta Live")
                    }
                }
            }

            // Platform selector
            Text("Plataforma", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LivePlatform.entries.forEach { platform ->
                    FilterChip(
                        selected = selectedPlatform == platform,
                        onClick = {
                            selectedPlatform = platform
                            storage.saveSelectedPlatform(platform)
                        },
                        label = { Text(platform.displayName) }
                    )
                }
            }

            Text(
                text = "Protocolo sugerido: ${selectedPlatform.protocolHint} • Detectado: ${StreamProtocol.detect(serverUrl).label}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = serverUrl,
                onValueChange = {
                    serverUrl = it
                    savedNotice = null
                },
                label = { Text("URL do servidor (RTMP / RTMPS / SRT)") },
                placeholder = { Text("rtmp://... ou srt://...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = streamKey,
                onValueChange = {
                    streamKey = it
                    savedNotice = null
                },
                label = { Text("Stream Key (armazenamento local seguro/oculto)") },
                placeholder = { Text(selectedPlatform.streamKeyHint) },
                singleLine = true,
                visualTransformation = if (showStreamKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showStreamKey = !showStreamKey }) {
                        Icon(
                            imageVector = if (showStreamKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showStreamKey) "Ocultar chave" else "Mostrar chave"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        storage.saveSelectedPlatform(selectedPlatform)
                        storage.saveServerUrl(selectedPlatform, serverUrl)
                        storage.saveStreamKey(selectedPlatform, streamKey)
                        savedNotice = "Credenciais salvas localmente com proteção."
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Salvar")
                }

                OutlinedButton(
                    onClick = {
                        storage.clearCredentials(selectedPlatform)
                        serverUrl = selectedPlatform.defaultServerUrl
                        streamKey = ""
                        savedNotice = "Credenciais desta plataforma removidas."
                    }
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    Text("Limpar")
                }
            }

            if (savedNotice != null) {
                Text(
                    text = savedNotice!!,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            // Pipeline control card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Status do Pipeline", fontWeight = FontWeight.Bold)
                        Text(
                            text = liveState.status.label,
                            color = when (liveState.status) {
                                LiveStreamStatus.ERROR -> MaterialTheme.colorScheme.error
                                LiveStreamStatus.PIPELINE_READY -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }

                    Text(liveState.statusMessage, style = MaterialTheme.typography.bodySmall)
                    if (!validation.isValid) {
                        Text(
                            text = validation.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                storage.saveSelectedPlatform(selectedPlatform)
                                storage.saveServerUrl(selectedPlatform, serverUrl)
                                storage.saveStreamKey(selectedPlatform, streamKey)
                                LiveStreamManager.startSession(
                                    LiveStreamConfig(
                                        platform = selectedPlatform,
                                        serverUrl = serverUrl,
                                        streamKey = streamKey
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Cast, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("Validar / Preparar Live")
                        }

                        if (liveState.status != LiveStreamStatus.IDLE) {
                            Button(
                                onClick = { LiveStreamManager.stopSession() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                            }
                        }
                    }
                }
            }

            // Recent pipeline logs
            if (liveState.logs.isNotEmpty()) {
                Text("Logs do pipeline de Live", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        liveState.logs.take(8).forEach { line ->
                            Text(
                                text = line,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
