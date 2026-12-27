package com.example.ytdlpdownloader.storage

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.ytdlpdownloader.model.MediaFormat
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class SavedMediaResult(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

object StorageHelper {

    private const val APP_SUBFOLDER = "VeloDrop"

    fun createTaskTempDir(context: Context, taskId: String): File {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
        val dir = File(baseDir, "tmp_$taskId")
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        if (!dir.mkdirs()) {
            throw IOException("No se pudo crear el directorio temporal: ${dir.absolutePath}")
        }
        return dir
    }

    fun deleteTempDir(dir: File?) {
        runCatching {
            if (dir != null && dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    fun findDownloadedMediaFiles(tempDir: File, format: MediaFormat): List<File> {
        val targetExt = if (format == MediaFormat.MP3) "mp3" else "mp4"
        val allFiles = tempDir.walkTopDown().filter { it.isFile }.toList()
        val exact = allFiles.filter { it.extension.equals(targetExt, ignoreCase = true) }
        if (exact.isNotEmpty()) return exact.sortedBy { it.name }

        val mediaExts = setOf("mp4", "mkv", "webm", "mov", "m4a", "mp3", "opus", "ogg")
        return allFiles
            .filter { it.extension.lowercase() in mediaExts && !it.name.endsWith(".part") }
            .sortedBy { it.name }
    }

    suspend fun saveToDestination(
        context: Context,
        sourceFile: File,
        format: MediaFormat,
        customSafTreeUri: String?
    ): SavedMediaResult {
        val mimeType = resolveMimeType(sourceFile, format)
        val safeName = sanitizeFileName(sourceFile.name)

        if (!customSafTreeUri.isNullOrBlank()) {
            val treeUri = Uri.parse(customSafTreeUri)
            return saveToSaf(context, sourceFile, safeName, mimeType, treeUri)
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToMediaStoreApi29Plus(context, sourceFile, safeName, mimeType, format)
        } else {
            saveToLegacyPublicDir(context, sourceFile, safeName, mimeType, format)
        }
    }

    private fun saveToSaf(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        treeUri: Uri
    ): SavedMediaResult {
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("No se pudo acceder a la carpeta SAF seleccionada.")

        if (!tree.canWrite()) {
            throw IOException("Sin permisos de escritura en la carpeta SAF. Vuelve a seleccionarla en Configuración.")
        }

        val targetName = ensureUniqueSafName(tree, displayName)
        val docFile = tree.createFile(mimeType, targetName)
            ?: throw IOException("No se pudo crear el archivo en la carpeta SAF.")

        val outputStream = context.contentResolver.openOutputStream(docFile.uri)
            ?: throw IOException("No se pudo abrir el stream de salida para SAF.")

        try {
            FileInputStream(sourceFile).use { input ->
                outputStream.use { output ->
                    input.copyTo(output)
                }
            }
        } catch (e: Exception) {
            runCatching { docFile.delete() }
            throw e
        }

        return SavedMediaResult(
            uri = docFile.uri,
            displayName = docFile.name ?: targetName,
            mimeType = mimeType,
            sizeBytes = sourceFile.length()
        )
    }

    private fun saveToMediaStoreApi29Plus(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        format: MediaFormat
    ): SavedMediaResult {
        val resolver = context.contentResolver
        val (collectionUri, relativePath) = if (format == MediaFormat.MP3) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/$APP_SUBFOLDER"
        } else {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/$APP_SUBFOLDER"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collectionUri, values)
            ?: throw IOException("No se pudo crear la entrada en MediaStore.")

        try {
            resolver.openOutputStream(itemUri)?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(output)
                }
            } ?: throw IOException("No se pudo abrir el stream de salida de MediaStore.")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw e
        }

        return SavedMediaResult(
            uri = itemUri,
            displayName = displayName,
            mimeType = mimeType,
            sizeBytes = sourceFile.length()
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun saveToLegacyPublicDir(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        format: MediaFormat
    ): SavedMediaResult {
        val baseDir = if (format == MediaFormat.MP3) {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        } else {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }
        val targetDir = File(baseDir, APP_SUBFOLDER).apply { mkdirs() }
        val targetFile = ensureUniqueFile(targetDir, displayName)

        sourceFile.inputStream().use { input ->
            targetFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        val scannedUri = suspendCancellableCoroutine<Uri> { cont ->
            MediaScannerConnection.scanFile(
                context,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType)
            ) { _, uri ->
                if (cont.isActive) {
                    cont.resume(uri ?: Uri.fromFile(targetFile))
                }
            }
        }

        return SavedMediaResult(
            uri = scannedUri,
            displayName = targetFile.name,
            mimeType = mimeType,
            sizeBytes = targetFile.length()
        )
    }

    private fun resolveMimeType(file: File, format: MediaFormat): String {
        return when (file.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "opus" -> "audio/opus"
            "ogg" -> "audio/ogg"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            else -> if (format == MediaFormat.MP3) "audio/mpeg" else "video/mp4"
        }
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
            .trim()
            .ifBlank { "media_${System.currentTimeMillis()}" }
    }

    private fun ensureUniqueSafName(tree: DocumentFile, name: String): String {
        if (tree.findFile(name) == null) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (counter < 999) {
            val candidate = "$base ($counter)$ext"
            if (tree.findFile(candidate) == null) return candidate
            counter++
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    private fun ensureUniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (counter < 999) {
            candidate = File(dir, "$base ($counter)$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
        return File(dir, "${base}_${System.currentTimeMillis()}$ext")
    }
}
