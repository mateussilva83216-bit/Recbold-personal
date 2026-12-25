package com.recbolt.screenrecorder.ui.recordings

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import com.recbolt.screenrecorder.data.model.VideoFile
import com.recbolt.screenrecorder.memories.LiveMemory
import com.recbolt.screenrecorder.memories.LiveMemoryStore
import com.recbolt.screenrecorder.ui.theme.DarkVioletCard
import com.recbolt.screenrecorder.ui.theme.ElectricPurple
import com.recbolt.screenrecorder.ui.theme.SoftLavender
import java.util.Locale
import java.util.concurrent.TimeUnit

class RecordingsViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(RecordingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return RecordingsViewModel(application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(
    onNavigateBack: () -> Unit,
    initialTab: Int = 0,
    recordingsViewModel: RecordingsViewModel = viewModel(
        factory = RecordingsViewModelFactory(LocalContext.current.applicationContext as Application)
    )
) {
    val videos by recordingsViewModel.videos.collectAsState(initial = emptyList())
    val pendingIntentSender by recordingsViewModel.pendingIntentSender.collectAsState(initial = null)
    val memories by LiveMemoryStore.memories.collectAsState()
    val context = LocalContext.current

    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var showAddMemoryDialog by remember { mutableStateOf(false) }
    var memoryToEdit by remember { mutableStateOf<LiveMemory?>(null) }

    val videoImageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .build()
    }

    var showDialogFor by remember { mutableStateOf<VideoFile?>(null) }
    var dialogType by remember { mutableStateOf<DialogType?>(null) }
    var videoToPlay by remember { mutableStateOf<VideoFile?>(null) }

    val activityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ -> }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            recordingsViewModel.loadVideos()
        }
    }

    LaunchedEffect(pendingIntentSender) {
        pendingIntentSender?.let { sender ->
            intentSenderLauncher.launch(IntentSenderRequest.Builder(sender).build())
            recordingsViewModel.onIntentSenderHandled()
        }
    }

    LaunchedEffect(Unit) {
        recordingsViewModel.loadVideos()
        LiveMemoryStore.ensureLoaded(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Galeria & Memórias") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 1) {
                FloatingActionButton(
                    onClick = { showAddMemoryDialog = true },
                    containerColor = ElectricPurple,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Nova memória")
                }
            }
        }
    ) { paddingValues ->
        Column(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Vídeos (${videos.size})") },
                    icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Memórias (${memories.size})") },
                    icon = { Icon(Icons.Default.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            if (selectedTab == 0) {
                if (videos.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.VideoLibrary,
                                contentDescription = null,
                                tint = SoftLavender.copy(alpha = 0.6f),
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("Nenhuma gravação ainda.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(videos) { video ->
                            VideoListItem(
                                video = video,
                                imageLoader = videoImageLoader,
                                onPlay = { videoToPlay = video },
                                onShare = {
                                    activityLauncher.launch(
                                        Intent.createChooser(recordingsViewModel.getShareIntent(video.uri), "Compartilhar vídeo")
                                    )
                                },
                                onRename = {
                                    showDialogFor = video
                                    dialogType = DialogType.RENAME
                                },
                                onDelete = {
                                    showDialogFor = video
                                    dialogType = DialogType.DELETE
                                }
                            )
                        }
                    }
                }
            } else {
                if (memories.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.Bookmark,
                                contentDescription = null,
                                tint = SoftLavender.copy(alpha = 0.7f),
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Nenhuma memória salva ainda.",
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Toque em + para registrar momentos das suas lives mesmo sem gravar a tela.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(memories, key = { it.id }) { memory ->
                            MemoryCard(
                                memory = memory,
                                onEdit = { memoryToEdit = memory },
                                onShare = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, memory.toShareText())
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Compartilhar memória"))
                                },
                                onDelete = { LiveMemoryStore.deleteMemory(context, memory.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDialogFor != null && dialogType != null) {
        when (dialogType) {
            DialogType.RENAME -> ActionDialog(
                title = "Renomear vídeo",
                confirmButtonText = "Salvar",
                showTextField = true,
                initialTextFieldValue = showDialogFor!!.name.removeSuffix(".mp4"),
                onConfirm = { newName ->
                    if (!newName.isNullOrBlank()) {
                        recordingsViewModel.renameVideo(showDialogFor!!.uri, newName)
                    }
                    showDialogFor = null
                    dialogType = null
                },
                onDismiss = {
                    showDialogFor = null
                    dialogType = null
                }
            )
            DialogType.DELETE -> ActionDialog(
                title = "Excluir vídeo?",
                confirmButtonText = "Excluir",
                onConfirm = {
                    recordingsViewModel.deleteVideo(showDialogFor!!.uri)
                    showDialogFor = null
                    dialogType = null
                },
                onDismiss = {
                    showDialogFor = null
                    dialogType = null
                }
            )
            null -> {}
        }
    }

    if (showAddMemoryDialog) {
        MemoryEditorDialog(
            titleLabel = "Nova memória da Live",
            initialTitle = "",
            initialPlatform = "Live",
            initialNote = "",
            onDismiss = { showAddMemoryDialog = false },
            onSave = { title, platform, note ->
                LiveMemoryStore.addMemory(context, title = title, platform = platform, note = note)
                showAddMemoryDialog = false
            }
        )
    }

    memoryToEdit?.let { editing ->
        MemoryEditorDialog(
            titleLabel = "Editar memória",
            initialTitle = editing.title,
            initialPlatform = editing.platform,
            initialNote = editing.note,
            onDismiss = { memoryToEdit = null },
            onSave = { title, _, note ->
                LiveMemoryStore.renameMemory(context, editing.id, title, note)
                memoryToEdit = null
            }
        )
    }
    videoToPlay?.let { playing ->
        VideoPlayerDialog(
            video = playing,
            onDismiss = { videoToPlay = null },
            onOpenExternal = {
                activityLauncher.launch(recordingsViewModel.getPlayIntent(playing.uri))
            },
            onShare = {
                activityLauncher.launch(
                    Intent.createChooser(recordingsViewModel.getShareIntent(playing.uri), "Compartilhar vídeo")
                )
            }
        )
    }
}

@Composable
private fun MemoryCard(
    memory: LiveMemory,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(containerColor = DarkVioletCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = memory.title,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Row {
                    IconButton(onClick = onShare, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Share, contentDescription = "Compartilhar", tint = SoftLavender)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Excluir", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = memory.platform,
                    fontSize = 11.sp,
                    color = ElectricPurple,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = memory.formattedDate(),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                memory.formattedRecordingOffset()?.let { offset ->
                    Text(
                        text = "• Vídeo @$offset",
                        fontSize = 11.sp,
                        color = SoftLavender
                    )
                }
            }

            if (memory.note.isNotBlank()) {
                Text(
                    text = memory.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (!memory.isLinkedToVideo) {
                Text(
                    text = "Salva como marcador da live (sem gravação de tela vinculada).",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun MemoryEditorDialog(
    titleLabel: String,
    initialTitle: String,
    initialPlatform: String,
    initialNote: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var platform by remember { mutableStateOf(initialPlatform) }
    var note by remember { mutableStateOf(initialNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleLabel) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Título (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = platform,
                    onValueChange = { platform = it },
                    label = { Text("Plataforma / Jogo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota rápida") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, platform, note) }) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
fun VideoListItem(
    video: VideoFile,
    imageLoader: ImageLoader,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay),
        colors = CardDefaults.cardColors(containerColor = DarkVioletCard),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 116.dp, height = 68.dp)
                    .clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = video.uri,
                    imageLoader = imageLoader,
                    contentDescription = "Miniatura do vídeo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Icon(Icons.Default.PlayArrow, contentDescription = "Reproduzir", tint = Color.White)
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(video.name, maxLines = 2, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "${formatDuration(video.duration)} • ${formatSize(video.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (video.hasVideoTrack) "${video.width}x${video.height} • VÍDEO OK" else "SÓ ÁUDIO (gravação antiga)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (video.hasVideoTrack) SoftLavender else MaterialTheme.colorScheme.error
                )
            }

            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Opções")
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(text = { Text("Compartilhar") }, onClick = { onShare(); showMenu = false })
                    DropdownMenuItem(text = { Text("Renomear") }, onClick = { onRename(); showMenu = false })
                    DropdownMenuItem(text = { Text("Excluir") }, onClick = { onDelete(); showMenu = false })
                }
            }
        }
    }
}

enum class DialogType { RENAME, DELETE }

private fun formatDuration(millis: Long): String {
    val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
    val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.2f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}