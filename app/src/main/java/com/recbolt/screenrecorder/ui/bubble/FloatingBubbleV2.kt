package com.recbolt.screenrecorder.ui.bubble

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.recbolt.screenrecorder.util.RecordingState
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun FloatingBubbleV2(
    onDrag: (Offset) -> Unit,
    onAction: (BubbleAction) -> Unit
) {
    val isPaused by RecordingState.isPaused.collectAsState()
    val recordingTimeMillis by RecordingState.recordingTimeMillis.collectAsState()
    val telemetry by AudioDiagnostics.state.collectAsState()

    val context = LocalContext.current
    val settingsRepository = remember { SettingsRepository(context) }
    val settings by settingsRepository.settingsFlow.collectAsState(initial = SettingsData())

    var isExpanded by remember { mutableStateOf(false) }
    var interactionCounter by remember { mutableIntStateOf(0) }

    LaunchedEffect(isExpanded, interactionCounter) {
        if (isExpanded) {
            delay(8000)
            isExpanded = false
        }
    }

    fun onUserInteraction() {
        interactionCounter++
    }

    val formattedTime = remember(recordingTimeMillis) {
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(recordingTimeMillis)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    Box(
        modifier = Modifier
            .graphicsLayer {
                alpha = settings.bubbleOverallOpacity
            }
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(24.dp))
            .background(
                color = MaterialTheme.colorScheme.surface.copy(alpha = settings.bubbleBackgroundOpacity),
                shape = RoundedCornerShape(24.dp)
            )
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
            .pointerInput(Unit) {
                detectDragGestures { _, dragAmount ->
                    onUserInteraction()
                    onDrag(dragAmount)
                }
            }
            .clickable {
                isExpanded = !isExpanded
                onUserInteraction()
            }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.RadioButtonChecked,
                    contentDescription = "Recording Indicator",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp)
                )

                if (isExpanded) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formattedTime,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.width(4.dp))

                    IconButton(
                        onClick = { onAction(BubbleAction.RESTART_AUDIO); onUserInteraction() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Reiniciar áudio",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (isPaused) {
                        IconButton(
                            onClick = { onAction(BubbleAction.RESUME); onUserInteraction() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, "Resume", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    } else {
                        IconButton(
                            onClick = { onAction(BubbleAction.PAUSE); onUserInteraction() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.Pause, "Pause", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    IconButton(
                        onClick = { onAction(BubbleAction.STOP); onUserInteraction() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Default.Stop, "Stop", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (isExpanded) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OverlayChip(
                        text = telemetry.activeMicSource.shortLabel,
                        onClick = { onAction(BubbleAction.CYCLE_AUDIO_SOURCE); onUserInteraction() }
                    )
                    OverlayChip(
                        text = AudioCaptureDefaults.channelLabel(telemetry.channelCount).take(4),
                        onClick = { onAction(BubbleAction.TOGGLE_CHANNELS); onUserInteraction() }
                    )
                    OverlayChip(
                        text = if (telemetry.sampleRate == 48000) "48k" else "44.1k",
                        onClick = { onAction(BubbleAction.TOGGLE_SAMPLE_RATE); onUserInteraction() }
                    )
                    OverlayChip(
                        text = "Mem+",
                        onClick = { onAction(BubbleAction.SAVE_MEMORY); onUserInteraction() }
                    )
                    Text(
                        text = "U:${telemetry.underrunCount} O:${telemetry.overrunCount}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}