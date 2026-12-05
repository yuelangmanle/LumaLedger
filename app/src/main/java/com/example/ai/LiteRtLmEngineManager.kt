package com.example.ai

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Manages the on-device LiteRT-LM Kotlin API lifecycle (text + multimodal vision).
 *
 * Performance, Concurrency & Battery Optimizations:
 * 1. **Warm Keep-Alive + 3-Minute Smart Idle Sleep**: Keeps the loaded engine hot across
 *    consecutive entries (0ms cold start!), then automatically releases GPU/RAM after 3 minutes
 *    of inactivity so background battery & memory impact stays near zero. Transparently auto-wakes
 *    on the next call.
 * 2. **OS Memory Pressure Guard (`ComponentCallbacks2`)**: Immediately sleeps the engine on
 *    `TRIM_MEMORY_RUNNING_LOW` / `TRIM_MEMORY_BACKGROUND` to prevent system OOM kills.
 * 3. **Single-Engine Serialized Queue (`Mutex` + dedicated thread)**: Safely serializes concurrent
 *    calls (e.g., background auto-accounting + foreground quick entry) across ONE shared engine
 *    without duplicating model weights in RAM.
 * 4. **Fast Greedy-Biased JSON Sampling + <=768px Vision Pre-Scaling**: Minimizes token prefill
 *    and decode latency on mobile GPU/CPU.
 */
class LiteRtLmEngineManager(private val appContext: Context) {

