package com.example.ai

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Semantic API Provider Profile exchanged bidirectionally with Apilot (https://github.com/yuelangmanle/Apilot)
 * via V2 `apiProfiles` one-time Content URI Intents, `PICK_API_CONFIG`, `GRANT_GATEWAY`, or JSON files/clipboard.
 */
@Immutable
data class ApilotTransferProfile(
    val id: String,
    val name: String,
    val providerType: String = "custom",
    val baseUrl: String,
    val defaultModel: String,
    val models: List<String>,
    val visionModels: Set<String> = emptySet(),
    val rawApiKey: String = "",
    val supportsVision: Boolean = false,
    val sourceTag: String = ApiProfile.SOURCE_APILOT_JSON,
    val selectedForImport: Boolean = true
) {
    val effectiveModels: List<String>
        get() = buildList {
            if (defaultModel.isNotBlank()) add(defaultModel.trim())
            models.forEach { m ->
                val clean = m.trim()
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
        }
}

@Immutable
data class PendingApilotImport(
    val sourceLabel: String,
    val profiles: List<ApilotTransferProfile>,
    val warningNote: String? = null
)

/**
 * Pure-Kotlin V2 `apiProfiles` Codec compatible with `yuelangmanle/Apilot` & ecosystem tools.
 * Fully JVM unit-testable with strict URL scheme & payload size validation.
 */
object ApilotInteropCodec {

    const val SCHEMA_VERSION = 2
    const val PROTOCOL_VERSION = 2
    const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024 // 2 MB DoS guard
    const val MAX_PROFILE_COUNT = 50

    /**
     * Encodes user-selected LumaLedger cloud profiles into Apilot V2 `apiProfiles` JSON.
     * Security guarantee: [includeApiKeys] defaults to `false`; API keys are strictly omitted unless explicitly opted in.
     */
    fun encodeToV2Json(
        profiles: List<ApiProfile>,
        decryptKey: (String) -> String,
        includeApiKeys: Boolean = false,
        sourceAppName: String = "光羽记账 LumaLedger",
        sourcePackage: String = "com.aistudio.lumaledger.vxqkmz"
    ): String {
        val arr = JSONArray()
        profiles
            .filter { !it.isBuiltIn && it.engineType == AiEngineType.CUSTOM_CLOUD_API }
            .take(MAX_PROFILE_COUNT)
            .forEach { profile ->
                val modelsList = profile.effectiveModels
                val visionSet = modelsList.filter { profile.modelSupportsVision(it) }.toSet()
                val obj = JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("provider", profile.providerType.ifBlank { inferProviderType(profile.baseUrl, profile.name) })
                    put("protocol", "openai")
                    put("baseUrl", profile.baseUrl.trim())
                    put("endpoint", profile.baseUrl.trim())
                    put("defaultModel", profile.modelName.trim())
                    put("modelName", profile.modelName.trim())
                    put("model", profile.modelName.trim())
                    put("models", JSONArray(modelsList))
                    put("visionModels", JSONArray(visionSet.toList()))
                    put("supportsVision", profile.hasAnyVisionModel)
                    put("enabled", true)
                    if (includeApiKeys) {
                        val plain = decryptKey(profile.encryptedApiKey).trim()
                        if (plain.isNotEmpty()) {
                            put("apiKey", plain)
                        }
                    }
                }
                arr.put(obj)
            }

        val root = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("protocolVersion", PROTOCOL_VERSION)
            put("format", "apilot.apiProfiles.v2")
            put("sourceApp", sourceAppName)
            put("sourcePackage", sourcePackage)
            put("includeApiKeys", includeApiKeys)
            put("exportedAt", System.currentTimeMillis())
            put("apiProfiles", arr)
        }
        return root.toString(2)
    }

    /**
     * Tolerantly parses incoming Apilot V2 JSON payloads, provider maps, single profiles, or plain arrays.
     * Enforces payload bounds and `http://` / `https://` URL scheme validation on every entry.
     */
    fun decodeIncomingJson(
        rawJson: String,
        defaultSourceTag: String = ApiProfile.SOURCE_APILOT_JSON
    ): Result<List<ApilotTransferProfile>> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("导入内容为空，请粘贴或选择有效的 Apilot JSON 配置"))
        }
        if (trimmed.toByteArray(Charsets.UTF_8).size > MAX_PAYLOAD_BYTES) {
            return Result.failure(IllegalArgumentException("配置文件体积超过 2MB 安全上限，已拒绝解析"))
        }

        return runCatching {
            val parsed = mutableListOf<ApilotTransferProfile>()
            var rejectedUnsafeUrlCount = 0

            fun addObject(obj: JSONObject, fallbackName: String = "") {
                if (parsed.size >= MAX_PROFILE_COUNT) return
                val extracted = parseSingleProfileObject(obj, fallbackName, defaultSourceTag)
                if (extracted == null) {
                    val rawUrl = extractBaseUrl(obj)
                    if (rawUrl.isNotBlank() && !OpenAiCompatibleClient.isSafeHttpBaseUrl(rawUrl)) {
                        rejectedUnsafeUrlCount++
                    }
                    return
                }
                parsed.add(extracted)
            }

            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until minOf(arr.length(), MAX_PROFILE_COUNT)) {
                    arr.optJSONObject(i)?.let { addObject(it) }
                }
            } else {
                val root = JSONObject(trimmed)
                fun collectFromNode(node: Any?, fallbackName: String = "", depth: Int = 0) {
                    if (node == null || depth > 4 || parsed.size >= MAX_PROFILE_COUNT) return
                    when (node) {
                        is JSONArray -> {
                            for (i in 0 until minOf(node.length(), MAX_PROFILE_COUNT)) {
                                collectFromNode(node.opt(i), fallbackName, depth + 1)
                            }
                        }
                        is JSONObject -> {
                            val arrayKeys = listOf(
                                "apiProfiles", "api_profiles", "profiles", "configs",
                                "services", "items", "list", "providers", "data", "result"
                            )
                            var handledContainer = false
                            for (k in arrayKeys) {
                                val arr = node.optJSONArray(k)
                                if (arr != null && arr.length() > 0) {
                                    collectFromNode(arr, fallbackName, depth + 1)
                                    handledContainer = true
                                }
                            }
                            if (!handledContainer) {
                                val mapObj = node.optJSONObject("providers") ?: node.optJSONObject("profilesMap")
                                if (mapObj != null && extractBaseUrl(mapObj).isBlank()) {
                                    val keys = mapObj.keys()
                                    while (keys.hasNext() && parsed.size < MAX_PROFILE_COUNT) {
                                        val pk = keys.next()
                                        mapObj.optJSONObject(pk)?.let { collectFromNode(it, pk, depth + 1) }
                                    }
                                    handledContainer = true
                                }
                            }
                            if (!handledContainer) {
                                val wrapperKeys = listOf(
                                    "apiProfile", "api_profile", "apiConfig", "api_config",
                                    "selected", "selectedConfig", "selectedProfile", "profile",
                                    "config", "provider", "payload", "data", "result", "item", "api"
                                )
                                for (wk in wrapperKeys) {
                                    val nested = node.optJSONObject(wk)
                                    if (nested != null) {
                                        val before = parsed.size
                                        collectFromNode(nested, fallbackName, depth + 1)
                                        if (parsed.size > before) {
                                            handledContainer = true
                                        }
                                    } else {
                                        val nestedStr = node.optString(wk, "").trim()
                                        if ((nestedStr.startsWith("{") && nestedStr.endsWith("}")) ||
                                            (nestedStr.startsWith("[") && nestedStr.endsWith("]"))
                                        ) {
                                            runCatching {
                                                val parsedNested = if (nestedStr.startsWith("[")) JSONArray(nestedStr) else JSONObject(nestedStr)
                                                val before = parsed.size
                                                collectFromNode(parsedNested, fallbackName, depth + 1)
                                                if (parsed.size > before) handledContainer = true
                                            }
                                        }
                                    }
                                }
                            }
                            if (!handledContainer) {
                                addObject(node, fallbackName)
                            }
                        }
                    }
                }
                collectFromNode(root)
            }

            if (parsed.isEmpty()) {
                val msg = if (rejectedUnsafeUrlCount > 0) {
                    "检测到不合法的接口地址协议（仅允许 http:// 或 https://），已安全拦截"
                } else {
                    "未识别到有效的 API 服务方案，请确认文件为 Apilot V2 JSON 或包含 baseUrl 字段"
                }
                throw IllegalArgumentException(msg)
            }
            parsed
        }
    }

    /**
     * Parses a discrete Gateway / Pick response map (e.g. from Apilot `GRANT_GATEWAY` or `PICK_API_CONFIG` extras).
     */
    fun decodeDiscreteFields(
        name: String?,
        baseUrl: String?,
        defaultModel: String?,
        models: List<String>,
        apiKey: String?,
        providerType: String? = null,
        sourceTag: String = ApiProfile.SOURCE_APILOT_GATEWAY
    ): ApilotTransferProfile? {
        val cleanUrl = baseUrl?.trim().orEmpty()
        if (!OpenAiCompatibleClient.isSafeHttpBaseUrl(cleanUrl)) return null

        val normalizedModels = LinkedHashSet<String>()
        defaultModel?.trim()?.takeIf { it.isNotBlank() }?.let { normalizedModels.add(it) }
        models.forEach { m ->
            val clean = m.trim()
            if (clean.isNotBlank()) normalizedModels.add(clean)
        }
        val primary = normalizedModels.firstOrNull() ?: "default"
        if (normalizedModels.isEmpty()) normalizedModels.add(primary)

        val visionSet = normalizedModels.filter { ApiProfile.inferModelSupportsVision(it) }.toSet()
        val displayName = name?.trim()?.takeIf { it.isNotBlank() }
            ?: if (sourceTag == ApiProfile.SOURCE_APILOT_GATEWAY) "Apilot 本地网关" else "Apilot 授权方案"

        return ApilotTransferProfile(
            id = "apilot_${UUID.randomUUID().toString().take(8)}",
            name = displayName.take(40),
            providerType = providerType?.trim()?.takeIf { it.isNotBlank() }
                ?: if (sourceTag == ApiProfile.SOURCE_APILOT_GATEWAY) "apilot_gateway" else inferProviderType(cleanUrl, displayName),
            baseUrl = cleanUrl,
            defaultModel = primary,
            models = normalizedModels.toList(),
            visionModels = visionSet,
            rawApiKey = apiKey?.trim().orEmpty(),
            supportsVision = visionSet.isNotEmpty(),
            sourceTag = sourceTag,
            selectedForImport = true
        )
    }

    internal fun normalizeCandidateBaseUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("://")) return trimmed
        // Allow bare host/domain returned by some pickers (e.g. "api.deepseek.com/v1") while rejecting schemes like "javascript:"
        val firstSeg = trimmed.substringBefore("/")
        if (!firstSeg.contains(":") && firstSeg.contains(".") && !firstSeg.contains(" ")) {
            return "https://$trimmed"
        }
        return trimmed
    }

    private fun extractBaseUrl(obj: JSONObject): String {
        val candidates = listOf(
            "baseUrl", "base_url", "apiUrl", "api_url", "gatewayUrl", "gateway_url",
            "apiBase", "api_base", "apiBaseUrl", "api_base_url", "openaiBaseUrl", "openai_base_url",
            "serverUrl", "server_url", "requestUrl", "request_url", "apiHost", "api_host",
            "endpoint", "apiEndpoint", "api_endpoint", "host", "url"
        )
        for (key in candidates) {
            val v = normalizeCandidateBaseUrl(obj.optString(key, ""))
            if (v.isNotEmpty()) return v
        }
        // Fallback: scan all keys case-insensitively for any http(s) URL field
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val kl = k.lowercase()
            if (kl.contains("url") || kl.contains("endpoint") || kl.contains("host") || kl.contains("base")) {
                val v = normalizeCandidateBaseUrl(obj.optString(k, ""))
                if (OpenAiCompatibleClient.isSafeHttpBaseUrl(v)) return v
            }
        }
        return ""
    }

    private fun parseSingleProfileObject(
        obj: JSONObject,
        fallbackName: String,
        defaultSourceTag: String
    ): ApilotTransferProfile? {
        val baseUrl = extractBaseUrl(obj)
        if (!OpenAiCompatibleClient.isSafeHttpBaseUrl(baseUrl)) return null

        val models = LinkedHashSet<String>()
        val visionModels = LinkedHashSet<String>()

        val primaryCandidate = listOf(
            "defaultModel", "default_model", "modelName", "model_name", "selectedModel",
            "selected_model", "modelId", "model_id", "model", "chatModel", "chat_model"
        ).firstNotNullOfOrNull { key -> obj.optString(key, "").trim().takeIf { it.isNotBlank() } }
        if (!primaryCandidate.isNullOrBlank()) {
            models.add(primaryCandidate)
        }

        // Support JSON array of strings OR objects `{ id, name, enabled, supportsVision }`
        val modelsArr = obj.optJSONArray("models")
            ?: obj.optJSONArray("modelList")
            ?: obj.optJSONArray("availableModels")
            ?: obj.optJSONArray("modelCatalog")
        if (modelsArr != null) {
            for (i in 0 until minOf(modelsArr.length(), 100)) {
                val entry = modelsArr.opt(i)
                when (entry) {
                    is String -> {
                        val clean = entry.trim()
                        if (clean.isNotBlank()) models.add(clean)
                    }
                    is JSONObject -> {
                        if (entry.has("enabled") && !entry.optBoolean("enabled", true)) continue
                        val mid = entry.optString("id")
                            .ifBlank { entry.optString("model") }
                            .ifBlank { entry.optString("name") }
                            .trim()
                        if (mid.isNotBlank()) {
                            models.add(mid)
                            if (entry.optBoolean("supportsVision", false) || entry.optBoolean("vision", false)) {
                                visionModels.add(mid)
                            }
                        }
                    }
                }
            }
        }

        val explicitVisionArr = obj.optJSONArray("visionModels")
        if (explicitVisionArr != null) {
            for (i in 0 until explicitVisionArr.length()) {
                val vm = explicitVisionArr.optString(i, "").trim()
                if (vm.isNotBlank()) visionModels.add(vm)
            }
        }

        val defaultModel = primaryCandidate ?: models.firstOrNull() ?: "gpt-4o-mini"
        if (models.isEmpty()) models.add(defaultModel)

        models.forEach { m ->
            if (ApiProfile.inferModelSupportsVision(m)) visionModels.add(m)
        }
        val explicitVisionFlag = obj.optBoolean("supportsVision", false) || obj.optBoolean("vision", false)
        if (explicitVisionFlag) visionModels.add(defaultModel)

        val apiKey = listOf(
            "apiKey", "api_key", "secretKey", "secret_key", "token", "accessToken",
            "access_token", "gatewayToken", "gateway_token", "authToken", "auth_token", "key", "secret"
        ).firstNotNullOfOrNull { key -> obj.optString(key, "").trim().takeIf { it.isNotBlank() } }
            .orEmpty()

        val rawName = listOf(
            "name", "displayName", "display_name", "profileName", "profile_name",
            "configName", "config_name", "title", "label", "providerName", "provider_name"
        ).firstNotNullOfOrNull { key -> obj.optString(key, "").trim().takeIf { it.isNotBlank() } }
            ?: fallbackName.ifBlank { inferFriendlyName(baseUrl) }

        val providerType = obj.optString("provider", "")
            .ifBlank { obj.optString("providerType", "") }
            .trim()
            .ifBlank { inferProviderType(baseUrl, rawName) }

        val rawId = obj.optString("id", "").trim()
            .takeIf { it.isNotBlank() && it.length <= 48 }
            ?: "apilot_${UUID.randomUUID().toString().take(8)}"

        return ApilotTransferProfile(
            id = rawId,
            name = rawName.take(40),
            providerType = providerType.take(32),
            baseUrl = baseUrl,
            defaultModel = defaultModel,
            models = models.toList(),
            visionModels = visionModels,
            rawApiKey = apiKey,
            supportsVision = explicitVisionFlag || visionModels.isNotEmpty(),
            sourceTag = defaultSourceTag,
            selectedForImport = true
        )
    }

    fun inferProviderType(baseUrl: String, name: String = ""): String {
        val hay = "${baseUrl.lowercase()} ${name.lowercase()}"
        return when {
            hay.contains("127.0.0.1") || hay.contains("localhost") || hay.contains("apilot") -> "apilot_gateway"
            hay.contains("deepseek") -> "deepseek"
            hay.contains("dashscope") || hay.contains("qwen") || hay.contains("千问") -> "qwen"
            hay.contains("siliconflow") || hay.contains("硅基") -> "siliconflow"
            hay.contains("bigmodel") || hay.contains("zhipu") || hay.contains("智谱") -> "zhipu"
            hay.contains("moonshot") || hay.contains("kimi") -> "kimi"
            hay.contains("xf-yun") || hay.contains("spark") || hay.contains("星火") -> "spark"
            hay.contains("openrouter") -> "openrouter"
            hay.contains("volces") || hay.contains("doubao") || hay.contains("ark.cn") -> "doubao"
            hay.contains("generativelanguage.googleapis") || hay.contains("gemini") -> "gemini"
            hay.contains("openai.com") -> "openai"
            else -> "custom"
        }
    }

    private fun inferFriendlyName(baseUrl: String): String = when (inferProviderType(baseUrl)) {
        "apilot_gateway" -> "Apilot 本地网关"
        "deepseek" -> "DeepSeek"
        "qwen" -> "阿里云百炼 · 通义千问"
        "siliconflow" -> "硅基流动 SiliconFlow"
        "zhipu" -> "智谱 GLM"
        "kimi" -> "Kimi 月之暗面"
        "spark" -> "讯飞星火"
        "openrouter" -> "OpenRouter"
        "doubao" -> "火山方舟 · 豆包"
        "gemini" -> "Google Gemini"
        "openai" -> "OpenAI"
        else -> baseUrl.removePrefix("https://").removePrefix("http://").substringBefore("/").take(28)
    }
}

