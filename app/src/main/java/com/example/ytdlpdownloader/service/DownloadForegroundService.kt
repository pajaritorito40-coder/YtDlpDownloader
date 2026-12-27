package com.example.ytdlpdownloader.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.ytdlpdownloader.MainActivity
import com.example.ytdlpdownloader.YtDlpApp
import com.example.ytdlpdownloader.model.DownloadHistoryItem
import com.example.ytdlpdownloader.model.DownloadStatus
import com.example.ytdlpdownloader.model.DownloadTask
import com.example.ytdlpdownloader.model.EngineState
import com.example.ytdlpdownloader.model.MediaFormat
import com.example.ytdlpdownloader.model.UpdateChannel
import com.example.ytdlpdownloader.model.UpdateState
import com.example.ytdlpdownloader.model.VideoQuality
import com.example.ytdlpdownloader.storage.StorageHelper
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueChannel = Channel<DownloadTask>(Channel.UNLIMITED)
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val activeWorkCount = AtomicInteger(0)

    private var queueConsumerJob: Job? = null
    private lateinit var notificationManager: NotificationManager

    @Volatile
    private var currentTaskId: String? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        startQueueConsumer()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENQUEUE -> {
                val url = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
                val formatName = intent.getStringExtra(EXTRA_FORMAT) ?: MediaFormat.MP4.name
                val qualityName = intent.getStringExtra(EXTRA_QUALITY) ?: VideoQuality.P1080.name
                val allowPlaylist = intent.getBooleanExtra(EXTRA_ALLOW_PLAYLIST, false)

                if (url.isNotBlank()) {
                    val format = MediaFormat.entries.firstOrNull { it.name == formatName } ?: MediaFormat.MP4
                    val quality = VideoQuality.entries.firstOrNull { it.name == qualityName } ?: VideoQuality.P1080
                    val task = DownloadTask(
                        id = UUID.randomUUID().toString(),
                        url = url,
                        format = format,
                        quality = quality,
                        allowPlaylist = allowPlaylist
                    )
                    DownloadStateHolder.enqueueTask(task)
                    activeWorkCount.incrementAndGet()
                    startAsForeground(buildNotification("En cola: $url", "Preparando descarga...", 0, true, null))
                    queueChannel.trySend(task)
                }
            }

            ACTION_CANCEL -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (!taskId.isNullOrBlank()) {
                    cancelTask(taskId)
                }
            }

            ACTION_UPDATE_YTDLP -> {
                val channelName = intent.getStringExtra(EXTRA_UPDATE_CHANNEL) ?: UpdateChannel.STABLE.name
                val channel = UpdateChannel.entries.firstOrNull { it.name == channelName }
                    ?: UpdateChannel.STABLE
                runUpdateYtDlp(channel)
            }
        }
        return START_NOT_STICKY
    }

    private fun startQueueConsumer() {
        queueConsumerJob = serviceScope.launch {
            for (task in queueChannel) {
                if (cancelledIds.remove(task.id)) {
                    DownloadStateHolder.updateTask(task.id) {
                        it.copy(status = DownloadStatus.CANCELLED, statusMessage = "Cancelada")
                    }
                    onWorkFinished()
                    continue
                }
                executeDownload(task)
                onWorkFinished()
            }
        }
    }

    private fun cancelTask(taskId: String) {
        cancelledIds.add(taskId)
        val isRunning = currentTaskId == taskId
        DownloadStateHolder.updateTask(taskId) {
            it.copy(
                status = DownloadStatus.CANCELLED,
                statusMessage = if (isRunning) "Cancelando proceso..." else "Cancelada"
            )
        }
        if (isRunning) {
            serviceScope.launch {
                runCatching { YoutubeDL.getInstance().destroyProcessById(taskId) }
            }
        }
    }

    private suspend fun executeDownload(task: DownloadTask) {
        currentTaskId = task.id
        var tempDir: File? = null
        val logBuffer = StringBuilder()

        DownloadStateHolder.updateTask(task.id) {
            it.copy(
                status = DownloadStatus.RUNNING,
                progress = 0f,
                statusMessage = "Iniciando yt-dlp..."
            )
        }

        updateNotification(
            buildNotification(
                title = "Descargando (${task.format.name})",
                text = task.url,
                progress = 0,
                indeterminate = true,
                cancelTaskId = task.id
            )
        )

        try {
            val app = application as YtDlpApp
            if (DownloadStateHolder.engineState.value !is EngineState.Ready) {
                throw IllegalStateException("El motor yt-dlp aún no está listo. Espera un momento e intenta de nuevo.")
            }

            tempDir = StorageHelper.createTaskTempDir(this, task.id)
            val request = buildYoutubeDlRequest(task, tempDir)
            var lastNotificationUpdate = 0L
            var currentItemIndex = 0
            var totalItems = 1
            val savedFilePaths = ConcurrentHashMap.newKeySet<String>()
            var lastSavedUri: String? = null
            var lastSavedMime: String? = null
            var lastSavedTitle: String? = null

            val response = YoutubeDL.getInstance().execute(request, task.id) { progress, etaInSeconds, line ->
                val cleanLine = line.trim()
                val snapshotLog = if (cleanLine.isNotBlank()) {
                    synchronized(logBuffer) {
                        logBuffer.appendLine(cleanLine)
                        val text = logBuffer.toString()
                        if (text.length > 6000) text.takeLast(6000) else text
                    }
                } else {
                    synchronized(logBuffer) {
                        val text = logBuffer.toString()
                        if (text.length > 6000) text.takeLast(6000) else text
                    }
                }

                // Detectar progreso de playlist: "[download] Downloading item 7 of 74"
                val playlistMatch = PLAYLIST_ITEM_REGEX.find(cleanLine)
                if (playlistMatch != null) {
                    val idx = playlistMatch.groupValues[1].toIntOrNull()
                    val total = playlistMatch.groupValues[2].toIntOrNull()
                    if (idx != null && total != null) {
                        // Al iniciar el siguiente item, guardar los archivos ya completados del anterior
                        if (idx > currentItemIndex && currentItemIndex > 0) {
                            val activeTempDir = tempDir
                            if (activeTempDir != null) {
                                serviceScope.launch {
                                    flushCompletedFiles(
                                        app = app,
                                        task = task,
                                        tempDir = activeTempDir,
                                        alreadySaved = savedFilePaths
                                    )
                                }
                            }
                        }
                        currentItemIndex = idx
                        totalItems = total
                    }
                }

                val parsedPct = extractPercent(cleanLine)
                val effectivePct = when {
                    progress > 0f -> progress.coerceIn(0f, 100f)
                    parsedPct != null -> parsedPct.coerceIn(0f, 100f)
                    else -> -1f
                }
                val speed = extractSpeed(cleanLine)
                val eta = formatEta(etaInSeconds)
                val rawStage = resolveStageMessage(cleanLine, effectivePct)
                val itemPrefix = if (currentItemIndex > 0 && totalItems > 1) {
                    "[$currentItemIndex/$totalItems] "
                } else {
                    ""
                }
                val stageMessage = rawStage?.let { "$itemPrefix$it" }

                DownloadStateHolder.updateTask(task.id) { current ->
                    if (current.status == DownloadStatus.CANCELLED) current
                    else {
                        val nextProgress = if (effectivePct > 0f) effectivePct else current.progress
                        current.copy(
                            status = DownloadStatus.RUNNING,
                            progress = nextProgress,
                            speedText = speed.ifBlank { current.speedText },
                            etaText = eta.ifBlank { current.etaText },
                            statusMessage = stageMessage ?: current.statusMessage,
                            liveLog = snapshotLog
                        )
                    }
                }

                val now = System.currentTimeMillis()
                if (now - lastNotificationUpdate > 450L) {
                    lastNotificationUpdate = now
                    val shownPct = if (effectivePct > 0f) effectivePct.toInt() else 0
                    val details = buildString {
                        append(stageMessage ?: "${itemPrefix}Procesando...")
                        if (speed.isNotBlank()) append(" • $speed")
                        if (eta.isNotBlank()) append(" • $eta")
                    }
                    updateNotification(
                        buildNotification(
                            title = if (totalItems > 1) {
                                "Descargando ${task.format.name} ($currentItemIndex/$totalItems)"
                            } else {
                                "Descargando (${task.format.name})"
                            },
                            text = details,
                            progress = shownPct,
                            indeterminate = effectivePct <= 0f,
                            cancelTaskId = task.id
                        )
                    )
                }
            }

            if (cancelledIds.contains(task.id)) {
                // Guardar lo que ya alcanzó a terminarse antes de cancelar
                flushCompletedFiles(app, task, tempDir, savedFilePaths)
                DownloadStateHolder.updateTask(task.id) {
                    it.copy(status = DownloadStatus.CANCELLED, statusMessage = "Cancelada")
                }
                return
            }

            if (response.out.isNotBlank()) {
                synchronized(logBuffer) { logBuffer.appendLine(response.out) }
            }
            if (response.err.isNotBlank()) {
                synchronized(logBuffer) { logBuffer.appendLine(response.err) }
            }

            DownloadStateHolder.updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.MOVING,
                    progress = 100f,
                    statusMessage = "Guardando archivos finales..."
                )
            }

            val remainingSaved = flushCompletedFiles(app, task, tempDir, savedFilePaths)
            val totalSaved = savedFilePaths.size
            if (totalSaved == 0 && remainingSaved == 0) {
                throw IllegalStateException("No se encontró ningún archivo descargado en la carpeta temporal.")
            }

            val summary = if (totalSaved > 1) {
                "Completada ($totalSaved archivos)"
            } else {
                "Completada"
            }

            DownloadStateHolder.updateTask(task.id) {
                it.copy(
                    status = DownloadStatus.COMPLETED,
                    progress = 100f,
                    speedText = "",
                    etaText = "",
                    statusMessage = summary
                )
            }

            showResultNotification("Descarga completada", summary, task.id.hashCode())
        } catch (e: Exception) {
            if (cancelledIds.contains(task.id)) {
                DownloadStateHolder.updateTask(task.id) {
                    it.copy(status = DownloadStatus.CANCELLED, statusMessage = "Cancelada")
                }
            } else {
                val fullLog = buildString {
                    appendLine("=== ERROR ===")
                    appendLine(e::class.java.simpleName + ": " + (e.message ?: "Sin mensaje"))
                    appendLine()
                    appendLine("=== STACKTRACE ===")
                    appendLine(e.stackTraceToString())
                    val output = synchronized(logBuffer) { logBuffer.toString() }
                    if (output.isNotBlank()) {
                        appendLine()
                        appendLine("=== SALIDA YT-DLP ===")
                        appendLine(output)
                    }
                }
                DownloadStateHolder.updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        speedText = "",
                        etaText = "",
                        statusMessage = e.message?.take(120) ?: "Error en la descarga",
                        errorLog = fullLog
                    )
                }
                showResultNotification("Error en descarga", e.message ?: "Toca para ver el log", task.id.hashCode())
            }
        } finally {
            cancelledIds.remove(task.id)
            currentTaskId = null
            StorageHelper.deleteTempDir(tempDir)
        }
    }

    private suspend fun flushCompletedFiles(
        app: YtDlpApp,
        task: DownloadTask,
        tempDir: File,
        alreadySaved: MutableSet<String>
    ): Int {
        val targetExt = if (task.format == MediaFormat.MP3) "mp3" else "mp4"
        val candidates = StorageHelper.findDownloadedMediaFiles(tempDir, task.format)
            .filter { file ->
                file.extension.equals(targetExt, ignoreCase = true) &&
                    file.length() > 0L &&
                    !file.name.endsWith(".part") &&
                    !file.name.endsWith(".ytdl") &&
                    alreadySaved.add(file.absolutePath)
            }

        if (candidates.isEmpty()) return 0
        val safUri = DownloadStateHolder.settings.value.customSafTreeUri
        var savedCount = 0

        for (file in candidates) {
            runCatching {
                val saved = StorageHelper.saveToDestination(
                    context = this,
                    sourceFile = file,
                    format = task.format,
                    customSafTreeUri = safUri
                )
                savedCount++
                file.delete()

                app.preferences.addHistoryItem(
                    DownloadHistoryItem(
                        id = UUID.randomUUID().toString(),
                        title = saved.displayName,
                        url = task.url,
                        format = task.format,
                        quality = task.quality,
                        uriString = saved.uri.toString(),
                        mimeType = saved.mimeType,
                        fileSizeBytes = saved.sizeBytes,
                        downloadedAt = System.currentTimeMillis()
                    )
                )

                DownloadStateHolder.updateTask(task.id) { current ->
                    current.copy(
                        title = saved.displayName,
                        outputUri = saved.uri.toString(),
                        mimeType = saved.mimeType
                    )
                }
            }.onFailure {
                // Permitir reintentar al final si el archivo aún estaba siendo escrito por FFmpeg
                alreadySaved.remove(file.absolutePath)
            }
        }
        return savedCount
    }

    private fun buildYoutubeDlRequest(task: DownloadTask, tempDir: File): YoutubeDLRequest {
        return YoutubeDLRequest(task.url).apply {
            addOption("-o", "${tempDir.absolutePath}/%(title).120B [%(id)s].%(ext)s")
            addOption("--newline")
            addOption("--progress")
            addOption("--force-ipv4")
            addOption("--socket-timeout", "15")
            addOption("--retries", "5")
            addOption("--fragment-retries", "5")
            addOption("--retry-sleep", "2")
            addOption("--no-mtime")
            addOption("--restrict-filenames")
            if (!task.allowPlaylist) {
                addOption("--no-playlist")
            } else {
                addOption("--yes-playlist")
                addOption("--ignore-errors")
            }

            when (task.format) {
                MediaFormat.MP4 -> {
                    val formatSelector = when (task.quality) {
                        VideoQuality.P720 ->
                            "bv*[vcodec^=avc1][height<=720]+ba[acodec^=mp4a]/bv*[ext=mp4][height<=720]+ba[ext=m4a]/b[ext=mp4][height<=720]/best[height<=720]/best"
                        VideoQuality.P1080 ->
                            "bv*[vcodec^=avc1][height<=1080]+ba[acodec^=mp4a]/bv*[ext=mp4][height<=1080]+ba[ext=m4a]/b[ext=mp4][height<=1080]/best[height<=1080]/best"
                        VideoQuality.BEST ->
                            "bv*[vcodec^=avc1]+ba[acodec^=mp4a]/bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/best"
                    }
                    addOption("-f", formatSelector)
                    addOption("--merge-output-format", "mp4")
                }

                MediaFormat.MP3 -> {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    // Calidad VBR ~190kbps: excelente calidad en celular, más rápida y liviana que -q 0
                    addOption("--audio-quality", "2")
                    addOption("--embed-metadata")
                    addOption("--embed-thumbnail")
                    // Convertir carátula a JPG liviano en vez de PNG gigante (mucho más rápido y menos peso)
                    addOption("--convert-thumbnails", "jpg")
                    addOption("--ppa", "ThumbnailsConvertor+ffmpeg_o:-q:v 4")
                }
            }
        }
    }

    private fun runUpdateYtDlp(channel: UpdateChannel) {
        activeWorkCount.incrementAndGet()
        startAsForeground(buildNotification("Actualizando yt-dlp", "Canal ${channel.label}...", 0, true, null))
        DownloadStateHolder.setUpdateState(UpdateState.Checking)

        serviceScope.launch {
            try {
                val ytChannel = if (channel == UpdateChannel.NIGHTLY) {
                    YoutubeDL.UpdateChannel.NIGHTLY
                } else {
                    YoutubeDL.UpdateChannel.STABLE
                }
                val status = YoutubeDL.getInstance().updateYoutubeDL(this@DownloadForegroundService, ytChannel)
                val version = YoutubeDL.getInstance().version(this@DownloadForegroundService)
                DownloadStateHolder.setEngineState(EngineState.Ready(version))

                val msg = when (status) {
                    YoutubeDL.UpdateStatus.DONE -> "Actualizado a ${version ?: "la última versión"} (${channel.label})"
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Ya estás al día (${version ?: "OK"})"
                    else -> "Estado: ${status?.name ?: "Desconocido"}"
                }
                DownloadStateHolder.setUpdateState(UpdateState.Done(msg))
                showResultNotification("Actualización yt-dlp", msg, UPDATE_NOTIF_ID)
            } catch (e: Exception) {
                val err = e.message ?: "No se pudo actualizar yt-dlp"
                DownloadStateHolder.setUpdateState(UpdateState.Failed(err))
                showResultNotification("Error al actualizar yt-dlp", err, UPDATE_NOTIF_ID)
            } finally {
                onWorkFinished()
            }
        }
    }

    private fun onWorkFinished() {
        val remaining = activeWorkCount.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            activeWorkCount.set(0)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FOREGROUND_NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notification)
        }
    }

    private fun updateNotification(notification: Notification) {
        notificationManager.notify(FOREGROUND_NOTIF_ID, notification)
    }

    private fun showResultNotification(title: String, text: String, id: Int) {
        val notification = NotificationCompat.Builder(this, YtDlpApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(createOpenAppPendingIntent())
            .build()
        notificationManager.notify(id, notification)
    }

    private fun buildNotification(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean,
        cancelTaskId: String?
    ): Notification {
        val builder = NotificationCompat.Builder(this, YtDlpApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(createOpenAppPendingIntent())

        if (cancelTaskId != null) {
            val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_TASK_ID, cancelTaskId)
            }
            val cancelPi = PendingIntent.getService(
                this,
                cancelTaskId.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelPi)
        }
        return builder.build()
    }

    private fun createOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun extractPercent(line: String): Float? {
        val match = PERCENT_REGEX.find(line) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }

    private fun resolveStageMessage(line: String, effectivePct: Float): String? {
        if (effectivePct > 0f && line.contains("[download]", ignoreCase = true)) {
            return "Descargando ${effectivePct.toInt()}%"
        }
        return when {
            line.contains("ERROR:", ignoreCase = true) -> line.take(120)
            line.contains("[EmbedThumbnail]", ignoreCase = true) ||
                line.contains("ThumbnailsConvertor", ignoreCase = true) -> "Incrustando carátula..."
            line.contains("[Metadata]", ignoreCase = true) -> "Agregando metadatos..."
            line.contains("[ExtractAudio]", ignoreCase = true) -> "Convirtiendo a MP3..."
            line.contains("[Merger]", ignoreCase = true) ||
                line.contains("Merging formats", ignoreCase = true) -> "Uniendo video y audio..."
            line.contains("Downloading webpage", ignoreCase = true) ||
                line.contains("Extracting URL", ignoreCase = true) ||
                line.contains("player API", ignoreCase = true) -> "Obteniendo información del video..."
            line.contains("[info]", ignoreCase = true) -> "Preparando descarga..."
            line.contains("Destination:", ignoreCase = true) -> "Iniciando archivo..."
            line.contains("Got error", ignoreCase = true) ||
                line.contains("Retrying", ignoreCase = true) -> "Reintentando conexión..."
            else -> null
        }
    }

    private fun extractSpeed(line: String): String {
        val match = SPEED_REGEX.find(line)
        return match?.value?.trim().orEmpty()
    }

    private fun formatEta(etaSeconds: Long): String {
        if (etaSeconds <= 0L) return ""
        val h = etaSeconds / 3600
        val m = (etaSeconds % 3600) / 60
        val s = etaSeconds % 60
        return if (h > 0) {
            String.format("%d:%02d:%02d", h, m, s)
        } else {
            String.format("%02d:%02d", m, s)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        queueConsumerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_ENQUEUE = "com.example.ytdlpdownloader.action.ENQUEUE"
        const val ACTION_CANCEL = "com.example.ytdlpdownloader.action.CANCEL"
        const val ACTION_UPDATE_YTDLP = "com.example.ytdlpdownloader.action.UPDATE_YTDLP"

        const val EXTRA_URL = "extra_url"
        const val EXTRA_FORMAT = "extra_format"
        const val EXTRA_QUALITY = "extra_quality"
        const val EXTRA_ALLOW_PLAYLIST = "extra_allow_playlist"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_UPDATE_CHANNEL = "extra_update_channel"

        private const val FOREGROUND_NOTIF_ID = 1001
        private const val UPDATE_NOTIF_ID = 1002
        private val SPEED_REGEX = Regex("\\d+(?:\\.\\d+)?[KMG]?iB/s")
        private val PERCENT_REGEX = Regex("(\\d{1,3}(?:\\.\\d+)?)%")
        private val PLAYLIST_ITEM_REGEX = Regex("Downloading item\\s+(\\d+)\\s+of\\s+(\\d+)", RegexOption.IGNORE_CASE)

        fun enqueue(
            context: Context,
            url: String,
            format: MediaFormat,
            quality: VideoQuality,
            allowPlaylist: Boolean
        ) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_ENQUEUE
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_FORMAT, format.name)
                putExtra(EXTRA_QUALITY, quality.name)
                putExtra(EXTRA_ALLOW_PLAYLIST, allowPlaylist)
            }
            startServiceCompat(context, intent)
        }

        fun cancel(context: Context, taskId: String) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_TASK_ID, taskId)
            }
            startServiceCompat(context, intent)
        }

        fun updateYtDlp(context: Context, channel: UpdateChannel) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_UPDATE_YTDLP
                putExtra(EXTRA_UPDATE_CHANNEL, channel.name)
            }
            startServiceCompat(context, intent)
        }

        private fun startServiceCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
