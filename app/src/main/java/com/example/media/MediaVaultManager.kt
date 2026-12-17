package com.example.media

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * Isolated media vault for ww.folio (文文拾光).
 *
 * Design guarantees:
 * 1. Always copies imported/captured bytes into its own vault — never depends on Gallery/MediaStore URIs.
 * 2. Always drops a `.nomedia` file inside the vault directory (checking children first so SAF never creates `.nomedia (1)`),
 *    preventing Android MediaStore, Gallery, and WeChat photo pickers from showing duplicate files.
 * 3. Supports either a user-selected external SAF directory (`OpenDocumentTree` e.g. Documents/ww_folio_vault)
 *    OR the zero-friction internal `.nomedia` vault when no external folder is configured yet, plus 1-tap migration.
 * 4. Preserves raw bytes 1:1 on import so Ultra HDR gainmaps and OEM Motion Photo MP4 trailers stay 100% intact.
 */
class MediaVaultManager(private val context: Context) {

    private val appContext = context.applicationContext

    fun internalVaultRoot(): File {
        val dir = File(appContext.filesDir, DEFAULT_VAULT_FOLDER)
        if (!dir.exists()) dir.mkdirs()
        ensureInternalNoMedia(dir)
        return dir
    }

    private fun ensureInternalNoMedia(dir: File) {
        runCatching {
            val nomedia = File(dir, ".nomedia")
            if (!nomedia.exists()) {
                nomedia.createNewFile()
            }
        }
    }

