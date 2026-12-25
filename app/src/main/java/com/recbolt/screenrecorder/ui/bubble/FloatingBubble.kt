package com.recbolt.screenrecorder.ui.bubble

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoCameraFront
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recbolt.screenrecorder.audio.AudioCaptureDefaults
import com.recbolt.screenrecorder.audio.AudioDiagnostics
import com.recbolt.screenrecorder.data.model.SettingsData
import com.recbolt.screenrecorder.data.repository.SettingsRepository

@Composable
fun FloatingBubble(
    isRecordingPaused: Boolean,
    onDrag: (Offset) -> Unit,
    onAction: (BubbleAction) -> Unit
) {
    var isExpanded by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val settingsRepository = remember { SettingsRepository(context) }
    val settings by settingsRepository.settingsFlow.collectAsState(initial = SettingsData())
    val telemetry by AudioDiagnostics.state.collectAsState()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.graphicsLayer {
            alpha = settings.bubbleOverallOpacity
        }
    ) {
        Icon(
            imageVector = Icons.Default.VideoCameraFront,
            contentDescription = "Recording Controls",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(56.dp)
                .shadow(elevation = 8.dp, shape = CircleShape)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = settings.bubbleBackgroundOpacity),
                    CircleShape
                )
                .clip(CircleShape)
                .clickable { isExpanded = !isExpanded }
                .pointerInput(Unit) {
                    detectDragGestures { _, dragAmount ->
                        onDrag(dragAmount)
                    }
                }
                .padding(10.dp)
        )

        Spacer(modifier = Modifier.height(6.dp))

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .shadow(elevation = 6.dp, shape = RoundedCornerShape(18.dp))
                    .background(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = settings.bubbleBackgroundOpacity),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isRecordingPaused) {
                        IconButton(onClick = { onAction(BubbleAction.RESUME) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    } else {
                        IconButton(onClick = { onAction(BubbleAction.PAUSE) }) {
                            Icon(Icons.Default.Pause, contentDescription = "Pause", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    IconButton(onClick = { onAction(BubbleAction.RESTART_AUDIO) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reiniciar áudio", tint = MaterialTheme.colorScheme.primary)
                    }

                    IconButton(
                        onClick = { onAction(BubbleAction.STOP) },
                        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop")
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OverlayChip(
                        text = telemetry.activeMicSource.shortLabel,
                        onClick = { onAction(BubbleAction.CYCLE_AUDIO_SOURCE) }
                    )
                    OverlayChip(
                        text = AudioCaptureDefaults.channelLabel(telemetry.channelCount).take(4),
                        onClick = { onAction(BubbleAction.TOGGLE_CHANNELS) }
                    )
                    OverlayChip(
                        text = if (telemetry.sampleRate == 48000) "48k" else "44.1k",
                        onClick = { onAction(BubbleAction.TOGGLE_SAMPLE_RATE) }
                    )
                    OverlayChip(
                        text = "Mem+",
                        onClick = { onAction(BubbleAction.SAVE_MEMORY) }
                    )
                }

                Text(
                    text = "U:${telemetry.underrunCount} O:${telemetry.overrunCount} D:${telemetry.droppedFrameCount}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun OverlayChip(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}