/**
 * Android Intent & one-time FileProvider Content URI transport for `yuelangmanle/Apilot`.
 * Follows Apilot's V2 `apiProfiles` convention: direct Intent launch (no brittle `resolveActivity` pre-check),
 * graceful fallback to Apilot GitHub download or universal JSON sharing if Apilot isn't installed.
 */
object ApilotAndroidBridge {

    const val APILOT_GITHUB_URL = "https://github.com/yuelangmanle/Apilot"
    const val MIME_APILOT_JSON = "application/json"

    val KNOWN_APILOT_PACKAGES = listOf(
        "com.apilot",
        "com.yuelangmanle.apilot",
        "io.github.yuelangmanle.apilot",
        "com.yuelangmanle.api_manager",
        "com.apilot.app",
        "com.apilot.manager",
        "dev.yuelangmanle.apilot",
        "com.example.apilot",
        "com.example.api_manager"
    )

    // Standard Apilot Android interop action candidates (tried in order when user doesn't specify custom prefix)
    val IMPORT_ACTION_CANDIDATES = listOf(
        "com.apilot.action.IMPORT_API_CONFIGS",
        "com.apilot.intent.action.IMPORT_API_CONFIGS",
        "com.example.api_manager.action.IMPORT_API_CONFIGS",
        "com.example.api_manager.IMPORT_API_CONFIGS",
        "com.api_manager.action.IMPORT_API_CONFIGS",
        "com.yuelangmanle.apilot.action.IMPORT_API_CONFIGS",
        "io.github.yuelangmanle.apilot.action.IMPORT_API_CONFIGS",
        "com.yuelangmanle.api_manager.action.IMPORT_API_CONFIGS",
        "com.apilot.app.action.IMPORT_API_CONFIGS",
        "apilot.action.IMPORT_API_CONFIGS",
        "apilot.intent.action.IMPORT_API_CONFIGS"
    )