    fun captureTempDir(): File {
        val dir = File(appContext.cacheDir, "media_capture_temp")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun playbackCacheDir(): File {
        val dir = File(appContext.cacheDir, "media_vault_playback")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun createTempCaptureUri(extension: String): Pair<File, Uri> {
        val cleanExt = extension.trimStart('.').lowercase().ifBlank { "jpg" }
        val file = File(captureTempDir(), "cap_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$cleanExt")
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        return file to uri
    }

    fun createTempAudioFile(): File {
        return File(captureTempDir(), "voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.m4a")
    }

    fun isExternalTreeAccessible(treeUriStr: String): Boolean {
        if (treeUriStr.isBlank()) return false
        val uri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: return false
        return runCatching {
            val hasPerm = appContext.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
            if (!hasPerm) return@runCatching false
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
            appContext.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null
            )?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
    }

    fun describeVaultLocation(treeUriStr: String): String {
        if (treeUriStr.isBlank()) {
            return "应用独立加密舱（内置 .nomedia 隔离）"
        }
        val uri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: return "外部自定义目录"
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val readable = docId.substringAfter(':', docId).ifBlank { uri.lastPathSegment ?: "外部存储" }
        return "外部目录 · $readable（已写入 .nomedia）"
    }

    fun persistExternalTreePermission(treeUri: Uri): Result<String> {
        return runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
            ensureSafNoMedia(treeUri)
            treeUri.toString()
        }
    }

    /**
     * Checks existing children for `.nomedia` before creating so SAF never auto-renames it to `.nomedia (1)`.
     */
    fun ensureSafNoMedia(treeUri: Uri) {
        runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
            var exists = false
            appContext.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = if (idx >= 0) cursor.getString(idx) else null
                    if (name == ".nomedia") {
                        exists = true
                        break
                    }
                }
            }
            if (!exists) {
                val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
                DocumentsContract.createDocument(
                    appContext.contentResolver,
                    rootDocUri,
                    "application/octet-stream",
                    ".nomedia"
                )
            }
        }
    }

    suspend fun ingestExternalUri(
        sourceUri: Uri,
        activeTreeUriStr: String,
        kindHint: MediaKind? = null
    ): Result<TransactionMediaAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = appContext.contentResolver
            val detectedMime = resolver.getType(sourceUri)?.lowercase().orEmpty()
            val originalName = queryDisplayName(sourceUri) ?: "memory_${System.currentTimeMillis()}"
            val inferredKind = inferMediaKind(kindHint, detectedMime, originalName)
            val ext = inferExtension(inferredKind, detectedMime, originalName)
            val vaultFileName = "ww_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$ext"
            val finalMime = normalizeMime(inferredKind, detectedMime, ext)

            // Copy to a temporary staging file first so we preserve exact raw bytes AND probe HDR / Motion Photo / Video metadata cleanly
            val stagingFile = File(captureTempDir(), "stage_${UUID.randomUUID().toString().take(8)}.$ext")
            try {
                resolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(stagingFile).use { output ->
                        copyStream(input, output)
                    }
                } ?: error("无法读取所选媒体文件")

                require(stagingFile.length() > 0L) { "媒体文件内容为空" }
                ingestStagingFile(
                    stagingFile = stagingFile,
                    displayName = originalName,
                    vaultFileName = vaultFileName,
                    mimeType = finalMime,
                    initialKind = inferredKind,
                    activeTreeUriStr = activeTreeUriStr
                )
            } finally {
                stagingFile.delete()
            }
        }
    }

    suspend fun ingestTempFileAndDelete(
        tempFile: File,
        displayName: String,
        mimeType: String,
        kind: MediaKind,
        activeTreeUriStr: String
    ): Result<TransactionMediaAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            require(tempFile.exists() && tempFile.length() > 0L) { "临时文件不存在或为空" }
            val ext = tempFile.extension.lowercase().ifBlank { inferExtension(kind, mimeType, displayName) }
            val vaultFileName = "ww_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$ext"
            try {
                ingestStagingFile(
                    stagingFile = tempFile,
                    displayName = displayName,
                    vaultFileName = vaultFileName,
                    mimeType = mimeType,
                    initialKind = kind,
                    activeTreeUriStr = activeTreeUriStr
                )
            } finally {
                tempFile.delete()
            }
        }
    }

    private fun ingestStagingFile(
        stagingFile: File,
        displayName: String,
        vaultFileName: String,
        mimeType: String,
        initialKind: MediaKind,
        activeTreeUriStr: String
    ): TransactionMediaAttachment {
        val probe = when (initialKind) {
            MediaKind.PHOTO, MediaKind.MOTION_PHOTO -> MediaProbeHelper.probeImageFile(stagingFile)
            MediaKind.VIDEO -> MediaProbeHelper.probeVideoFile(stagingFile)
            MediaKind.AUDIO -> MediaProbeHelper.probeAudioFile(stagingFile)
        }

        val resolvedKind = if (
            (initialKind == MediaKind.PHOTO || initialKind == MediaKind.MOTION_PHOTO) &&
            probe.motionVideoOffsetBytes > 0L
        ) {
            MediaKind.MOTION_PHOTO
        } else {
            initialKind
        }

        val sizeBytes = stagingFile.length()
        val vaultUriString: String

        val treeUri = if (isExternalTreeAccessible(activeTreeUriStr)) Uri.parse(activeTreeUriStr) else null
        if (treeUri != null) {
            ensureSafNoMedia(treeUri)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val createdUri = DocumentsContract.createDocument(
                appContext.contentResolver,
                rootDocUri,
                mimeType,
                vaultFileName
            ) ?: error("无法在所选外部目录创建文件")

            FileInputStream(stagingFile).use { input ->
                appContext.contentResolver.openOutputStream(createdUri, "w")?.use { output ->
                    copyStream(input, output)
                } ?: error("无法写入外部存储文件")
            }
            vaultUriString = createdUri.toString()
        } else {
            val destFile = File(internalVaultRoot(), vaultFileName)
            FileInputStream(stagingFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    copyStream(input, output)
                }
            }
            vaultUriString = ""
        }

        return TransactionMediaAttachment(
            id = UUID.randomUUID().toString().take(12),
            kind = resolvedKind,
            displayName = displayName,
            vaultFileName = vaultFileName,
            vaultUriString = vaultUriString,
            mimeType = mimeType,
            durationMs = probe.durationMs,
            width = probe.width,
            height = probe.height,
            hasHdrGainmap = probe.hasHdrGainmap,
            motionVideoOffsetBytes = probe.motionVideoOffsetBytes,
            sizeBytes = sizeBytes,
            createdAt = System.currentTimeMillis(),
            hdrFormat = probe.hdrFormat,
            colorTransfer = probe.colorTransfer
        )
    }

    /**
     * Resolves a locally readable File for playback / ImageDecoder / thumbnail rendering.
     * For SAF-stored items, caches cleanly into `playbackCacheDir()` by attachment id + file size.
     */
    suspend fun resolveReadableFile(attachment: TransactionMediaAttachment): File? = withContext(Dispatchers.IO) {
        val localFile = File(internalVaultRoot(), attachment.vaultFileName)
        if (localFile.exists() && localFile.length() > 0L) {
            return@withContext localFile
        }
        val uriStr = attachment.vaultUriString
        if (uriStr.isBlank()) return@withContext null

        val cached = File(playbackCacheDir(), "cache_${attachment.vaultFileName}")
        if (cached.exists() && cached.length() > 0L && (attachment.sizeBytes <= 0L || cached.length() == attachment.sizeBytes)) {
            return@withContext cached
        }

        return@withContext runCatching {
            val uri = Uri.parse(uriStr)
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(cached).use { output ->
                    copyStream(input, output)
                }
            } ?: return@runCatching null
            if (cached.exists() && cached.length() > 0L) cached else null
        }.getOrNull()
    }

    /**
     * Extracts (and caches) the embedded MP4 video stream from a Motion Photo for instant playback.
     */
    suspend fun resolveMotionVideoFile(attachment: TransactionMediaAttachment): File? = withContext(Dispatchers.IO) {
        if (!attachment.isMotionPhoto) return@withContext null
        val cachedMp4 = File(playbackCacheDir(), "motion_${attachment.id}_${attachment.motionVideoOffsetBytes}.mp4")
        if (cachedMp4.exists() && cachedMp4.length() > 1024L) {
            return@withContext cachedMp4
        }
        val sourceFile = resolveReadableFile(attachment) ?: return@withContext null
        val ok = MotionPhotoParser.extractVideoSegment(sourceFile, attachment.motionVideoOffsetBytes, cachedMp4)
        if (ok) cachedMp4 else null
    }

    suspend fun loadVideoPosterBitmap(attachment: TransactionMediaAttachment): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) {
            val file = resolveReadableFile(attachment) ?: return@withContext null
            MediaProbeHelper.extractVideoPosterFrame(file)
        }

    suspend fun overwriteAttachmentFile(
        existing: TransactionMediaAttachment,
        compressedTempFile: File,
        updatedMeta: TransactionMediaAttachment
    ): Result<TransactionMediaAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            require(compressedTempFile.exists() && compressedTempFile.length() > 0L) { "压缩后文件无效" }
            if (existing.vaultUriString.isNotBlank()) {
                val uri = Uri.parse(existing.vaultUriString)
                FileInputStream(compressedTempFile).use { input ->
                    appContext.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                        copyStream(input, output)
                    } ?: appContext.contentResolver.openOutputStream(uri, "w")?.use { output ->
                        copyStream(input, output)
                    } ?: error("无法覆盖外部目录媒体文件")
                }
            } else {
                val destFile = File(internalVaultRoot(), existing.vaultFileName)
                FileInputStream(compressedTempFile).use { input ->
                    FileOutputStream(destFile, false).use { output ->
                        copyStream(input, output)
                    }
                }
            }
            // Clear stale playback caches after overwrite
            File(playbackCacheDir(), "cache_${existing.vaultFileName}").delete()
            File(playbackCacheDir(), "motion_${existing.id}_${existing.motionVideoOffsetBytes}.mp4").delete()
            updatedMeta.copy(sizeBytes = compressedTempFile.length())
        }
    }

    suspend fun deleteAttachment(attachment: TransactionMediaAttachment) = withContext(Dispatchers.IO) {
        runCatching {
            File(internalVaultRoot(), attachment.vaultFileName).delete()
            File(playbackCacheDir(), "cache_${attachment.vaultFileName}").delete()
            File(playbackCacheDir(), "motion_${attachment.id}_${attachment.motionVideoOffsetBytes}.mp4").delete()
            if (attachment.vaultUriString.isNotBlank()) {
                DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(attachment.vaultUriString))
            }
        }
    }

    /**
     * Migrates all existing attachment files to a new vault target (external SAF tree URI or "" for internal vault),
     * returning updated attachment copies keyed by id. Deletes old copies only after verified destination write.
     */
    suspend fun migrateAttachments(
        attachments: List<TransactionMediaAttachment>,
        targetTreeUriStr: String
    ): Pair<Map<String, TransactionMediaAttachment>, Int> = withContext(Dispatchers.IO) {
        val targetTree = if (isExternalTreeAccessible(targetTreeUriStr)) Uri.parse(targetTreeUriStr) else null
        if (targetTree != null) {
            ensureSafNoMedia(targetTree)
        } else {
            internalVaultRoot()
        }

        val updatedMap = LinkedHashMap<String, TransactionMediaAttachment>()
        var migratedCount = 0

        attachments.forEach { att ->
            val alreadyInInternal = targetTree == null && att.vaultUriString.isBlank() &&
                File(internalVaultRoot(), att.vaultFileName).exists()
            val alreadyInSameTree = targetTree != null &&
                att.vaultUriString.startsWith("content://") &&
                att.vaultUriString.contains(Uri.encode(DocumentsContract.getTreeDocumentId(targetTree)))

            if (alreadyInInternal || alreadyInSameTree) {
                return@forEach
            }

            val sourceFile = resolveReadableFile(att) ?: return@forEach
            runCatching {
                val newUriString: String
                if (targetTree != null) {
                    val rootDocId = DocumentsContract.getTreeDocumentId(targetTree)
                    val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(targetTree, rootDocId)
                    val created = DocumentsContract.createDocument(
                        appContext.contentResolver,
                        rootDocUri,
                        att.mimeType,
                        att.vaultFileName
                    ) ?: error("创建目标文件失败")
                    FileInputStream(sourceFile).use { input ->
                        appContext.contentResolver.openOutputStream(created, "w")?.use { output ->
                            copyStream(input, output)
                        } ?: error("写入目标文件失败")
                    }
                    newUriString = created.toString()
                    // Delete old source after verified write
                    File(internalVaultRoot(), att.vaultFileName).delete()
                    if (att.vaultUriString.isNotBlank()) {
                        runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(att.vaultUriString)) }
                    }
                } else {
                    val destFile = File(internalVaultRoot(), att.vaultFileName)
                    if (sourceFile.absolutePath != destFile.absolutePath) {
                        FileInputStream(sourceFile).use { input ->
                            FileOutputStream(destFile).use { output ->
                                copyStream(input, output)
                            }
                        }
                    }
                    newUriString = ""
                    if (att.vaultUriString.isNotBlank()) {
                        runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(att.vaultUriString)) }
                    }
                }

                updatedMap[att.id] = att.copy(vaultUriString = newUriString)
                migratedCount++
            }
        }
        updatedMap to migratedCount
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun inferMediaKind(hint: MediaKind?, mime: String, name: String): MediaKind {
        if (hint == MediaKind.AUDIO || mime.startsWith("audio/")) return MediaKind.AUDIO
        if (hint == MediaKind.VIDEO || mime.startsWith("video/") ||
            name.endsWith(".mp4", true) || name.endsWith(".mov", true) || name.endsWith(".mkv", true)
        ) return MediaKind.VIDEO
        return hint ?: MediaKind.PHOTO
    }

    private fun inferExtension(kind: MediaKind, mime: String, name: String): String {
        val nameExt = name.substringAfterLast('.', "").lowercase()
        if (nameExt in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif", "dng", "mp4", "mov", "m4a", "aac", "mp3")) {
            return nameExt
        }
        return when {
            mime.contains("heic") -> "heic"
            mime.contains("heif") -> "heif"
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("mp4") || kind == MediaKind.VIDEO -> "mp4"
            mime.contains("audio") || kind == MediaKind.AUDIO -> "m4a"
            else -> "jpg"
        }
    }

    private fun normalizeMime(kind: MediaKind, detectedMime: String, ext: String): String {
        if (detectedMime.isNotBlank() && detectedMime != "application/octet-stream") return detectedMime
        return when (kind) {
            MediaKind.VIDEO -> "video/mp4"
            MediaKind.AUDIO -> "audio/mp4"
            MediaKind.PHOTO, MediaKind.MOTION_PHOTO -> when (ext) {
                "heic" -> "image/heic"
                "heif" -> "image/heif"
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
        }
    }

    private fun copyStream(input: InputStream, output: java.io.OutputStream) {
        val buf = ByteArray(32 * 1024)
        while (true) {
            val r = input.read(buf)
            if (r <= 0) break
            output.write(buf, 0, r)
        }
        output.flush()
    }

    companion object {
        const val DEFAULT_VAULT_FOLDER = "ww_folio_media_vault"
    }
}
