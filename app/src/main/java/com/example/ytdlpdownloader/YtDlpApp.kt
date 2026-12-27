package com.example.ytdlpdownloader

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.example.ytdlpdownloader.data.AppPreferences
import com.example.ytdlpdownloader.model.EngineState
import com.example.ytdlpdownloader.service.DownloadStateHolder
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class YtDlpApp : Application() {

    lateinit var preferences: AppPreferences
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        createNotificationChannel()
        observePersistence()
        initializeEngine()
    }

    private fun observePersistence() {
        appScope.launch {
            preferences.settingsFlow.collectLatest { settings ->
                DownloadStateHolder.setSettings(settings)
            }
        }
        appScope.launch {
            preferences.historyFlow.collectLatest { items ->
                DownloadStateHolder.setHistory(items)
            }
        }
    }

    private fun initializeEngine() {
        appScope.launch {
            DownloadStateHolder.setEngineState(EngineState.Initializing)
            try {
                YoutubeDL.getInstance().init(this@YtDlpApp)
                FFmpeg.getInstance().init(this@YtDlpApp)
                val version = YoutubeDL.getInstance().version(this@YtDlpApp)
                DownloadStateHolder.setEngineState(EngineState.Ready(version))
            } catch (e: Exception) {
                DownloadStateHolder.setEngineState(
                    EngineState.Error(e.message ?: "Error inicializando yt-dlp / FFmpeg")
                )
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                "Descargas",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progreso de descargas y actualizaciones de yt-dlp"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "ytdlp_downloads_channel"
    }
}