    private data class LoadedModelConfig(
        val modelPath: String,
        val displayName: String,
        val useGpu: Boolean,
        val expectVision: Boolean
    )

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LumaLiteRtLmThread").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY + 1
        }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var lastConfig: LoadedModelConfig? = null
    private var idleSleepJob: Job? = null

    @Volatile
    private var isGenerating = false

    private val _state = MutableStateFlow(LocalModelRuntimeState())
    val state: StateFlow<LocalModelRuntimeState> = _state.asStateFlow()

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit
        override fun onLowMemory() {
            requestSleepForMemoryPressure()
        }
        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
            ) {
                requestSleepForMemoryPressure()
            }
        }
    }

    init {
        runCatching { appContext.registerComponentCallbacks(memoryCallbacks) }
    }

    fun loadModel(
        modelPath: String,
        displayName: String,
        useGpu: Boolean,
        expectVision: Boolean = false
    ) {
        scope.launch {
            mutex.withLock {
                if (modelPath.isBlank()) {
                    lastConfig = null
                    idleSleepJob?.cancel()
                    releaseInternal()
                    _state.value = LocalModelRuntimeState()
                    return@launch
                }
                val config = LoadedModelConfig(modelPath, displayName, useGpu, expectVision)
                val file = File(modelPath)
                if (!file.exists() || !file.canRead()) {
                    lastConfig = null
                    releaseInternal()
                    _state.value = LocalModelRuntimeState(
                        loadedPath = modelPath,
                        modelDisplayName = displayName,
                        useGpu = useGpu,
                        statusMessage = "未找到模型文件，请在离线商店重新下载或导入",
                        error = "模型路径不存在或无读取权限"
                    )
                    return@launch
                }

                val inferredVision = expectVision || inferVisionCapable(displayName, file.name)
                if (engine != null &&
                    engine?.engineConfig?.modelPath == modelPath &&
                    _state.value.isReady &&
                    !_state.value.isSleeping &&
                    _state.value.useGpu == useGpu &&
                    _state.value.supportsVision == inferredVision
                ) {
                    scheduleIdleSleepLocked()
                    return@launch
                }

                lastConfig = config
                loadEngineLocked(config, isAutoWake = false)
            }
        }
    }

    private suspend fun loadEngineLocked(config: LoadedModelConfig, isAutoWake: Boolean): Boolean {
        val file = File(config.modelPath)
        if (!file.exists() || !file.canRead()) {
            releaseInternal()
            _state.value = LocalModelRuntimeState(
                loadedPath = config.modelPath,
                modelDisplayName = config.displayName,
                useGpu = config.useGpu,
                statusMessage = "模型文件已移动或被删除，请重新选择",
                error = "模型路径不存在或无读取权限"
            )
            return false
        }

        val inferredVision = config.expectVision || inferVisionCapable(config.displayName, file.name)
        releaseInternal()
        _state.value = LocalModelRuntimeState(
            loadedPath = config.modelPath,
            modelDisplayName = config.displayName.ifBlank { file.name },
            useGpu = config.useGpu,
            supportsVision = inferredVision,
            isLoading = true,
            isReady = isAutoWake,
            isSleeping = false,
            statusMessage = when {
                isAutoWake -> "正在从省电休眠唤醒端侧引擎…"
                inferredVision -> "正在初始化端侧多模态视觉引擎…"
                else -> "正在初始化端侧 LiteRT-LM 引擎…"
            }
        )

        val preferredBackend = if (config.useGpu) Backend.GPU() else Backend.CPU()
        val initialized = initializeWithGracefulFallback(config.modelPath, preferredBackend, inferredVision)

        return if (initialized != null) {
            val (eng, actualGpu, actualVision) = initialized
            engine = eng
            conversation = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "你是「光羽记账」端侧本地隐私财务顾问。回答简洁、条理清晰、使用简体中文，直接给结论与可执行建议，不要输出思维链标签。"
                    ),
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.3)
                )
            )
            val modeTag = buildString {
                append(if (actualGpu) "GPU 加速" else "CPU 推理")
                if (actualVision) append(" · 离线多模态识图")
                append(" · 智能保活省电")
            }
            _state.value = LocalModelRuntimeState(
                loadedPath = config.modelPath,
                modelDisplayName = config.displayName.ifBlank { file.name },
                useGpu = actualGpu,
                supportsVision = actualVision,
                isLoading = false,
                isReady = true,
                isSleeping = false,
                lastSpeedTokPerSec = _state.value.lastSpeedTokPerSec,
                statusMessage = "端侧模型已热驻留就绪（$modeTag）"
            )
            scheduleIdleSleepLocked()
            true
        } else {
            releaseInternal()
            _state.value = LocalModelRuntimeState(
                loadedPath = config.modelPath,
                modelDisplayName = config.displayName.ifBlank { file.name },
                useGpu = config.useGpu,
                supportsVision = false,
                isLoading = false,
                isReady = false,
                isSleeping = false,
                statusMessage = "模型加载失败，当前自动回退至轻量离线规则引擎",
                error = "请确认模型为完整的 .litertlm 文件（推荐 Gemma 4 E2B、面壁 MiniCPM-V 或 Liquid LFM2.5）"
            )
            false
        }
    }

    private suspend fun ensureEngineAwakeLocked(): Engine {
        engine?.let {
            scheduleIdleSleepLocked()
            return it
        }
        val cfg = lastConfig ?: throw IllegalStateException("端侧本地大模型尚未加载")
        val ok = loadEngineLocked(cfg, isAutoWake = true)
        if (!ok) throw IllegalStateException("端侧本地大模型自动唤醒失败")
        return engine ?: throw IllegalStateException("端侧本地大模型尚未就绪")
    }

    private fun scheduleIdleSleepLocked() {
        idleSleepJob?.cancel()
        idleSleepJob = scope.launch {
            delay(IDLE_SLEEP_TIMEOUT_MS)
            mutex.withLock {
                if (!isGenerating && engine != null && lastConfig != null) {
                    sleepEngineLocked("端侧模型已自动休眠释放内存（省电待命，下次调用秒级唤醒）")
                }
            }
        }
    }

    private fun requestSleepForMemoryPressure() {
        scope.launch {
            mutex.withLock {
                if (!isGenerating && engine != null && lastConfig != null) {
                    sleepEngineLocked("系统内存紧张，已自动休眠释放显存/内存（下次调用自动唤醒）")
                }
            }
        }
    }

    private suspend fun sleepEngineLocked(reason: String) {
        idleSleepJob?.cancel()
        releaseInternal()
        val prev = _state.value
        if (lastConfig != null) {
            _state.value = prev.copy(
                isLoading = false,
                isReady = true,
                isSleeping = true,
                statusMessage = reason
            )
        }
    }

    private fun initializeWithGracefulFallback(
        modelPath: String,
        preferredBackend: Backend,
        tryVision: Boolean
    ): Triple<Engine, Boolean, Boolean>? {
        val candidates = mutableListOf<Pair<Backend, Backend?>>()
        if (tryVision) {
            candidates.add(preferredBackend to Backend.GPU())
            candidates.add(Backend.CPU() to Backend.GPU())
            candidates.add(Backend.CPU() to Backend.CPU())
        }
        candidates.add(preferredBackend to null)
        if (preferredBackend is Backend.GPU) {
            candidates.add(Backend.CPU() to null)
        }

        for ((mainBackend, visionBackend) in candidates) {
            val created = tryInitialize(modelPath, mainBackend, visionBackend)
            if (created != null) {
                return Triple(created, mainBackend is Backend.GPU, visionBackend != null)
            }
        }
        return null
    }

    private fun tryInitialize(
        modelPath: String,
        backend: Backend,
        visionBackend: Backend?
    ): Engine? {
        return try {
            val config = EngineConfig(
                modelPath = modelPath,
                backend = backend,
                visionBackend = visionBackend,
                cacheDir = appContext.cacheDir.path
            )
            val created = Engine(config)
            created.initialize()
            created
        } catch (e: Throwable) {
            Log.w(TAG, "LiteRT-LM init failed on backend=$backend vision=$visionBackend: ${e.message}")
            null
        }
    }

    /** True when engine is hot in RAM OR sleeping with a valid saved config ready to auto-wake. */
    fun isModelReady(): Boolean = _state.value.isReady && (engine != null || lastConfig != null)

    fun isVisionReady(): Boolean = isModelReady() && _state.value.supportsVision

    fun generateStream(prompt: String): Flow<String> = channelFlow {
        withContext(dispatcher) {
            mutex.withLock {
                ensureEngineAwakeLocked()
                val conv = conversation ?: throw IllegalStateException("端侧本地大模型对话会话尚未就绪")
                isGenerating = true
                idleSleepJob?.cancel()
                var insideThinkBlock = false
                var emittedChunks = 0
                val startMs = System.currentTimeMillis()
                try {
                    conv.sendMessageAsync(prompt).collect { msg ->
                        var text = msg.toString()
                        if (text.contains("<think>")) {
                            insideThinkBlock = true
                            text = text.substringBefore("<think>")
                        }
                        if (insideThinkBlock) {
                            if (text.contains("</think>")) {
                                insideThinkBlock = false
                                text = text.substringAfter("</think>")
                            } else {
                                return@collect
                            }
                        }
                        val cleaned = text.replace("</think>", "")
                        if (cleaned.isNotEmpty()) {
                            emittedChunks++
                            send(cleaned)
                        }
                    }
                    recordSpeedMetricsLocked(emittedChunks, System.currentTimeMillis() - startMs)
                } catch (e: CancellationException) {
                    conv.cancelProcess()
                    throw e
                } finally {
                    isGenerating = false
                    scheduleIdleSleepLocked()
                }
            }
        }
    }

    suspend fun generateSingleTurn(prompt: String): String = withContext(dispatcher) {
        mutex.withLock {
            val eng = ensureEngineAwakeLocked()
            idleSleepJob?.cancel()
            val tempConv = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "你是高精度中文账单结构化提取器。严禁输出思考过程或解释，只返回合法 JSON 数组。"
                    ),
                    samplerConfig = SamplerConfig(topK = 8, topP = 0.85, temperature = 0.1)
                )
            )
            isGenerating = true
            val startMs = System.currentTimeMillis()
            var chunks = 0
            try {
                val sb = StringBuilder()
                tempConv.sendMessageAsync(prompt).collect { msg ->
                    chunks++
                    sb.append(msg.toString())
                }
                recordSpeedMetricsLocked(chunks, System.currentTimeMillis() - startMs)
                stripThinkingTags(sb.toString())
            } finally {
                isGenerating = false
                runCatching { tempConv.close() }
                scheduleIdleSleepLocked()
            }
        }
    }

    /**
     * Runs 100% offline multimodal vision inference (e.g., receipt / payment screenshot OCR)
     * using LiteRT-LM `Content.ImageFile`. Resizes to <= 768px for fast mobile GPU/CPU vision encoding
     * and guarantees temporary JPEG deletion immediately after inference.
     */
    suspend fun generateMultimodalSingleTurn(bitmap: Bitmap, prompt: String): String = withContext(dispatcher) {
        mutex.withLock {
            val eng = ensureEngineAwakeLocked()
            if (!_state.value.supportsVision) {
                throw IllegalStateException("当前加载的端侧模型不支持视觉输入")
            }
            idleSleepJob?.cancel()
            val tempImage = writeTempVisionJpeg(bitmap)
            val tempConv = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "你是离线消费小票与支付截图识别引擎。识别图中全部金额与商户，只返回合法 JSON 数组，不要输出额外解释。"
                    ),
                    samplerConfig = SamplerConfig(topK = 8, topP = 0.85, temperature = 0.1)
                )
            )
            isGenerating = true
            val startMs = System.currentTimeMillis()
            var chunks = 0
            try {
                val message = Contents.of(
                    Content.ImageFile(tempImage.absolutePath),
                    Content.Text(prompt)
                )
                val sb = StringBuilder()
                tempConv.sendMessageAsync(message).collect { msg ->
                    chunks++
                    sb.append(msg.toString())
                }
                recordSpeedMetricsLocked(chunks, System.currentTimeMillis() - startMs)
                stripThinkingTags(sb.toString())
            } finally {
                isGenerating = false
                runCatching { tempConv.close() }
                runCatching { tempImage.delete() }
                scheduleIdleSleepLocked()
            }
        }
    }

    private fun recordSpeedMetricsLocked(tokensApprox: Int, elapsedMs: Long) {
        if (tokensApprox <= 0 || elapsedMs <= 20L) return
        val tokPerSec = (tokensApprox.toFloat() / (elapsedMs.toFloat() / 1000f)).coerceIn(0.5f, 250f)
        val prev = _state.value
        if (prev.isReady && !prev.isSleeping) {
            val modeTag = buildString {
                append(if (prev.useGpu) "GPU 加速" else "CPU 推理")
                if (prev.supportsVision) append(" · 离线多模态")
                append(String.format(Locale.US, " · %.1f tok/s", tokPerSec))
            }
            _state.value = prev.copy(
                lastSpeedTokPerSec = tokPerSec,
                statusMessage = "端侧模型已热驻留就绪（$modeTag）"
            )
        }
    }

    private fun writeTempVisionJpeg(bitmap: Bitmap): File {
        val maxDim = 768
        val scale = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val outFile = File(appContext.cacheDir, "luma_vision_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, fos)
            fos.flush()
        }
        if (scaled !== bitmap) scaled.recycle()
        return outFile
    }

    private fun stripThinkingTags(raw: String): String =
        raw.replace(THINK_BLOCK_REGEX, "")
            .replace("<think>", "")
            .replace("</think>", "")
            .trim()

    fun unloadModel() {
        scope.launch {
            mutex.withLock {
                lastConfig = null
                idleSleepJob?.cancel()
                releaseInternal()
                _state.value = LocalModelRuntimeState()
            }
        }
    }

    private suspend fun releaseInternal() {
        while (isGenerating) {
            runCatching { conversation?.cancelProcess() }
            delay(80)
        }
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
    }

    fun shutdown() {
        runCatching { appContext.unregisterComponentCallbacks(memoryCallbacks) }
        idleSleepJob?.cancel()
        scope.launch {
            mutex.withLock { releaseInternal() }
            executor.shutdown()
        }.invokeOnCompletion { scope.cancel() }
    }

    companion object {
        private const val TAG = "LiteRtLmManager"
        private const val IDLE_SLEEP_TIMEOUT_MS = 180_000L // 3 minutes warm keep-alive before auto-sleep
        private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)

        fun inferVisionCapable(displayName: String, fileName: String): Boolean {
            val combined = "$displayName $fileName".lowercase()
            return combined.contains("gemma-4") ||
                combined.contains("gemma 4") ||
                combined.contains("gemma4") ||
                combined.contains("gemma-3n") ||
                combined.contains("gemma 3n") ||
                combined.contains("gemma3n") ||
                combined.contains("minicpm-v") ||
                combined.contains("minicpm_v") ||
                combined.contains("minicpm-ocr") ||
                combined.contains("minicpm_ocr") ||
                combined.contains("lfm2.5-vl") ||
                combined.contains("lfm25_vl") ||
                combined.contains("-vl") ||
                combined.contains("_vl") ||
                combined.contains("ocr") ||
                combined.contains("vision")
        }
    }
}
