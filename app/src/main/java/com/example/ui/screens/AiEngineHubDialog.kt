package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.AiEngineType
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.DownloadedModelRecord
import com.example.ai.LocalModelRuntimeState
import com.example.ai.ModelDownloadProgress
import com.example.ai.ModelMirrorSource
import com.example.ai.ModelStoreUiState
import com.example.ai.OnDeviceModelCatalogItem
import com.example.ai.PartialDownloadRecord
import com.example.firebase.isFirebaseConfigured
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale

private data class CloudProviderTemplate(
    val id: String,
    val label: String,
    val tag: String,
    val defaultName: String,
    val baseUrl: String,
    val modelName: String,
    val supportsVision: Boolean,
    val hint: String
)

private val CLOUD_PROVIDER_TEMPLATES = listOf(
    CloudProviderTemplate(
        id = "deepseek",
        label = "DeepSeek",
        tag = "国内直连",
        defaultName = "DeepSeek-V3",
        baseUrl = "https://api.deepseek.com",
        modelName = "deepseek-chat",
        supportsVision = false,
        hint = "platform.deepseek.com 申请 API Key · 中文财税语义与性价比极佳"
    ),
    CloudProviderTemplate(
        id = "qwen",
        label = "通义千问",
        tag = "国内直连",
        defaultName = "通义千问 Plus",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        modelName = "qwen-plus",
        supportsVision = false,
        hint = "阿里云百炼控制台申请 Key · 大陆低延迟稳定直连"
    ),
    CloudProviderTemplate(
        id = "qwen_vl",
        label = "千问识图 VL",
        tag = "支持小票",
        defaultName = "通义千问 VL 视觉",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        modelName = "qwen-vl-max",
        supportsVision = true,
        hint = "支持国内直连拍照识别小票与微信/支付宝账单截图"
    ),
    CloudProviderTemplate(
        id = "zhipu",
        label = "智谱 GLM-4",
        tag = "有免费额度",
        defaultName = "智谱 GLM-4-Flash",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4",
        modelName = "glm-4-flash",
        supportsVision = false,
        hint = "open.bigmodel.cn 注册即领免费额度 · 轻量极速"
    ),
    CloudProviderTemplate(
        id = "kimi",
        label = "Kimi 月之暗面",
        tag = "国内直连",
        defaultName = "Kimi Moonshot",
        baseUrl = "https://api.moonshot.cn/v1",
        modelName = "moonshot-v1-8k",
        supportsVision = false,
        hint = "platform.moonshot.cn 申请 Key · 长账单总结流畅"
    ),
    CloudProviderTemplate(
        id = "siliconflow",
        label = "硅基流动",
        tag = "聚合高速",
        defaultName = "硅基流动 DeepSeek",
        baseUrl = "https://api.siliconflow.cn/v1",
        modelName = "deepseek-ai/DeepSeek-V3",
        supportsVision = false,
        hint = "cloud.siliconflow.cn 聚合 Qwen / DeepSeek 等开源大模型"
    ),
    CloudProviderTemplate(
        id = "spark_lite",
        label = "讯飞星火 Lite",
        tag = "免费直连",
        defaultName = "讯飞星火 Lite",
        baseUrl = "https://spark-api-open.xf-yun.com/v1",
        modelName = "lite",
        supportsVision = false,
        hint = "console.xfyun.cn 获取星火 APIPassword · 国内直连永久免费额度"
    ),
    CloudProviderTemplate(
        id = "gemini_byok",
        label = "Google Gemini",
        tag = "自带 Key",
        defaultName = "Google Gemini 2.5 Flash",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        modelName = "gemini-2.5-flash",
        supportsVision = true,
        hint = "使用个人 Google AI Studio API Key（aistudio.google.com），支持视觉识图"
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiEngineHubDialog(
    state: FinanceDashboardState,
    aiState: AiUiState,
    localModelState: LocalModelRuntimeState,
    modelStoreState: ModelStoreUiState,
    modelStoreCatalog: List<OnDeviceModelCatalogItem>,
    onDismiss: () -> Unit,
    onSetScenarioRoute: (AiScenario, String) -> Unit,
    onSetProfileAsDefault: (ApiProfile) -> Unit,
    onSaveCustomProfile: (String?, String, String, String, String, Boolean, Boolean, Boolean) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onTestProfile: (ApiProfile) -> Unit,
    onSelectMirrorSource: (ModelMirrorSource) -> Unit,
    onSelectModelFolder: (Uri) -> Unit,
    onResetModelFolder: () -> Unit,
    onCleanupModelCache: () -> Unit,
    onDownloadStoreModel: (OnDeviceModelCatalogItem) -> Unit,
    onPauseStoreDownload: (String) -> Unit,
    onCancelStoreDownload: (String) -> Unit,
    onActivateStoreModel: (OnDeviceModelCatalogItem) -> Unit,
    onDeleteStoreModel: (OnDeviceModelCatalogItem) -> Unit,
    onImportLocalModel: (Uri, Boolean) -> Unit,
    onToggleLocalGpu: (Boolean) -> Unit,
    onClearLocalModel: () -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val firebaseAvailable = remember(context) { isFirebaseConfigured(context) }

    var activeSectionTab by remember { mutableIntStateOf(0) } // 0=云端API, 1=离线商店, 2=场景路由
    var editingProfile by remember { mutableStateOf<ApiProfile?>(null) }
    var showProfileEditor by remember { mutableStateOf(false) }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onImportLocalModel(uri, state.prefs.localModelUseGpu)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            onSelectModelFolder(treeUri)
        }
    }

    // In public open-source builds without google-services.json, cleanly hide built-in Firebase Gemini
    val visibleProfiles = remember(state.prefs.apiProfiles, firebaseAvailable) {
        state.prefs.apiProfiles.filter { profile ->
            firebaseAvailable || profile.engineType != AiEngineType.BUILTIN_GEMINI
        }
    }
    val cloudProfiles = remember(visibleProfiles) {
        visibleProfiles.filter { it.engineType != AiEngineType.LOCAL_LITERT_LM }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)
        LumaAmbientBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Header
                LumaModalHeader(
                    eyebrow = "AI ENGINE HUB",
                    title = "AI 引擎与模型中心",
                    subtitle = "云端直连 · 端侧离线商店 · 场景智能路由",
                    onDismiss = onDismiss,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )

                // Clean 3-tab segmented control
                LumaSegmentedControl(
                    items = listOf("云端 API", "离线商店", "场景路由"),
                    selectedIndex = activeSectionTab,
                    onSelect = { activeSectionTab = it },
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("ai_hub_tab_control")
                )

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeSectionTab) {
                        // ==============================================================
                        // TAB 0: CLOUD API (Unified, zero overlapping sections!)
                        // ==============================================================
                        0 -> {
                            item {
                                LumaPrimaryButton(
                                    text = "添加云端模型方案（DeepSeek / 千问 / Gemini）",
                                    icon = Icons.Rounded.Add,
                                    onClick = {
                                        editingProfile = null
                                        showProfileEditor = true
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("add_api_profile_button")
                                )
                            }

                            item {
                                Text(
                                    text = "支持中国大陆免翻墙直连与个人 Google Gemini API Key，所有密钥仅通过 Android Keystore 本地加密保管。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textSecondary,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }

                            if (cloudProfiles.isEmpty()) {
                                item {
                                    LumaGlassCard {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = LumaIcons.AutoAwesome,
                                                contentDescription = null,
                                                tint = luma.champagne,
                                                modifier = Modifier.size(28.dp)
                                            )
                                            Text(
                                                text = "暂未配置云端 API 方案",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "点击上方按钮，一键选用 DeepSeek、通义千问、智谱 GLM-4、Kimi 或个人 Gemini Key；也可切换「离线商店」完全离线使用。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(cloudProfiles, key = { it.id }) { profile ->
                                    val isDefault = state.prefs.routing.advisorProfileId == profile.id &&
                                        state.prefs.routing.batchParseProfileId == profile.id
                                    CloudProfileCard(
                                        profile = profile,
                                        isDefault = isDefault,
                                        isTesting = aiState.testingProfileId == profile.id,
                                        onSetDefault = { onSetProfileAsDefault(profile) },
                                        onTest = { onTestProfile(profile) },
                                        onEdit = {
                                            editingProfile = profile
                                            showProfileEditor = true
                                        },
                                        onDelete = { onDeleteCustomProfile(profile.id) }
                                    )
                                }
                            }
                        }

                        // ==============================================================
                        // TAB 1: ON-DEVICE MODEL STORE (China Mirror + Global HF)
                        // ==============================================================
                        1 -> {
                            // 1. Active Runtime Status Card
                            item {
                                LocalEngineStatusCard(
                                    localModelState = localModelState,
                                    useGpu = state.prefs.localModelUseGpu,
                                    onToggleGpu = onToggleLocalGpu,
                                    onImportLocal = { modelPicker.launch(arrayOf("*/*")) },
                                    onUnload = onClearLocalModel
                                )
                            }

                            // 1.5 External Storage Path & Space Hygiene Manager Card
                            item {
                                ModelStorageManagerCard(
                                    storeState = modelStoreState,
                                    onPickFolder = { folderPicker.launch(null) },
                                    onResetDefault = onResetModelFolder,
                                    onCleanupCache = onCleanupModelCache
                                )
                            }

                            // 2. Download Mirror Selector
                            item {
                                LumaGlassCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "模型下载源",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = luma.textPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = modelStoreState.selectedSource.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    LumaSegmentedControl(
                                        items = listOf("国内高速镜像", "国外官方源"),
                                        selectedIndex = if (modelStoreState.selectedSource == ModelMirrorSource.CHINA_MIRROR) 0 else 1,
                                        onSelect = { idx ->
                                            onSelectMirrorSource(
                                                if (idx == 0) ModelMirrorSource.CHINA_MIRROR
                                                else ModelMirrorSource.GLOBAL_HUGGINGFACE
                                            )
                                        },
                                        modifier = Modifier.testTag("model_mirror_selector")
                                    )
                                }
                            }

                            // 3. Curated On-Device Models List
                            item {
                                Text(
                                    text = "2026 精选端侧大模型商店（支持断点续传 · 多模态识图）",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = luma.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }

                            items(modelStoreCatalog, key = { it.id }) { catalogItem ->
                                val downloadedRecord = modelStoreState.downloadedRecords[catalogItem.id]
                                val partialRecord = modelStoreState.partialDownloads[catalogItem.id]
                                val progress = modelStoreState.activeDownloads[catalogItem.id]
                                val isCurrentlyLoaded = downloadedRecord != null &&
                                    localModelState.isReady &&
                                    (state.prefs.localModelPath == downloadedRecord.localFilePath ||
                                        state.prefs.localModelPath.endsWith("/${downloadedRecord.fileName}"))
                                ModelStoreItemCard(
                                    item = catalogItem,
                                    downloadedRecord = downloadedRecord,
                                    partialRecord = partialRecord,
                                    progress = progress,
                                    isLoaded = isCurrentlyLoaded,
                                    onDownload = { onDownloadStoreModel(catalogItem) },
                                    onPause = { onPauseStoreDownload(catalogItem.id) },
                                    onActivate = { onActivateStoreModel(catalogItem) },
                                    onDelete = { onDeleteStoreModel(catalogItem) }
                                )
                            }
                        }

                        // ==============================================================
                        // TAB 2: SCENARIO ROUTING MATRIX
                        // ==============================================================
                        2 -> {
                            item {
                                Text(
                                    text = "按使用场景分别指定最合适的引擎：例如日常对话用云端模型，通知自动记账用零延迟本地引擎。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                )
                            }

                            items(AiScenario.entries.toList(), key = { it.name }) { scenario ->
                                val activeId = state.prefs.routing.profileIdFor(scenario)
                                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = scenario.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = luma.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = scenario.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = luma.textSecondary,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        visibleProfiles.forEach { profile ->
                                            val selected = profile.id == activeId
                                            LumaGlassChip(
                                                text = profile.name.take(20),
                                                selected = selected,
                                                onClick = { onSetScenarioRoute(scenario, profile.id) },
                                                modifier = Modifier.testTag("route_${scenario.name}_${profile.id}")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfileEditor) {
        CloudProfileEditorDialog(
            initial = editingProfile,
            onDismiss = { showProfileEditor = false },
            onSave = { id, name, baseUrl, modelName, rawKey, thinking, vision, applyAll ->
                onSaveCustomProfile(id, name, baseUrl, modelName, rawKey, thinking, vision, applyAll)
                showProfileEditor = false
            }
        )
    }
}

@Composable
private fun CloudProfileCard(
    profile: ApiProfile,
    isDefault: Boolean,
    isTesting: Boolean,
    onSetDefault: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val luma = LocalLumaColors.current
    val accentBg = if (isDefault) luma.incomeGreen.copy(alpha = 0.14f) else luma.hairline.copy(alpha = 0.45f)
    val accentFg = if (isDefault) luma.incomeGreen else luma.textSecondary

    LumaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isDefault) {
                        StatusPillBadge(
                            text = "当前默认",
                            containerColor = luma.incomeGreen.copy(alpha = 0.16f),
                            contentColor = luma.incomeGreen
                        )
                    } else if (profile.isBuiltIn) {
                        StatusPillBadge(
                            text = "内置",
                            containerColor = luma.champagne.copy(alpha = 0.16f),
                            contentColor = luma.champagne
                        )
                    }
                }

                Text(
                    text = "模型：${profile.modelName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textPrimary.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = profile.baseUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (profile.lastLatencyMs != null) {
                Spacer(Modifier.width(8.dp))
                StatusPillBadge(
                    text = "${profile.lastLatencyMs}ms",
                    containerColor = accentBg,
                    contentColor = accentFg
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!isDefault) {
                LumaPrimaryButton(
                    text = "设为默认",
                    onClick = onSetDefault,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("set_default_profile_${profile.id}")
                )
            } else {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.12f))
                        .border(0.75.dp, luma.incomeGreen.copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = luma.incomeGreen,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "默认使用中",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.incomeGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            LumaFrostedButton(
                text = if (isTesting) "测试中…" else "测速",
                icon = if (isTesting) null else LumaIcons.Speed,
                enabled = !isTesting,
                onClick = onTest,
                modifier = Modifier
                    .height(40.dp)
                    .testTag("test_profile_${profile.id}")
            )

            if (!profile.isBuiltIn) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(luma.hairline.copy(alpha = 0.40f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "编辑方案",
                        tint = luma.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(luma.expenseCoral.copy(alpha = 0.12f))
                ) {
                    Icon(
                        imageVector = LumaIcons.DeleteOutline,
                        contentDescription = "删除方案",
                        tint = luma.expenseCoral,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalEngineStatusCard(
    localModelState: LocalModelRuntimeState,
    useGpu: Boolean,
    onToggleGpu: (Boolean) -> Unit,
    onImportLocal: () -> Unit,
    onUnload: () -> Unit
) {
    val luma = LocalLumaColors.current
    val statusColor = when {
        localModelState.isReady -> luma.incomeGreen
        localModelState.isLoading -> luma.champagne
        localModelState.error != null -> luma.expenseCoral
        else -> luma.textSecondary
    }

    LumaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(statusColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (localModelState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = luma.champagne
                        )
                    } else {
                        Icon(
                            imageVector = LumaIcons.Memory,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = if (localModelState.isReady) {
                            "当前加载：${localModelState.modelDisplayName}"
                        } else {
                            "端侧推理引擎状态"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = localModelState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor
                    )
                }
            }
        }

        if (!localModelState.error.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = localModelState.error,
                style = MaterialTheme.typography.labelSmall,
                color = luma.expenseCoral
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.hairline.copy(alpha = if (luma.isDark) 0.42f else 0.36f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "优先使用 GPU 加速推理",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "不支持的机型将自动安全回退至 CPU",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(checked = useGpu, onCheckedChange = onToggleGpu)
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaFrostedButton(
                text = "手动导入本地 .litertlm",
                icon = LumaIcons.FolderOpen,
                onClick = onImportLocal,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("import_local_model_button")
            )
            if (localModelState.loadedPath.isNotBlank()) {
                LumaFrostedButton(
                    text = "卸载",
                    onClick = onUnload,
                    modifier = Modifier.height(40.dp)
                )
            }
        }
    }
}

@Composable
private fun ModelStorageManagerCard(
    storeState: ModelStoreUiState,
    onPickFolder: () -> Unit,
    onResetDefault: () -> Unit,
    onCleanupCache: () -> Unit
) {
    val luma = LocalLumaColors.current
    val totalMb = storeState.totalStorageBytes / (1024.0 * 1024.0)
    val junkMb = storeState.redundantCacheBytes / (1024.0 * 1024.0)

    LumaGlassCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "外部存储与空间管理",
                style = MaterialTheme.typography.titleSmall,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            StatusPillBadge(
                text = String.format(Locale.US, "已用 %.0f MB", totalMb),
                containerColor = luma.champagne.copy(alpha = 0.16f),
                contentColor = luma.champagne
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "保存目录：${storeState.storageDisplayPath.ifBlank { "外部存储 / Android/data/.../LumaModels" }}",
            style = MaterialTheme.typography.bodySmall,
            color = luma.textPrimary.copy(alpha = 0.86f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (junkMb >= 0.5) {
                String.format(Locale.US, "可清理残留/临时缓存：约 %.1f MB（不存入应用缓存，随时可删）", junkMb)
            } else {
                "模型保存在外部可见目录，卸载或删除模型均自动清理无垃圾残留。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = luma.textSecondary
        )

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LumaFrostedButton(
                text = "自定义外部目录",
                icon = LumaIcons.FolderOpen,
                onClick = onPickFolder,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("pick_model_folder_button")
            )
            LumaFrostedButton(
                text = "清理冗余缓存",
                icon = LumaIcons.DeleteSweep,
                onClick = onCleanupCache,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("cleanup_model_cache_button")
            )
        }
        if (storeState.customTreeUri.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "恢复默认外部目录",
                style = MaterialTheme.typography.labelMedium,
                color = luma.champagne,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onResetDefault)
                    .padding(vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelStoreItemCard(
    item: OnDeviceModelCatalogItem,
    downloadedRecord: DownloadedModelRecord?,
    partialRecord: PartialDownloadRecord?,
    progress: ModelDownloadProgress?,
    isLoaded: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit
) {
    val luma = LocalLumaColors.current
    val isDownloading = progress?.isDownloading == true
    val isDownloaded = downloadedRecord != null && downloadedRecord.sizeBytes > 0L
    val hasPartial = !isDownloaded && partialRecord != null && partialRecord.downloadedBytes > 0L

    LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPillBadge(
                        text = item.tag,
                        containerColor = if (item.recommended) luma.incomeGreen.copy(alpha = 0.16f)
                        else luma.champagne.copy(alpha = 0.16f),
                        contentColor = if (item.recommended) luma.incomeGreen else luma.champagne
                    )
                    if (item.supportsVision) {
                        StatusPillBadge(
                            text = "多模态识图",
                            containerColor = Color(0xFF0E9F6E).copy(alpha = 0.16f),
                            contentColor = if (luma.isDark) Color(0xFF5EEAD4) else Color(0xFF047857)
                        )
                    }
                    if (hasPartial && !isDownloading) {
                        StatusPillBadge(
                            text = "未下完 · 支持续传",
                            containerColor = luma.warningAmber.copy(alpha = 0.18f),
                            contentColor = luma.warningAmber
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = item.description,
            style = MaterialTheme.typography.bodySmall,
            color = luma.textSecondary
        )

        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "体积：${item.approxSizeLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textPrimary.copy(alpha = 0.80f),
                fontWeight = FontWeight.Medium
            )
            Text(
                text = item.minRamLabel,
                style = MaterialTheme.typography.labelSmall,
                color = luma.textSecondary
            )
            if (isDownloaded && downloadedRecord != null) {
                val mb = downloadedRecord.sizeBytes / (1024.0 * 1024.0)
                Text(
                    text = String.format(Locale.US, "已校验 %.0f MB", mb),
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.incomeGreen,
                    fontWeight = FontWeight.SemiBold
                )
            } else if (hasPartial && partialRecord != null && !isDownloading) {
                val mb = partialRecord.downloadedBytes / (1024.0 * 1024.0)
                val totalLabel = if (partialRecord.expectedTotalBytes > 0L) {
                    String.format(Locale.US, " / %.0f MB", partialRecord.expectedTotalBytes / (1024.0 * 1024.0))
                } else ""
                Text(
                    text = String.format(Locale.US, "断点 %.0f MB%s", mb, totalLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.warningAmber,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (isDownloaded && downloadedRecord != null) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = "位置：${downloadedRecord.locationLabel}/${downloadedRecord.fileName}",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isDownloading && progress != null) {
            Spacer(Modifier.height(10.dp))
            if (progress.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = luma.incomeGreen,
                    trackColor = luma.hairline.copy(alpha = 0.55f)
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = luma.incomeGreen,
                    trackColor = luma.hairline.copy(alpha = 0.55f)
                )
            }
            Spacer(Modifier.height(6.dp))
            val dlMb = progress.bytesDownloaded / (1024.0 * 1024.0)
            val totalStr = if (progress.totalBytes > 0L) {
                String.format(Locale.US, " / %.0f MB", progress.totalBytes / (1024.0 * 1024.0))
            } else ""
            val speedStr = if (progress.speedMbps > 0.05f) {
                String.format(Locale.US, " · %.1f MB/s", progress.speedMbps)
            } else ""
            val statusLine = if (progress.statusNote.isNotBlank() && progress.speedMbps <= 0.05f) {
                progress.statusNote
            } else {
                String.format(Locale.US, "下载中 %.1f MB%s%s", dlMb, totalStr, speedStr)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(luma.warningAmber.copy(alpha = 0.16f))
                        .clickable(onClick = onPause)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "暂停保留断点",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.warningAmber,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        } else {
            if (!progress?.error.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = progress?.error.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.expenseCoral
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isLoaded -> {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(luma.incomeGreen.copy(alpha = 0.14f))
                                .border(0.75.dp, luma.incomeGreen.copy(alpha = 0.34f), RoundedCornerShape(14.dp)),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = luma.incomeGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "已加载并运行中",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.incomeGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(luma.expenseCoral.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = LumaIcons.DeleteOutline,
                                contentDescription = "删除离线模型",
                                tint = luma.expenseCoral,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    isDownloaded -> {
                        LumaPrimaryButton(
                            text = "加载启用",
                            onClick = onActivate,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .testTag("activate_store_model_${item.id}")
                        )
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(luma.expenseCoral.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = LumaIcons.DeleteOutline,
                                contentDescription = "删除离线模型",
                                tint = luma.expenseCoral,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    hasPartial && partialRecord != null -> {
                        val savedMb = partialRecord.downloadedBytes / (1024.0 * 1024.0)
                        LumaPrimaryButton(
                            text = String.format(Locale.US, "继续下载（已存 %.0f MB）", savedMb),
                            icon = LumaIcons.CloudDownload,
                            onClick = onDownload,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .testTag("resume_store_model_${item.id}")
                        )
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(luma.expenseCoral.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = LumaIcons.DeleteOutline,
                                contentDescription = "清除未完成文件",
                                tint = luma.expenseCoral,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    else -> {
                        LumaPrimaryButton(
                            text = "下载并启用 (${item.approxSizeLabel})",
                            icon = LumaIcons.CloudDownload,
                            onClick = onDownload,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .testTag("download_store_model_${item.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPillBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudProfileEditorDialog(
    initial: ApiProfile?,
    onDismiss: () -> Unit,
    onSave: (String?, String, String, String, String, Boolean, Boolean, Boolean) -> Unit
) {
    val luma = LocalLumaColors.current
    var selectedTemplateId by remember { mutableStateOf<String?>(null) }
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var modelName by remember(initial) { mutableStateOf(initial?.modelName ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var supportsVision by remember(initial) { mutableStateOf(initial?.supportsVision ?: false) }
    var applyAll by remember(initial) { mutableStateOf(initial == null) }

    val activeTemplate = remember(selectedTemplateId) {
        CLOUD_PROVIDER_TEMPLATES.firstOrNull { it.id == selectedTemplateId }
    }

    LumaGlassDialog(
        title = if (initial == null) "添加云端模型方案" else "编辑云端方案",
        eyebrow = "CLOUD API PROFILE",
        subtitle = "点选下方主流平台自动填充接口地址，或手动填写任意 OpenAI 兼容接口",
        onDismiss = onDismiss,
        actions = {
            LumaFrostedButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
            LumaPrimaryButton(
                text = if (applyAll) "保存并启用" else "保存方案",
                onClick = {
                    onSave(
                        initial?.id,
                        name,
                        baseUrl,
                        modelName,
                        apiKey,
                        false,
                        supportsVision,
                        applyAll
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("save_api_profile_button")
            )
        }
    ) {
        if (initial == null) {
            Text(
                text = "快速填入主流厂商模板",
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
                            name = tpl.defaultName
                            baseUrl = tpl.baseUrl
                            modelName = tpl.modelName
                            supportsVision = tpl.supportsVision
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
            label = "方案名称",
            placeholder = "例如：DeepSeek-V3 / 通义千问 / Gemini",
            modifier = Modifier.testTag("profile_name_input")
        )
        LumaTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = "Base URL（接口地址）",
            placeholder = "https://api.deepseek.com",
            modifier = Modifier.testTag("profile_baseurl_input")
        )
        LumaTextField(
            value = modelName,
            onValueChange = { modelName = it },
            label = "模型 ID",
            placeholder = "deepseek-chat / qwen-plus / gemini-2.5-flash",
            modifier = Modifier.testTag("profile_model_input")
        )
        LumaTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = if (initial == null) "API Key（本地加密存储）" else "API Key（留空则保留原密钥）",
            placeholder = "sk-... 或 AIza...",
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.testTag("profile_apikey_input")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(luma.hairline.copy(alpha = if (luma.isDark) 0.38f else 0.32f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "支持多模态小票识图",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textPrimary,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "千问 VL / Gemini / GPT-4o 等视觉模型开启",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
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
                    text = "自动接管财务顾问与自然语言记账",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary
                )
            }
            Switch(checked = applyAll, onCheckedChange = { applyAll = it })
        }
    }
}
