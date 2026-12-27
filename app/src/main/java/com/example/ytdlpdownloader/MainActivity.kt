package com.example.ytdlpdownloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ytdlpdownloader.model.DownloadStatus
import com.example.ytdlpdownloader.service.DownloadStateHolder
import com.example.ytdlpdownloader.ui.MainViewModel
import com.example.ytdlpdownloader.ui.screens.DownloadsScreen
import com.example.ytdlpdownloader.ui.screens.HomeScreen
import com.example.ytdlpdownloader.ui.screens.SettingsScreen
import com.example.ytdlpdownloader.ui.screens.UrlExtractor
import com.example.ytdlpdownloader.ui.theme.YtDlpTheme

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        handleShareIntent(intent)

        setContent {
            YtDlpTheme {
                MainAppScaffold()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val url = UrlExtractor.extractFirstUrl(sharedText) ?: sharedText.trim()
            if (url.isNotBlank()) {
                DownloadStateHolder.setPendingSharedUrl(url)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainAppScaffold(vm: MainViewModel = viewModel()) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val engineState by vm.engineState.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val pendingSharedUrl by vm.pendingSharedUrl.collectAsStateWithLifecycle()

    val activeCount = tasks.count {
        it.status == DownloadStatus.QUEUED ||
            it.status == DownloadStatus.RUNNING ||
            it.status == DownloadStatus.MOVING
    }

    val titles = listOf("YtDlp Downloader", "Descargas e historial", "Configuración")

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(titles[selectedTab]) })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Home, contentDescription = null) },
                    label = { Text("Inicio") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (activeCount > 0) {
                                    Badge { Text(activeCount.toString()) }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                        }
                    },
                    label = { Text("Descargas") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Ajustes") }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> HomeScreen(
                engineState = engineState,
                settings = settings,
                pendingSharedUrl = pendingSharedUrl,
                onSharedUrlConsumed = vm::consumeSharedUrl,
                onStartDownload = { url, format, quality, allowPlaylist ->
                    vm.startDownload(url, format, quality, allowPlaylist)
                    selectedTab = 1
                },
                modifier = Modifier.padding(innerPadding)
            )
            1 -> DownloadsScreen(
                tasks = tasks,
                history = history,
                onCancelTask = vm::cancelTask,
                onRemoveTask = vm::removeTask,
                onClearFinishedTasks = vm::clearFinishedTasks,
                onRemoveHistoryItem = vm::removeHistoryItem,
                onClearHistory = vm::clearHistory,
                modifier = Modifier.padding(innerPadding)
            )
            2 -> SettingsScreen(
                settings = settings,
                updateState = updateState,
                onSelectChannel = vm::setUpdateChannel,
                onUpdateYtDlp = vm::checkAndUpdateYtDlp,
                onSetSafFolder = vm::setCustomSafFolder,
                onSetAllowPlaylistDefault = vm::setAllowPlaylistDefault,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
