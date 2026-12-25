package com.example.server

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.StatFs
import android.util.LruCache
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class FileInfo(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
    val canRead: Boolean,
    val canWrite: Boolean,
    val mimeType: String
) {
    fun toJson(): JSONObject {
        val json = JSONObject()
        json.put("name", name)
        json.put("path", path)
        json.put("isDir", isDir)
        json.put("size", size)
        json.put("modified", modified)
        json.put("canRead", canRead)
        json.put("canWrite", canWrite)
        json.put("mimeType", mimeType)
        return json
    }
}

data class StorageStats(
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
    val usedPercent: Int
) {
    fun toJson(): JSONObject {
        val json = JSONObject()
        json.put("totalBytes", totalBytes)
        json.put("freeBytes", freeBytes)
        json.put("usedBytes", usedBytes)
        json.put("usedPercent", usedPercent)
        return json
    }
}

data class ThumbnailResult(
    val bytes: ByteArray,
    val etag: String
)

class FileManagerEngine(private val context: Context, var customRoot: File? = null) {

    @Volatile
    var showHiddenFiles: Boolean = false

    // In-memory LRU thumbnail cache sized to 1/16th of JVM heap (clamped between 4 MB and 16 MB)
    private val thumbnailCache: LruCache<String, ByteArray> = run {
        val maxKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 16L)
            .toInt()
            .coerceIn(4 * 1024, 16 * 1024)
        object : LruCache<String, ByteArray>(maxKb) {
            override fun sizeOf(key: String, value: ByteArray): Int {
                return (value.size / 1024).coerceAtLeast(1)
            }
        }
    }

    val rootDir: File
        get() = customRoot?.takeIf { it.exists() && it.isDirectory } ?: Environment.getExternalStorageDirectory()

    fun clearThumbnailCache() {
        thumbnailCache.evictAll()
    }

    fun evictThumbnailForFile(file: File) {
        val prefix = try {
            "${file.canonicalPath}:"
        } catch (_: Exception) {
            "${file.absolutePath}:"
        }
        val keys = thumbnailCache.snapshot().keys
        for (key in keys) {
            if (key.startsWith(prefix)) {
                thumbnailCache.remove(key)
            }
        }
    }

    fun scanMedia(file: File) {
        scanMedia(listOf(file))
    }

    fun scanMedia(files: List<File>) {
        if (files.isEmpty()) return
        val paths = files.map { it.absolutePath }.toTypedArray()
        try {
            MediaScannerConnection.scanFile(context, paths, null, null)
        } catch (_: Exception) {}
    }

    /**
     * Returns a non-conflicting destination File inside [parentDir] by appending " (1)", " (2)", etc.
     * if a file or directory with [desiredName] already exists.
     */
    fun getUniqueFile(parentDir: File, desiredName: String): File {
        val candidate = File(parentDir, desiredName)
        if (!candidate.exists()) return candidate

        val dotIndex = desiredName.lastIndexOf('.')
        val hasExt = dotIndex > 0 && dotIndex < desiredName.length - 1
        val baseName = if (hasExt) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (hasExt) desiredName.substring(dotIndex) else ""

        var counter = 1
        while (counter <= 9999) {
            val nextCandidate = File(parentDir, "$baseName ($counter)$ext")
            if (!nextCandidate.exists()) return nextCandidate
            counter++
        }
        return File(parentDir, "${baseName}_${System.currentTimeMillis()}$ext")
    }

    /**
     * Resolves a relative or absolute virtual path into a safe File.
     * Prevents path traversal attacks escaping outside rootDir.
     */
    fun resolveFile(rawPath: String): File {
        val decoded = try {
            URLDecoder.decode(rawPath, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            rawPath
        }

        val cleaned = decoded.trim().replace('\\', '/')
        val relative = if (cleaned.startsWith("/")) cleaned.substring(1) else cleaned

        val target = if (relative.isEmpty()) rootDir else File(rootDir, relative)

        // Strict canonical path traversal check
        val canonicalRoot = rootDir.canonicalFile.canonicalPath
        val canonicalTarget = target.canonicalFile.canonicalPath

        if (canonicalTarget != canonicalRoot && !canonicalTarget.startsWith(canonicalRoot + File.separator)) {
            return rootDir
        }
        return target
    }

    /**
     * Strips path separators and traversal components from uploaded filenames.
     */
    fun sanitizeFileName(rawName: String): String {
        val stripped = rawName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("\u0000", "")
            .trim()
        if (stripped.isEmpty() || stripped == "." || stripped == "..") {
            return "upload_${System.currentTimeMillis()}"
        }
        return stripped
    }

    fun isPathAllowed(file: File): Boolean {
        val canonicalRoot = rootDir.canonicalFile.canonicalPath
        val canonicalTarget = file.canonicalFile.canonicalPath
        return canonicalTarget == canonicalRoot || canonicalTarget.startsWith(canonicalRoot + File.separator)
    }

    fun getRelativePath(file: File): String {
        val rootPath = rootDir.canonicalFile.canonicalPath
        val targetPath = file.canonicalFile.canonicalPath
        if (targetPath == rootPath) return "/"
        if (targetPath.startsWith(rootPath + File.separator)) {
            val rel = targetPath.substring(rootPath.length).replace('\\', '/')
            return if (rel.startsWith("/")) rel else "/$rel"
        }
        return "/"
    }

    fun listFiles(relativePath: String): List<FileInfo> {
        val targetDir = resolveFile(relativePath)
        if (!targetDir.exists() || !targetDir.isDirectory) {
            return emptyList()
        }

        val files = targetDir.listFiles() ?: return emptyList()
        val includeHidden = showHiddenFiles

        val result = ArrayList<FileInfo>(files.size)
        for (file in files) {
            val name = file.name
            if (!includeHidden && name.startsWith(".")) continue
            val isDir = file.isDirectory
            val size = if (isDir) 0L else file.length()
            val modified = file.lastModified()
            val canRead = file.canRead()
            val canWrite = file.canWrite()
            val mime = if (isDir) "inode/directory" else getMimeType(file)

            result.add(
                FileInfo(
                    name = name,
                    path = getRelativePath(file),
                    isDir = isDir,
                    size = size,
                    modified = modified,
                    canRead = canRead,
                    canWrite = canWrite,
                    mimeType = mime
                )
            )
        }
        return result
    }

    fun createDirectory(parentRelPath: String, dirName: String): Boolean {
        val parent = resolveFile(parentRelPath)
        if (!parent.exists() || !parent.isDirectory) return false
        val cleanName = dirName.replace("/", "").replace("\\", "").trim()
        if (cleanName.isEmpty() || cleanName == "." || cleanName == "..") return false
        val newDir = File(parent, cleanName)
        if (!isPathAllowed(newDir)) return false
        return newDir.mkdirs() || newDir.exists()
    }

    fun deleteItems(paths: List<String>): Int {
        var count = 0
        val toScan = mutableListOf<File>()
        for (p in paths) {
            val file = resolveFile(p)
            if (file == rootDir) continue // Do not delete root directory
            if (file.exists()) {
                val isDir = file.isDirectory
                evictThumbnailForFile(file)
                if (file.deleteRecursively()) {
                    count++
                    toScan.add(file)
                    if (isDir) {
                        // Evict any cached thumbnails inside deleted directory
                        clearThumbnailCache()
                    }
                }
            }
        }
        scanMedia(toScan)
        return count
    }

    fun renameItem(rawPath: String, newName: String): Boolean {
        val target = resolveFile(rawPath)
        if (!target.exists() || target == rootDir) return false
        val cleanName = newName.replace("/", "").replace("\\", "").trim()
        if (cleanName.isEmpty() || cleanName == "." || cleanName == "..") return false
        val destination = File(target.parentFile, cleanName)
        if (!isPathAllowed(destination)) return false
        if (destination.exists() && destination.canonicalPath != target.canonicalPath) return false
        evictThumbnailForFile(target)
        val ok = target.renameTo(destination)
        if (ok) {
            scanMedia(listOf(target, destination))
        }
        return ok
    }

    fun moveItems(sources: List<String>, destDirRel: String): Int {
        val destFolder = resolveFile(destDirRel)
        if (!destFolder.exists() || !destFolder.isDirectory) return 0

        var count = 0
        val toScan = mutableListOf<File>()
        for (src in sources) {
            val file = resolveFile(src)
            if (!file.exists() || file == rootDir) continue
            if (file.parentFile?.canonicalPath == destFolder.canonicalPath) continue
            val destFile = getUniqueFile(destFolder, file.name)
            if (isPathAllowed(destFile)) {
                evictThumbnailForFile(file)
                if (file.renameTo(destFile)) {
                    count++
                    toScan.add(file)
                    toScan.add(destFile)
                }
            }
        }
        scanMedia(toScan)
        return count
    }

    fun copyItems(sources: List<String>, destDirRel: String): Int {
        val destFolder = resolveFile(destDirRel)
        if (!destFolder.exists() || !destFolder.isDirectory) return 0

        var count = 0
        val toScan = mutableListOf<File>()
        for (src in sources) {
            val file = resolveFile(src)
            if (!file.exists() || file == rootDir) continue
            val destFile = getUniqueFile(destFolder, file.name)
            if (!isPathAllowed(destFile)) continue
            try {
                if (file.isDirectory) {
                    file.copyRecursively(destFile, overwrite = false)
                } else {
                    file.copyTo(destFile, overwrite = false)
                }
                count++
                toScan.add(destFile)
            } catch (_: Exception) {}
        }
        scanMedia(toScan)
        return count
    }

    fun readTextFile(relativePath: String, maxBytes: Long = 2 * 1024 * 1024): String {
        val file = resolveFile(relativePath)
        if (!file.exists() || file.isDirectory) return ""
        val length = file.length()
        val toRead = if (length > maxBytes) maxBytes.toInt() else length.toInt()
        val buffer = ByteArray(toRead)
        var offset = 0
        BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE).use { bis ->
            while (offset < toRead) {
                val read = bis.read(buffer, offset, toRead - offset)
                if (read == -1) break
                offset += read
            }
        }
        return String(buffer, 0, offset, StandardCharsets.UTF_8)
    }

    fun saveTextFile(relativePath: String, content: String): Boolean {
        val file = resolveFile(relativePath)
        if (file.isDirectory || !isPathAllowed(file)) return false
        file.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(file), IO_BUFFER_SIZE).use { bos ->
            bos.write(content.toByteArray(StandardCharsets.UTF_8))
            bos.flush()
        }
        evictThumbnailForFile(file)
        scanMedia(file)
        return true
    }

    fun writeZipStream(paths: List<String>, outputStream: OutputStream) {
        val bufferedOut = BufferedOutputStream(outputStream, IO_BUFFER_SIZE)
        val buffer = ByteArray(IO_BUFFER_SIZE)
        ZipOutputStream(bufferedOut).use { zos ->
            // Fast compression level prioritizes Wi-Fi streaming throughput over heavy CPU usage
            zos.setLevel(Deflater.BEST_SPEED)
            for (p in paths) {
                val file = resolveFile(p)
                if (!file.exists()) continue
                addFileToZip("", file, zos, buffer, isTopLevel = true)
            }
            zos.finish()
        }
        bufferedOut.flush()
    }

    private fun addFileToZip(
        parentDir: String,
        file: File,
        zos: ZipOutputStream,
        buffer: ByteArray,
        isTopLevel: Boolean
    ) {
        if (!isTopLevel && !showHiddenFiles && file.name.startsWith(".")) return
        val entryName = if (parentDir.isEmpty()) file.name else "$parentDir/${file.name}"
        if (file.isDirectory) {
            val dirEntry = ZipEntry("$entryName/")
            zos.putNextEntry(dirEntry)
            zos.closeEntry()
            file.listFiles()?.forEach { child ->
                addFileToZip(entryName, child, zos, buffer, isTopLevel = false)
            }
        } else {
            val fileEntry = ZipEntry(entryName)
            zos.putNextEntry(fileEntry)
            FileInputStream(file).use { fis ->
                var read: Int
                while (fis.read(buffer).also { read = it } != -1) {
                    zos.write(buffer, 0, read)
                }
            }
            zos.closeEntry()
        }
    }

    fun getStorageStats(): StorageStats {
        return try {
            val path = rootDir.absolutePath
            val stat = StatFs(path)
            val blockSize = stat.blockSizeLong
            val totalBlocks = stat.blockCountLong
            val availableBlocks = stat.availableBlocksLong

            val total = totalBlocks * blockSize
            val free = availableBlocks * blockSize
            val used = total - free
            val pct = if (total > 0) ((used * 100) / total).toInt() else 0

            StorageStats(total, free, used, pct)
        } catch (_: Exception) {
            StorageStats(0L, 0L, 0L, 0)
        }
    }

    fun getThumbnailEtag(relativePath: String, maxDimension: Int = 320): String? {
        val file = resolveFile(relativePath)
        if (!file.exists() || file.isDirectory) return null
        val key = "${file.canonicalPath}:${file.lastModified()}:${file.length()}:$maxDimension"
        return "\"thumb-${key.hashCode().toUInt().toString(16)}\""
    }

    fun getThumbnail(relativePath: String, maxDimension: Int = 320): ThumbnailResult? {
        val file = resolveFile(relativePath)
        if (!file.exists() || file.isDirectory) return null
        val clampedDim = maxDimension.coerceIn(64, 720)
        val cacheKey = "${file.canonicalPath}:${file.lastModified()}:${file.length()}:$clampedDim"
        val etag = "\"thumb-${cacheKey.hashCode().toUInt().toString(16)}\""

        thumbnailCache.get(cacheKey)?.let { cached ->
            return ThumbnailResult(cached, etag)
        }

        val generated = generateThumbnailBytes(file, clampedDim) ?: return null
        thumbnailCache.put(cacheKey, generated)
        return ThumbnailResult(generated, etag)
    }

    fun getThumbnailBytes(relativePath: String, maxDimension: Int = 320): ByteArray? {
        return getThumbnail(relativePath, maxDimension)?.bytes
    }

    private fun generateThumbnailBytes(file: File, maxDimension: Int): ByteArray? {
        val ext = file.extension.lowercase()

        try {
            if (ext in IMAGE_EXTENSIONS) {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, options)
                val origWidth = options.outWidth
                val origHeight = options.outHeight
                if (origWidth <= 0 || origHeight <= 0) return null

                var sampleSize = 1
                while ((origWidth / sampleSize) > maxDimension * 2 || (origHeight / sampleSize) > maxDimension * 2) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

                val scaledBitmap = if (bitmap.width > maxDimension || bitmap.height > maxDimension) {
                    val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
                    val targetW = if (ratio > 1) maxDimension else (maxDimension * ratio).toInt().coerceAtLeast(1)
                    val targetH = if (ratio > 1) (maxDimension / ratio).toInt().coerceAtLeast(1) else maxDimension
                    Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                } else {
                    bitmap
                }

                val baos = ByteArrayOutputStream(16384)
                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                if (scaledBitmap != bitmap) {
                    bitmap.recycle()
                }
                scaledBitmap.recycle()
                return baos.toByteArray()
            } else if (ext in VIDEO_EXTENSIONS) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    val frame = retriever.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                    if (frame != null) {
                        val ratio = frame.width.toFloat() / frame.height.toFloat()
                        val targetW = if (ratio > 1) maxDimension else (maxDimension * ratio).toInt().coerceAtLeast(1)
                        val targetH = if (ratio > 1) (maxDimension / ratio).toInt().coerceAtLeast(1) else maxDimension
                        val scaled = Bitmap.createScaledBitmap(frame, targetW, targetH, true)
                        val baos = ByteArrayOutputStream(16384)
                        scaled.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                        if (scaled != frame) frame.recycle()
                        scaled.recycle()
                        return baos.toByteArray()
                    }
                } finally {
                    try { retriever.release() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
        return null
    }

    fun getMimeType(file: File): String {
        val ext = file.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (mime != null) return mime

        return when (ext) {
            "json" -> "application/json"
            "js" -> "text/javascript"
            "css" -> "text/css"
            "html", "htm" -> "text/html"
            "txt", "log", "kt", "java", "py", "sh", "md" -> "text/plain"
            "mp4", "mkv", "webm", "mov" -> "video/mp4"
            "mp3", "m4a", "wav", "flac", "ogg" -> "audio/mpeg"
            "jpg", "jpeg", "png", "webp", "gif", "svg" -> "image/jpeg"
            "pdf" -> "application/pdf"
            "zip", "apk" -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    companion object {
        private const val IO_BUFFER_SIZE = 65536
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp")
    }
}
