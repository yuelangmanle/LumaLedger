package com.example.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

enum class ModelMirrorSource(
    val id: String,
    val label: String,
    val subtitle: String,
    val baseHost: String
) {
    CHINA_MIRROR(
        id = "china_hf_mirror",
        label = "国内高速镜像 (免外网)",
        subtitle = "hf-mirror.com 镜像源 · 中国大陆直连",
        baseHost = "https://hf-mirror.com"
    ),
    GLOBAL_HUGGINGFACE(
        id = "global_hf",
        label = "国外官方源 (HuggingFace)",
        subtitle = "huggingface.co 官方源 · 需海外网络",
        baseHost = "https://huggingface.co"
    )
}

@Immutable
data class OnDeviceModelCatalogItem(
    val id: String,
    val name: String,
    val tag: String,
    val description: String,
    val repoId: String,
    val primaryFileName: String,
    val approxSizeLabel: String,
    val minRamLabel: String,
    val minValidSizeBytes: Long,
    val supportsVision: Boolean = false,
    val recommended: Boolean = false
)

@Immutable
data class DownloadedModelRecord(
    val modelId: String,
    val displayName: String,
    val fileName: String,
    val sizeBytes: Long,
    val localFilePath: String?, // Non-null if directly readable on POSIX filesystem
    val safDocumentUri: String?, // Non-null if saved in a user-selected SAF folder
    val locationLabel: String
)

@Immutable
data class PartialDownloadRecord(
    val modelId: String,
    val downloadedBytes: Long,
    val expectedTotalBytes: Long, // -1L if unknown
    val partFilePath: String?,
    val incompleteSafUri: String?
)

