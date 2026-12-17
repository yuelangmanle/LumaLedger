package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.AiEngineType
import com.example.ai.AiScenario
import com.example.ai.ApiProfile
import com.example.ai.CloudPoolStrategy
import com.example.ai.LocalModelStoreManager
import com.example.data.UserPreferencesState
import com.example.ui.theme.LocalLumaColors
import kotlinx.coroutines.launch

data class RouteDisplayInfo(
    val providerTag: String,
    val modelLabel: String,
    val fullLabel: String,
    val isPool: Boolean = false
)

/**
 * Pure-Kotlin canonical resolver for any AI scenario route ID:
 * - `cloud_model_pool` -> Multi-Model Failover / Round-Robin Pool
 * - `cloud_model::<providerId>::<modelId>` -> exact provider + model name
 * - `local_model::<modelId>` -> exact on-device LiteRT-LM model
 * - `mlkit_offline_ocr` -> Offline 2D OCR
 * - `builtin_gemini_firebase` -> Built-in Gemini (Firebase AI Logic)
 * - plain `<providerId>` -> provider name + default model
 */
fun resolveRouteDisplayInfo(
    routeId: String,
    prefs: UserPreferencesState
): RouteDisplayInfo {
    if (routeId == ApiProfile.CLOUD_POOL_ROUTE_ID) {
        val pool = prefs.cloudModelPool
        val strat = if (pool.strategy == CloudPoolStrategy.ROUND_ROBIN) "轮番调用" else "故障顺延"
        val count = pool.routeIds.size
        val full = if (count > 0) "多模型池 · $strat ($count 个)" else "多模型池 · $strat"
        return RouteDisplayInfo(
            providerTag = "模型池",
            modelLabel = "$strat ($count)",
            fullLabel = full,
            isPool = true
        )
    }
    if (routeId == ApiProfile.MLKIT_OFFLINE_OCR_ID) {
        return RouteDisplayInfo(
            providerTag = "离线 OCR",
            modelLabel = "PP-OCRv5 / ML Kit 2D",
            fullLabel = "离线 2D OCR（${prefs.localOcrTuning.engineMode.shortLabel}）"
        )
    }
    val specificLocalId = ApiProfile.extractLocalModelId(routeId)
    if (specificLocalId != null) {
        val catalogName = LocalModelStoreManager.CATALOG.firstOrNull { it.id == specificLocalId }?.name ?: specificLocalId
        return RouteDisplayInfo(
            providerTag = "端侧离线",
            modelLabel = catalogName,
            fullLabel = "端侧 · $catalogName"
        )
    }
    val cloudPair = ApiProfile.extractCloudModelRoute(routeId)
    if (cloudPair != null) {
        val (providerId, modelId) = cloudPair
        val provider = prefs.apiProfiles.firstOrNull { it.id == providerId }
        val pName = provider?.name ?: "云端 API"
        return RouteDisplayInfo(
            providerTag = pName,
            modelLabel = modelId,
            fullLabel = "$pName · $modelId"
        )
    }
    if (routeId == ApiProfile.LOCAL_LLM_ID) {
        val label = prefs.localModelName.ifBlank { "本机极速规则引擎" }
        return RouteDisplayInfo(
            providerTag = "本机离线",
            modelLabel = label,
            fullLabel = if (prefs.localModelName.isNotBlank()) "端侧 · ${prefs.localModelName}" else "本机离线规则引擎"
        )
    }
    val direct = prefs.apiProfiles.firstOrNull { it.id == routeId }
    if (direct != null) {
        return if (!direct.isBuiltIn && direct.modelName.isNotBlank()) {
            RouteDisplayInfo(
                providerTag = direct.name,
                modelLabel = direct.modelName,
                fullLabel = "${direct.name} · ${direct.modelName}"
            )
        } else {
            RouteDisplayInfo(
                providerTag = if (direct.engineType == AiEngineType.BUILTIN_GEMINI) "内置 AI" else "本机离线",
                modelLabel = direct.name,
                fullLabel = direct.name
            )
        }
    }
    val fallback = prefs.apiProfiles.firstOrNull()
    return RouteDisplayInfo(
        providerTag = "内置 AI",
        modelLabel = fallback?.name ?: "内置 Gemini",
        fullLabel = fallback?.name ?: "内置 Gemini"
    )
}

