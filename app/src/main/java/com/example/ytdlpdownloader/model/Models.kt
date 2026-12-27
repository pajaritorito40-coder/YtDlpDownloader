package com.example.ytdlpdownloader.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaFormat {
    MP4,
    MP3
}

@Serializable
enum class VideoQuality(val label: String, val maxHeight: Int?) {
    P720("720p", 720),
    P1080("1080p", 1080),
    BEST("Máxima", null)
}

@Serializable
enum class UpdateChannel(val label: String) {
    STABLE("Stable"),
    NIGHTLY("Nightly")
}

@Serializable
enum class DownloadStatus {
    QUEUED,
    RUNNING,
    MOVING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTask(
    val id: String,
    val url: String,
    val format: MediaFormat,
    val quality: VideoQuality,
    val allowPlaylist: Boolean,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val speedText: String = "",
    val etaText: String = "",
    val statusMessage: String = "En cola...",
    val title: String? = null,
    val outputUri: String? = null,
    val mimeType: String? = null,
    val errorLog: String? = null,
    val liveLog: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class DownloadHistoryItem(
    val id: String,
    val title: String,
    val url: String,
    val format: MediaFormat,
    val quality: VideoQuality,
    val uriString: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val downloadedAt: Long
)

@Serializable
data class AppSettings(
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val customSafTreeUri: String? = null,
    val customSafLabel: String? = null,
    val allowPlaylistDefault: Boolean = false
)

sealed interface EngineState {
    data object Initializing : EngineState
    data class Ready(val ytDlpVersion: String?) : EngineState
    data class Error(val message: String) : EngineState
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Done(val message: String) : UpdateState
    data class Failed(val error: String) : UpdateState
}