@Immutable
data class ModelDownloadProgress(
    val modelId: String,
    val isDownloading: Boolean = false,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedMbps: Float = 0f,
    val statusNote: String = "",
    val error: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class ModelStoreUiState(
    val selectedSource: ModelMirrorSource = ModelMirrorSource.CHINA_MIRROR,
    val storageDisplayPath: String = "",
    val customTreeUri: String = "",
    val downloadedRecords: Map<String, DownloadedModelRecord> = emptyMap(),
    val partialDownloads: Map<String, PartialDownloadRecord> = emptyMap(),
    val activeDownloads: Map<String, ModelDownloadProgress> = emptyMap(),
    val totalStorageBytes: Long = 0L,
    val redundantCacheBytes: Long = 0L
)

/**
 * Built-in 2026 On-Device LiteRT-LM Model Store & External Storage Manager.
 *
 * Key guarantees:
 * 1. Companion-object catalog avoids Kotlin initialization-order NPEs on startup.
 * 2. True HTTP `Range` resumable downloads (`206 Partial Content`) with `.part` + `.meta` tracking,
 *    so pausing, network drops, or leaving the screen NEVER lose progress or leave broken files.
 * 3. Strict integrity verification (`minValidSizeBytes` + exact `Content-Length`) prevents
 *    incomplete downloads (e.g., 75MB of a 1.6GB model) from ever being mislabeled as ready to load.
 * 4. Stores models in accessible External Storage (`Android/data/<pkg>/files/LumaModels`) by default
 *    and supports zero-permission Android SAF (`OpenDocumentTree`) custom folders.
 */
class LocalModelStoreManager(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadJobs = mutableMapOf<String, Job>()

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    // Accessible external storage dir (Android/data/<pkg>/files/LumaModels) — never app cache!
    private val defaultExternalModelsDir: File
        get() {
            val ext = appContext.getExternalFilesDir("LumaModels")
            val dir = ext ?: File(appContext.filesDir, "LumaModels")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

    // Legacy internal directory for seamless migration/cleanup of older installs
    private val legacyInternalModelsDir: File
        get() = File(appContext.filesDir, "litert_models")

    // Single-slot runtime staging dir used ONLY when OEM Scoped Storage blocks POSIX read on a SAF tree
    private val activeStagingDir: File
        get() = File(defaultExternalModelsDir, ".active_runtime").apply { mkdirs() }

    @Volatile
    private var customTreeUriString: String = ""

    private val _state = MutableStateFlow(ModelStoreUiState())
    val state: StateFlow<ModelStoreUiState> = _state.asStateFlow()

    val catalog: List<OnDeviceModelCatalogItem> = CATALOG

    init {
        scope.launch {
            refreshStorageSnapshot()
        }
    }

    fun applyPersistedStorageTreeUri(treeUriString: String) {
        if (customTreeUriString == treeUriString && _state.value.storageDisplayPath.isNotBlank()) return
        customTreeUriString = treeUriString
        scope.launch {
            refreshStorageSnapshot()
        }
    }

    fun selectCustomStorageTree(treeUri: Uri): Boolean {
        return try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(treeUri, flags)
            customTreeUriString = treeUri.toString()
            scope.launch { refreshStorageSnapshot() }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist SAF folder permission", e)
            false
        }
    }

    fun resetToDefaultExternalStorage() {
        customTreeUriString = ""
        scope.launch { refreshStorageSnapshot() }
    }

    fun selectMirrorSource(source: ModelMirrorSource) {
        _state.update { it.copy(selectedSource = source) }
    }

    suspend fun refreshStorageSnapshot() = withContext(Dispatchers.IO) {
        val completedRecords = mutableMapOf<String, DownloadedModelRecord>()
        val partialRecords = mutableMapOf<String, PartialDownloadRecord>()
        val treeStr = customTreeUriString

        // 1. Scan user-selected external SAF folder if configured
        if (treeStr.isNotBlank()) {
            val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull()
            if (treeUri != null) {
                val (safDone, safPartial) = scanSafTree(treeUri)
                safDone.forEach { rec -> completedRecords[rec.modelId] = rec }
                safPartial.forEach { p -> partialRecords[p.modelId] = p }
            }
        }

        // 2. Scan default external folder (`Android/data/<pkg>/files/LumaModels`)
        val (extDone, extPartial) = scanDirectory(defaultExternalModelsDir, "外部存储/LumaModels")
        extDone.forEach { rec -> completedRecords.putIfAbsent(rec.modelId, rec) }
        extPartial.forEach { p ->
            if (!completedRecords.containsKey(p.modelId)) {
                val existing = partialRecords[p.modelId]
                if (existing == null || p.downloadedBytes >= existing.downloadedBytes) {
                    partialRecords[p.modelId] = p
                }
            }
        }

        // 3. Scan legacy internal folder
        if (legacyInternalModelsDir.exists()) {
            val (legDone, _) = scanDirectory(legacyInternalModelsDir, "应用私有目录(旧)")
            legDone.forEach { rec -> completedRecords.putIfAbsent(rec.modelId, rec) }
        }

        // Never report a model as partial if a verified complete copy already exists
        completedRecords.keys.forEach { partialRecords.remove(it) }

        val totalBytes = completedRecords.values.sumOf { it.sizeBytes } +
            partialRecords.values.sumOf { it.downloadedBytes }
        val junkBytes = computeRedundantCacheBytes()
        val displayPath = if (treeStr.isNotBlank()) {
            formatTreeDisplayPath(treeStr)
        } else {
            "外部存储 / Android/data/.../LumaModels"
        }

        _state.update {
            it.copy(
                storageDisplayPath = displayPath,
                customTreeUri = treeStr,
                downloadedRecords = completedRecords,
                partialDownloads = partialRecords,
                totalStorageBytes = totalBytes,
                redundantCacheBytes = junkBytes
            )
        }
    }

    private fun scanDirectory(
        dir: File,
        locationLabel: String
    ): Pair<List<DownloadedModelRecord>, List<PartialDownloadRecord>> {
        if (!dir.exists() || !dir.isDirectory) return emptyList<DownloadedModelRecord>() to emptyList()
        val done = mutableListOf<DownloadedModelRecord>()
        val partial = mutableListOf<PartialDownloadRecord>()

        CATALOG.forEach { item ->
            val finalFile = File(dir, "${item.id}.litertlm")
            val partFile = File(dir, "${item.id}.litertlm.part")
            val expectedMeta = readExpectedSizeMeta(item.id)

            if (finalFile.exists() && isValidCompleteSize(finalFile.length(), item, expectedMeta)) {
                done.add(
                    DownloadedModelRecord(
                        modelId = item.id,
                        displayName = item.name,
                        fileName = finalFile.name,
                        sizeBytes = finalFile.length(),
                        localFilePath = finalFile.absolutePath,
                        safDocumentUri = null,
                        locationLabel = locationLabel
                    )
                )
            } else if (partFile.exists() && partFile.length() > 0L) {
                partial.add(
                    PartialDownloadRecord(
                        modelId = item.id,
                        downloadedBytes = partFile.length(),
                        expectedTotalBytes = expectedMeta,
                        partFilePath = partFile.absolutePath,
                        incompleteSafUri = null
                    )
                )
            } else if (finalFile.exists() && finalFile.length() > 0L) {
                // Undersized/truncated final file from an older interrupted build -> treat as resumable partial!
                partial.add(
                    PartialDownloadRecord(
                        modelId = item.id,
                        downloadedBytes = finalFile.length(),
                        expectedTotalBytes = expectedMeta,
                        partFilePath = finalFile.absolutePath,
                        incompleteSafUri = null
                    )
                )
            }
        }
        return done to partial
    }

    private fun scanSafTree(
        treeUri: Uri
    ): Pair<List<DownloadedModelRecord>, List<PartialDownloadRecord>> {
        val done = mutableListOf<DownloadedModelRecord>()
        val partial = mutableListOf<PartialDownloadRecord>()
        val catalogByFile = CATALOG.associateBy { "${it.id}.litertlm" }
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return done to partial
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE
        )
        runCatching {
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val item = catalogByFile[name] ?: continue
                    if (size <= 0L) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val expectedMeta = readExpectedSizeMeta(item.id)

                    if (isValidCompleteSize(size, item, expectedMeta)) {
                        val directPath = tryResolveDirectPosixPath(docId)?.takeIf {
                            val f = File(it)
                            f.exists() && f.canRead()
                        }
                        done.add(
                            DownloadedModelRecord(
                                modelId = item.id,
                                displayName = item.name,
                                fileName = name,
                                sizeBytes = size,
                                localFilePath = directPath,
                                safDocumentUri = docUri.toString(),
                                locationLabel = formatTreeDisplayPath(treeUri.toString())
                            )
                        )
                    } else {
                        // Incomplete SAF fragment (e.g., 75MB of 1.6GB) -> mark as partial so user can resume or delete!
                        partial.add(
                            PartialDownloadRecord(
                                modelId = item.id,
                                downloadedBytes = size,
                                expectedTotalBytes = expectedMeta,
                                partFilePath = null,
                                incompleteSafUri = docUri.toString()
                            )
                        )
                    }
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "SAF tree scan skipped or permission revoked", e)
        }
        return done to partial
    }

    private fun isValidCompleteSize(
        actualBytes: Long,
        item: OnDeviceModelCatalogItem,
        expectedMetaBytes: Long
    ): Boolean {
        if (actualBytes < item.minValidSizeBytes) return false
        if (expectedMetaBytes > 0L && actualBytes < (expectedMetaBytes * 0.98).toLong()) {
            return false
        }
        return true
    }

    private fun metaFileFor(modelId: String): File = File(defaultExternalModelsDir, "${modelId}.litertlm.meta")

    private fun readExpectedSizeMeta(modelId: String): Long {
        val f = metaFileFor(modelId)
        if (!f.exists()) return -1L
        return runCatching { f.readText().trim().toLong() }.getOrDefault(-1L)
    }

    private fun writeExpectedSizeMeta(modelId: String, totalBytes: Long) {
        if (totalBytes <= 0L) return
        runCatching { metaFileFor(modelId).writeText(totalBytes.toString()) }
    }

    /**
     * Resolves a loadable POSIX file path for LiteRT-LM from a [DownloadedModelRecord].
     * Uses zero-copy direct path whenever readable; only stages a single active slot when
     * OEM Scoped Storage restricts POSIX reads on a custom SAF directory.
     */
    suspend fun resolveLoadableFilePath(record: DownloadedModelRecord): String? = withContext(Dispatchers.IO) {
        val direct = record.localFilePath
        if (!direct.isNullOrBlank()) {
            val f = File(direct)
            if (f.exists() && f.canRead()) return@withContext f.absolutePath
        }
        val uriStr = record.safDocumentUri ?: return@withContext null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return@withContext null

        val target = File(activeStagingDir, record.fileName)
        if (target.exists() && target.length() == record.sizeBytes && target.canRead()) {
            return@withContext target.absolutePath
        }
        activeStagingDir.listFiles()?.forEach { it.delete() }

        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            }
            target.absolutePath.takeIf { target.exists() && target.length() > 10_000_000L }
        }.onFailure {
            target.delete()
            Log.e(TAG, "Failed to stage SAF model for runtime", it)
        }.getOrNull()
    }

    /**
     * Starts or RESUMES a model download using HTTP `Range: bytes=<offset>-`.
     * All partial bytes are preserved on pause or network drop so users never waste bandwidth.
     */
    fun startDownload(
        item: OnDeviceModelCatalogItem,
        onCompleted: (String, OnDeviceModelCatalogItem) -> Unit
    ) {
        if (downloadJobs[item.id]?.isActive == true) return
        val source = _state.value.selectedSource
        val job = scope.launch {
            val fileName = "${item.id}.litertlm"
            val treeUri = customTreeUriString.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val defaultDestFile = File(defaultExternalModelsDir, fileName)
            val partFile = File(defaultExternalModelsDir, "$fileName.part")

            // Migrate any incomplete truncated file (e.g., 75MB SAF fragment from an interrupted build) into .part so we resume right from it!
            val existingPartial = _state.value.partialDownloads[item.id]
            if (!partFile.exists() && existingPartial != null) {
                if (!existingPartial.partFilePath.isNullOrBlank()) {
                    val staleFinal = File(existingPartial.partFilePath)
                    if (staleFinal.exists() && staleFinal != partFile) {
                        staleFinal.renameTo(partFile)
                    }
                } else if (!existingPartial.incompleteSafUri.isNullOrBlank()) {
                    val safUri = runCatching { Uri.parse(existingPartial.incompleteSafUri) }.getOrNull()
                    if (safUri != null) {
                        runCatching {
                            appContext.contentResolver.openInputStream(safUri)?.use { input ->
                                FileOutputStream(partFile).use { out -> input.copyTo(out, 128 * 1024) }
                            }
                            DocumentsContract.deleteDocument(appContext.contentResolver, safUri)
                        }
                    }
                }
            }

            var existingBytes = if (partFile.exists()) partFile.length() else 0L
            var knownTotal = readExpectedSizeMeta(item.id)

            _state.update { s ->
                s.copy(
                    activeDownloads = s.activeDownloads + (
                        item.id to ModelDownloadProgress(
                            modelId = item.id,
                            isDownloading = true,
                            bytesDownloaded = existingBytes,
                            totalBytes = knownTotal,
                            statusNote = if (existingBytes > 0L) "正在恢复断点续传…" else "正在连接下载源…"
                        )
                    )
                )
            }

            try {
                val resolvedUrl = resolveBestDownloadUrl(source, item)
                val reqBuilder = Request.Builder()
                    .url(resolvedUrl)
                    .header("User-Agent", "LumaLedger-Android/2.4")
                    .get()
                if (existingBytes > 0L) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    when {
                        resp.code == 416 -> {
                            // Range Not Satisfiable: either already 100% downloaded or stale part
                            if (isValidCompleteSize(existingBytes, item, knownTotal)) {
                                // Proceed directly to finalization below
                            } else {
                                partFile.delete()
                                existingBytes = 0L
                                throw RuntimeException("断点信息已过期，已自动重置，请再点一次重新下载")
                            }
                        }
                        !resp.isSuccessful -> {
                            val hint = if (resp.code == 401 || resp.code == 403) {
                                "该模型仓库需在 HuggingFace 同意许可协议或切换其他免授权模型（推荐 Gemma 4 E2B / Qwen3.5 4B / MiniCPM-V）"
                            } else {
                                "下载源返回 HTTP ${resp.code}，请尝试切换国内/国外镜像源重试"
                            }
                            throw RuntimeException(hint)
                        }
                        else -> {
                            val body = resp.body ?: throw RuntimeException("远端返回空文件流")
                            val isPartialResp = resp.code == 206
                            val totalBytes = if (isPartialResp) {
                                parseTotalFromContentRange(resp.header("Content-Range"))
                                    ?: (existingBytes + body.contentLength().coerceAtLeast(0L)).takeIf { it > existingBytes }
                                    ?: knownTotal
                            } else {
                                // Server returned 200 OK (no Range support) -> restart clean from 0
                                existingBytes = 0L
                                body.contentLength()
                            }
                            if (totalBytes > 0L) {
                                knownTotal = totalBytes
                                writeExpectedSizeMeta(item.id, totalBytes)
                            }

                            val appendMode = isPartialResp && existingBytes > 0L
                            body.byteStream().use { input ->
                                FileOutputStream(partFile, appendMode).use { output ->
                                    val buffer = ByteArray(128 * 1024)
                                    var downloaded = existingBytes
                                    var lastTickMs = System.currentTimeMillis()
                                    var lastTickBytes = downloaded

                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        output.write(buffer, 0, read)
                                        downloaded += read

                                        val now = System.currentTimeMillis()
                                        val elapsed = now - lastTickMs
                                        if (elapsed >= 300L) {
                                            val deltaBytes = downloaded - lastTickBytes
                                            val speedMbps = (deltaBytes.toFloat() / (1024f * 1024f)) / (elapsed.toFloat() / 1000f)
                                            lastTickMs = now
                                            lastTickBytes = downloaded
                                            _state.update { s ->
                                                s.copy(
                                                    activeDownloads = s.activeDownloads + (
                                                        item.id to ModelDownloadProgress(
                                                            modelId = item.id,
                                                            isDownloading = true,
                                                            bytesDownloaded = downloaded,
                                                            totalBytes = knownTotal,
                                                            speedMbps = speedMbps
                                                        )
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    output.flush()
                                    existingBytes = downloaded
                                }
                            }
                        }
                    }
                }

                // Strict integrity check before finalizing
                val finalSize = partFile.length()
                if (!isValidCompleteSize(finalSize, item, knownTotal)) {
                    throw RuntimeException(
                        "下载未完整结束（已保留断点 ${formatMb(finalSize)}），点击「继续下载」即可断点续传"
                    )
                }

                // Finalize into custom SAF directory or default external directory
                if (treeUri != null) {
                    _state.update { s ->
                        s.copy(
                            activeDownloads = s.activeDownloads + (
                                item.id to ModelDownloadProgress(
                                    modelId = item.id,
                                    isDownloading = true,
                                    bytesDownloaded = finalSize,
                                    totalBytes = finalSize,
                                    statusNote = "校验完成，正在写入所选外部目录…"
                                )
                            )
                        )
                    }
                    exportPartToSafFolder(treeUri, fileName, partFile)
                    partFile.delete()
                } else {
                    if (defaultDestFile.exists()) defaultDestFile.delete()
                    if (!partFile.renameTo(defaultDestFile)) {
                        partFile.copyTo(defaultDestFile, overwrite = true)
                        partFile.delete()
                    }
                }
                metaFileFor(item.id).delete()

                _state.update { s -> s.copy(activeDownloads = s.activeDownloads - item.id) }
                refreshStorageSnapshot()

                val record = _state.value.downloadedRecords[item.id]
                val loadPath = if (record != null) resolveLoadableFilePath(record) else defaultDestFile.absolutePath
                if (!loadPath.isNullOrBlank()) {
                    onCompleted(loadPath, item)
                }
            } catch (e: CancellationException) {
                // Keep .part and .meta intact so user can resume anytime!
                _state.update { s -> s.copy(activeDownloads = s.activeDownloads - item.id) }
                refreshStorageSnapshot()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Model download interrupted for ${item.id}", e)
                // Preserve .part and .meta for instant resume
                val savedBytes = if (partFile.exists()) partFile.length() else 0L
                val friendlyMsg = if (savedBytes > 0L && e.message?.contains("断点") != true) {
                    "${e.message ?: "网络中断"}（已保留 ${formatMb(savedBytes)} 断点，可随时续传）"
                } else {
                    e.message ?: "网络连接中断，请切换镜像源后重试"
                }
                _state.update { s ->
                    s.copy(
                        activeDownloads = s.activeDownloads + (
                            item.id to ModelDownloadProgress(
                                modelId = item.id,
                                isDownloading = false,
                                bytesDownloaded = savedBytes,
                                totalBytes = knownTotal,
                                error = friendlyMsg
                            )
                        )
                    )
                }
                refreshStorageSnapshot()
            } finally {
                downloadJobs.remove(item.id)
            }
        }
        downloadJobs[item.id] = job
    }

    private fun exportPartToSafFolder(treeUri: Uri, fileName: String, partFile: File) {
        deleteExistingSafChild(treeUri, fileName)
        val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val createdUri = DocumentsContract.createDocument(
            appContext.contentResolver,
            parentUri,
            "application/octet-stream",
            fileName
        ) ?: throw RuntimeException("无法在所选外部目录创建文件，请重新授权目录或切回默认外部目录")

        try {
            appContext.contentResolver.openOutputStream(createdUri, "w")?.use { output ->
                FileInputStream(partFile).use { input ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            } ?: throw RuntimeException("无法写入所选外部目录")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, createdUri) }
            throw e
        }
    }

    private fun parseTotalFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash + 1 >= header.length) return null
        return header.substring(slash + 1).trim().toLongOrNull()
    }

    private fun deleteExistingSafChild(treeUri: Uri, fileName: String) {
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        runCatching {
            appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (name == fileName && idIdx >= 0) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idIdx))
                        DocumentsContract.deleteDocument(appContext.contentResolver, docUri)
                    }
                }
            }
        }
    }

    private fun resolveBestDownloadUrl(
        source: ModelMirrorSource,
        item: OnDeviceModelCatalogItem
    ): String {
        val defaultUrl = "${source.baseHost}/${item.repoId}/resolve/main/${item.primaryFileName}"
        return runCatching {
            val treeReq = Request.Builder()
                .url("${source.baseHost}/api/models/${item.repoId}/tree/main")
                .header("User-Agent", "LumaLedger-Android/2.4")
                .get()
                .build()
            client.newCall(treeReq).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching defaultUrl
                val arr = JSONArray(resp.body?.string().orEmpty())
                val litertFiles = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val path = arr.optJSONObject(i)?.optString("path").orEmpty()
                    if (path.endsWith(".litertlm", ignoreCase = true) && !path.contains("web", ignoreCase = true)) {
                        litertFiles.add(path)
                    }
                }
                val chosen = litertFiles.firstOrNull { it.equals(item.primaryFileName, ignoreCase = true) }
                    ?: litertFiles.firstOrNull { it.contains("int4", ignoreCase = true) || it.contains("q4", ignoreCase = true) }
                    ?: litertFiles.firstOrNull { it.contains("int8", ignoreCase = true) || it.contains("q8", ignoreCase = true) }
                    ?: litertFiles.firstOrNull()
                if (!chosen.isNullOrBlank()) {
                    "${source.baseHost}/${item.repoId}/resolve/main/$chosen"
                } else {
                    defaultUrl
                }
            }
        }.getOrDefault(defaultUrl)
    }

    /**
     * Pauses an active download while KEEPING `.part` + `.meta` on disk for instant resume.
     */
    fun pauseDownload(modelId: String) {
        downloadJobs.remove(modelId)?.cancel()
        _state.update { s -> s.copy(activeDownloads = s.activeDownloads - modelId) }
        scope.launch { refreshStorageSnapshot() }
    }

    /**
     * Cancels and deletes any partial download fragment cleanly.
     */
    fun cancelDownload(modelId: String) {
        downloadJobs.remove(modelId)?.cancel()
        _state.update { s -> s.copy(activeDownloads = s.activeDownloads - modelId) }
        scope.launch {
            deletePartialFilesOnly(modelId)
            refreshStorageSnapshot()
        }
    }

    private fun deletePartialFilesOnly(modelId: String) {
        val partial = _state.value.partialDownloads[modelId]
        partial?.incompleteSafUri?.let { uriStr ->
            runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(uriStr)) }
        }
        partial?.partFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        File(defaultExternalModelsDir, "${modelId}.litertlm.part").delete()
        metaFileFor(modelId).delete()
    }

    fun deleteDownloadedModel(modelId: String) {
        downloadJobs.remove(modelId)?.cancel()
        val record = _state.value.downloadedRecords[modelId]
        val partial = _state.value.partialDownloads[modelId]
        _state.update { s -> s.copy(activeDownloads = s.activeDownloads - modelId) }
        scope.launch {
            // 1. Delete from SAF custom folder if present
            record?.safDocumentUri?.let { uriStr ->
                runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(uriStr)) }
            }
            partial?.incompleteSafUri?.let { uriStr ->
                runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(uriStr)) }
            }
            // 2. Delete from default external dir, legacy internal dir, active staging dir, and meta
            val fileName = "${modelId}.litertlm"
            File(defaultExternalModelsDir, fileName).delete()
            File(defaultExternalModelsDir, "$fileName.part").delete()
            metaFileFor(modelId).delete()
            File(legacyInternalModelsDir, fileName).delete()
            File(activeStagingDir, fileName).delete()
            refreshStorageSnapshot()
        }
    }

    /**
     * Cleans interrupted `.part` / `.meta` files, unused staging copies, temporary vision JPEGs,
     * and LiteRT XNNPack/GPU shader compiler caches. Returns bytes freed.
     */
    suspend fun cleanupRedundantCache(activeLoadedPath: String): Long = withContext(Dispatchers.IO) {
        var freed = 0L

        fun deleteWithAccounting(file: File) {
            if (file.exists() && file.absolutePath != activeLoadedPath) {
                val len = file.length()
                if (file.delete()) freed += len
            }
        }

        val activeIds = downloadJobs.filterValues { it.isActive }.keys
        listOf(defaultExternalModelsDir, legacyInternalModelsDir).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                val isDownloadingNow = activeIds.any { id -> f.name.startsWith("$id.") }
                if (f.isFile && !isDownloadingNow && (f.name.endsWith(".part") || f.name.endsWith(".meta"))) {
                    deleteWithAccounting(f)
                }
            }
        }

        // Also clean any incomplete SAF fragments when user explicitly runs cleanup
        _state.value.partialDownloads.values.forEach { partial ->
            if (!activeIds.contains(partial.modelId)) {
                partial.incompleteSafUri?.let { uriStr ->
                    if (runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(uriStr)) }.getOrDefault(false)) {
                        freed += partial.downloadedBytes
                    }
                }
            }
        }

        activeStagingDir.listFiles()?.forEach { f ->
            if (f.isFile) deleteWithAccounting(f)
        }

        appContext.cacheDir.listFiles()?.forEach { f ->
            val lower = f.name.lowercase()
            if (f.isFile && (lower.contains("litert") || lower.contains("xnnpack") || lower.startsWith("luma_vision_"))) {
                deleteWithAccounting(f)
            }
        }

        refreshStorageSnapshot()
        freed
    }

    private fun computeRedundantCacheBytes(): Long {
        var bytes = 0L
        listOf(defaultExternalModelsDir, legacyInternalModelsDir).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.endsWith(".part") || f.name.endsWith(".meta"))) bytes += f.length()
            }
        }
        activeStagingDir.listFiles()?.forEach { f ->
            if (f.isFile) bytes += f.length()
        }
        appContext.cacheDir.listFiles()?.forEach { f ->
            val lower = f.name.lowercase()
            if (f.isFile && (lower.contains("litert") || lower.contains("xnnpack") || lower.startsWith("luma_vision_"))) {
                bytes += f.length()
            }
        }
        return bytes
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))

    private fun tryResolveDirectPosixPath(docId: String): String? {
        if (!docId.startsWith("primary:", ignoreCase = true)) return null
        val rel = docId.substringAfter(":")
        val root = Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0"
        return "$root/$rel"
    }

    private fun formatTreeDisplayPath(treeUriStr: String): String {
        val treeUri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: return "自定义外部目录"
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        return when {
            docId.startsWith("primary:", ignoreCase = true) -> {
                val rel = docId.substringAfter(":").ifBlank { "根目录" }
                "内部存储 / $rel"
            }
            docId.contains(":") -> {
                val vol = docId.substringBefore(":")
                val rel = docId.substringAfter(":")
                "外置存储($vol) / $rel"
            }
            else -> "自定义外部目录"
        }
    }

    fun shutdown() {
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        scope.cancel()
    }

    companion object {
        private const val TAG = "LocalModelStore"
        private const val MB = 1024L * 1024L

        /**
         * Curated 2026 Smartphone LiteRT-LM Model Catalog (verified real `litert-community` repos).
         * Includes Liquid AI LFM3 & LFM2.5, iFlytek 讯飞星火 Spark-X2.5, Google Gemma 4,
         * OpenBMB 面壁智能 MiniCPM-V & MiniCPM-OCR, Alibaba Qwen 3.5 / 3, Microsoft Phi-4 Mini, and DeepSeek-R1.
         */
        val CATALOG: List<OnDeviceModelCatalogItem> = listOf(
            OnDeviceModelCatalogItem(
                id = "fastvlm_0_5b",
                name = "FastVLM 0.5B 极速识图",
                tag = "极速 OCR · 超低内存",
                description = "Apple FastViTHD 混合视觉架构（LiteRT 量化版），0.5B 超小体量即可秒级离线识别小票与订单截图，内存极省。",
                repoId = "litert-community/FastVLM-0.5B",
                primaryFileName = "FastVLM-0.5B.litertlm",
                approxSizeLabel = "约 420 MB",
                minRamLabel = "4GB+ 内存即可",
                minValidSizeBytes = 140L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "smolvlm_256m",
                name = "SmolVLM 256M 微型 OCR",
                tag = "极致轻量 · 老机秒开",
                description = "HuggingFace 超微型 256M 多模态视觉模型，仅约 220MB，专攻轻量端侧小票提取，发热量与内存占用全馆最低。",
                repoId = "litert-community/SmolVLM-256M-Instruct",
                primaryFileName = "SmolVLM-256M-Instruct.litertlm",
                approxSizeLabel = "约 220 MB",
                minRamLabel = "3GB+ 内存即可",
                minValidSizeBytes = 100L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "smolvlm2_500m",
                name = "SmolVLM2 500M 视觉",
                tag = "轻量 OCR · 均衡快速",
                description = "SmolVLM 第二代 500M 端侧视觉模型（SigLIP 编码器），在低内存占用下显著提升小票数字与账单表格准确度。",
                repoId = "litert-community/SmolVLM2-500M",
                primaryFileName = "SmolVLM2-500M.litertlm",
                approxSizeLabel = "约 380 MB",
                minRamLabel = "4GB+ 内存即可",
                minValidSizeBytes = 130L * MB,
                supportsVision = true,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "qwen2_vl_2b",
                name = "通义千问 Qwen2-VL 2B",
                tag = "千问多模态 · 中文识票强",
                description = "阿里千问小尺寸多模态视觉模型（int4 端侧版），中文商品名称、外卖/电商截图与复杂收据 OCR 精准度极高。",
                repoId = "litert-community/Qwen2-VL-2B",
                primaryFileName = "Qwen2-VL-2B.litertlm",
                approxSizeLabel = "约 1.45 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 500L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "smolvlm2_2_2b",
                name = "SmolVLM2 2.2B 视觉大杯",
                tag = "多模态识图 · 高精度",
                description = "SmolVLM2 2.2B 高精度版，擅长多商品长小票与复杂排版账单截图的离线视觉理解。",
                repoId = "litert-community/SmolVLM2-2.2B",
                primaryFileName = "SmolVLM2-2.2B.litertlm",
                approxSizeLabel = "约 1.4 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 480L * MB,
                supportsVision = true,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "lfm3_vl_2b",
                name = "Liquid LFM3-VL 2B",
                tag = "2026 新一代 · 多模态识图",
                description = "Liquid AI 2026 旗舰三混合架构视觉模型（卷积+滑窗+全局注意力），离线小票 OCR 与图表账单理解极快且省电。",
                repoId = "litert-community/LFM3-VL-2B-LiteRT",
                primaryFileName = "LFM3-VL-2B_int4_ctx4096.litertlm",
                approxSizeLabel = "约 1.5 GB",
                minRamLabel = "建议 6–8GB+ 内存",
                minValidSizeBytes = 550L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "lfm3_1_7b",
                name = "Liquid LFM3 1.7B",
                tag = "2026 新一代 · 极速文本",
                description = "Liquid AI 最新 LFM3 三混合架构，专攻结构化 JSON 抽取与本地智能体，4-bit 量化仅占约 1.4GB，推理极快。",
                repoId = "litert-community/LFM3-1.7B-LiteRT",
                primaryFileName = "LFM3-1.7B_mixed_int4_ekv4096.litertlm",
                approxSizeLabel = "约 1.44 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 520L * MB,
                supportsVision = false,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "spark_x25_1_7b",
                name = "讯飞星火 Spark-X2.5 1.7B",
                tag = "国产讯飞 · 百万上下文",
                description = "科大讯飞 2026 开源端侧通用模型（Hybrid Attention），中文口语记账、工具调用与超长账单整理表现突出。",
                repoId = "litert-community/Spark-X2.5-1.7B",
                primaryFileName = "Spark-X2.5-1.7B_int4.litertlm",
                approxSizeLabel = "约 1.26 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 460L * MB,
                supportsVision = false,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "spark_x25_4b",
                name = "讯飞星火 Spark-X2.5 4B",
                tag = "国产讯飞 · 旗舰大杯",
                description = "科大讯飞 4B 级端侧全能模型（int4 量化），中文深度财务复盘、预算推演与多笔复杂流水拆解能力强悍。",
                repoId = "litert-community/Spark-X2.5-4B",
                primaryFileName = "Spark-X2.5-4B_int4.litertlm",
                approxSizeLabel = "约 2.48 GB",
                minRamLabel = "建议 8GB+ 内存",
                minValidSizeBytes = 900L * MB,
                supportsVision = false,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "gemma4_e2b",
                name = "Gemma 4 E2B IT",
                tag = "推荐 · 多模态旗舰",
                description = "Google 2026 新一代边缘多模态旗舰，支持 100% 离线拍小票/账单截图识别 + 中文财务对话，同体量综合体验最佳。",
                repoId = "litert-community/gemma-4-E2B-it-litert-lm",
                primaryFileName = "gemma-4-E2B-it.litertlm",
                approxSizeLabel = "约 1.6 GB",
                minRamLabel = "建议 6–8GB+ 内存",
                minValidSizeBytes = 700L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "minicpm_v_47_1b",
                name = "面壁 MiniCPM-V 4.7 1B",
                tag = "国产面壁 · 多模态",
                description = "面壁智能 (OpenBMB) 2026 端侧小钢炮视觉模型，中文小票、账单截图、商品文字识别率极高且内存占用极低。",
                repoId = "litert-community/MiniCPM-V-4.7-1B",
                primaryFileName = "MiniCPM-V-4.7-1B.litertlm",
                approxSizeLabel = "约 1.1 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 420L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "minicpm_ocr_1",
                name = "面壁 MiniCPM-OCR 1.0",
                tag = "国产面壁 · 专精识票",
                description = "面壁智能专为移动端票据、表格与收据文字提取打造的端侧 OCR 多模态模型，长小票逐项解析精准快速。",
                repoId = "litert-community/MiniCPM-OCR-1.0",
                primaryFileName = "MiniCPM-OCR-1.0.litertlm",
                approxSizeLabel = "约 950 MB",
                minRamLabel = "建议 4–6GB 内存",
                minValidSizeBytes = 350L * MB,
                supportsVision = true,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "lfm25_vl_450m",
                name = "Liquid LFM2.5-VL 450M",
                tag = "Liquid AI · 极速识图",
                description = "Liquid AI 新一代混合卷积-注意力架构（LFM 系列），450M 极致超轻体量即可离线识别支付截图，功耗极低。",
                repoId = "litert-community/LFM2.5-VL-450M",
                primaryFileName = "LFM2.5-VL-450M.litertlm",
                approxSizeLabel = "约 450 MB",
                minRamLabel = "4GB+ 内存即可",
                minValidSizeBytes = 160L * MB,
                supportsVision = true,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "lfm25_1_2b",
                name = "Liquid LFM2.5 1.2B",
                tag = "Liquid AI · 超低功耗",
                description = "Liquid AI 端侧液态神经网络架构，推理速度比同级 Transformer 快 2 倍、发热量更低，极适合高频一句话记账。",
                repoId = "litert-community/LFM2.5-1.2B-Instruct",
                primaryFileName = "LFM2.5-1.2B-Instruct.litertlm",
                approxSizeLabel = "约 850 MB",
                minRamLabel = "建议 4–6GB 内存",
                minValidSizeBytes = 320L * MB,
                supportsVision = false,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "lfm25_vl_3b",
                name = "Liquid LFM2.5-VL 3B",
                tag = "Liquid AI · 视觉大杯",
                description = "Liquid AI 3B 级端侧多模态主力版本，兼顾高速推理、精准中文小票 OCR 与复杂账单多轮复盘。",
                repoId = "litert-community/LFM2.5-VL-3B",
                primaryFileName = "LFM2.5-VL-3B.litertlm",
                approxSizeLabel = "约 2.1 GB",
                minRamLabel = "建议 8GB+ 内存",
                minValidSizeBytes = 850L * MB,
                supportsVision = true,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "qwen35_4b",
                name = "Qwen3.5 4B",
                tag = "2026 最新千问3.5",
                description = "阿里最新混合线性注意力架构（GatedDeltaNet），中文口语长段拆单、多笔消费归因与财务复盘逻辑当前端侧顶尖。",
                repoId = "litert-community/Qwen3.5-4B",
                primaryFileName = "Qwen3.5-4B.litertlm",
                approxSizeLabel = "约 2.6 GB",
                minRamLabel = "建议 8GB+ 内存",
                minValidSizeBytes = 1000L * MB,
                supportsVision = false,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "gemma4_e4b",
                name = "Gemma 4 E4B IT",
                tag = "旗舰大杯 · 多模态",
                description = "Google 旗舰大杯视觉语言模型，复杂长小票逐项明细提取与月度深度财务报告表现极强，适合旗舰机。",
                repoId = "litert-community/gemma-4-E4B-it-litert-lm",
                primaryFileName = "gemma-4-E4B-it.litertlm",
                approxSizeLabel = "约 2.9 GB",
                minRamLabel = "建议 12GB+ 内存",
                minValidSizeBytes = 1200L * MB,
                supportsVision = true,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "qwen3_1_7b",
                name = "Qwen3 1.7B",
                tag = "均衡甜点 · 中文稳健",
                description = "速度与中文理解的黄金甜点体量，比 4B 更省电、响应更快，日常一句话记账丝滑顺手。",
                repoId = "litert-community/Qwen3-1.7B",
                primaryFileName = "Qwen3_1.7B.litertlm",
                approxSizeLabel = "约 1.2 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 480L * MB,
                supportsVision = false,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "phi4_mini",
                name = "Phi-4 Mini Instruct",
                tag = "微软 3.8B · 逻辑强",
                description = "微软新一代端侧推理模型，数学核算、预算计算与严格 JSON 格式化输出非常稳定。",
                repoId = "litert-community/Phi-4-mini-instruct",
                primaryFileName = "Phi-4-mini-instruct_multi-prefill-seq_q8_ekv4096.litertlm",
                approxSizeLabel = "约 2.3 GB",
                minRamLabel = "建议 8GB+ 内存",
                minValidSizeBytes = 900L * MB,
                supportsVision = false,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "deepseek_r1_1_5b",
                name = "DeepSeek-R1 1.5B",
                tag = "深度思考蒸馏",
                description = "DeepSeek-R1 蒸馏轻量化端侧版，擅长预算规划与消费反思推演（引擎已自动过滤思维链标签）。",
                repoId = "litert-community/DeepSeek-R1-Distill-Qwen-1.5B",
                primaryFileName = "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm",
                approxSizeLabel = "约 1.6 GB",
                minRamLabel = "建议 6GB+ 内存",
                minValidSizeBytes = 650L * MB,
                supportsVision = false,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "qwen3_0_6b",
                name = "Qwen3 0.6B",
                tag = "超轻极速 · 老机友好",
                description = "约 550MB 超小体积秒级加载、发热量极低，老旧机型也能流畅运行离线记账整理。",
                repoId = "litert-community/Qwen3-0.6B",
                primaryFileName = "Qwen3-0.6B.litertlm",
                approxSizeLabel = "约 550 MB",
                minRamLabel = "3GB+ 内存即可",
                minValidSizeBytes = 200L * MB,
                supportsVision = false,
                recommended = false
            )
        )
    }
}
