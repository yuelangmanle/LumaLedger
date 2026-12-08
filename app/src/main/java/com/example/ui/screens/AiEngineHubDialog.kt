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
import com.example.ai.AiConcurrencyStats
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
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import com.example.ai.ApilotAndroidBridge
import com.example.ai.ApilotTransferProfile
import com.example.ai.PendingApilotImport
import com.example.ai.CloudModelPoolConfig
import com.example.ai.CloudPoolStrategy
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassChip
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.ModelRoutePickerDialog
import com.example.ui.components.lumaTactilePress
import com.example.ui.components.resolveRouteDisplayInfo
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiEngineHubDialog(
    state: FinanceDashboardState,
    aiState: AiUiState,
    localModelState: LocalModelRuntimeState,
    aiConcurrencyStats: AiConcurrencyStats = AiConcurrencyStats(),
    modelStoreState: ModelStoreUiState,
    modelStoreCatalog: List<OnDeviceModelCatalogItem>,
    pendingApilotImport: PendingApilotImport? = null,
    onDismiss: () -> Unit,
    onSetScenarioRoute: (AiScenario, String) -> Unit,
    onSetProfileAsDefault: (ApiProfile) -> Unit,
    onSetProfileDefaultModel: (String, String) -> Unit = { _, _ -> },
    onSaveCustomProvider: (
        id: String?,
        name: String,
        baseUrl: String,
        defaultModel: String,
        models: List<String>,
        visionModels: Set<String>,
        providerType: String,
        rawApiKey: String,
        applyAll: Boolean
    ) -> Unit,
    onFetchProviderModels: suspend (baseUrl: String, rawApiKey: String, existingProfileId: String?) -> Result<List<String>>,
    onDeleteCustomProfile: (String) -> Unit,
    onTestProfile: (ApiProfile) -> Unit,
    onEncodeApilotExportJson: (selectedIds: List<String>, includeApiKeys: Boolean) -> String = { _, _ -> "" },
    onStageApilotImportFromIntent: (Intent?, String, String) -> Unit = { _, _, _ -> },
    onStageApilotImportFromUri: (Uri) -> Unit = {},
    onStageApilotImportFromJson: (String) -> Unit = {},
    onConfirmApilotImport: (List<ApilotTransferProfile>, Boolean) -> Unit = { _, _ -> },
    onDismissApilotImport: () -> Unit = {},
    onShowMessage: (String, Boolean) -> Unit = { _, _ -> },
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
    onClearLocalModel: () -> Unit,
    onSetRuleFirstEnabled: (Boolean) -> Unit = {},
    onSetReceiptCloudVisionFallback: (Boolean) -> Unit = {},
    onSaveCustomApilotPackage: (String) -> Unit = {},
    onDeleteLearnedRule: (String) -> Unit = {},
    onClearAllLearnedRules: () -> Unit = {},
    ppOcrV4State: com.example.ai.PpOcrV4DownloadState = com.example.ai.PpOcrV4DownloadState(),
    ocrBenchmarkRuns: List<com.example.ai.OcrBenchmarkRun> = emptyList(),
    ocrBenchmarkRunning: Boolean = false,
    onUpdateLocalOcrTuning: (com.example.ai.LocalOcrTuningConfig) -> Unit = {},
    onResetLocalOcrTuning: () -> Unit = {},
    onDownloadPpOcrV4: () -> Unit = {},
    onDeletePpOcrV4: () -> Unit = {},
    onRunOcrBenchmark: (Uri, Boolean) -> Unit = { _, _ -> },
    onClearOcrBenchmarks: () -> Unit = {},
    onUpdateCloudModelPool: (CloudModelPoolConfig) -> Unit = {},
    onApplyCloudPoolToAllScenarios: () -> Unit = {}
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current
    val firebaseAvailable = remember(context) { isFirebaseConfigured(context) }

    var activeSectionTab by remember { mutableIntStateOf(0) } // 0=云端API, 1=场景路由, 2=OCR调参, 3=实验室
    var labExpanded by remember(localModelState.isReady) { mutableStateOf(localModelState.isReady) }
    var storeFilterIdx by remember { mutableIntStateOf(0) } // 0=全部, 1=极速OCR/识图, 2=千问/国产, 3=超轻低内存
    var showLearnedMemoryList by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<ApiProfile?>(null) }
    var showProfileEditor by remember { mutableStateOf(false) }
    var showApilotExportDialog by remember { mutableStateOf(false) }
    var showApilotJsonDialog by remember { mutableStateOf(false) }
    var apilotMissingReason by remember { mutableStateOf<String?>(null) }
    var lastApilotActionRetry by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var lastApilotDiscoveredFilters by remember { mutableStateOf<List<ApilotAndroidBridge.DiscoveredInteropFilter>>(emptyList()) }
    var lastApilotDirectFilterLauncher by remember { mutableStateOf<((ApilotAndroidBridge.DiscoveredInteropFilter) -> Unit)?>(null) }
    var showPoolAddPicker by remember { mutableStateOf(false) }
    var pickingRouteForScenario by remember { mutableStateOf<AiScenario?>(null) }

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

    val launchOcrBenchmarkPicker = rememberOcrBenchmarkPicker(onPicked = onRunOcrBenchmark)

    val apilotJsonFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            showApilotJsonDialog = false
            onStageApilotImportFromUri(uri)
        }
    }

    val apilotPickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            onStageApilotImportFromIntent(res.data, "Apilot 授权选择 (PICK_API_CONFIG)", ApiProfile.SOURCE_APILOT_PICK)
        }
    }

    val apilotGatewayLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            onStageApilotImportFromIntent(res.data, "Apilot 本地网关 (GRANT_GATEWAY)", ApiProfile.SOURCE_APILOT_GATEWAY)
        }
    }

    fun launchDirectApilotAction(
        baseActions: List<String>,
        actionSuffix: String,
        deepLinkHost: String,
        targetPkgOverride: String = state.prefs.apilotCustomPackageName,
        buildIntent: (action: String, targetPkg: String) -> Intent,
        deepLinkContentUri: Uri? = null,
        launchWithResult: ((Intent) -> Unit)? = null,
        missingMessage: String
    ) {
        val customPkg = targetPkgOverride.trim()
        val installedDetected = ApilotAndroidBridge.detectInstalledApilotPackages(context, customPkg)
        val inspectPackages = buildList {
            if (customPkg.isNotBlank()) add(customPkg)
            addAll(installedDetected)
        }.distinct()
        val candidatePackages = (inspectPackages + "").distinct()

        fun tryFire(intent: Intent): Boolean {
            return try {
                if (launchWithResult != null) {
                    launchWithResult(intent)
                } else {
                    context.startActivity(intent)
                }
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }

        // Phase 1: Runtime Manifest auto-discovery on installed Apilot packages (solves custom action/MIME/scheme mismatches)
        val allDiscovered = inspectPackages.flatMap { pkg ->
            ApilotAndroidBridge.discoverExportedInteropFilters(context, pkg)
        }
        val matchedFilters = ApilotAndroidBridge.matchDiscoveredFiltersForOperation(allDiscovered, actionSuffix)
        var launched = false
        for (filter in matchedFilters) {
            val candidateIntents = ApilotAndroidBridge.buildIntentsFromDiscoveredFilter(
                context = context,
                filter = filter,
                deepLinkHost = deepLinkHost,
                contentUri = deepLinkContentUri
            ) {
                putExtra("schemaVersion", com.example.ai.ApilotInteropCodec.SCHEMA_VERSION)
                putExtra("protocolVersion", com.example.ai.ApilotInteropCodec.PROTOCOL_VERSION)
                putExtra("sourceApp", "光羽记账 LumaLedger")
                putExtra("sourcePackage", context.packageName)
                putExtra("requestApiProfilesV2", true)
            }
            for (intent in candidateIntents) {
                if (tryFire(intent)) {
                    launched = true
                    break
                }
            }
            if (launched) break
        }

        // Phase 2: Explicit + package-derived action probing (with & without MIME dual-track)
        if (!launched) {
            val actions = ApilotAndroidBridge.resolveActionCandidates(baseActions, actionSuffix, customPkg)
            outer@ for (pkg in candidatePackages) {
                for (action in actions) {
                    val primaryIntent = buildIntent(action, pkg)
                    if (tryFire(primaryIntent)) {
                        launched = true
                        break@outer
                    }
                    // Dual-track MIME probe: if Intent had no MIME type, try application/json & */*;
                    // if it had MIME type, also try without MIME type (some Apilot builds omit <data mimeType>).
                    val altIntents = if (primaryIntent.type == null && primaryIntent.data == null) {
                        listOf(
                            Intent(primaryIntent).apply { type = ApilotAndroidBridge.MIME_APILOT_JSON },
                            Intent(primaryIntent).apply { type = "*/*" }
                        )
                    } else {
                        listOf(
                            Intent(action).apply {
                                if (pkg.isNotBlank()) setPackage(pkg)
                                primaryIntent.extras?.let { putExtras(it) }
                                if (deepLinkContentUri != null) {
                                    putExtra("payloadUri", deepLinkContentUri.toString())
                                    clipData = android.content.ClipData.newRawUri("apilot_api_profiles_v2", deepLinkContentUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                        )
                    }
                    for (alt in altIntents) {
                        if (tryFire(alt)) {
                            launched = true
                            break@outer
                        }
                    }
                }
            }
        }

        // Phase 3: Multi-scheme DeepLink fallback (`apilot://`, `apimanager://`, `api-manager://`)
        if (!launched) {
            outerDl@ for (pkg in candidatePackages) {
                for (scheme in ApilotAndroidBridge.DEEP_LINK_SCHEMES) {
                    val dlIntent = ApilotAndroidBridge.buildApilotDeepLinkIntent(
                        context = context,
                        hostAction = deepLinkHost,
                        customPackageName = pkg,
                        contentUri = deepLinkContentUri,
                        scheme = scheme
                    )
                    if (tryFire(dlIntent)) {
                        launched = true
                        break@outerDl
                    }
                }
            }
        }

        if (!launched) {
            lastApilotDiscoveredFilters = allDiscovered
            lastApilotDirectFilterLauncher = { filter ->
                val intents = ApilotAndroidBridge.buildIntentsFromDiscoveredFilter(
                    context = context,
                    filter = filter,
                    deepLinkHost = deepLinkHost,
                    contentUri = deepLinkContentUri
                ) {
                    putExtra("schemaVersion", com.example.ai.ApilotInteropCodec.SCHEMA_VERSION)
                    putExtra("protocolVersion", com.example.ai.ApilotInteropCodec.PROTOCOL_VERSION)
                    putExtra("sourceApp", "光羽记账 LumaLedger")
                    putExtra("sourcePackage", context.packageName)
                    putExtra("requestApiProfilesV2", true)
                }
                val ok = intents.any { tryFire(it) }
                if (!ok) {
                    onShowMessage("该入口未能响应返回，建议改用「JSON / 剪贴板互传」", true)
                }
            }
            lastApilotActionRetry = { retryPkg ->
                onSaveCustomApilotPackage(retryPkg)
                launchDirectApilotAction(
                    baseActions = baseActions,
                    actionSuffix = actionSuffix,
                    deepLinkHost = deepLinkHost,
                    targetPkgOverride = retryPkg,
                    buildIntent = buildIntent,
                    deepLinkContentUri = deepLinkContentUri,
                    launchWithResult = launchWithResult,
                    missingMessage = missingMessage
                )
            }
            apilotMissingReason = missingMessage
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
    val customCloudCount = remember(cloudProfiles) {
        cloudProfiles.count { !it.isBuiltIn }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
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
                    eyebrow = "ENGINE HUB",
                    title = "智能引擎与云端配置",
                    subtitle = "内置 PP-OCRv5 离线引擎 + 0ms 规则 · 可选 V4 · 实图调参台",
                    onDismiss = onDismiss,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )

                // Clean 4-tab segmented control
                LumaSegmentedControl(
                    items = listOf("云端 API", "场景路由", "OCR 调参", "实验室"),
                    selectedIndex = activeSectionTab,
                    onSelect = { activeSectionTab = it },
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("ai_hub_tab_control")
                )

                Spacer(Modifier.height(8.dp))

                // Live Bounded Coroutine Pool & Concurrency Controller Telemetry Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.glassSurface)
                        .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(LumaIcons.Speed, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(14.dp))
                        Text(
                            text = "协程池并发护航",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "端侧 ${aiConcurrencyStats.activeLocal}/${aiConcurrencyStats.maxLocalConcurrent} · 云端 ${aiConcurrencyStats.activeCloud}/${aiConcurrencyStats.maxCloudConcurrent} · 排队 ${aiConcurrencyStats.totalQueued} · 完成 ${aiConcurrencyStats.completedTasks}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (aiConcurrencyStats.totalActive > 0) luma.champagne else luma.textSecondary
                    )
                }

                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeSectionTab) {
                        // ==============================================================
                        // TAB 0: MATURE MULTI-MODEL CLOUD API + APILOT BIDIRECTIONAL HUB
                        // ==============================================================
                        0 -> {
                            item {
                                LumaPrimaryButton(
                                    text = "添加云端服务商（一套 URL + Key 管多模型）",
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

                            // Bidirectional Apilot Companion Bridge Card
                            item {
                                ApilotBridgeHubCard(
                                    customProviderCount = customCloudCount,
                                    customApilotPackage = state.prefs.apilotCustomPackageName,
                                    onSaveCustomApilotPackage = onSaveCustomApilotPackage,
                                    onPickFromApilot = {
                                        launchDirectApilotAction(
                                            baseActions = ApilotAndroidBridge.PICK_ACTION_CANDIDATES,
                                            actionSuffix = "PICK_API_CONFIG",
                                            deepLinkHost = "pick-api-config",
                                            buildIntent = { action, pkg ->
                                                ApilotAndroidBridge.buildPickFromApilotIntent(context, action, pkg)
                                            },
                                            launchWithResult = { apilotPickLauncher.launch(it) },
                                            missingMessage = "无法唤起本机 Apilot 授权选择页（PICK_API_CONFIG）"
                                        )
                                    },
                                    onOpenExportToApilot = {
                                        if (customCloudCount == 0) {
                                            onShowMessage("请先至少添加一个自定义云端服务商，再发送至 Apilot", true)
                                        } else {
                                            showApilotExportDialog = true
                                        }
                                    },
                                    onGrantApilotGateway = {
                                        launchDirectApilotAction(
                                            baseActions = ApilotAndroidBridge.GATEWAY_ACTION_CANDIDATES,
                                            actionSuffix = "GRANT_GATEWAY",
                                            deepLinkHost = "grant-gateway",
                                            buildIntent = { action, pkg ->
                                                ApilotAndroidBridge.buildGrantGatewayIntent(context, action, pkg)
                                            },
                                            launchWithResult = { apilotGatewayLauncher.launch(it) },
                                            missingMessage = "无法唤起本机 Apilot 本地网关授权页（GRANT_GATEWAY）"
                                        )
                                    },
                                    onOpenJsonTransfer = { showApilotJsonDialog = true }
                                )
                            }

                            item {
                                Text(
                                    text = "每个服务商只需配置一次 Base URL 与加密密钥，即可通过 /v1/models 拉取并挂载多个文本与识图模型，在「场景路由」中按具体模型自由分配。",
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
                                                text = "暂未配置云端 API 服务商",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "日常记账已由「0ms 规则 + 2D 离线 OCR」纯本地毫秒级完成；如需财务顾问分析，可添加国内云端 API 或从 Apilot 授权导入。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                    }
                                }
                            } else {
                                items(cloudProfiles, key = { it.id }) { profile ->
                                    val isDefault = (state.prefs.routing.advisorProfileId == profile.id ||
                                        state.prefs.routing.advisorProfileId.startsWith("${ApiProfile.CLOUD_MODEL_PREFIX}${profile.id}::")) &&
                                        (state.prefs.routing.batchParseProfileId == profile.id ||
                                            state.prefs.routing.batchParseProfileId.startsWith("${ApiProfile.CLOUD_MODEL_PREFIX}${profile.id}::"))
                                    CloudProfileCard(
                                        profile = profile,
                                        isDefault = isDefault,
                                        isTesting = aiState.testingProfileId == profile.id,
                                        onSetDefault = { onSetProfileAsDefault(profile) },
                                        onSelectDefaultModel = { modelId -> onSetProfileDefaultModel(profile.id, modelId) },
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
                        // TAB 2: LOCAL OCR ENGINE SWITCHER (PP-OCRv5 / v4 / ML KIT) & TUNING BENCH
                        // ==============================================================
                        2 -> {
                            localOcrTuningBenchItems(
                                tuning = state.prefs.localOcrTuning,
                                v4State = ppOcrV4State,
                                benchmarkRuns = ocrBenchmarkRuns,
                                benchmarkRunning = ocrBenchmarkRunning,
                                onUpdateTuning = onUpdateLocalOcrTuning,
                                onResetTuning = onResetLocalOcrTuning,
                                onDownloadV4 = onDownloadPpOcrV4,
                                onDeleteV4 = onDeletePpOcrV4,
                                onPickImageForBenchmark = launchOcrBenchmarkPicker,
                                onClearBenchmarks = onClearOcrBenchmarks
                            )
                        }

                        // ==============================================================
                        // TAB 3: ADVANCED LAB — EXPERIMENTAL ON-DEVICE LITERT-LM MODELS
                        // ==============================================================
                        3 -> {
                            item(key = "advanced_lab_notice") {
                                LumaGlassCard {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = LumaIcons.Memory,
                                                    contentDescription = null,
                                                    tint = luma.warningAmber,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "高级实验室 · 端侧离线大模型",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = luma.textPrimary,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            Switch(
                                                checked = labExpanded,
                                                onCheckedChange = { labExpanded = it },
                                                modifier = Modifier.testTag("advanced_lab_toggle")
                                            )
                                        }
                                        Text(
                                            text = "记账 95% 场景已由「0ms 本地规则 + 2D 空间离线 OCR + 无障碍/通知双通道」毫秒完成，无需下载几百 MB~2GB 的端侧大模型，更省电、零幻觉。仅当你希望完全断网运行本地 LLM 或深度尝鲜时，再开启下方实验性模型商店。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                }
                            }

                            if (labExpanded) {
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

                            // 3. Curated On-Device Models List + Quick Filter Chips
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "2026 精选端侧大模型商店（${modelStoreCatalog.size} 款 · 断点续传 · 多模态识图）",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = luma.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        listOf(
                                            0 to "全部 (${modelStoreCatalog.size})",
                                            1 to "极速OCR·识图",
                                            2 to "千问·国产",
                                            3 to "超轻低内存"
                                        ).forEach { (idx, label) ->
                                            LumaGlassChip(
                                                text = label,
                                                selected = storeFilterIdx == idx,
                                                onClick = { storeFilterIdx = idx },
                                                modifier = Modifier.testTag("store_filter_$idx")
                                            )
                                        }
                                    }
                                }
                            }

                            val filteredCatalog = when (storeFilterIdx) {
                                1 -> modelStoreCatalog.filter { it.supportsVision }
                                2 -> modelStoreCatalog.filter {
                                    it.id.contains("qwen", true) ||
                                        it.id.contains("minicpm", true) ||
                                        it.id.contains("spark", true) ||
                                        it.id.contains("deepseek", true) ||
                                        it.id.contains("hunyuan", true) ||
                                        it.id.contains("glm", true)
                                }
                                3 -> modelStoreCatalog.filter { it.minValidSizeBytes <= 650L * 1024L * 1024L }
                                else -> modelStoreCatalog
                            }

                            items(filteredCatalog, key = { it.id }) { catalogItem ->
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
                            } // end if (labExpanded)
                        }

                        // ==============================================================
                        // TAB 1: GRANULAR SCENARIO ROUTING + RULE-FIRST + SELF-LEARNING
                        // ==============================================================
                        1 -> {
                            // Rule-first 0ms acceleration toggle card
                            item {
                                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                text = "规则引擎优先 · 毫秒秒出结果",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "明确语句与小票优先使用 0ms 本地规则 / 0.1s 离线 OCR 秒出结果，复杂语义再自动交由 AI 解析（也可一键重析）。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Switch(
                                            checked = state.prefs.ruleFirstEnabled,
                                            onCheckedChange = onSetRuleFirstEnabled,
                                            modifier = Modifier.testTag("rule_first_switch")
                                        )
                                    }
                                }
                            }

                            // Continuous Self-Learning Memory Card
                            item {
                                val rules = state.prefs.learnedRules
                                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(enabled = rules.isNotEmpty()) { showLearnedMemoryList = !showLearnedMemoryList }
                                            .padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "自学习纠错记忆 · 已记住 ${rules.size} 条偏好",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "每次手动改分类或切换收支方向都会自动学习，下次规则与 AI 同步生效，越用越准。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                        if (rules.isNotEmpty()) {
                                            Text(
                                                text = if (showLearnedMemoryList) "收起" else "管理",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = luma.champagne,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    if (showLearnedMemoryList && rules.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            rules.take(15).forEach { rule ->
                                                val catName = com.example.data.FinanceCatalog.findCategory(rule.preferredCategoryId).name
                                                val typeLabel = if (rule.preferredType == "INCOME") "收入" else "支出"
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(luma.subtleFill)
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "「${rule.patternKey}」→ $typeLabel · $catName (×${rule.hitCount})",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = luma.textPrimary,
                                                        modifier = Modifier.weight(1f),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = "删除记忆",
                                                        tint = luma.textSecondary,
                                                        modifier = Modifier
                                                            .size(18.dp)
                                                            .clickable { onDeleteLearnedRule(rule.patternKey) }
                                                    )
                                                }
                                            }
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                                Text(
                                                    text = "清空全部纠错记忆",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = luma.expenseCoral,
                                                    modifier = Modifier
                                                        .clickable { onClearAllLearnedRules() }
                                                        .padding(vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                val visionProviders = cloudProfiles.filter { it.hasAnyVisionModel }
                                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "智能云端识图增强（高清视觉 + 大模型混合解析）",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = if (visionProviders.isNotEmpty()) {
                                                    "开启后优先调用「${visionProviders.first().name}」高清识图（配合本地 2D OCR 校准，复杂拼多多/淘宝/小票识别率飙升）；断网自动回退离线 OCR。"
                                                } else {
                                                    "开启后若已配置云端视觉模型（推荐 Qwen2.5-VL / GLM-4V-Flash / Doubao-Vision）将直连高清识图；仅配置纯文本大模型（如 DeepSeek）也会自动启用「2D OCR + 云端语义精析」。"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Switch(
                                            checked = state.prefs.receiptCloudVisionFallbackEnabled,
                                            onCheckedChange = onSetReceiptCloudVisionFallback,
                                            modifier = Modifier.testTag("receipt_cloud_vision_fallback_switch")
                                        )
                                    }
                                }
                            }

                            // Cloud Multi-Model Failover & Round-Robin Pool Card
                            item(key = "cloud_model_pool_card") {
                                val pool = state.prefs.cloudModelPool
                                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = "云端多模型轮询 / 故障顺延池",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "选择多个云端模型协同工作：支持按顺序轮番调用分摊限额，或在单个模型出现 429 限流/超时/报错时自动切到下一个模型。",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                        Switch(
                                            checked = pool.enabled,
                                            onCheckedChange = { enabled ->
                                                onUpdateCloudModelPool(pool.copy(enabled = enabled))
                                            },
                                            modifier = Modifier.testTag("switch_cloud_model_pool_enabled")
                                        )
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    LumaSegmentedControl(
                                        items = CloudPoolStrategy.entries.map { it.label },
                                        selectedIndex = CloudPoolStrategy.entries.indexOf(pool.strategy).coerceAtLeast(0),
                                        onSelect = { idx ->
                                            val next = CloudPoolStrategy.entries.getOrElse(idx) { CloudPoolStrategy.FAILOVER }
                                            onUpdateCloudModelPool(pool.copy(strategy = next))
                                        }
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = pool.strategy.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.champagne
                                    )

                                    Spacer(Modifier.height(10.dp))
                                    if (pool.routeIds.isEmpty()) {
                                        Text(
                                            text = "池内暂无候选模型。点击下方按钮，可从不同服务商自由挑选多个模型组成高可用队列。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = luma.textTertiary
                                        )
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                            pool.routeIds.forEachIndexed { idx, rId ->
                                                val info = resolveRouteDisplayInfo(rId, state.prefs)
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(13.dp))
                                                        .background(luma.subtleFill)
                                                        .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(13.dp))
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .clip(CircleShape)
                                                            .background(luma.champagne.copy(alpha = 0.18f)),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = "${idx + 1}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = luma.champagne,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = info.modelLabel,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = luma.textPrimary,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = info.providerTag,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = luma.textTertiary,
                                                            maxLines = 1
                                                        )
                                                    }
                                                    if (idx > 0) {
                                                        Text(
                                                            text = "↑",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = luma.textSecondary,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(7.dp))
                                                                .background(luma.glassSurface)
                                                                .clickable {
                                                                    val mutable = pool.routeIds.toMutableList()
                                                                    val item = mutable.removeAt(idx)
                                                                    mutable.add(idx - 1, item)
                                                                    onUpdateCloudModelPool(pool.copy(routeIds = mutable))
                                                                }
                                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                                        )
                                                    }
                                                    if (idx < pool.routeIds.lastIndex) {
                                                        Text(
                                                            text = "↓",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = luma.textSecondary,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(7.dp))
                                                                .background(luma.glassSurface)
                                                                .clickable {
                                                                    val mutable = pool.routeIds.toMutableList()
                                                                    val item = mutable.removeAt(idx)
                                                                    mutable.add(idx + 1, item)
                                                                    onUpdateCloudModelPool(pool.copy(routeIds = mutable))
                                                                }
                                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                                        )
                                                    }
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = "移出模型池",
                                                        tint = luma.expenseCoral,
                                                        modifier = Modifier
                                                            .size(20.dp)
                                                            .clickable {
                                                                onUpdateCloudModelPool(pool.copy(routeIds = pool.routeIds - rId))
                                                            }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LumaFrostedButton(
                                            text = "添加模型到池",
                                            icon = Icons.Rounded.Add,
                                            horizontalPadding = 8.dp,
                                            onClick = { showPoolAddPicker = true },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("btn_add_model_to_cloud_pool")
                                        )
                                        if (pool.routeIds.isNotEmpty()) {
                                            LumaPrimaryButton(
                                                text = "全场景启用池",
                                                onClick = onApplyCloudPoolToAllScenarios,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("btn_apply_pool_all_scenarios")
                                            )
                                        }
                                    }
                                }
                            }

                            item {
                                Text(
                                    text = "精细场景路由：点击任意场景右侧「搜索切换」即可按服务商分组与关键词 1 秒指定模型，也可直接路由至上方多模型池。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                )
                            }

                            items(AiScenario.entries.toList(), key = { it.name }) { scenario ->
                                val activeId = state.prefs.routing.profileIdFor(scenario)
                                val displayInfo = resolveRouteDisplayInfo(activeId, state.prefs)
                                LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = scenario.displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = scenario.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .testTag("btn_pick_route_${scenario.name.lowercase()}")
                                                .lumaTactilePress(pressedScale = 0.95f, onClick = { pickingRouteForScenario = scenario })
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(luma.champagne.copy(alpha = 0.14f))
                                                .border(0.7.dp, luma.champagne.copy(alpha = 0.40f), RoundedCornerShape(12.dp))
                                                .padding(horizontal = 11.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                text = "搜索切换 ▾",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.champagne,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(luma.subtleFill)
                                            .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(13.dp))
                                            .clickable { pickingRouteForScenario = scenario }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .background(
                                                        if (displayInfo.isPool) luma.aiViolet.copy(alpha = 0.16f)
                                                        else luma.champagne.copy(alpha = 0.16f)
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = displayInfo.providerTag.take(8),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (displayInfo.isPool) luma.aiViolet else luma.champagne,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            Text(
                                                text = displayInfo.modelLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    // Quick 1-tap shortcuts (Pool / Offline OCR / Local)
                                    Spacer(Modifier.height(8.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        if (state.prefs.cloudModelPool.routeIds.isNotEmpty()) {
                                            LumaGlassChip(
                                                text = "多模型池 (${state.prefs.cloudModelPool.routeIds.size})",
                                                selected = activeId == ApiProfile.CLOUD_POOL_ROUTE_ID,
                                                accentColor = luma.aiViolet,
                                                onClick = { onSetScenarioRoute(scenario, ApiProfile.CLOUD_POOL_ROUTE_ID) },
                                                modifier = Modifier.testTag("route_${scenario.name}_${ApiProfile.CLOUD_POOL_ROUTE_ID}")
                                            )
                                        }
                                        if (scenario == AiScenario.RECEIPT_OCR) {
                                            LumaGlassChip(
                                                text = "离线 2D OCR",
                                                selected = activeId == ApiProfile.MLKIT_OFFLINE_OCR_ID,
                                                accentColor = luma.incomeGreen,
                                                onClick = { onSetScenarioRoute(scenario, ApiProfile.MLKIT_OFFLINE_OCR_ID) },
                                                modifier = Modifier.testTag("route_${scenario.name}_${ApiProfile.MLKIT_OFFLINE_OCR_ID}")
                                            )
                                        }
                                        LumaGlassChip(
                                            text = "本地离线引擎",
                                            selected = activeId == ApiProfile.LOCAL_LLM_ID,
                                            onClick = { onSetScenarioRoute(scenario, ApiProfile.LOCAL_LLM_ID) },
                                            modifier = Modifier.testTag("route_${scenario.name}_${ApiProfile.LOCAL_LLM_ID}")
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

    if (showPoolAddPicker) {
        ModelRoutePickerDialog(
            title = "添加云端模型至轮询/顺延池",
            eyebrow = "CLOUD MODEL POOL",
            prefs = state.prefs,
            selectedRouteId = null,
            cloudOnly = true,
            excludeRouteIds = state.prefs.cloudModelPool.routeIds.toSet(),
            onSelectRoute = { routeId ->
                val cur = state.prefs.cloudModelPool
                val nextRoutes = (cur.routeIds + routeId).distinct().take(16)
                onUpdateCloudModelPool(cur.copy(enabled = true, routeIds = nextRoutes))
                showPoolAddPicker = false
            },
            onDismiss = { showPoolAddPicker = false }
        )
    }

    pickingRouteForScenario?.let { targetScenario ->
        ModelRoutePickerDialog(
            title = "为「${targetScenario.displayName}」选择模型",
            eyebrow = "SCENARIO ROUTING",
            prefs = state.prefs,
            selectedRouteId = state.prefs.routing.profileIdFor(targetScenario),
            scenario = targetScenario,
            cloudOnly = false,
            onSelectRoute = { routeId ->
                onSetScenarioRoute(targetScenario, routeId)
                pickingRouteForScenario = null
            },
            onDismiss = { pickingRouteForScenario = null }
        )
    }

    if (showProfileEditor) {
        CloudProviderEditorDialog(
            initial = editingProfile,
            onDismiss = { showProfileEditor = false },
            onFetchRemoteModels = onFetchProviderModels,
            onSave = { id, name, baseUrl, defaultModel, models, visionModels, providerType, rawKey, applyAll ->
                onSaveCustomProvider(id, name, baseUrl, defaultModel, models, visionModels, providerType, rawKey, applyAll)
                showProfileEditor = false
            }
        )
    }

    if (showApilotExportDialog) {
        ApilotExportSelectionDialog(
            profiles = state.prefs.apiProfiles,
            onDismiss = { showApilotExportDialog = false },
            onPushViaIntent = { selectedIds, includeApiKeys ->
                val json = onEncodeApilotExportJson(selectedIds, includeApiKeys)
                showApilotExportDialog = false
                if (json.isBlank()) {
                    onShowMessage("未能生成导出数据包", true)
                } else {
                    val uri = ApilotAndroidBridge.createOneTimeTransferUri(context, json)
                    launchDirectApilotAction(
                        baseActions = ApilotAndroidBridge.IMPORT_ACTION_CANDIDATES,
                        actionSuffix = "IMPORT_API_CONFIGS",
                        deepLinkHost = "import-api-configs",
                        buildIntent = { action, pkg ->
                            ApilotAndroidBridge.buildPushToApilotIntent(
                                context = context,
                                action = action,
                                contentUri = uri,
                                profileCount = selectedIds.size,
                                includeApiKeys = includeApiKeys,
                                targetPackage = pkg
                            )
                        },
                        deepLinkContentUri = uri,
                        launchWithResult = null,
                        missingMessage = "无法唤起本机 Apilot 接收页面（IMPORT_API_CONFIGS）"
                    )
                }
            },
            onShareJsonFile = { selectedIds, includeApiKeys ->
                val json = onEncodeApilotExportJson(selectedIds, includeApiKeys)
                showApilotExportDialog = false
                if (json.isNotBlank()) {
                    val uri = ApilotAndroidBridge.createOneTimeTransferUri(context, json)
                    runCatching {
                        context.startActivity(ApilotAndroidBridge.buildShareJsonFileIntent(uri))
                    }.onFailure {
                        onShowMessage("系统分享调起失败，可改为复制 V2 JSON", true)
                    }
                }
            },
            onCopyV2Json = { selectedIds, includeApiKeys ->
                val json = onEncodeApilotExportJson(selectedIds, includeApiKeys)
                showApilotExportDialog = false
                if (json.isNotBlank()) {
                    copyTextToClipboard(context, "LumaLedger_Apilot_V2", json)
                    onShowMessage(
                        if (includeApiKeys) "已复制含密钥的 Apilot V2 JSON，请尽快粘贴至受信任的 Apilot"
                        else "已复制 Apilot V2 JSON（已剔除 API Key）到剪贴板",
                        false
                    )
                }
            }
        )
    }

    if (showApilotJsonDialog) {
        ApilotJsonTransferDialog(
            onDismiss = { showApilotJsonDialog = false },
            onPickJsonFile = { apilotJsonFilePicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
            onParsePastedJson = { pasted ->
                showApilotJsonDialog = false
                onStageApilotImportFromJson(pasted)
            },
            onOpenExportSelection = { showApilotExportDialog = true }
        )
    }

    if (apilotMissingReason != null) {
        ApilotInstallFallbackDialog(
            reasonMessage = apilotMissingReason.orEmpty(),
            customApilotPackage = state.prefs.apilotCustomPackageName,
            discoveredFilters = lastApilotDiscoveredFilters,
            onLaunchDiscoveredFilter = { filter ->
                apilotMissingReason = null
                lastApilotDirectFilterLauncher?.invoke(filter)
            },
            onSaveCustomApilotPackageAndRetry = { retryPkg ->
                lastApilotActionRetry?.invoke(retryPkg)
            },
            onDismiss = { apilotMissingReason = null },
            onOpenJsonFallback = { showApilotJsonDialog = true }
        )
    }

    if (pendingApilotImport != null) {
        ApilotImportReviewDialog(
            pending = pendingApilotImport,
            existingProfiles = state.prefs.apiProfiles,
            onDismiss = onDismissApilotImport,
            onConfirmImport = onConfirmApilotImport
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudProfileCard(
    profile: ApiProfile,
    isDefault: Boolean,
    isTesting: Boolean,
    onSetDefault: () -> Unit,
    onSelectDefaultModel: (String) -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val luma = LocalLumaColors.current
    val accentBg = if (isDefault) luma.incomeGreen.copy(alpha = 0.14f) else luma.subtleFill
    val accentFg = if (isDefault) luma.incomeGreen else luma.textSecondary
    val models = profile.effectiveModels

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
                    } else if (profile.sourceTag == ApiProfile.SOURCE_APILOT_GATEWAY) {
                        StatusPillBadge(
                            text = "Apilot 网关",
                            containerColor = luma.champagne.copy(alpha = 0.16f),
                            contentColor = luma.champagne
                        )
                    } else if (profile.sourceTag.startsWith("apilot_")) {
                        StatusPillBadge(
                            text = "Apilot 同步",
                            containerColor = luma.champagne.copy(alpha = 0.16f),
                            contentColor = luma.champagne
                        )
                    }
                }

                Text(
                    text = profile.baseUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!profile.isBuiltIn && profile.encryptedApiKey.isBlank() && profile.providerType != "apilot_gateway") {
                    Text(
                        text = "尚未填写 API Key（点右侧编辑补填）",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.warningAmber
                    )
                }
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

        // Interactive multi-model chips under this single Base URL + API Key
        if (models.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (profile.isBuiltIn) "内置模型：${profile.modelName}" else "旗下模型（${models.size} 个 · 点选快速切换默认模型）",
                style = MaterialTheme.typography.labelSmall,
                color = luma.textTertiary
            )
            if (!profile.isBuiltIn) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    models.take(10).forEach { mid ->
                        val isPrimary = mid == profile.modelName
                        val isVision = profile.modelSupportsVision(mid)
                        val label = buildString {
                            if (isPrimary) append("★ ")
                            append(mid)
                            if (isVision) append(" · 识图")
                        }
                        LumaGlassChip(
                            text = label.take(30),
                            selected = isPrimary,
                            accentColor = if (isPrimary) luma.incomeGreen else luma.champagne,
                            onClick = { onSelectDefaultModel(mid) }
                        )
                    }
                    if (models.size > 10) {
                        LumaGlassChip(
                            text = "+${models.size - 10} 更多…",
                            selected = false,
                            onClick = onEdit
                        )
                    }
                }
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
                        .background(luma.subtleFill)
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
                .background(luma.subtleFill)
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
                    trackColor = luma.subtleFill
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = luma.incomeGreen,
                    trackColor = luma.subtleFill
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
