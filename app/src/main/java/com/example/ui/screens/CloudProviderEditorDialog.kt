package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ApiProfile
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaTextField
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.launch

data class CloudProviderTemplate(
    val id: String,
    val label: String,
    val tag: String,
    val defaultName: String,
    val baseUrl: String,
    val defaultModels: List<String>,
    val hint: String
)

val CLOUD_PROVIDER_TEMPLATES = listOf(
    CloudProviderTemplate(
        id = "sensenova",
        label = "商汤日日新",
        tag = "全模型已调优",
        defaultName = "商汤 SenseNova",
        baseUrl = "https://token.sensenova.cn/v1",
        defaultModels = listOf(
            "sensenova-6.8-flash-lite",
            "sensenova-6.8-flash",
            "deepseek-flash",
            "kimi-k3",
            "glm-5.3"
        ),
        hint = "platform.sensenova.cn 申请 Key · 已针对 6.8-Flash / Flash-Lite / DeepSeek-Flash / Kimi-K3 / GLM-5.3 思考预算与多模态识图逐一调优"
    ),
    CloudProviderTemplate(
        id = "deepseek",
        label = "DeepSeek",
        tag = "官方调优",
        defaultName = "DeepSeek 官方",
        baseUrl = "https://api.deepseek.com/v1",
        defaultModels = listOf("deepseek-chat", "deepseek-reasoner"),
        hint = "platform.deepseek.com 申请 Key · V3 极速零温结构化提取 + R1 6K 推理预算防截断，小票自动走 2D OCR + DeepSeek 混合精析"
    ),
    CloudProviderTemplate(
        id = "zhipu",
        label = "智谱 BigModel",
        tag = "GLM-5/4V调优",
        defaultName = "智谱 BigModel",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4",
        defaultModels = listOf(
            "glm-5.4",
            "glm-5.3",
            "glm-5.3-flash",
            "glm-5v-turbo",
            "glm-4.6v",
            "glm-4.5v",
            "glm-4.7",
            "glm-4.5-flash",
            "glm-4-flash"
        ),
        hint = "open.bigmodel.cn 获取 Key · 已适配 GLM-5.4/5.3 强制思考预算、GLM 温度保护与 GLM-5V/4.6V/4.5V 极速识图"
    ),
    CloudProviderTemplate(
        id = "zhipu_coding",
        label = "智谱 Coding Plan",
        tag = "套餐专线",
        defaultName = "智谱 Coding Plan",
        baseUrl = "https://open.bigmodel.cn/api/coding/paas/v4",
        defaultModels = listOf("glm-5.4", "glm-5.3", "glm-4.7", "glm-4.5-flash"),
        hint = "智谱 Coding Plan 专属高速通道 · 自动适配 GLM-5 系列思考参数"
    ),
    CloudProviderTemplate(
        id = "qwen",
        label = "阿里云百炼",
        tag = "文本+识图",
        defaultName = "阿里云百炼 · 通义千问",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        defaultModels = listOf("qwen-plus", "qwen-turbo", "qwen-vl-max", "qwen-vl-plus"),
        hint = "阿里云百炼一套 Key 同时调用千问文本与千问 VL 小票识图模型"
    ),
    CloudProviderTemplate(
        id = "siliconflow",
        label = "硅基流动",
        tag = "聚合多模型",
        defaultName = "硅基流动 SiliconFlow",
        baseUrl = "https://api.siliconflow.cn/v1",
        defaultModels = listOf(
            "deepseek-ai/DeepSeek-V3",
            "deepseek-ai/DeepSeek-R1",
            "Qwen/Qwen2.5-72B-Instruct",
            "Qwen/Qwen2.5-VL-72B-Instruct"
        ),
        hint = "cloud.siliconflow.cn 一套 Key 聚合 DeepSeek / Qwen 文本与视觉模型"
    ),
    CloudProviderTemplate(
        id = "kimi",
        label = "Kimi 月之暗面",
        tag = "国内直连",
        defaultName = "Kimi Moonshot",
        baseUrl = "https://api.moonshot.cn/v1",
        defaultModels = listOf("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-8k-vision-preview"),
        hint = "platform.moonshot.cn 申请 Key · 长账单复盘与识图一站配齐"
    ),
    CloudProviderTemplate(
        id = "spark",
        label = "讯飞星火",
        tag = "免费直连",
        defaultName = "讯飞星火开放平台",
        baseUrl = "https://spark-api-open.xf-yun.com/v1",
        defaultModels = listOf("lite", "generalv3.5", "4.0Ultra"),
        hint = "console.xfyun.cn 获取 APIPassword · Lite 模型永久免费"
    ),
    CloudProviderTemplate(
        id = "openrouter",
        label = "OpenRouter",
        tag = "全球聚合",
        defaultName = "OpenRouter 聚合网关",
        baseUrl = "https://openrouter.ai/api/v1",
        defaultModels = listOf(
            "google/gemini-2.5-flash",
            "deepseek/deepseek-chat-v3-0324:free",
            "openai/gpt-4o-mini",
            "qwen/qwen2.5-vl-72b-instruct:free"
        ),
        hint = "openrouter.ai 一套 Key 调用全球主流付费/免费模型，建议点「拉取模型列表」勾选"
    ),
    CloudProviderTemplate(
        id = "gemini",
        label = "Google Gemini",
        tag = "自带 Key",
        defaultName = "Google Gemini API",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
        hint = "aistudio.google.com 申请个人 Key · 全系列均原生支持小票多模态识图"
    ),
    CloudProviderTemplate(
        id = "apilot_gateway",
        label = "Apilot 本地网关",
        tag = "免Key本地",
        defaultName = "Apilot 本地网关",
        baseUrl = "http://127.0.0.1:8787/v1",
        defaultModels = listOf("default"),
        hint = "填入 Apilot 本地网关地址与 Token，点击「拉取模型列表」自动同步全部可用模型"
    )
)

