package com.example.ytdlpdownloader.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ytdlpdownloader.YtDlpApp
import com.example.ytdlpdownloader.model.MediaFormat
import com.example.ytdlpdownloader.model.UpdateChannel
import com.example.ytdlpdownloader.model.VideoQuality
import com.example.ytdlpdownloader.service.DownloadForegroundService
import com.example.ytdlpdownloader.service.DownloadStateHolder
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as YtDlpApp

    val engineState = DownloadStateHolder.engineState
    val updateState = DownloadStateHolder.updateState
    val tasks = DownloadStateHolder.tasks
    val history = DownloadStateHolder.history
    val settings = DownloadStateHolder.settings
    val pendingSharedUrl = DownloadStateHolder.pendingSharedUrl

    fun consumeSharedUrl() {
        DownloadStateHolder.setPendingSharedUrl(null)
    }

    fun startDownload(
        url: String,
        format: MediaFormat,
        quality: VideoQuality,
        allowPlaylist: Boolean
    ) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        DownloadForegroundService.enqueue(
            context = app,
            url = cleanUrl,
            format = format,
            quality = quality,
            allowPlaylist = allowPlaylist
        )
    }

    fun cancelTask(taskId: String) {
        DownloadForegroundService.cancel(app, taskId)
    }

    fun removeTask(taskId: String) {
        DownloadStateHolder.removeTask(taskId)
    }

    fun clearFinishedTasks() {
        DownloadStateHolder.clearFinishedTasks()
    }

    fun removeHistoryItem(id: String) {
        viewModelScope.launch { app.preferences.removeHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { app.preferences.clearHistory() }
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        viewModelScope.launch { app.preferences.setUpdateChannel(channel) }
    }

    fun setAllowPlaylistDefault(allow: Boolean) {
        viewModelScope.launch { app.preferences.setAllowPlaylistDefault(allow) }
    }

    fun setCustomSafFolder(uri: Uri?) {
        viewModelScope.launch {
            if (uri == null) {
                app.preferences.setCustomSafFolder(null, null)
            } else {
                val label = uri.lastPathSegment?.substringAfter(':') ?: uri.toString()
                app.preferences.setCustomSafFolder(uri.toString(), label)
            }
        }
    }

    fun checkAndUpdateYtDlp() {
        val channel = settings.value.updateChannel
        DownloadForegroundService.updateYtDlp(app, channel)
    }
}