    val PICK_ACTION_CANDIDATES = listOf(
        "com.apilot.action.PICK_API_CONFIG",
        "com.apilot.intent.action.PICK_API_CONFIG",
        "com.example.api_manager.action.PICK_API_CONFIG",
        "com.example.api_manager.PICK_API_CONFIG",
        "com.api_manager.action.PICK_API_CONFIG",
        "com.yuelangmanle.apilot.action.PICK_API_CONFIG",
        "io.github.yuelangmanle.apilot.action.PICK_API_CONFIG",
        "com.yuelangmanle.api_manager.action.PICK_API_CONFIG",
        "com.apilot.app.action.PICK_API_CONFIG",
        "apilot.action.PICK_API_CONFIG",
        "apilot.intent.action.PICK_API_CONFIG"
    )

    val GATEWAY_ACTION_CANDIDATES = listOf(
        "com.apilot.action.GRANT_GATEWAY",
        "com.apilot.intent.action.GRANT_GATEWAY",
        "com.example.api_manager.action.GRANT_GATEWAY",
        "com.example.api_manager.GRANT_GATEWAY",
        "com.api_manager.action.GRANT_GATEWAY",
        "com.yuelangmanle.apilot.action.GRANT_GATEWAY",
        "io.github.yuelangmanle.apilot.action.GRANT_GATEWAY",
        "com.yuelangmanle.api_manager.action.GRANT_GATEWAY",
        "com.apilot.app.action.GRANT_GATEWAY",
        "apilot.action.GRANT_GATEWAY",
        "apilot.intent.action.GRANT_GATEWAY"
    )

