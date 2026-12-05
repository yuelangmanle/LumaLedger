package com.example.ai

import androidx.compose.runtime.Immutable

enum class AiEngineType {
    BUILTIN_GEMINI,
    CUSTOM_CLOUD_API,
    LOCAL_LITERT_LM
}

enum class AiScenario(val displayName: String, val subtitle: String) {
    ADVISOR("深度财务复盘与对话", "月度消费归因、省钱方案与多轮问答"),
    BATCH_PARSE("一句话与批量自然语言整理", "输入一段流水，自动拆解多笔收支明细"),
    RECEIPT_OCR("消费小票与截图视觉识别", "相册选图或截屏分享，提取金额与商户"),
    AUTO_NOTIFY("自动记账通知语义增强", "监听微信/支付宝/银行通知并识别用途")
}

@Immutable
data class ApiProfile(
    val id: String,
    val name: String,
    val engineType: AiEngineType,
    val baseUrl: String,
    val modelName: String,
    val encryptedApiKey: String = "",
    val enableThinking: Boolean = false,
    val supportsVision: Boolean = false,
    val lastLatencyMs: Long? = null,
    val isBuiltIn: Boolean = false
) {
    companion object {
        const val BUILTIN_GEMINI_ID = "builtin_gemini_firebase"
        const val LOCAL_LLM_ID = "local_litert_lm"
    }
}

@Immutable
data class ScenarioRouting(
    val advisorProfileId: String = ApiProfile.BUILTIN_GEMINI_ID,
    val batchParseProfileId: String = ApiProfile.LOCAL_LLM_ID,
    val receiptOcrProfileId: String = ApiProfile.BUILTIN_GEMINI_ID,
    val autoNotifyProfileId: String = ApiProfile.LOCAL_LLM_ID
) {
    fun profileIdFor(scenario: AiScenario): String = when (scenario) {
        AiScenario.ADVISOR -> advisorProfileId
        AiScenario.BATCH_PARSE -> batchParseProfileId
        AiScenario.RECEIPT_OCR -> receiptOcrProfileId
        AiScenario.AUTO_NOTIFY -> autoNotifyProfileId
    }
}

@Immutable
data class ParsedTransactionDraft(
    val id: String,
    val type: String, // "EXPENSE" or "INCOME"
    val amount: Double,
    val currencyCode: String = "CNY",
    val categoryId: String,
    val accountHint: String = "",
    val note: String,
    val reimburseStatus: String = "NONE",
    val splitAmount: Double = 0.0,
    val selected: Boolean = true
)

@Immutable
data class AiParseResult(
    val drafts: List<ParsedTransactionDraft>,
    val engineLabel: String,
    val requiresFirebaseNotice: Boolean = false,
    val infoBanner: String? = null
)

@Immutable
data class AiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val engineLabel: String = "",
    val isPlaceholderSample: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Immutable
data class LocalModelRuntimeState(
    val loadedPath: String = "",
    val modelDisplayName: String = "",
    val useGpu: Boolean = false,
    val supportsVision: Boolean = false,
    val isLoading: Boolean = false,
    val isReady: Boolean = false,
    val isSleeping: Boolean = false,
    val lastSpeedTokPerSec: Float = 0f,
    val statusMessage: String = "未加载本地模型（当前由轻量离线规则引擎零延迟兜底）",
    val error: String? = null
)