/**
 * Mature Multi-Model Cloud Provider Editor:
 * One Base URL + One API Key manages unlimited models, supports live `/v1/models` remote discovery,
 * searchable batch selection, per-model vision tagging, and choosing the provider's default model.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloudProviderEditorDialog(
    initial: ApiProfile?,
    onDismiss: () -> Unit,
    onFetchRemoteModels: suspend (baseUrl: String, rawApiKey: String, existingProfileId: String?) -> Result<List<String>>,
    onSave: (
        id: String?,
        name: String,
        baseUrl: String,
        defaultModel: String,
        models: List<String>,
        visionModels: Set<String>,
        providerType: String,
        rawApiKey: String,
        applyAll: Boolean
    ) -> Unit
) {
    val luma = LocalLumaColors.current
    val scope = rememberCoroutineScope()

    var selectedTemplateId by remember { mutableStateOf<String?>(null) }
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var providerType by remember(initial) { mutableStateOf(initial?.providerType ?: "custom") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }

    var configuredModels by remember(initial) {
        mutableStateOf(initial?.effectiveModels?.takeIf { it.isNotEmpty() } ?: emptyList())
    }
    var defaultModel by remember(initial) {
        mutableStateOf(initial?.modelName ?: "")
    }
    var visionModels by remember(initial) {
        mutableStateOf(
            initial?.let { p ->
                p.effectiveModels.filter { p.modelSupportsVision(it) }.toSet()
            } ?: emptySet()
        )
    }

    var manualModelInput by remember { mutableStateOf("") }
    var isFetchingModels by remember { mutableStateOf(false) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var discoveredModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelSearchQuery by remember { mutableStateOf("") }
    var applyAll by remember(initial) { mutableStateOf(initial == null) }

    val activeTemplate = remember(selectedTemplateId) {
        CLOUD_PROVIDER_TEMPLATES.firstOrNull { it.id == selectedTemplateId }
    }

    fun addModelId(raw: String) {
        val clean = raw.trim()
        if (clean.isBlank()) return
        if (clean !in configuredModels) {
            configuredModels = configuredModels + clean
        }
        if (defaultModel.isBlank()) {
            defaultModel = clean
        }
        if (ApiProfile.inferModelSupportsVision(clean)) {
            visionModels = visionModels + clean
        }
    }

    fun removeModelId(target: String) {
        val next = configuredModels.filterNot { it == target }
        configuredModels = next
        visionModels = visionModels - target
        if (defaultModel == target) {
            defaultModel = next.firstOrNull().orEmpty()
        }
    }

    val filteredDiscovered = remember(discoveredModels, modelSearchQuery) {
        val q = modelSearchQuery.trim().lowercase()
        if (q.isEmpty()) discoveredModels
        else discoveredModels.filter { it.lowercase().contains(q) }
    }

    LumaGlassDialog(
        title = if (initial == null) "添加云端 API 服务商" else "管理服务商与多模型",
        eyebrow = "MULTI-MODEL PROVIDER",
        subtitle = "一套 Base URL + 一套 API Key 统一管理旗下多个文本与识图模型，场景路由可按具体模型细分指定",
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(0.85f)
            )
            LumaPrimaryButton(
                text = if (applyAll) "保存并设为默认" else "保存服务商",
                enabled = name.isNotBlank() && baseUrl.isNotBlank() && (configuredModels.isNotEmpty() || manualModelInput.isNotBlank()),
                onClick = {
                    val finalModels = buildList {
                        addAll(configuredModels)
                        val extra = manualModelInput.trim()
                        if (extra.isNotBlank() && extra !in this) add(extra)
                    }
                    val chosenDefault = defaultModel.takeIf { it in finalModels } ?: finalModels.firstOrNull().orEmpty()
                    val finalVision = visionModels.filter { it in finalModels }.toMutableSet().apply {
                        finalModels.forEach { m -> if (ApiProfile.inferModelSupportsVision(m)) add(m) }
                    }
                    onSave(
                        initial?.id,
                        name.trim(),
                        baseUrl.trim(),
                        chosenDefault,
                        finalModels,
                        finalVision,
                        providerType,
                        apiKey.trim(),
                        applyAll
                    )
                },
                modifier = Modifier
                    .weight(1.35f)
                    .testTag("save_api_profile_button")
            )
        }
    ) {
        if (initial == null) {
            Text(
                text = "快速选用主流服务商模板（自动预填地址与常用模型组）",
                style = MaterialTheme.typography.labelMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CLOUD_PROVIDER_TEMPLATES.forEach { tpl ->
                    LumaGlassChip(
                        text = "${tpl.label} · ${tpl.tag}",
                        selected = selectedTemplateId == tpl.id,
                        onClick = {
                            selectedTemplateId = tpl.id
                            providerType = tpl.id
                            name = tpl.defaultName
                            baseUrl = tpl.baseUrl
                            configuredModels = tpl.defaultModels
                            defaultModel = tpl.defaultModels.firstOrNull().orEmpty()
                            visionModels = tpl.defaultModels.filter { ApiProfile.inferModelSupportsVision(it) }.toSet()
                            fetchError = null
                        },
                        modifier = Modifier.testTag("template_${tpl.id}")
                    )
                }
            }
            if (activeTemplate != null) {
                Text(
                    text = activeTemplate.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne
                )
            }
        }

        LumaTextField(
            value = name,
            onValueChange = { name = it },
            label = "服务商名称",
            placeholder = "例如：硅基流动 / DeepSeek / 中转站",
            modifier = Modifier.testTag("profile_name_input")
        )
        LumaTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = "Base URL（一套地址复用于所有旗下模型）",
            placeholder = "https://api.siliconflow.cn/v1",
            modifier = Modifier.testTag("profile_baseurl_input")
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LumaTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = if (initial == null) "API Key（本地 Keystore 加密，所有旗下模型共享）" else "API Key（留空则保留原加密密钥）",
                placeholder = "sk-... 或 AIza...",
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier.testTag("profile_apikey_input")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showApiKey) "隐藏密钥" else "显示密钥",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showApiKey = !showApiKey }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )

                // Live `/v1/models` discovery button!
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(luma.champagne.copy(alpha = 0.16f))
                        .border(0.7.dp, luma.champagne.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                        .clickable(enabled = !isFetchingModels && baseUrl.isNotBlank()) {
                            isFetchingModels = true
                            fetchError = null
                            scope.launch {
                                val res = onFetchRemoteModels(baseUrl.trim(), apiKey.trim(), initial?.id)
                                isFetchingModels = false
                                res.onSuccess { list ->
                                    discoveredModels = list
                                    if (configuredModels.isEmpty() && list.isNotEmpty()) {
                                        val firstFew = list.take(3)
                                        configuredModels = firstFew
                                        defaultModel = firstFew.first()
                                        visionModels = firstFew.filter { ApiProfile.inferModelSupportsVision(it) }.toSet()
                                    }
                                }.onFailure { err ->
                                    fetchError = err.message ?: "模型列表拉取失败"
                                }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("fetch_remote_models_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isFetchingModels) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp,
                            color = luma.champagne
                        )
                    }
                    Text(
                        text = if (isFetchingModels) "正在拉取 /models…" else "拉取远程模型列表 (/v1/models)",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (!fetchError.isNullOrBlank()) {
            Text(
                text = fetchError.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = luma.expenseCoral
            )
        }

        // Discovered remote models multi-select panel
        if (discoveredModels.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.subtleFill)
                    .border(0.7.dp, luma.champagne.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "接口发现 ${discoveredModels.size} 个模型（勾选加入当前服务商）",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "收起",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary,
                        modifier = Modifier.clickable { discoveredModels = emptyList() }
                    )
                }
                LumaTextField(
                    value = modelSearchQuery,
                    onValueChange = { modelSearchQuery = it },
                    label = "搜索模型 ID（如 qwen / deepseek / vl / gemini）",
                    placeholder = "输入关键词筛选…"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    filteredDiscovered.take(60).forEach { mid ->
                        val checked = mid in configuredModels
                        val isVision = mid in visionModels || ApiProfile.inferModelSupportsVision(mid)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) luma.incomeGreen.copy(alpha = 0.12f) else luma.glassSurface)
                                .clickable {
                                    if (checked) removeModelId(mid) else addModelId(mid)
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    if (isChecked) addModelId(mid) else removeModelId(mid)
                                }
                            )
                            Text(
                                text = mid,
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isVision) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "识图",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.incomeGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (filteredDiscovered.size > 60) {
                        Text(
                            text = "仅显示前 60 项，请输入关键词进一步筛选",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textTertiary,
                            modifier = Modifier.padding(4.dp)
                        )
                    }
                }
            }
        }

        // Enabled Models Management Section
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "已挂载模型（${configuredModels.size} 个 · 点选设为默认 · 点「识图」切换视觉能力）",
                style = MaterialTheme.typography.labelMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LumaTextField(
                    value = manualModelInput,
                    onValueChange = { manualModelInput = it },
                    label = "手动添加模型 ID",
                    placeholder = "deepseek-chat / qwen-vl-max",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("profile_model_input")
                )
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.champagne.copy(alpha = 0.18f))
                        .border(0.7.dp, luma.champagne.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                        .clickable {
                            addModelId(manualModelInput)
                            manualModelInput = ""
                        }
                        .padding(horizontal = 12.dp)
                        .testTag("add_model_id_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "添加模型 ID",
                        tint = luma.champagne,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (configuredModels.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    configuredModels.forEach { mid ->
                        val isPrimary = mid == defaultModel
                        val isVision = mid in visionModels
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isPrimary) luma.incomeGreen.copy(alpha = 0.16f)
                                    else luma.subtleFill
                                )
                                .border(
                                    0.75.dp,
                                    if (isPrimary) luma.incomeGreen.copy(alpha = 0.50f) else luma.glassBorderSubtle,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { defaultModel = mid }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = if (isPrimary) "★ $mid" else mid,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPrimary) luma.incomeGreen else luma.textPrimary,
                                fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isVision) "识图✓" else "+识图",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isVision) luma.champagne else luma.textTertiary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        visionModels = if (isVision) visionModels - mid else visionModels + mid
                                    }
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                            )
                            if (configuredModels.size > 1) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除模型 $mid",
                                    tint = luma.textSecondary,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { removeModelId(mid) }
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.incomeGreen.copy(alpha = 0.10f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "保存后立即设为默认 AI 引擎",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "自动使用默认模型接管财务顾问与自然语言记账（有识图模型时同步接管小票）",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(checked = applyAll, onCheckedChange = { applyAll = it })
        }
    }
}
