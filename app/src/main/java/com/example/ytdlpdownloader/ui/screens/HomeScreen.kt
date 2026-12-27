package com.example.ytdlpdownloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import com.example.ytdlpdownloader.model.AppSettings
import com.example.ytdlpdownloader.model.EngineState
import com.example.ytdlpdownloader.model.MediaFormat
import com.example.ytdlpdownloader.model.VideoQuality

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    engineState: EngineState,
    settings: AppSettings,
    pendingSharedUrl: String?,
    onSharedUrlConsumed: () -> Unit,
    onStartDownload: (url: String, format: MediaFormat, quality: VideoQuality, allowPlaylist: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var urlText by rememberSaveable { mutableStateOf("") }
    var selectedFormat by rememberSaveable { mutableStateOf(MediaFormat.MP4) }
    var selectedQuality by rememberSaveable { mutableStateOf(VideoQuality.P1080) }
    var allowPlaylist by rememberSaveable { mutableStateOf(settings.allowPlaylistDefault) }

    LaunchedEffect(pendingSharedUrl) {
        if (!pendingSharedUrl.isNullOrBlank()) {
            urlText = pendingSharedUrl
            onSharedUrlConsumed()
        }
    }

    LaunchedEffect(settings.allowPlaylistDefault) {
        allowPlaylist = settings.allowPlaylistDefault
    }

    val isReady = engineState is EngineState.Ready

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        EngineStatusCard(engineState)

        OutlinedTextField(
            value = urlText,
            onValueChange = { urlText = it },
            label = { Text("Enlace de video o audio") },
            placeholder = { Text("https://youtu.be/...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                Row {
                    if (urlText.isNotEmpty()) {
                        IconButton(onClick = { urlText = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Limpiar")
                        }
                    }
                    IconButton(onClick = {
                        clipboard.getText()?.text?.let { pasted ->
                            val extracted = UrlExtractor.extractFirstUrl(pasted) ?: pasted.trim()
                            urlText = extracted
                        }
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Pegar")
                    }
                }
            }
        )

        Text("Formato de salida", style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            MediaFormat.entries.forEachIndexed { index, format ->
                SegmentedButton(
                    selected = selectedFormat == format,
                    onClick = { selectedFormat = format },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = MediaFormat.entries.size
                    ),
                    icon = {
                        Icon(
                            imageVector = if (format == MediaFormat.MP4) Icons.Default.VideoFile else Icons.Default.MusicNote,
                            contentDescription = null
                        )
                    }
                ) {
                    Text(if (format == MediaFormat.MP4) "Video (MP4)" else "Audio (MP3)")
                }
            }
        }

        if (selectedFormat == MediaFormat.MP4) {
            Text("Calidad de video (prioriza H.264 + AAC)", style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VideoQuality.entries.forEach { quality ->
                    FilterChip(
                        selected = selectedQuality == quality,
                        onClick = { selectedQuality = quality },
                        label = { Text(quality.label) }
                    )
                }
            }
        } else {
            Text(
                text = "Se extraerá en MP3 con metadatos y carátula incrustados (--embed-metadata --embed-thumbnail).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Descargar lista completa", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = if (allowPlaylist) "Se enviará --yes-playlist" else "Desactivado (--no-playlist por defecto)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = allowPlaylist,
                onCheckedChange = { allowPlaylist = it }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = {
                val targetUrl = UrlExtractor.extractFirstUrl(urlText) ?: urlText.trim()
                if (targetUrl.isNotBlank()) {
                    onStartDownload(targetUrl, selectedFormat, selectedQuality, allowPlaylist)
                    urlText = ""
                }
            },
            enabled = isReady && urlText.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(Icons.Default.Download, contentDescription = null)
            Spacer(modifier = Modifier.padding(4.dp))
            Text("Descargar ahora")
        }
    }
}

@Composable
private fun EngineStatusCard(engineState: EngineState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = when (engineState) {
                is EngineState.Error -> MaterialTheme.colorScheme.errorContainer
                is EngineState.Ready -> MaterialTheme.colorScheme.secondaryContainer
                EngineState.Initializing -> MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (engineState) {
                EngineState.Initializing -> {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                    Text("Inicializando yt-dlp y FFmpeg...", style = MaterialTheme.typography.bodyMedium)
                }
                is EngineState.Ready -> {
                    Text(
                        text = "Motor listo • yt-dlp ${engineState.ytDlpVersion ?: "integrado"}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                is EngineState.Error -> {
                    Text(
                        text = "Error de motor: ${engineState.message}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

object UrlExtractor {
    private val URL_REGEX = Regex("https?://[^\\s]+")
    fun extractFirstUrl(text: String): String? = URL_REGEX.find(text)?.value?.trim()
}
