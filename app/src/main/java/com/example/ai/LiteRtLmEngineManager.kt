package com.example.ai

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Manages the on-device LiteRT-LM Kotlin API lifecycle (e.g., Qwen 2.5 1.5B / Gemma 3 1B .litertlm files).
 * Follows official single-thread executor, Mutex synchronization, and cancelProcess-before-close invariants.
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

    fun loadModel(modelPath: String, displayName: String, useGpu: Boolean) {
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
                        statusMessage = "未找到模型文件，请重新导入 .litertlm 文件",
                        error = "模型路径不存在或无读取权限"
                    )
                    return@launch
                }

                if (engine?.engineConfig?.modelPath == modelPath && _state.value.isReady && _state.value.useGpu == useGpu) {
                    return@launch
                }

                releaseInternal()
                _state.value = LocalModelRuntimeState(
                    loadedPath = modelPath,
                    modelDisplayName = displayName.ifBlank { file.name },
                    useGpu = useGpu,
                    isLoading = true,
                    statusMessage = "正在初始化端侧 LiteRT-LM 引擎…"
                )

                val preferredBackend = if (useGpu) Backend.GPU() else Backend.CPU()
                val initialized = tryInitialize(modelPath, preferredBackend)
                    ?: if (useGpu) {
                        Log.w(TAG, "GPU backend failed, falling back to CPU backend")
                        tryInitialize(modelPath, Backend.CPU())
                    } else null

                if (initialized != null) {
                    val (eng, actualGpu) = initialized
                    engine = eng
                    conversation = eng.createConversation(
                        ConversationConfig(
                            systemInstruction = Contents.of(
                                "你是「光羽记账」端侧本地隐私财务顾问。回答简洁、条理清晰、使用简体中文，直接给结论与可执行建议，不要输出思维链标签。"
                            ),
                            samplerConfig = SamplerConfig(topK = 24, topP = 0.9, temperature = 0.35)
                        )
                    )
                    _state.value = LocalModelRuntimeState(
                        loadedPath = modelPath,
                        modelDisplayName = displayName.ifBlank { file.name },
                        useGpu = actualGpu,
                        isLoading = false,
                        isReady = true,
                        statusMessage = "端侧模型已就绪（${if (actualGpu) "GPU 加速" else "CPU 推理"} · 100% 离线隐私）"
                    )
                } else {
                    releaseInternal()
                    _state.value = LocalModelRuntimeState(
                        loadedPath = modelPath,
                        modelDisplayName = displayName.ifBlank { file.name },
                        useGpu = useGpu,
                        isLoading = false,
                        isReady = false,
                        statusMessage = "模型加载失败，当前自动回退至轻量离线规则引擎",
                        error = "请确认导入或下载的是有效的 .litertlm 端侧模型文件（推荐 Qwen3 1.7B、Qwen3 0.6B 或 Gemma 4 E2B）"
                    )
                }
            }
        }
    }

    private fun tryInitialize(modelPath: String, backend: Backend): Pair<Engine, Boolean>? {
        return try {
            val config = EngineConfig(
                modelPath = modelPath,
                backend = backend,
                cacheDir = appContext.cacheDir.path
            )
            val created = Engine(config)
            created.initialize()
            created to (backend is Backend.GPU)
        } catch (e: Throwable) {
            Log.e(TAG, "LiteRT-LM init failed on backend $backend", e)
            null
        }
    }

    fun isModelReady(): Boolean = _state.value.isReady && engine != null && conversation != null

    fun generateStream(prompt: String): Flow<String> = channelFlow {
        withContext(dispatcher) {
            mutex.withLock {
                val conv = conversation
                    ?: throw IllegalStateException("端侧本地大模型尚未加载")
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
                try {
                    tempConv.close()
                } catch (_: Exception) {
                }
            }
        }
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
            try {
                conversation?.cancelProcess()
            } catch (_: Exception) {
            }
            delay(80)
        }
        try {
            conversation?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Conversation close warning", e)
        }
        conversation = null
        try {
            engine?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Engine close warning", e)
        }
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
    }
}
