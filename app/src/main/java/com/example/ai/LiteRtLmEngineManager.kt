package com.example.ai

import android.content.Context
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
import java.util.concurrent.Executors

/**
 * Manages the on-device LiteRT-LM Kotlin API lifecycle (text + multimodal vision).
 * Supports Gemma 4 E2B/E4B & Gemma 3n on-device vision via `visionBackend` + `Content.ImageFile`,
 * as well as Qwen3.5 4B / Qwen3 / Phi-4-mini / DeepSeek-R1 text models with `<think>` filtering.
 */
class LiteRtLmEngineManager(private val appContext: Context) {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LumaLiteRtLmThread").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    @Volatile
    private var isGenerating = false

    private val _state = MutableStateFlow(LocalModelRuntimeState())
    val state: StateFlow<LocalModelRuntimeState> = _state.asStateFlow()

    fun loadModel(
        modelPath: String,
        displayName: String,
        useGpu: Boolean,
        expectVision: Boolean = false
    ) {
        scope.launch {
            mutex.withLock {
                if (modelPath.isBlank()) {
                    releaseInternal()
                    _state.value = LocalModelRuntimeState()
                    return@launch
                }
                val file = File(modelPath)
                if (!file.exists() || !file.canRead()) {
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
                if (engine?.engineConfig?.modelPath == modelPath &&
                    _state.value.isReady &&
                    _state.value.useGpu == useGpu &&
                    _state.value.supportsVision == inferredVision
                ) {
                    return@launch
                }

                releaseInternal()
                _state.value = LocalModelRuntimeState(
                    loadedPath = modelPath,
                    modelDisplayName = displayName.ifBlank { file.name },
                    useGpu = useGpu,
                    supportsVision = inferredVision,
                    isLoading = true,
                    statusMessage = if (inferredVision) "正在初始化端侧多模态视觉引擎…" else "正在初始化端侧 LiteRT-LM 引擎…"
                )

                val preferredBackend = if (useGpu) Backend.GPU() else Backend.CPU()
                val initialized = initializeWithGracefulFallback(modelPath, preferredBackend, inferredVision)

                if (initialized != null) {
                    val (eng, actualGpu, actualVision) = initialized
                    engine = eng
                    conversation = eng.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(
                                "你是「光羽记账」端侧本地隐私财务顾问。回答简洁、条理清晰、使用简体中文，直接给结论与可执行建议，不要输出思维链标签。"
                            ),
                            samplerConfig = SamplerConfig(topK = 24, topP = 0.9, temperature = 0.35)
                        )
                    )
                    val modeTag = buildString {
                        append(if (actualGpu) "GPU 加速" else "CPU 推理")
                        if (actualVision) append(" · 离线多模态识图")
                        append(" · 100% 本地隐私")
                    }
                    _state.value = LocalModelRuntimeState(
                        loadedPath = modelPath,
                        modelDisplayName = displayName.ifBlank { file.name },
                        useGpu = actualGpu,
                        supportsVision = actualVision,
                        isLoading = false,
                        isReady = true,
                        statusMessage = "端侧模型已就绪（$modeTag）"
                    )
                } else {
                    releaseInternal()
                    _state.value = LocalModelRuntimeState(
                        loadedPath = modelPath,
                        modelDisplayName = displayName.ifBlank { file.name },
                        useGpu = useGpu,
                        supportsVision = false,
                        isLoading = false,
                        isReady = false,
                        statusMessage = "模型加载失败，当前自动回退至轻量离线规则引擎",
                        error = "请确认模型为完整的 .litertlm 文件（推荐 Gemma 4 E2B、Qwen3.5 4B 或 Qwen3 1.7B）"
                    )
                }
            }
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

    fun isModelReady(): Boolean = _state.value.isReady && engine != null && conversation != null

    fun isVisionReady(): Boolean = isModelReady() && _state.value.supportsVision

    fun generateStream(prompt: String): Flow<String> = channelFlow {
        withContext(dispatcher) {
            mutex.withLock {
                val conv = conversation ?: throw IllegalStateException("端侧本地大模型尚未加载")
                isGenerating = true
                var insideThinkBlock = false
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
                            send(cleaned)
                        }
                    }
                } catch (e: CancellationException) {
                    conv.cancelProcess()
                    throw e
                } finally {
                    isGenerating = false
                }
            }
        }
    }

    suspend fun generateSingleTurn(prompt: String): String = withContext(dispatcher) {
        mutex.withLock {
            val eng = engine ?: throw IllegalStateException("端侧本地大模型尚未加载")
            val tempConv = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "你是高精度中文账单结构化提取器。严禁输出思考过程或解释，只返回合法 JSON 数组。"
                    ),
                    samplerConfig = SamplerConfig(topK = 10, topP = 0.85, temperature = 0.15)
                )
            )
            isGenerating = true
            try {
                val sb = StringBuilder()
                tempConv.sendMessageAsync(prompt).collect { msg -> sb.append(msg.toString()) }
                stripThinkingTags(sb.toString())
            } finally {
                isGenerating = false
                runCatching { tempConv.close() }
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
            val eng = engine ?: throw IllegalStateException("端侧多模态大模型尚未加载")
            if (!_state.value.supportsVision) {
                throw IllegalStateException("当前加载的端侧模型不支持视觉输入")
            }
            val tempImage = writeTempVisionJpeg(bitmap)
            val tempConv = eng.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "你是离线消费小票与支付截图识别引擎。识别图中全部金额与商户，只返回合法 JSON 数组，不要输出额外解释。"
                    ),
                    samplerConfig = SamplerConfig(topK = 10, topP = 0.85, temperature = 0.15)
                )
            )
            isGenerating = true
            try {
                val message = Contents.of(
                    Content.ImageFile(tempImage.absolutePath),
                    Content.Text(prompt)
                )
                val sb = StringBuilder()
                tempConv.sendMessageAsync(message).collect { msg -> sb.append(msg.toString()) }
                stripThinkingTags(sb.toString())
            } finally {
                isGenerating = false
                runCatching { tempConv.close() }
                runCatching { tempImage.delete() }
            }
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
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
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
        scope.launch {
            mutex.withLock { releaseInternal() }
            executor.shutdown()
        }.invokeOnCompletion { scope.cancel() }
    }

    companion object {
        private const val TAG = "LiteRtLmManager"
        private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)

        fun inferVisionCapable(displayName: String, fileName: String): Boolean {
            val combined = "$displayName $fileName".lowercase()
            return combined.contains("gemma-4") ||
                combined.contains("gemma 4") ||
                combined.contains("gemma4") ||
                combined.contains("gemma-3n") ||
                combined.contains("gemma 3n") ||
                combined.contains("gemma3n") ||
                combined.contains("-vl") ||
                combined.contains("vision")
        }
    }
}
