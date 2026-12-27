package com.example.ytdlpdownloader.service

import com.example.ytdlpdownloader.model.AppSettings
import com.example.ytdlpdownloader.model.DownloadHistoryItem
import com.example.ytdlpdownloader.model.DownloadStatus
import com.example.ytdlpdownloader.model.DownloadTask
import com.example.ytdlpdownloader.model.EngineState
import com.example.ytdlpdownloader.model.UpdateState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object DownloadStateHolder {

    private val _engineState = MutableStateFlow<EngineState>(EngineState.Initializing)
    val engineState: StateFlow<EngineState> = _engineState.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _history = MutableStateFlow<List<DownloadHistoryItem>>(emptyList())
    val history: StateFlow<List<DownloadHistoryItem>> = _history.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _pendingSharedUrl = MutableStateFlow<String?>(null)
    val pendingSharedUrl: StateFlow<String?> = _pendingSharedUrl.asStateFlow()

    fun setEngineState(state: EngineState) {
        _engineState.value = state
    }

    fun setUpdateState(state: UpdateState) {
        _updateState.value = state
    }

    fun setHistory(items: List<DownloadHistoryItem>) {
        _history.value = items
    }

    fun setSettings(settings: AppSettings) {
        _settings.value = settings
    }

    fun setPendingSharedUrl(url: String?) {
        _pendingSharedUrl.value = url
    }

    fun enqueueTask(task: DownloadTask) {
        _tasks.update { current -> listOf(task) + current }
    }

    fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    fun removeTask(taskId: String) {
        _tasks.update { list -> list.filterNot { it.id == taskId } }
    }

    fun clearFinishedTasks() {
        _tasks.update { list ->
            list.filter {
                it.status == DownloadStatus.QUEUED ||
                    it.status == DownloadStatus.RUNNING ||
                    it.status == DownloadStatus.MOVING
            }
        }
    }
}
