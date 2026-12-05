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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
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
data class ModelDownloadProgress(
    val modelId: String,
    val isDownloading: Boolean = false,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedMbps: Float = 0f,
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
    val activeDownloads: Map<String, ModelDownloadProgress> = emptyMap(),
    val totalStorageBytes: Long = 0L,
    val redundantCacheBytes: Long = 0L
)

/**
 * Built-in 2026 On-Device LiteRT-LM Model Store & External Storage Manager.
 *
 * Key guarantees:
 * 1. Companion-object catalog avoids Kotlin initialization-order NPEs on startup.
 * 2. Stores models in accessible External Storage (`Android/data/<pkg>/files/LumaModels`) by default
 *    instead of hidden app cache, AND supports zero-permission Android SAF (`OpenDocumentTree`)
 *    so users can choose any external folder (e.g., `Download/LumaModels`).
 * 3. Full storage hygiene: deletes models completely from disk/SAF, cleans interrupted `.part` files,
 *    staging copies, and LiteRT compiler caches to prevent storage bloat.
 */
class LocalModelStoreManager(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadJobs = mutableMapOf<String, Job>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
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
        // Scan disk off the main thread so cold startup is 0ms I/O on UI thread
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
        val records = mutableMapOf<String, DownloadedModelRecord>()
        val treeStr = customTreeUriString

        // 1. Scan user-selected external SAF folder if configured
        if (treeStr.isNotBlank()) {
            val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull()
            if (treeUri != null) {
                scanSafTree(treeUri).forEach { rec ->
                    records[rec.modelId] = rec
                }
            }
        }

        // 2. Scan default external folder (`Android/data/<pkg>/files/LumaModels`)
        scanDirectory(defaultExternalModelsDir, "外部存储/LumaModels").forEach { rec ->
            records.putIfAbsent(rec.modelId, rec)
        }

        // 3. Scan legacy internal folder (if any older model was downloaded before upgrade)
        if (legacyInternalModelsDir.exists()) {
            scanDirectory(legacyInternalModelsDir, "应用私有目录(旧)").forEach { rec ->
                records.putIfAbsent(rec.modelId, rec)
            }
        }

        val totalBytes = records.values.sumOf { it.sizeBytes }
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
                downloadedRecords = records,
                totalStorageBytes = totalBytes,
                redundantCacheBytes = junkBytes
            )
        }
    }

    private fun scanDirectory(dir: File, locationLabel: String): List<DownloadedModelRecord> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val result = mutableListOf<DownloadedModelRecord>()
        CATALOG.forEach { item ->
            val f = File(dir, "${item.id}.litertlm")
            if (f.exists() && f.length() > 1_000_000L) {
                result.add(
                    DownloadedModelRecord(
                        modelId = item.id,
                        displayName = item.name,
                        fileName = f.name,
                        sizeBytes = f.length(),
                        localFilePath = f.absolutePath,
                        safDocumentUri = null,
                        locationLabel = locationLabel
                    )
                )
            }
        }
        return result
    }

    private fun scanSafTree(treeUri: Uri): List<DownloadedModelRecord> {
        val result = mutableListOf<DownloadedModelRecord>()
        val catalogByFile = CATALOG.associateBy { "${it.id}.litertlm" }
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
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
                    if (size <= 1_000_000L) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val directPath = tryResolveDirectPosixPath(docId)?.takeIf {
                        val f = File(it)
                        f.exists() && f.canRead()
                    }
                    result.add(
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
                }
            }
        }.onFailure { e ->
            Log.w(TAG, "SAF tree scan skipped or permission revoked", e)
        }
        return result
    }

    /**
     * Resolves a loadable POSIX file path for LiteRT-LM from a [DownloadedModelRecord].
     * Uses zero-copy direct path whenever readable; only stages a single active slot when
     * OEM Scoped Storage restricts POSIX reads on a custom SAF directory, automatically
     * clearing any older staged copy to guarantee zero junk buildup.
     */
    suspend fun resolveLoadableFilePath(record: DownloadedModelRecord): String? = withContext(Dispatchers.IO) {
        val direct = record.localFilePath
        if (!direct.isNullOrBlank()) {
            val f = File(direct)
            if (f.exists() && f.canRead()) return@withContext f.absolutePath
        }
        val uriStr = record.safDocumentUri ?: return@withContext null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return@withContext null

        // Single-slot staging: wipe any previous staged model first so only 1 active file can ever exist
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
            target.absolutePath.takeIf { target.exists() && target.length() > 1_000_000L }
        }.onFailure {
            target.delete()
            Log.e(TAG, "Failed to stage SAF model for runtime", it)
        }.getOrNull()
    }

    fun startDownload(
        item: OnDeviceModelCatalogItem,
        onCompleted: (String, OnDeviceModelCatalogItem) -> Unit
    ) {
        if (downloadJobs[item.id]?.isActive == true) return
        val source = _state.value.selectedSource
        val job = scope.launch {
            _state.update { s ->
                s.copy(
                    activeDownloads = s.activeDownloads + (
                        item.id to ModelDownloadProgress(modelId = item.id, isDownloading = true)
                    )
                )
            }

            val fileName = "${item.id}.litertlm"
            val treeUri = customTreeUriString.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
            var createdSafUri: Uri? = null
            val defaultDestFile = File(defaultExternalModelsDir, fileName)
            val defaultPartFile = File(defaultExternalModelsDir, "$fileName.part")

            try {
                val resolvedUrl = resolveBestDownloadUrl(source, item)
                val req = Request.Builder()
                    .url(resolvedUrl)
                    .header("User-Agent", "LumaLedger-Android/2.3")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val hint = if (resp.code == 401 || resp.code == 403) {
                            "该模型仓库需在 HuggingFace 同意许可协议或切换其他免授权模型（推荐 Gemma 4 E2B / Qwen3.5 4B / Qwen3 1.7B）"
                        } else {
                            "下载源返回 HTTP ${resp.code}，请尝试切换国内/国外镜像源重试"
                        }
                        throw RuntimeException(hint)
                    }
                    val body = resp.body ?: throw RuntimeException("远端返回空文件流")
                    val total = body.contentLength()

                    val outputStream = if (treeUri != null) {
                        // Delete any stale same-name file inside the SAF folder first
                        deleteExistingSafChild(treeUri, fileName)
                        val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
                        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
                        createdSafUri = DocumentsContract.createDocument(
                            appContext.contentResolver,
                            parentUri,
                            "application/octet-stream",
                            fileName
                        ) ?: throw RuntimeException("无法在所选外部目录创建文件，请重新授权目录或切回默认外部目录")
                        appContext.contentResolver.openOutputStream(createdSafUri!!, "w")
                            ?: throw RuntimeException("无法写入所选外部目录")
                    } else {
                        if (defaultPartFile.exists()) defaultPartFile.delete()
                        FileOutputStream(defaultPartFile)
                    }

                    body.byteStream().use { input ->
                        outputStream.use { output ->
                            val buffer = ByteArray(128 * 1024)
                            var downloaded = 0L
                            var lastTickMs = System.currentTimeMillis()
                            var lastTickBytes = 0L

                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                val elapsed = now - lastTickMs
                                if (elapsed >= 320L) {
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
                                                    totalBytes = total,
                                                    speedMbps = speedMbps
                                                )
                                            )
                                        )
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }

                if (createdSafUri == null) {
                    if (defaultDestFile.exists()) defaultDestFile.delete()
                    if (!defaultPartFile.renameTo(defaultDestFile)) {
                        defaultPartFile.copyTo(defaultDestFile, overwrite = true)
                        defaultPartFile.delete()
                    }
                }

                _state.update { s -> s.copy(activeDownloads = s.activeDownloads - item.id) }
                refreshStorageSnapshot()

                val record = _state.value.downloadedRecords[item.id]
                val loadPath = if (record != null) resolveLoadableFilePath(record) else defaultDestFile.absolutePath
                if (!loadPath.isNullOrBlank()) {
                    onCompleted(loadPath, item)
                }
            } catch (e: CancellationException) {
                cleanupFailedDownload(createdSafUri, defaultPartFile)
                _state.update { s -> s.copy(activeDownloads = s.activeDownloads - item.id) }
                refreshStorageSnapshot()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Model download failed for ${item.id}", e)
                cleanupFailedDownload(createdSafUri, defaultPartFile)
                _state.update { s ->
                    s.copy(
                        activeDownloads = s.activeDownloads + (
                            item.id to ModelDownloadProgress(
                                modelId = item.id,
                                isDownloading = false,
                                error = e.message ?: "网络连接中断，请切换镜像源后重试"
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

    private fun cleanupFailedDownload(safUri: Uri?, partFile: File) {
        if (safUri != null) {
            runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, safUri) }
        }
        if (partFile.exists()) partFile.delete()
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
                .header("User-Agent", "LumaLedger-Android/2.3")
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
                    ?: litertFiles.firstOrNull { it.contains("q8", ignoreCase = true) }
                    ?: litertFiles.firstOrNull()
                if (!chosen.isNullOrBlank()) {
                    "${source.baseHost}/${item.repoId}/resolve/main/$chosen"
                } else {
                    defaultUrl
                }
            }
        }.getOrDefault(defaultUrl)
    }

    fun cancelDownload(modelId: String) {
        downloadJobs.remove(modelId)?.cancel()
        File(defaultExternalModelsDir, "${modelId}.litertlm.part").delete()
        _state.update { s -> s.copy(activeDownloads = s.activeDownloads - modelId) }
        scope.launch { refreshStorageSnapshot() }
    }

    fun deleteDownloadedModel(modelId: String) {
        cancelDownload(modelId)
        val record = _state.value.downloadedRecords[modelId]
        scope.launch {
            // 1. Delete from SAF custom folder if present
            record?.safDocumentUri?.let { uriStr ->
                runCatching {
                    DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(uriStr))
                }
            }
            // 2. Delete from default external dir, legacy internal dir, and active staging dir
            val fileName = "${modelId}.litertlm"
            File(defaultExternalModelsDir, fileName).delete()
            File(defaultExternalModelsDir, "$fileName.part").delete()
            File(legacyInternalModelsDir, fileName).delete()
            File(activeStagingDir, fileName).delete()
            refreshStorageSnapshot()
        }
    }

    /**
     * Cleans all interrupted `.part` files, unused active staging copies, temporary vision JPEGs,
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

        // 1. Interrupted .part downloads in external & legacy dirs
        listOf(defaultExternalModelsDir, legacyInternalModelsDir).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".part")) deleteWithAccounting(f)
            }
        }

        // 2. Stale staging files (excluding active loaded path)
        activeStagingDir.listFiles()?.forEach { f ->
            if (f.isFile) deleteWithAccounting(f)
        }

        // 3. LiteRT-LM compiler cache & temp vision image files inside cacheDir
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
                if (f.isFile && f.name.endsWith(".part")) bytes += f.length()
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

        /**
         * Curated 2026 Smartphone LiteRT-LM Model Catalog (verified real HuggingFace repositories).
         * Declared in companion object so it is always initialized before any instance field.
         */
        val CATALOG: List<OnDeviceModelCatalogItem> = listOf(
            OnDeviceModelCatalogItem(
                id = "gemma4_e2b",
                name = "Gemma 4 E2B IT",
                tag = "推荐 · 多模态识图",
                description = "Google 2026 新一代边缘多模态旗舰，支持 100% 离线拍小票/账单截图识别 + 中文财务对话，同体量综合体验最佳。",
                repoId = "litert-community/gemma-4-E2B-it-litert-lm",
                primaryFileName = "gemma-4-E2B-it.litertlm",
                approxSizeLabel = "约 1.6 GB",
                minRamLabel = "建议 6–8GB+ 内存",
                supportsVision = true,
                recommended = true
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
                supportsVision = false,
                recommended = true
            ),
            OnDeviceModelCatalogItem(
                id = "gemma4_e4b",
                name = "Gemma 4 E4B IT",
                tag = "旗舰大杯 · 多模态",
                description = "大杯多模态视觉语言模型，复杂长小票逐项明细提取与月度深度财务报告表现极强，适合旗舰机。",
                repoId = "litert-community/gemma-4-E4B-it-litert-lm",
                primaryFileName = "gemma-4-E4B-it.litertlm",
                approxSizeLabel = "约 2.9 GB",
                minRamLabel = "建议 12GB+ 内存",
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
                supportsVision = false,
                recommended = false
            ),
            OnDeviceModelCatalogItem(
                id = "gemma3n_e2b",
                name = "Gemma 3n E2B IT",
                tag = "经典轻量 · 多模态",
                description = "Google 经典端侧多模态架构，对老款中端芯片兼容性佳，支持离线图片识票。",
                repoId = "google/gemma-3n-E2B-it-litert-lm",
                primaryFileName = "gemma-3n-E2B-it-int4.litertlm",
                approxSizeLabel = "约 1.9 GB",
                minRamLabel = "建议 6GB+ 内存",
                supportsVision = true,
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
                supportsVision = false,
                recommended = false
            )
        )
    }
}
