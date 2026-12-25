package com.recbolt.screenrecorder.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics

@Composable
fun ActiveRecordingControlsCard(
    onRestartAudio: () -> Unit,
    onCycleAudioSource: () -> Unit,
    onToggleChannels: () -> Unit,
    onToggleSampleRate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telemetry by AudioDiagnostics.state.collectAsState()
    var showLogs by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text("Recuperação rápida de áudio", fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Reinícios: ${telemetry.restartCount}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "Vídeo: ${telemetry.activeVideoEngineLabel} • ${telemetry.activeVideoResolutionLabel}" +
                    if (telemetry.videoFramesWritten > 0L) " • ${telemetry.videoFramesWritten} frames" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                text = "Isolamento: ${telemetry.isolationStatus}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 1-tap restart audio button
            Button(
                onClick = onRestartAudio,
                enabled = !telemetry.isRestartingAudio,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (telemetry.isRestartingAudio) "Reiniciando stream de áudio..." else "Reiniciar stream de áudio (1 toque)")
            }

            // 1-tap route / channel / sample-rate switches
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onCycleAudioSource,
                    modifier = Modifier.weight(1.2f)
                ) {
                    Text(telemetry.activeMicSource.shortLabel, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onToggleChannels,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(AudioCaptureDefaults.channelLabel(telemetry.channelCount), fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onToggleSampleRate,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("${telemetry.sampleRate} Hz", fontSize = 12.sp)
                }
            }

            // Counters row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Underruns: ${telemetry.underrunCount}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text("Overruns: ${telemetry.overrunCount}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text("Drops: ${telemetry.droppedFrameCount}", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }

            Text(
                text = "Preset: ${telemetry.activeSpeedPreset.label} • Foco: ${telemetry.lastAudioFocusState}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { showLogs = !showLogs }) {
                    Text(if (showLogs) "Ocultar logs de áudio (${telemetry.logs.size})" else "Ver logs de áudio (${telemetry.logs.size})")
                }
                if (showLogs && telemetry.logs.isNotEmpty()) {
                    TextButton(onClick = { AudioDiagnostics.clearLogs() }) {
                        Text("Limpar")
                    }
                }
            }

            if (showLogs) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    telemetry.logs.take(12).forEach { entry ->
                        Text(
                            text = "${entry.timestamp} [${entry.tag}] ${entry.message}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