/**
 * Compact 1-tap frosted model trigger bar that replaces cramped horizontal model chip strips.
 * Works effortlessly whether a provider has 1 model or 100 models.
 */
@Composable
fun QuickModelTriggerBar(
    prefs: UserPreferencesState,
    scenario: AiScenario,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
    trailingLabel: String? = null,
    onTrailingClick: (() -> Unit)? = null
) {
    val luma = LocalLumaColors.current
    var pickerOpen by remember { mutableStateOf(false) }
    val activeRouteId = prefs.routing.profileIdFor(scenario)
    val display = remember(activeRouteId, prefs) {
        resolveRouteDisplayInfo(activeRouteId, prefs)
    }
    val poolFallbackActive = prefs.cloudModelPool.enabled && prefs.cloudModelPool.routeIds.size >= 2 && !display.isPool

    Row(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .testTag("quick_model_picker_trigger_${scenario.name.lowercase()}")
                .lumaTactilePress(pressedScale = 0.97f, onClick = { pickerOpen = true })
                .lumaLiquidGlass(shape = RoundedCornerShape(14.dp), elevation = 2.dp)
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(
                        if (display.isPool) luma.aiViolet.copy(alpha = 0.16f)
                        else luma.champagne.copy(alpha = 0.16f)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = display.providerTag.take(8),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (display.isPool) luma.aiViolet else luma.champagne,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
            Text(
                text = display.modelLabel,
                style = MaterialTheme.typography.labelMedium,
                color = luma.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (poolFallbackActive) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.14f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = if (prefs.cloudModelPool.strategy == CloudPoolStrategy.ROUND_ROBIN) "轮询" else "顺延",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.incomeGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "切换模型",
                tint = luma.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }

        if (!trailingLabel.isNullOrBlank() && onTrailingClick != null) {
            Box(
                modifier = Modifier
                    .lumaTactilePress(pressedScale = 0.95f, onClick = onTrailingClick)
                    .clip(RoundedCornerShape(12.dp))
                    .background(luma.champagne.copy(alpha = 0.14f))
                    .border(0.7.dp, luma.champagne.copy(alpha = 0.38f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 8.dp)
            ) {
                Text(
                    text = trailingLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }

    if (pickerOpen) {
        ModelRoutePickerDialog(
            title = when (scenario) {
                AiScenario.ADVISOR -> "切换私人财务顾问模型"
                AiScenario.RECEIPT_OCR -> "切换小票与截图识图引擎"
                AiScenario.AUTO_NOTIFY -> "切换自动记账增强引擎"
                AiScenario.BATCH_PARSE -> "切换记账整理模型"
            },
            eyebrow = "MODEL SWITCHER",
            prefs = prefs,
            selectedRouteId = activeRouteId,
            scenario = scenario,
            cloudOnly = false,
            onSelectRoute = { routeId ->
                onSelectRoute(routeId)
                pickerOpen = false
            },
            onDismiss = { pickerOpen = false }
        )
    }
}

private data class PickerModelEntry(
    val routeId: String,
    val providerKey: String,
    val providerName: String,
    val modelName: String,
    val subtitle: String,
    val supportsVision: Boolean = false,
    val badge: String = ""
)

/**
 * Searchable, Provider-Grouped Model Route Picker Dialog.
 * Handles APIs with dozens/hundreds of models effortlessly via instant keyword search + provider filter tabs.
 */
@Composable
fun ModelRoutePickerDialog(
    title: String,
    eyebrow: String,
    prefs: UserPreferencesState,
    selectedRouteId: String?,
    scenario: AiScenario? = null,
    cloudOnly: Boolean = false,
    includeBuiltInGeminiWhenCloudOnly: Boolean = false,
    excludeRouteIds: Set<String> = emptySet(),
    onSelectRoute: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedProviderFilter by remember { mutableStateOf("ALL") }

    val customProviders = remember(prefs.apiProfiles) {
        prefs.apiProfiles.filter { !it.isBuiltIn && it.engineType == AiEngineType.CUSTOM_CLOUD_API }
    }

    val allEntries = remember(prefs, scenario, cloudOnly, includeBuiltInGeminiWhenCloudOnly, excludeRouteIds) {
        buildList {
            if (!cloudOnly && prefs.cloudModelPool.routeIds.isNotEmpty()) {
                val strat = prefs.cloudModelPool.strategy.label
                add(
                    PickerModelEntry(
                        routeId = ApiProfile.CLOUD_POOL_ROUTE_ID,
                        providerKey = "POOL",
                        providerName = "多模型容灾与轮询池",
                        modelName = "云端多模型池 · $strat",
                        subtitle = "已配置 ${prefs.cloudModelPool.routeIds.size} 个候选模型 · 限流/报错自动顺延切换",
                        supportsVision = true,
                        badge = "推荐"
                    )
                )
            }
            if (!cloudOnly && scenario == AiScenario.RECEIPT_OCR) {
                add(
                    PickerModelEntry(
                        routeId = ApiProfile.MLKIT_OFFLINE_OCR_ID,
                        providerKey = "BUILTIN",
                        providerName = "内置极速离线引擎",
                        modelName = "离线 2D OCR (${prefs.localOcrTuning.engineMode.shortLabel})",
                        subtitle = "完全离线 · ~120ms 极速定位金额与商户",
                        supportsVision = true,
                        badge = "离线"
                    )
                )
            }
            customProviders.forEach { provider ->
                val models = provider.effectiveModels.ifEmpty {
                    listOf(provider.modelName.ifBlank { "default-model" })
                }
                models.forEach { mid ->
                    val rId = ApiProfile.cloudModelRouteId(provider.id, mid)
                    if (rId !in excludeRouteIds) {
                        val isVis = provider.modelSupportsVision(mid)
                        add(
                            PickerModelEntry(
                                routeId = rId,
                                providerKey = provider.id,
                                providerName = provider.name,
                                modelName = mid,
                                subtitle = if (isVis) "${provider.name} · 支持文字与高清视觉识图" else "${provider.name} · 纯文本大模型（视觉场景自动跳过）",
                                supportsVision = isVis,
                                badge = if (isVis) "多模态" else "纯文本"
                            )
                        )
                    }
                }
            }
            if (!cloudOnly || includeBuiltInGeminiWhenCloudOnly) {
                val builtInGemini = prefs.apiProfiles.firstOrNull { it.engineType == AiEngineType.BUILTIN_GEMINI }
                if (builtInGemini != null && builtInGemini.id !in excludeRouteIds) {
                    add(
                        PickerModelEntry(
                            routeId = builtInGemini.id,
                            providerKey = "BUILTIN",
                            providerName = if (cloudOnly) "内置云端引擎" else "内置与离线引擎",
                            modelName = "内置 Gemini (Firebase AI Logic)",
                            subtitle = "免登录直连（国内网络需代理）",
                            supportsVision = true,
                            badge = "内置"
                        )
                    )
                }
                add(
                    PickerModelEntry(
                        routeId = ApiProfile.LOCAL_LLM_ID,
                        providerKey = "BUILTIN",
                        providerName = "内置与离线引擎",
                        modelName = if (prefs.localModelName.isNotBlank()) "端侧模型 · ${prefs.localModelName}" else "本机离线规则引擎",
                        subtitle = if (prefs.localModelName.isNotBlank()) "已加载本地 LiteRT-LM 模型" else "0ms 本机离线中文整理",
                        supportsVision = prefs.localModelSupportsVision,
                        badge = "离线"
                    )
                )
            }
        }
    }

    val providerTabs = remember(customProviders, cloudOnly, prefs.cloudModelPool.routeIds) {
        buildList {
            add("ALL" to "全部 (${allEntries.size})")
            if (!cloudOnly && prefs.cloudModelPool.routeIds.isNotEmpty()) {
                add("POOL" to "多模型池")
            }
            customProviders.forEach { p ->
                val count = p.effectiveModels.size.coerceAtLeast(1)
                add(p.id to "${p.name.take(8)} ($count)")
            }
            if (!cloudOnly) {
                add("BUILTIN" to "内置/离线")
            }
        }
    }

    val filteredEntries = remember(allEntries, searchQuery, selectedProviderFilter) {
        val q = searchQuery.trim().lowercase()
        allEntries.filter { entry ->
            val matchProvider = selectedProviderFilter == "ALL" || entry.providerKey == selectedProviderFilter
            val matchQuery = q.isEmpty() ||
                entry.modelName.lowercase().contains(q) ||
                entry.providerName.lowercase().contains(q) ||
                entry.badge.lowercase().contains(q)
            matchProvider && matchQuery
        }
    }

    val groupedEntries = remember(filteredEntries) {
        filteredEntries.groupBy { it.providerName }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        LumaEdgeToEdgeDialogWindowEffect()
        val scope = rememberCoroutineScope()
        val enterProgress = remember { Animatable(0f) }
        var isDismissing by remember { mutableStateOf(false) }

        fun animateDismiss() {
            if (isDismissing) return
            isDismissing = true
            scope.launch {
                enterProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 175, easing = FastOutSlowInEasing)
                )
                onDismiss()
            }
        }

        BackHandler(onBack = ::animateDismiss)
        LaunchedEffect(Unit) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 460f)
            )
        }

        val p = enterProgress.value.coerceIn(0f, 1f)
        LumaAmbientBackdrop(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = (1f - p) * size.width * 0.24f
                    alpha = p
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .lumaImeBottomPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                LumaModalHeader(
                    eyebrow = eyebrow,
                    title = title,
                    subtitle = "支持按模型名/服务商实时检索，再多模型也能 1 秒定位",
                    onDismiss = ::animateDismiss
                )

                // Search Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lumaLiquidGlass(shape = RoundedCornerShape(16.dp), elevation = 2.dp)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = luma.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        LumaTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = "搜索模型名称或服务商",
                            placeholder = "如：flash / glm / deepseek / 商汤 / 识图",
                            modifier = Modifier.testTag("model_picker_search_input")
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(luma.subtleFill)
                                .clickable { searchQuery = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除搜索", tint = luma.textSecondary, modifier = Modifier.size(15.dp))
                        }
                    }
                }

                // Provider Filter Tabs
                if (providerTabs.size > 2) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(providerTabs, key = { it.first }) { (key, label) ->
                            val selected = selectedProviderFilter == key
                            Box(
                                modifier = Modifier
                                    .testTag("model_picker_provider_tab_$key")
                                    .lumaTactilePress(pressedScale = 0.95f, onClick = { selectedProviderFilter = key })
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) luma.fabContainer else luma.glassSurface)
                                    .border(
                                        0.7.dp,
                                        if (selected) Color.Transparent else luma.glassBorderSubtle,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) luma.fabContent else luma.textSecondary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Grouped Model List
                if (filteredEntries.isEmpty()) {
                    LumaGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "未找到包含「$searchQuery」的模型" else "暂无可选云端模型，请先在「AI 引擎中心」添加云端 API 服务商。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textSecondary
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        groupedEntries.forEach { (groupTitle, itemsInGroup) ->
                            item(key = "hdr_$groupTitle") {
                                Text(
                                    text = "$groupTitle · ${itemsInGroup.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                                )
                            }
                            items(itemsInGroup, key = { it.routeId }) { entry ->
                                val isSelected = selectedRouteId == entry.routeId ||
                                    (selectedRouteId != null && entry.routeId.startsWith(ApiProfile.CLOUD_MODEL_PREFIX) &&
                                        selectedRouteId == entry.providerKey &&
                                        prefs.apiProfiles.firstOrNull { it.id == entry.providerKey }?.modelName == entry.modelName)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("model_picker_item_${entry.routeId}")
                                        .lumaTactilePress(pressedScale = 0.98f, onClick = { onSelectRoute(entry.routeId) })
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            if (isSelected) luma.champagne.copy(alpha = 0.14f)
                                            else luma.glassSurface
                                        )
                                        .border(
                                            width = if (isSelected) 1.dp else 0.7.dp,
                                            color = if (isSelected) luma.champagne.copy(alpha = 0.65f) else luma.glassBorderSubtle,
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = entry.modelName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = luma.textPrimary,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (entry.badge.isNotBlank()) {
                                                val badgeColor = when (entry.badge) {
                                                    "多模态", "识图" -> luma.incomeGreen
                                                    "纯文本" -> luma.textTertiary
                                                    "推荐" -> luma.aiViolet
                                                    else -> luma.champagne
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(badgeColor.copy(alpha = 0.14f))
                                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                                ) {
                                                    Text(
                                                        text = entry.badge,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = badgeColor,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = entry.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(luma.champagne),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "已选中",
                                                tint = Color.White,
                                                modifier = Modifier.size(15.dp)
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
}
