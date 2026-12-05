package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.AiEngineType
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.LocalModelRuntimeState
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaTextField
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState

private data class ChinaAiProviderPreset(
    val shortLabel: String,
    val profileName: String,
    val baseUrl: String,
    val modelName: String,
    val supportsVision: Boolean,
    val subtitle: String
)

private val CHINA_DIRECT_AI_PRESETS = listOf(
    ChinaAiProviderPreset(
        shortLabel = "DeepSeek",
        profileName = "DeepSeek 深度求索",
        baseUrl = "https://api.deepseek.com/v1",
        modelName = "deepseek-chat",
        supportsVision = false,
        subtitle = "国内直连 · 账单分析性价比首选"
    ),
    ChinaAiProviderPreset(
        shortLabel = "通义千问",
        profileName = "通义千问 Qwen",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        modelName = "qwen-plus",
        supportsVision = false,
        subtitle = "阿里云百炼 · 国内高速稳定"
    ),
    ChinaAiProviderPreset(
        shortLabel = "千问识图 VL",
        profileName = "通义千问识图 VL",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        modelName = "qwen-vl-plus",
        supportsVision = true,
        subtitle = "国内直连 · 支持小票与支付截图识图"
    ),
    ChinaAiProviderPreset(
        shortLabel = "智谱 GLM-4",
        profileName = "智谱 GLM-4 Flash",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4",
        modelName = "glm-4-flash",
        supportsVision = false,
        subtitle = "智谱清言 · 官方高速免费档"
    ),
    ChinaAiProviderPreset(
        shortLabel = "Kimi",
        profileName = "Kimi Moonshot",
        baseUrl = "https://api.moonshot.cn/v1",
        modelName = "moonshot-v1-8k",
        supportsVision = false,
        subtitle = "月之暗面 · 长段自然语言拆单出色"
    ),
    ChinaAiProviderPreset(
        shortLabel = "硅基流动",
        profileName = "硅基流动 SiliconFlow",
        baseUrl = "https://api.siliconflow.cn/v1",
        modelName = "Qwen/Qwen2.5-7B-Instruct",
        supportsVision = false,
        subtitle = "国内聚合平台 · 开源模型有免费额度"
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiEngineHubDialog(
    state: FinanceDashboardState,
    aiState: AiUiState,
    localModelState: LocalModelRuntimeState,
    onDismiss: () -> Unit,
    onSetScenarioRoute: (AiScenario, String) -> Unit,
    onSaveCustomProfile: (String?, String, String, String, String, Boolean, Boolean, Boolean) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onTestProfile: (ApiProfile) -> Unit,
    onImportLocalModel: (Uri, Boolean) -> Unit,
    onToggleLocalGpu: (Boolean) -> Unit,
    onClearLocalModel: () -> Unit
) {
    val luma = LocalLumaColors.current
    var editingProfile by remember { mutableStateOf<ApiProfile?>(null) }
    var preselectedPreset by remember { mutableStateOf<ChinaAiProviderPreset?>(null) }
    var showAddProfileModal by remember { mutableStateOf(false) }

    val modelFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportLocalModel(uri, state.prefs.localModelUseGpu)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LumaAmbientBackdrop(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    LumaModalHeader(
                        eyebrow = "AI ENGINE & CHINA DIRECT",
                        title = "AI 引擎与国内直连中心",
                        subtitle = "无需外网即可一键接入国产大模型，或完全离线运行端侧模型",
                        onDismiss = onDismiss
                    )
                }

                // 0. Mainland China Direct-Connect 1-Tap Presets Card
                item {
                    LumaGlassCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(luma.champagne.copy(alpha = 0.15f))
                                    .border(0.6.dp, luma.champagne.copy(alpha = 0.30f), RoundedCornerShape(11.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = LumaIcons.AutoAwesome,
                                    contentDescription = null,
                                    tint = luma.champagne,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "中国大陆直连 · 一键配置",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "点选下方任意国内厂商，粘贴 API Key 即可免外网秒连",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textSecondary
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CHINA_DIRECT_AI_PRESETS.forEach { preset ->
                                LumaGlassChip(
                                    text = if (preset.supportsVision) "${preset.shortLabel} · 识图" else preset.shortLabel,
                                    selected = false,
                                    onClick = {
                                        editingProfile = null
                                        preselectedPreset = preset
                                        showAddProfileModal = true
                                    },
                                    modifier = Modifier.testTag("china_preset_${preset.shortLabel}")
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "说明：内置 Gemini 通过 Firebase AI Logic + App Check 免登录直连，但在大陆需境外网络；使用上方国内直连或下方 .litertlm 端侧模型则完全无需外网，密钥仅以 Android Keystore 硬件加密存于本机。",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textTertiary
                        )
                    }
                }

                // 1. 4-Scenario Free Routing Matrix
                item {
                    LumaGlassCard {
                        Text("按功能场景自由路由", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text("点击任意场景切换该功能使用的云端或本地引擎", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AiScenario.entries.forEach { scenario ->
                                var menuExpanded by remember { mutableStateOf(false) }
                                val current = state.activeProfileFor(scenario)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(luma.hairline.copy(alpha = 0.4f))
                                        .clickable { menuExpanded = true }
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(scenario.displayName, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                        Text(scenario.subtitle, style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Box {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(luma.champagne.copy(alpha = 0.14f))
                                                .border(0.6.dp, luma.champagne.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = current.name.take(12),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = luma.champagne,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false }
                                        ) {
                                            state.prefs.apiProfiles.forEach { p ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Column {
                                                            Text(
                                                                text = p.name,
                                                                fontWeight = if (p.id == current.id) FontWeight.Bold else FontWeight.Normal
                                                            )
                                                            Text(
                                                                text = p.modelName,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = luma.textSecondary
                                                            )
                                                        }
                                                    },
                                                    onClick = {
                                                        onSetScenarioRoute(scenario, p.id)
                                                        menuExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Local On-Device LLM (LiteRT-LM)
                item {
                    LumaGlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(LumaIcons.Memory, contentDescription = null, tint = luma.incomeGreen)
                            Text("端侧本地大模型（100% 离线免外网）", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "推荐导入 Qwen 2.5 1.5B（中文口语账单极佳）或 Gemma 3 1B 的 .litertlm 模型文件，彻底断网也能隐私解析与对话；未导入时自动由零延迟本地规则引擎兜底。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background((if (localModelState.isReady) luma.incomeGreen else luma.sapphire).copy(alpha = 0.12f))
                                .padding(12.dp)
                        ) {
                            Column {
                                Text(
                                    text = localModelState.statusMessage,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (localModelState.isReady) luma.incomeGreen else luma.sapphire
                                )
                                if (localModelState.modelDisplayName.isNotBlank()) {
                                    Text("模型文件：${localModelState.modelDisplayName}", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                                }
                                localModelState.error?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = luma.expenseCoral)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "优先使用 GPU 加速推理（不支持时自动回退 CPU）",
                                style = MaterialTheme.typography.bodyMedium,
                                color = luma.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = state.prefs.localModelUseGpu,
                                onCheckedChange = onToggleLocalGpu
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            LumaPrimaryButton(
                                text = "导入 .litertlm 模型",
                                icon = LumaIcons.FolderOpen,
                                onClick = { modelFileLauncher.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_local_model_button")
                            )
                            if (state.prefs.localModelPath.isNotBlank()) {
                                LumaFrostedButton(
                                    text = "卸载",
                                    onClick = onClearLocalModel
                                )
                            }
                        }
                    }
                }

                // 3. Cloud API Profiles Library
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("API 方案库", style = MaterialTheme.typography.titleLarge, color = luma.textPrimary)
                            Text("Keystore 硬件加密 · 支持任意 OpenAI 兼容接口", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                        }
                        LumaFrostedButton(
                            text = "新增方案",
                            icon = Icons.Rounded.Add,
                            onClick = {
                                editingProfile = null
                                preselectedPreset = null
                                showAddProfileModal = true
                            },
                            modifier = Modifier.testTag("add_api_profile_button")
                        )
                    }
                }

                items(state.prefs.apiProfiles, key = { it.id }) { profile ->
                    val isTesting = aiState.testingProfileId == profile.id
                    LumaGlassCard(contentPadding = 14.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(profile.name, style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                                    if (!profile.isBuiltIn) {
                                        Icon(Icons.Rounded.Lock, contentDescription = "已加密", tint = luma.incomeGreen, modifier = Modifier.size(14.dp))
                                    }
                                    if (profile.supportsVision) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(luma.champagne.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text("识图", style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                                        }
                                    }
                                }
                                Text("模型：${profile.modelName}", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                                Text("地址：${profile.baseUrl}", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                                if (profile.engineType == AiEngineType.BUILTIN_GEMINI) {
                                    Text("Firebase AI Logic + App Check · 境外网络免登录可用", style = MaterialTheme.typography.labelSmall, color = luma.incomeGreen)
                                }
                                profile.lastLatencyMs?.let { ms ->
                                    Text("上次测速：${ms}ms", style = MaterialTheme.typography.labelSmall, color = luma.incomeGreen)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(luma.hairline.copy(alpha = 0.5f))
                                        .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                        .clickable(enabled = !isTesting) { onTestProfile(profile) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isTesting) {
                                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = luma.champagne)
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Icon(LumaIcons.Speed, contentDescription = null, tint = luma.textPrimary, modifier = Modifier.size(14.dp))
                                            Text("测速", style = MaterialTheme.typography.labelMedium, color = luma.textPrimary)
                                        }
                                    }
                                }
                                if (!profile.isBuiltIn) {
                                    IconButton(onClick = {
                                        preselectedPreset = null
                                        editingProfile = profile
                                    }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "编辑", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onDeleteCustomProfile(profile.id) }) {
                                        Icon(LumaIcons.DeleteOutline, contentDescription = "删除", tint = luma.expenseCoral, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddProfileModal || editingProfile != null) {
        val editing = editingProfile
        val preset = preselectedPreset
        var name by remember(editing, preset) {
            mutableStateOf(editing?.name ?: preset?.profileName ?: "DeepSeek 深度求索")
        }
        var baseUrl by remember(editing, preset) {
            mutableStateOf(editing?.baseUrl ?: preset?.baseUrl ?: "https://api.deepseek.com/v1")
        }
        var modelName by remember(editing, preset) {
            mutableStateOf(editing?.modelName ?: preset?.modelName ?: "deepseek-chat")
        }
        var rawApiKey by remember(editing, preset) { mutableStateOf("") }
        var enableThinking by remember(editing, preset) { mutableStateOf(editing?.enableThinking ?: false) }
        var supportsVision by remember(editing, preset) {
            mutableStateOf(editing?.supportsVision ?: preset?.supportsVision ?: false)
        }
        var applyToAllScenarios by remember(editing, preset) {
            mutableStateOf(editing == null)
        }

        val closeEditor = {
            showAddProfileModal = false
            editingProfile = null
            preselectedPreset = null
        }

        LumaGlassDialog(
            title = if (editing != null) "编辑云端 API 方案" else "配置云端 / 国内直连方案",
            eyebrow = "ENCRYPTED API PROFILE",
            subtitle = preset?.subtitle ?: "支持 DeepSeek、通义千问、智谱、Kimi、硅基流动及任意 OpenAI 兼容接口",
            icon = LumaIcons.AutoAwesome,
            onDismiss = closeEditor,
            actions = {
                LumaFrostedButton(
                    text = "取消",
                    onClick = closeEditor,
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = if (applyToAllScenarios) "保存并设为默认" else "加密保存",
                    onClick = {
                        onSaveCustomProfile(
                            editing?.id,
                            name,
                            baseUrl,
                            modelName,
                            rawApiKey,
                            enableThinking,
                            supportsVision,
                            applyToAllScenarios
                        )
                        closeEditor()
                    },
                    modifier = Modifier
                        .weight(1.3f)
                        .testTag("save_api_profile_confirm_button")
                )
            }
        ) {
            // Quick China Direct-Connect Provider Presets inside modal
            Text("一键填入国内直连预设", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CHINA_DIRECT_AI_PRESETS.forEach { p ->
                    LumaGlassChip(
                        text = p.shortLabel,
                        selected = baseUrl.trim() == p.baseUrl && modelName.trim() == p.modelName,
                        onClick = {
                            name = p.profileName
                            baseUrl = p.baseUrl
                            modelName = p.modelName
                            supportsVision = p.supportsVision
                        }
                    )
                }
            }

            LumaTextField(
                value = name,
                onValueChange = { name = it },
                label = "方案名称",
                placeholder = "例如：DeepSeek 深度求索"
            )
            LumaTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = "Base URL（OpenAI 兼容地址）",
                placeholder = "https://api.deepseek.com/v1"
            )
            LumaTextField(
                value = modelName,
                onValueChange = { modelName = it },
                label = "Model ID（模型标识）",
                placeholder = "deepseek-chat"
            )
            LumaTextField(
                value = rawApiKey,
                onValueChange = { rawApiKey = it },
                label = if (editing != null) "API Key（留空保持原加密密钥）" else "API Key（Android Keystore 硬件加密）",
                placeholder = "sk-...",
                visualTransformation = PasswordVisualTransformation()
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.hairline.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("支持小票 / 账单图片视觉识图", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary)
                    Text("如 Qwen-VL、GLM-4V、GPT-4o 等多模态模型请开启", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                }
                Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.champagne.copy(alpha = 0.10f))
                    .border(0.6.dp, luma.champagne.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("保存后立即设为全部场景默认引擎", style = MaterialTheme.typography.bodyMedium, color = luma.textPrimary, fontWeight = FontWeight.Medium)
                    Text("自动切换顾问、批量整理、语音记账为该方案", style = MaterialTheme.typography.labelSmall, color = luma.textSecondary)
                }
                Switch(checked = applyToAllScenarios, onCheckedChange = { applyToAllScenarios = it })
            }
        }
    }
}
