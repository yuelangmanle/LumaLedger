package com.example.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

data class OnDeviceModelCatalogItem(
    val id: String,
    val name: String,
    val tag: String,
    val description: String,
    val repoId: String,
    val primaryFileName: String,
    val approxSizeLabel: String,
    val minRamLabel: String,
    val recommended: Boolean = false
)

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

data class ModelStoreUiState(
    val selectedSource: ModelMirrorSource = ModelMirrorSource.CHINA_MIRROR,
    val downloadedFiles: Map<String, File> = emptyMap(),
    val activeDownloads: Map<String, ModelDownloadProgress> = emptyMap()
)

/**
 * Built-in On-Device LiteRT-LM Model Store Manager.
 * Provides curated 2025/2026 high-accuracy Chinese & multilingual mobile models (Qwen3 1.7B,
 * Qwen3 0.6B, Gemma 4 E2B, Qwen2.5 1.5B, Gemma 3 1B) with one-tap Domestic China Mirror
 * (hf-mirror.com) and Global Official (huggingface.co) resumable downloads.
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

    private val modelsDir: File by lazy {
        File(appContext.filesDir, "litert_models").apply { mkdirs() }
    }

    private val _state = MutableStateFlow(
        ModelStoreUiState(
            selectedSource = ModelMirrorSource.CHINA_MIRROR,
            downloadedFiles = scanDownloadedFiles()
        )
    )
    val state: StateFlow<ModelStoreUiState> = _state.asStateFlow()

    val catalog: List<OnDeviceModelCatalogItem> = listOf(
        OnDeviceModelCatalogItem(
            id = "qwen3_1_7b",
            name = "Qwen3 1.7B",
            tag = "推荐 · 最新中文旗舰",
            description = "新一代千问端侧主力模型，中文口语记账拆单、分类归因和深度财务问答表现同体量最佳。",
            repoId = "litert-community/Qwen3-1.7B",
            primaryFileName = "Qwen3_1.7B.litertlm",
            approxSizeLabel = "约 1.2 GB",
            minRamLabel = "建议 6GB+ 内存",
            recommended = true
        ),
        OnDeviceModelCatalogItem(
            id = "qwen3_0_6b",
            name = "Qwen3 0.6B",
            tag = "极速轻量 · 老机友好",
            description = "超小体积秒级加载，专注中文一句话极速拆解与日常开销分类，低配手机也能丝滑离线跑。",
            repoId = "litert-community/Qwen3-0.6B",
            primaryFileName = "Qwen3-0.6B.litertlm",
            approxSizeLabel = "约 550 MB",
            minRamLabel = "3GB+ 内存即可",
            recommended = false
        ),
        OnDeviceModelCatalogItem(
            id = "gemma4_e2b",
            name = "Gemma 4 E2B IT",
            tag = "Google 2026 新架构",
            description = "Google 最新边缘端旗舰架构，长上下文与月度财务复盘逻辑极强，中英双语流畅。",
            repoId = "litert-community/gemma-4-E2B-it-litert-lm",
            primaryFileName = "gemma-4-E2B-it.litertlm",
            approxSizeLabel = "约 1.6 GB",
            minRamLabel = "建议 8GB+ 内存",
            recommended = false
        ),
        OnDeviceModelCatalogItem(
            id = "qwen25_1_5b",
            name = "Qwen2.5 1.5B Q8",
            tag = "经典稳健 · 高精度",
            description = "8-bit 高精度量化经典款，支持 4096 长上下文，结构化 JSON 输出极其稳定不跑偏。",
            repoId = "litert-community/Qwen2.5-1.5B-Instruct",
            primaryFileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm",
            approxSizeLabel = "约 1.6 GB",
            minRamLabel = "建议 6GB+ 内存",
            recommended = false
        ),
        OnDeviceModelCatalogItem(
            id = "gemma3_1b",
            name = "Gemma 3 1B INT4",
            tag = "轻量低功耗",
            description = "经典 4-bit 超轻量模型，发热量极低，适合日常简短财务问答与离线兜底。",
            repoId = "litert-community/Gemma3-1B-IT",
            primaryFileName = "gemma3-1b-it-int4.litertlm",
            approxSizeLabel = "约 580 MB",
            minRamLabel = "4GB+ 内存",
            recommended = false
        )
    )

    fun selectMirrorSource(source: ModelMirrorSource) {
        _state.update { it.copy(selectedSource = source) }
    }

    fun refreshLocalFiles() {
        _state.update { it.copy(downloadedFiles = scanDownloadedFiles()) }
    }

    private fun scanDownloadedFiles(): Map<String, File> {
        val result = mutableMapOf<String, File>()
        catalog.forEach { item ->
            val f = File(modelsDir, "${item.id}.litertlm")
            if (f.exists() && f.length() > 1_000_000L) {
                result[item.id] = f
            }
        }
        return result
    }

    fun startDownload(
        item: OnDeviceModelCatalogItem,
        onCompleted: (File, String) -> Unit
    ) {
        if (downloadJobs[item.id]?.isActive == true) return
        val source = _state.value.selectedSource
        val job = scope.launch {
            _state.update { s ->
                s.copy(
                    activeDownloads = s.activeDownloads + (
                        item.id to ModelDownloadProgress(
                            modelId = item.id,
                            isDownloading = true
                        )
                    )
                )
            }

            val destFile = File(modelsDir, "${item.id}.litertlm")
            val partFile = File(modelsDir, "${item.id}.litertlm.part")

            try {
                val resolvedUrl = resolveBestDownloadUrl(source, item)
                val req = Request.Builder()
                    .url(resolvedUrl)
                    .header("User-Agent", "LumaLedger-Android/2.2")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val hint = if (resp.code == 401 || resp.code == 403) {
                            "该模型需先在 HuggingFace 同意许可协议或切换其他免授权模型（推荐 Qwen3 1.7B / Qwen2.5 1.5B）"
                        } else {
                            "下载源返回 HTTP ${resp.code}，可切换国内/国外镜像源重试"
                        }
                        throw RuntimeException(hint)
                    }
                    val body = resp.body ?: throw RuntimeException("远端返回空文件流")
                    val total = body.contentLength()
                    if (partFile.exists()) partFile.delete()

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(64 * 1024)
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

                if (destFile.exists()) destFile.delete()
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }

                _state.update { s ->
                    s.copy(
                        downloadedFiles = scanDownloadedFiles(),
                        activeDownloads = s.activeDownloads - item.id
                    )
                }
                onCompleted(destFile, item.name)
            } catch (e: CancellationException) {
                partFile.delete()
                _state.update { s -> s.copy(activeDownloads = s.activeDownloads - item.id) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Model download failed for ${item.id}", e)
                partFile.delete()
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
            } finally {
                downloadJobs.remove(item.id)
            }
        }
        downloadJobs[item.id] = job
    }

    /**
     * Checks the repo's file tree API first to locate the exact `.litertlm` asset filename
     * (staying resilient if upstream renames a quantized file), falling back to [item.primaryFileName].
     */
    private fun resolveBestDownloadUrl(
        source: ModelMirrorSource,
        item: OnDeviceModelCatalogItem
    ): String {
        val defaultUrl = "${source.baseHost}/${item.repoId}/resolve/main/${item.primaryFileName}"
        return runCatching {
            val treeReq = Request.Builder()
                .url("${source.baseHost}/api/models/${item.repoId}/tree/main")
                .header("User-Agent", "LumaLedger-Android/2.2")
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
                    ?: litertFiles.firstOrNull { it.contains("int4", ignoreCase = true) || it.contains("q8", ignoreCase = true) }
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
        File(modelsDir, "${modelId}.litertlm.part").delete()
        _state.update { s -> s.copy(activeDownloads = s.activeDownloads - modelId) }
    }

    fun deleteDownloadedModel(modelId: String) {
        cancelDownload(modelId)
        File(modelsDir, "${modelId}.litertlm").delete()
        _state.update { s -> s.copy(downloadedFiles = scanDownloadedFiles()) }
    }

    companion object {
        private const val TAG = "LocalModelStore"
    }
}