    val DEEP_LINK_SCHEMES = listOf("apilot", "apimanager", "api-manager")

    @Immutable
    data class DiscoveredInteropFilter(
        val packageName: String,
        val activityName: String,
        val actions: List<String>,
        val categories: List<String> = emptyList(),
        val schemes: List<String> = emptyList(),
        val hosts: List<String> = emptyList(),
        val pathPrefixes: List<String> = emptyList(),
        val mimeTypes: List<String> = emptyList()
    ) {
        val summaryLabel: String
            get() {
                val actionPart = actions.firstOrNull { it != Intent.ACTION_MAIN } ?: actions.firstOrNull().orEmpty()
                val schemePart = schemes.firstOrNull()?.let { s ->
                    val h = hosts.firstOrNull().orEmpty()
                    if (h.isNotBlank()) "$s://$h" else "$s://"
                }.orEmpty()
                val mimePart = mimeTypes.firstOrNull().orEmpty()
                return listOf(actionPart, schemePart, mimePart).filter { it.isNotBlank() }.joinToString(" · ")
            }
    }

    private const val ANDROID_XML_NS = "http://schemas.android.com/apk/res/android"

    /**
     * Reads the binary `AndroidManifest.xml` directly from an already-installed Apilot APK
     * (visible via `<queries>`) to auto-discover its real exported `<activity>` `<intent-filter>`
     * actions, schemes, hosts, and MIME types in <5ms with zero extra permissions.
     */
    fun discoverExportedInteropFilters(
        context: Context,
        packageName: String
    ): List<DiscoveredInteropFilter> {
        val pkg = packageName.trim()
        if (pkg.isBlank()) return emptyList()
        return runCatching {
            val assets = runCatching {
                context.createPackageContext(pkg, Context.CONTEXT_RESTRICTED).assets
            }.getOrElse {
                context.packageManager.getResourcesForApplication(pkg).assets
            }
            val parser = assets.openXmlResourceParser("AndroidManifest.xml")
            val results = mutableListOf<DiscoveredInteropFilter>()

            var inActivity = false
            var activityExported = true
            var activityName = ""
            var inFilter = false
            val actions = mutableListOf<String>()
            val categories = mutableListOf<String>()
            val schemes = mutableListOf<String>()
            val hosts = mutableListOf<String>()
            val pathPrefixes = mutableListOf<String>()
            val mimeTypes = mutableListOf<String>()

            fun attr(name: String): String {
                val byNs = parser.getAttributeValue(ANDROID_XML_NS, name)
                if (!byNs.isNullOrBlank()) return byNs
                for (i in 0 until parser.attributeCount) {
                    if (parser.getAttributeName(i) == name) {
                        return parser.getAttributeValue(i).orEmpty()
                    }
                }
                return ""
            }

            try {
                var event = parser.eventType
                while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        org.xmlpull.v1.XmlPullParser.START_TAG -> {
                            when (parser.name) {
                                "activity", "activity-alias" -> {
                                    inActivity = true
                                    val rawName = attr("name")
                                    activityName = when {
                                        rawName.startsWith(".") -> "$pkg$rawName"
                                        rawName.isNotBlank() && !rawName.contains(".") -> "$pkg.$rawName"
                                        else -> rawName
                                    }
                                    val exportedRaw = attr("exported").lowercase()
                                    // If explicitly "false", never try to launch it.
                                    activityExported = exportedRaw != "false"
                                }
                                "intent-filter" -> if (inActivity) {
                                    inFilter = true
                                    actions.clear()
                                    categories.clear()
                                    schemes.clear()
                                    hosts.clear()
                                    pathPrefixes.clear()
                                    mimeTypes.clear()
                                }
                                "action" -> if (inFilter) {
                                    attr("name").takeIf { it.isNotBlank() }?.let { actions.add(it) }
                                }
                                "category" -> if (inFilter) {
                                    attr("name").takeIf { it.isNotBlank() }?.let { categories.add(it) }
                                }
                                "data" -> if (inFilter) {
                                    attr("scheme").takeIf { it.isNotBlank() }?.let { schemes.add(it) }
                                    attr("host").takeIf { it.isNotBlank() }?.let { hosts.add(it) }
                                    attr("pathPrefix").takeIf { it.isNotBlank() }?.let { pathPrefixes.add(it) }
                                    attr("path").takeIf { it.isNotBlank() }?.let { pathPrefixes.add(it) }
                                    attr("mimeType").takeIf { it.isNotBlank() }?.let { mimeTypes.add(it) }
                                }
                            }
                        }
                        org.xmlpull.v1.XmlPullParser.END_TAG -> {
                            when (parser.name) {
                                "intent-filter" -> {
                                    if (inActivity && inFilter && activityExported && actions.isNotEmpty()) {
                                        val isPureLauncher = actions.size == 1 &&
                                            actions.first() == Intent.ACTION_MAIN &&
                                            categories.contains(Intent.CATEGORY_LAUNCHER) &&
                                            schemes.isEmpty() && mimeTypes.isEmpty()
                                        if (!isPureLauncher) {
                                            results.add(
                                                DiscoveredInteropFilter(
                                                    packageName = pkg,
                                                    activityName = activityName,
                                                    actions = actions.distinct(),
                                                    categories = categories.distinct(),
                                                    schemes = schemes.distinct(),
                                                    hosts = hosts.distinct(),
                                                    pathPrefixes = pathPrefixes.distinct(),
                                                    mimeTypes = mimeTypes.distinct()
                                                )
                                            )
                                        }
                                    }
                                    inFilter = false
                                }
                                "activity", "activity-alias" -> {
                                    inActivity = false
                                    activityName = ""
                                }
                            }
                        }
                    }
                    event = parser.next()
                }
            } finally {
                runCatching { parser.close() }
            }
            results
        }.getOrDefault(emptyList())
    }

    /**
     * Pure-Kotlin matcher that ranks runtime-discovered `<intent-filter>` entries from an installed
     * Apilot APK against the requested operation (`PICK_API_CONFIG`, `IMPORT_API_CONFIGS`, `GRANT_GATEWAY`).
     */
    fun matchDiscoveredFiltersForOperation(
        filters: List<DiscoveredInteropFilter>,
        operationSuffix: String
    ): List<DiscoveredInteropFilter> {
        if (filters.isEmpty()) return emptyList()
        val opUpper = operationSuffix.uppercase()
        val isPick = opUpper.contains("PICK")
        val isImport = opUpper.contains("IMPORT")
        val isGateway = opUpper.contains("GATEWAY")

        return filters.mapNotNull { filter ->
            val joined = buildString {
                append(filter.actions.joinToString(" "))
                append(' ')
                append(filter.hosts.joinToString(" "))
                append(' ')
                append(filter.pathPrefixes.joinToString(" "))
                append(' ')
                append(filter.schemes.joinToString(" "))
                append(' ')
                append(filter.activityName)
            }.lowercase()

            var score = 0
            // Exact suffix match wins immediately
            if (filter.actions.any { it.uppercase().endsWith(opUpper) }) score += 100

            when {
                isPick -> {
                    if (joined.contains("pick") || joined.contains("select") || joined.contains("choose")) score += 60
                    if (joined.contains("auth") || joined.contains("share_config") || joined.contains("get_config") || joined.contains("export")) score += 35
                    if (joined.contains("api_config") || joined.contains("profile") || joined.contains("provider")) score += 25
                    if (filter.actions.any { it == Intent.ACTION_PICK || it == Intent.ACTION_GET_CONTENT }) score += 40
                    if (filter.schemes.any { it.contains("apilot") || it.contains("api") }) score += 18
                    // Penalize pure import/gateway filters so we don't misfire
                    if (joined.contains("import") && !joined.contains("pick")) score -= 40
                    if (joined.contains("gateway") && !joined.contains("pick")) score -= 35
                }
                isImport -> {
                    if (joined.contains("import") || joined.contains("push") || joined.contains("receive") || joined.contains("add_config")) score += 60
                    if (filter.actions.any { it == Intent.ACTION_SEND || it == Intent.ACTION_VIEW } &&
                        filter.mimeTypes.any { it.contains("json") || it == "*/*" || it == "text/plain" }
                    ) score += 45
                    if (filter.schemes.any { it.contains("apilot") || it.contains("api") } &&
                        (joined.contains("import") || filter.hosts.isEmpty())
                    ) score += 25
                    if (joined.contains("gateway") && !joined.contains("import")) score -= 35
                }
                isGateway -> {
                    if (joined.contains("gateway") || joined.contains("grant") || joined.contains("proxy") || joined.contains("server")) score += 65
                    if (filter.schemes.any { it.contains("apilot") || it.contains("api") }) score += 18
                    if (joined.contains("import") && !joined.contains("gateway")) score -= 35
                }
            }

            if (score > 0) filter to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    /**
     * Builds concrete launchable Intent variants matching a runtime-discovered `<intent-filter>`
     * (respecting its exact action, scheme/host, and MIME type requirements).
     */
    fun buildIntentsFromDiscoveredFilter(
        context: Context,
        filter: DiscoveredInteropFilter,
        deepLinkHost: String,
        contentUri: Uri? = null,
        extraSetup: Intent.() -> Unit = {}
    ): List<Intent> {
        val out = mutableListOf<Intent>()
        val targetActions = filter.actions.filter { it != Intent.ACTION_MAIN }.ifEmpty { filter.actions }
        for (action in targetActions) {
            if (filter.schemes.isNotEmpty() && (action == Intent.ACTION_VIEW || filter.mimeTypes.isEmpty())) {
                for (scheme in filter.schemes) {
                    val host = filter.hosts.firstOrNull().orEmpty().ifBlank { deepLinkHost }
                    val pathPrefix = filter.pathPrefixes.firstOrNull().orEmpty()
                    val uriBuilder = Uri.Builder()
                        .scheme(scheme)
                        .authority(host)
                    if (pathPrefix.isNotBlank()) {
                        uriBuilder.encodedPath(if (pathPrefix.startsWith("/")) pathPrefix else "/$pathPrefix")
                    }
                    uriBuilder
                        .appendQueryParameter("schemaVersion", ApilotInteropCodec.SCHEMA_VERSION.toString())
                        .appendQueryParameter("protocolVersion", ApilotInteropCodec.PROTOCOL_VERSION.toString())
                        .appendQueryParameter("sourceApp", "LumaLedger")
                        .appendQueryParameter("sourcePackage", context.packageName)
                    if (contentUri != null) {
                        uriBuilder.appendQueryParameter("payloadUri", contentUri.toString())
                    }
                    out.add(
                        Intent(action, uriBuilder.build()).apply {
                            setPackage(filter.packageName)
                            if (contentUri != null) {
                                clipData = ClipData.newRawUri("apilot_api_profiles_v2", contentUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            extraSetup()
                        }
                    )
                }
            } else if (filter.mimeTypes.isNotEmpty()) {
                val mime = filter.mimeTypes.firstOrNull { it.contains("json") }
                    ?: filter.mimeTypes.firstOrNull { it == "*/*" }
                    ?: filter.mimeTypes.first()
                out.add(
                    Intent(action).apply {
                        setPackage(filter.packageName)
                        if (contentUri != null) {
                            setDataAndType(contentUri, mime)
                            putExtra(Intent.EXTRA_STREAM, contentUri)
                            clipData = ClipData.newRawUri("apilot_api_profiles_v2", contentUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } else {
                            type = mime
                        }
                        extraSetup()
                    }
                )
            } else {
                out.add(
                    Intent(action).apply {
                        setPackage(filter.packageName)
                        if (contentUri != null) {
                            putExtra(Intent.EXTRA_STREAM, contentUri)
                            putExtra("payloadUri", contentUri.toString())
                            clipData = ClipData.newRawUri("apilot_api_profiles_v2", contentUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        extraSetup()
                    }
                )
            }
        }
        return out
    }

    /**
     * Pure-Kotlin action candidate builder that prepends package-derived actions whenever the user
     * specifies a custom or self-built Apilot package ID.
     */
    fun resolveActionCandidates(
        baseCandidates: List<String>,
        actionSuffix: String,
        customPackageName: String = ""
    ): List<String> {
        val pkg = customPackageName.trim()
        if (pkg.isBlank()) return baseCandidates
        val derived = listOf(
            "$pkg.action.$actionSuffix",
            "$pkg.intent.action.$actionSuffix",
            "$pkg.$actionSuffix"
        )
        return (derived + baseCandidates).distinct()
    }

    /**
     * Probes known Apilot package names (plus any user-entered package) visible through `<queries>`.
     * Purely diagnostic — we never rely on this to block direct Intent launches!
     */
    fun detectInstalledApilotPackages(context: Context, customPackageName: String = ""): List<String> {
        val pm = context.packageManager
        val candidates = buildList {
            val custom = customPackageName.trim()
            if (custom.isNotBlank()) add(custom)
            addAll(KNOWN_APILOT_PACKAGES)
        }.distinct()
        return candidates.filter { pkg ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, android.content.pm.PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
        }
    }

    /**
     * Builds an `apilot://` (or `apimanager://`) DeepLink fallback Intent for Apilot versions exposing URI scheme handlers.
     */
    fun buildApilotDeepLinkIntent(
        context: Context,
        hostAction: String,
        customPackageName: String = "",
        contentUri: Uri? = null,
        scheme: String = "apilot"
    ): Intent {
        val uriBuilder = Uri.Builder()
            .scheme(scheme)
            .authority(hostAction)
            .appendQueryParameter("schemaVersion", ApilotInteropCodec.SCHEMA_VERSION.toString())
            .appendQueryParameter("protocolVersion", ApilotInteropCodec.PROTOCOL_VERSION.toString())
            .appendQueryParameter("sourceApp", "LumaLedger")
            .appendQueryParameter("sourcePackage", context.packageName)
        if (contentUri != null) {
            uriBuilder.appendQueryParameter("payloadUri", contentUri.toString())
        }
        return Intent(Intent.ACTION_VIEW, uriBuilder.build()).apply {
            val pkg = customPackageName.trim()
            if (pkg.isNotBlank()) setPackage(pkg)
            if (contentUri != null) {
                clipData = ClipData.newRawUri("apilot_api_profiles_v2", contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private const val TRANSFER_SUBDIR = "apilot_transfer"
    private const val STALE_TEMP_MS = 10 * 60 * 1000L

    /**
     * Writes V2 `apiProfiles` JSON into a strictly scoped one-time cache file and returns its FileProvider `content://` URI.
     */
    fun createOneTimeTransferUri(context: Context, v2Json: String): Uri {
        val dir = File(context.cacheDir, TRANSFER_SUBDIR).apply { mkdirs() }
        // Auto-purge stale one-time transfer files (>10 min old) for key hygiene
        val cutoff = System.currentTimeMillis() - STALE_TEMP_MS
        dir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff) runCatching { f.delete() }
        }
        val file = File(dir, "lumaledger_apilot_v2_${System.currentTimeMillis()}.json")
        file.writeText(v2Json, Charsets.UTF_8)
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }

    /**
     * Builds a V2 `IMPORT_API_CONFIGS` Intent carrying a one-time `content://` URI with read permission.
     */
    fun buildPushToApilotIntent(
        context: Context,
        action: String,
        contentUri: Uri,
        profileCount: Int,
        includeApiKeys: Boolean,
        targetPackage: String = ""
    ): Intent {
        return Intent(action).apply {
            val pkg = targetPackage.trim()
            if (pkg.isNotBlank()) setPackage(pkg)
            setDataAndType(contentUri, MIME_APILOT_JSON)
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra("schemaVersion", ApilotInteropCodec.SCHEMA_VERSION)
            putExtra("protocolVersion", ApilotInteropCodec.PROTOCOL_VERSION)
            putExtra("sourceApp", "LumaLedger")
            putExtra("sourcePackage", context.packageName)
            putExtra("profileCount", profileCount)
            putExtra("includeApiKeys", includeApiKeys)
            clipData = ClipData.newRawUri("apilot_api_profiles_v2", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Builds a V2 `PICK_API_CONFIG` Intent requesting Apilot to let the user authorize & pick a profile.
     */
    fun buildPickFromApilotIntent(
        context: Context,
        action: String,
        targetPackage: String = ""
    ): Intent {
        return Intent(action).apply {
            val pkg = targetPackage.trim()
            if (pkg.isNotBlank()) setPackage(pkg)
            putExtra("schemaVersion", ApilotInteropCodec.SCHEMA_VERSION)
            putExtra("protocolVersion", ApilotInteropCodec.PROTOCOL_VERSION)
            putExtra("sourceApp", "光羽记账 LumaLedger")
            putExtra("sourcePackage", context.packageName)
            putExtra("requestApiProfilesV2", true)
        }
    }

    /**
     * Builds a V2 `GRANT_GATEWAY` Intent requesting Apilot to authorize its local OpenAI-compatible AI gateway.
     */
    fun buildGrantGatewayIntent(
        context: Context,
        action: String,
        targetPackage: String = ""
    ): Intent {
        return Intent(action).apply {
            val pkg = targetPackage.trim()
            if (pkg.isNotBlank()) setPackage(pkg)
            putExtra("schemaVersion", ApilotInteropCodec.SCHEMA_VERSION)
            putExtra("protocolVersion", ApilotInteropCodec.PROTOCOL_VERSION)
            putExtra("sourceApp", "光羽记账 LumaLedger")
            putExtra("sourcePackage", context.packageName)
        }
    }

    /**
     * Builds a universal Android Share Intent (`application/json`) for cross-app or PC Apilot file transfer.
     */
    fun buildShareJsonFileIntent(contentUri: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_APILOT_JSON
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_TITLE, "LumaLedger_Apilot_V2.json")
            clipData = ClipData.newRawUri("LumaLedger_Apilot_V2.json", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "分享或发送至 Apilot / 文件管理")
    }

    /**
     * Reads text safely from a Content URI (enforcing the 2 MB payload bound).
     */
    fun readBoundedUtf8FromUri(context: Context, uri: Uri): Result<String> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val maxBytes = ApilotInteropCodec.MAX_PAYLOAD_BYTES
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("文件体积超过 2MB 安全限制，已中止读取")
                }
                out.write(buffer, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        } ?: throw IllegalStateException("无法打开所选配置文件")
    }

    /**
     * Pure-Kotlin parser over flattened key/value extras (including nested Bundles / normalized prefixes),
     * fully JVM unit-testable for Apilot `PICK_API_CONFIG` & `GRANT_GATEWAY` responses.
     */
    fun extractProfilesFromFlatExtras(
        flatStrings: Map<String, String>,
        flatStringLists: Map<String, List<String>> = emptyMap(),
        defaultSourceTag: String = ApiProfile.SOURCE_APILOT_PICK
    ): Result<List<ApilotTransferProfile>> {
        // 1. Try ANY string value that looks like JSON object/array
        for ((_, rawVal) in flatStrings) {
            val trimmed = rawVal.trim()
            if ((trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                (trimmed.startsWith("[") && trimmed.endsWith("]"))
            ) {
                val decoded = ApilotInteropCodec.decodeIncomingJson(trimmed, defaultSourceTag)
                if (decoded.isSuccess) return decoded
            }
        }

        // 2. Normalize all keys (strip package/extra prefixes like `com.example.api_manager.extra.` and underscores)
        fun normalizeKey(rawKey: String): String {
            val tail = rawKey.substringAfterLast('.').substringAfterLast(':')
            return tail.lowercase()
                .removePrefix("extra_")
                .removePrefix("extra")
                .replace("_", "")
                .replace("-", "")
        }

        val normalizedEntries = flatStrings.entries
            .map { (k, v) -> normalizeKey(k) to v.trim() }
            .filter { it.second.isNotBlank() }

        fun findByExactOrContains(exact: List<String>, contains: List<String>): String? {
            for (e in exact) {
                normalizedEntries.firstOrNull { it.first == e }?.let { return it.second }
            }
            for (c in contains) {
                normalizedEntries.firstOrNull { it.first.contains(c) }?.let { return it.second }
            }
            return null
        }

        // URL candidate: prefer explicit url/endpoint/base/host keys, then any value starting with http(s)://
        val rawUrl = findByExactOrContains(
            exact = listOf(
                "gatewayurl", "baseurl", "apiurl", "apibase", "apibaseurl",
                "endpoint", "apiendpoint", "openaibaseurl", "serverurl", "requesturl", "apihost", "host", "url"
            ),
            contains = listOf("baseurl", "apiurl", "gatewayurl", "endpoint", "url", "host")
        ) ?: normalizedEntries.firstOrNull {
            val v = it.second.lowercase()
            v.startsWith("https://") || v.startsWith("http://")
        }?.second

        val cleanUrl = ApilotInteropCodec.normalizeCandidateBaseUrl(rawUrl)
        if (cleanUrl.isNotBlank() && OpenAiCompatibleClient.isSafeHttpBaseUrl(cleanUrl)) {
            val name = findByExactOrContains(
                exact = listOf("name", "displayname", "profilename", "configname", "providername", "title", "label"),
                contains = listOf("profilename", "configname", "displayname", "name", "title", "label")
            )
            val model = findByExactOrContains(
                exact = listOf("defaultmodel", "modelname", "selectedmodel", "modelid", "model", "chatmodel"),
                contains = listOf("defaultmodel", "selectedmodel", "modelname", "modelid", "model")
            )
            val key = findByExactOrContains(
                exact = listOf("apikey", "secretkey", "gatewaytoken", "accesstoken", "authtoken", "token", "key", "secret"),
                contains = listOf("apikey", "token", "secret", "key")
            )
            val provider = findByExactOrContains(
                exact = listOf("provider", "providertype", "vendor", "protocol"),
                contains = listOf("provider")
            )

            val modelsList = LinkedHashSet<String>()
            flatStringLists.forEach { (k, list) ->
                if (normalizeKey(k).contains("model")) {
                    list.forEach { item -> item.trim().takeIf { it.isNotBlank() }?.let { modelsList.add(it) } }
                }
            }
            normalizedEntries.forEach { (nk, v) ->
                if (nk == "models" || nk == "modellist" || nk == "availablemodels") {
                    if (v.startsWith("[")) {
                        modelsList.addAll(OpenAiCompatibleClient.parseModelsListJson(v))
                    } else {
                        v.split(",", "\n", ";").map { it.trim() }.filter { it.isNotBlank() }.forEach { modelsList.add(it) }
                    }
                }
            }

            val profile = ApilotInteropCodec.decodeDiscreteFields(
                name = name,
                baseUrl = cleanUrl,
                defaultModel = model,
                models = modelsList.toList(),
                apiKey = key,
                providerType = provider,
                sourceTag = defaultSourceTag
            )
            if (profile != null) {
                return Result.success(listOf(profile))
            }
        }

        return Result.failure(IllegalArgumentException("未能从返回字段中解析出有效的接口地址"))
    }

    /**
     * Extracts Apilot profiles from any incoming Android Intent (`PICK_API_CONFIG` result,
     * `GRANT_GATEWAY` result, `IMPORT_API_CONFIGS`, `ACTION_VIEW`, or `ACTION_SEND`).
     */
    fun extractProfilesFromIntent(
        context: Context,
        intent: Intent?,
        defaultSourceTag: String
    ): Result<List<ApilotTransferProfile>> {
        if (intent == null) {
            return Result.failure(IllegalArgumentException("未收到来自 Apilot 的返回数据"))
        }

        val candidateUris = LinkedHashSet<Uri>()
        intent.data?.let { candidateUris.add(it) }
        getParcelableStreamUri(intent)?.let { candidateUris.add(it) }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { candidateUris.add(it) }
            }
        }

        // Collect ALL extras recursively (including nested Bundles, Uri extras, String arrays, CharSequences)
        val flatStrings = LinkedHashMap<String, String>()
        val flatLists = LinkedHashMap<String, List<String>>()
        val discoveredKeyNames = LinkedHashSet<String>()

        fun collectBundle(bundle: android.os.Bundle?, prefix: String = "", depth: Int = 0) {
            if (bundle == null || depth > 3) return
            for (k in bundle.keySet()) {
                val fullKey = if (prefix.isBlank()) k else "$prefix.$k"
                discoveredKeyNames.add(fullKey)
                @Suppress("DEPRECATION")
                val value = runCatching { bundle.get(k) }.getOrNull() ?: continue
                when (value) {
                    is Uri -> candidateUris.add(value)
                    is android.os.Bundle -> collectBundle(value, fullKey, depth + 1)
                    is String -> {
                        val t = value.trim()
                        if (t.startsWith("content://") || t.startsWith("file://")) {
                            runCatching { Uri.parse(t) }.getOrNull()?.let { candidateUris.add(it) }
                        }
                        flatStrings[fullKey] = t
                    }
                    is CharSequence -> {
                        flatStrings[fullKey] = value.toString().trim()
                    }
                    is Array<*> -> {
                        val strs = value.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                        if (strs.isNotEmpty()) flatLists[fullKey] = strs
                    }
                    is ArrayList<*> -> {
                        val strs = value.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                        if (strs.isNotEmpty()) flatLists[fullKey] = strs
                    }
                }
            }
        }
        collectBundle(intent.extras)

        // 1. Check any content:// / file:// URI (from intent.data, EXTRA_STREAM, clipData, or string extra)
        for (uri in candidateUris) {
            if (uri.scheme == "content" || uri.scheme == "file") {
                val textRes = readBoundedUtf8FromUri(context, uri)
                if (textRes.isSuccess) {
                    val decoded = ApilotInteropCodec.decodeIncomingJson(textRes.getOrThrow(), defaultSourceTag)
                    if (decoded.isSuccess) return decoded
                }
            } else {
                // Custom scheme URI carrying query parameters (e.g. apilot://result?baseUrl=...&apiKey=...)
                val queryMap = LinkedHashMap<String, String>()
                runCatching {
                    uri.queryParameterNames.forEach { qk ->
                        uri.getQueryParameter(qk)?.takeIf { it.isNotBlank() }?.let { queryMap[qk] = it }
                    }
                }
                if (queryMap.isNotEmpty()) {
                    val fromQuery = extractProfilesFromFlatExtras(queryMap, emptyMap(), defaultSourceTag)
                    if (fromQuery.isSuccess) return fromQuery
                }
            }
        }

        // 2. Check ClipData text items (some pickers pass JSON in ClipData text)
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                val clipText = clip.getItemAt(i)?.coerceToText(context)?.toString()?.trim()
                if (!clipText.isNullOrBlank() && (clipText.startsWith("{") || clipText.startsWith("["))) {
                    val decoded = ApilotInteropCodec.decodeIncomingJson(clipText, defaultSourceTag)
                    if (decoded.isSuccess) return decoded
                }
            }
        }

        // 3. Universal recursive extra scanner (handles ANY JSON key or discrete field naming convention)
        val fromExtras = extractProfilesFromFlatExtras(flatStrings, flatLists, defaultSourceTag)
        if (fromExtras.isSuccess) return fromExtras

        val keyHint = if (discoveredKeyNames.isNotEmpty()) {
            "（收到字段：${discoveredKeyNames.take(8).joinToString(", ")}）"
        } else if (intent.data != null) {
            "（收到 URI scheme=${intent.data?.scheme ?: "unknown"}）"
        } else {
            "（未收到任何返回字段）"
        }
        return Result.failure(
            IllegalArgumentException("未能从返回数据中解析出有效的 API 配置$keyHint，请改用 JSON 互传或反馈字段名")
        )
    }

    private fun getParcelableStreamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
}
