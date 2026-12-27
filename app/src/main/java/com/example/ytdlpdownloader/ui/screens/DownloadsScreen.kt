package com.example.ytdlpdownloader.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ytdlpdownloader.model.DownloadHistoryItem
import com.example.ytdlpdownloader.model.DownloadStatus
import com.example.ytdlpdownloader.model.DownloadTask

@Composable
fun DownloadsScreen(
    tasks: List<DownloadTask>,
    history: List<DownloadHistoryItem>,
    onCancelTask: (String) -> Unit,
    onRemoveTask: (String) -> Unit,
    onClearFinishedTasks: () -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var logDialogText by remember { mutableStateOf<String?>(null) }

    if (logDialogText != null) {
        AlertDialog(
            onDismissRequest = { logDialogText = null },
            title = { Text("Log completo de error") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = logDialogText.orEmpty(),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(logDialogText.orEmpty()))
                    Toast.makeText(context, "Log copiado al portapapeles", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(Modifier.padding(2.dp))
                    Text("Copiar")
                }
            },
            dismissButton = {
                TextButton(onClick = { logDialogText = null }) {
                    Text("Cerrar")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Cola actual (${tasks.size})", style = MaterialTheme.typography.titleMedium)
                if (tasks.any { it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED }) {
                    TextButton(onClick = onClearFinishedTasks) {
                        Text("Limpiar finalizadas")
                    }
                }
            }
        }

        if (tasks.isEmpty()) {
            item {
                Text(
                    "No hay descargas activas en la cola.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                TaskCard(
                    task = task,
                    onCancel = { onCancelTask(task.id) },
                    onRemove = { onRemoveTask(task.id) },
                    onShowLog = {
                        logDialogText = task.errorLog?.takeIf { it.isNotBlank() } ?: task.liveLog
                    },
                    onOpen = {
                        task.outputUri?.let { uri ->
                            openMediaUri(context, uri, task.mimeType ?: "*/*")
                        }
                    }
                )
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Historial (${history.size})", style = MaterialTheme.typography.titleMedium)
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Text("Vaciar")
                    }
                }
            }
        }

        if (history.isEmpty()) {
            item {
                Text(
                    "Todavía no hay archivos descargados.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(history, key = { it.id }) { item ->
                HistoryCard(
                    item = item,
                    onOpen = { openMediaUri(context, item.uriString, item.mimeType) },
                    onDelete = { onRemoveHistoryItem(item.id) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TaskCard(
    task: DownloadTask,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onShowLog: () -> Unit,
    onOpen: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.title ?: task.url,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = task.format.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.MOVING) {
                if (task.progress > 0f && task.status == DownloadStatus.RUNNING) {
                    LinearProgressIndicator(
                        progress = { (task.progress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            val meta = buildString {
                append(task.statusMessage)
                if (task.speedText.isNotBlank()) append(" • ${task.speedText}")
                if (task.etaText.isNotBlank()) append(" • ETA ${task.etaText}")
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                when (task.status) {
                    DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                        if (task.liveLog.isNotBlank()) {
                            TextButton(onClick = onShowLog) {
                                Icon(Icons.Default.BugReport, contentDescription = null)
                                Spacer(Modifier.padding(2.dp))
                                Text("Ver log")
                            }
                        }
                        TextButton(onClick = onCancel) {
                            Icon(Icons.Default.Cancel, contentDescription = null)
                            Spacer(Modifier.padding(2.dp))
                            Text("Cancelar")
                        }
                    }
                    DownloadStatus.FAILED -> {
                        if (!task.errorLog.isNullOrBlank()) {
                            TextButton(onClick = onShowLog) {
                                Icon(Icons.Default.BugReport, contentDescription = null)
                                Spacer(Modifier.padding(2.dp))
                                Text("Ver log")
                            }
                        }
                        IconButton(onClick = onRemove) {
                            Icon(Icons.Default.Delete, contentDescription = "Quitar")
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        if (!task.outputUri.isNullOrBlank()) {
                            TextButton(onClick = onOpen) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null)
                                Spacer(Modifier.padding(2.dp))
                                Text("Abrir")
                            }
                        }
                        IconButton(onClick = onRemove) {
                            Icon(Icons.Default.Delete, contentDescription = "Quitar")
                        }
                    }
                    else -> {
                        IconButton(onClick = onRemove) {
                            Icon(Icons.Default.Delete, contentDescription = "Quitar")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    item: DownloadHistoryItem,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeMb = item.fileSizeBytes / (1024f * 1024f)
                Text(
                    text = "${item.format.name} • ${String.format("%.1f MB", sizeMb)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onOpen) {
                Icon(Icons.Default.OpenInNew, contentDescription = "Abrir archivo")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar del historial")
            }
        }
    }
}

private fun openMediaUri(context: android.content.Context, uriString: String, mimeType: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uriString), mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "No hay app disponible para abrir este archivo.", Toast.LENGTH_SHORT).show()
    }
}
