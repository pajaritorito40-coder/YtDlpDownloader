package com.example.ytdlpdownloader.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.ytdlpdownloader.model.AppSettings
import com.example.ytdlpdownloader.model.UpdateChannel
import com.example.ytdlpdownloader.model.UpdateState

@Composable
fun SettingsScreen(
    settings: AppSettings,
    updateState: UpdateState,
    onSelectChannel: (UpdateChannel) -> Unit,
    onUpdateYtDlp: () -> Unit,
    onSetSafFolder: (Uri?) -> Unit,
    onSetAllowPlaylistDefault: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            onSetSafFolder(uri)
        }
    }

    val powerManager = context.getSystemService(PowerManager::class.java)
    val isIgnoringBattery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    } else true

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Motor yt-dlp", style = MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    UpdateChannel.entries.forEachIndexed { index, channel ->
                        SegmentedButton(
                            selected = settings.updateChannel == channel,
                            onClick = { onSelectChannel(channel) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = UpdateChannel.entries.size
                            )
                        ) {
                            Text(channel.label)
                        }
                    }
                }

                Button(
                    onClick = onUpdateYtDlp,
                    enabled = updateState !is UpdateState.Checking,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (updateState is UpdateState.Checking) {
                        CircularProgressIndicator(strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                    }
                    Spacer(Modifier.padding(4.dp))
                    Text("Buscar y actualizar yt-dlp")
                }

                when (updateState) {
                    is UpdateState.Done -> Text(
                        updateState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    is UpdateState.Failed -> Text(
                        updateState.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    else -> Unit
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Destino de descargas", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (settings.customSafTreeUri == null) {
                        "Predeterminado (MediaStore): Downloads/VeloDrop y Music/VeloDrop"
                    } else {
                        "Carpeta personalizada (SAF): ${settings.customSafLabel ?: settings.customSafTreeUri}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { safLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.padding(2.dp))
                        Text("Elegir carpeta SAF")
                    }
                    if (settings.customSafTreeUri != null) {
                        TextButton(onClick = { onSetSafFolder(null) }) {
                            Text("Usar predeterminada")
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Permitir listas por defecto", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Si está apagado, siempre se usará --no-playlist.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.allowPlaylistDefault,
                    onCheckedChange = onSetAllowPlaylistDefault
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.BatteryAlert, contentDescription = null)
                    Text("Ahorro de batería (HyperOS / MIUI)", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = if (isIgnoringBattery) {
                        "La app ya está excluida del ahorro de batería del sistema."
                    } else {
                        "Si tu teléfono corta las descargas en segundo plano (ej. HyperOS / MIUI), excluye esta app de la optimización de batería."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!isIgnoringBattery && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    OutlinedButton(onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }) {
                        Text("Excluir del ahorro de batería")
                    }
                }
            }
        }
    }
}
