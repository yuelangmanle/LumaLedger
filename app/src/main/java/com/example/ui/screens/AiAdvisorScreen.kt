package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.ai.AdvisorContextScope
import com.example.ai.AiScenario
import com.example.data.FinanceCatalog
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaMarkdownText
import com.example.ui.components.ModelRoutePickerDialog
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaElasticEntrance
import com.example.ui.components.lumaImeBottomPadding
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.components.resolveRouteDisplayInfo
import com.example.ui.sheets.AdvisorSessionManagerSheet
import com.example.ui.sheets.PurchaseSanityCheckDialog
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale

private data class AdvisorBentoTool(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accentKind: Int, // 0=champagne, 1=green, 2=amber, 3=coral
    val prompt: String? = null,
    val isPurchaseCheck: Boolean = false
)

@Composable
fun AiAdvisorScreen(
    state: FinanceDashboardState,
    aiState: AiUiState,
    onSendPrompt: (String) -> Unit,
    onStopStreaming: () -> Unit,
    onRegenerateLast: () -> Unit,
    onStartNewSession: () -> Unit,
    onSelectSession: (String) -> Unit,
    onRenameSession: (String, String) -> Unit,
    onTogglePinSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearAllSessions: () -> Unit,
    onChangeContextScope: (AdvisorContextScope) -> Unit,
    onToggleLocalRuleMode: (Boolean) -> Unit,
    onPinCloudModel: (String?) -> Unit,
    onCopyMessageToast: (String) -> Unit,
    onOpenApiHub: () -> Unit,
    onOpenBatchOrganizer: () -> Unit,
    onSelectAdvisorRoute: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val inputBarBottomPad by animateDpAsState(
        targetValue = if (isImeVisible) 8.dp else 92.dp,
        animationSpec = tween(170),
        label = "advisor_input_bottom_pad"
    )

    var inputText by remember { mutableStateOf("") }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var pinCloudModelPickerOpen by remember { mutableStateOf(false) }
    var sessionSheetOpen by remember { mutableStateOf(false) }
    var purchaseDialogOpen by remember { mutableStateOf(false) }
    var controlsExpanded by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val advisorRouteId = state.prefs.routing.profileIdFor(AiScenario.ADVISOR)
    val pinnedRouteId = aiState.pinnedAdvisorRouteId?.takeIf { it.isNotBlank() }
    val effectiveRouteId = pinnedRouteId ?: advisorRouteId
    val routeInfo = remember(effectiveRouteId, state.prefs) {
        resolveRouteDisplayInfo(effectiveRouteId, state.prefs)
    }

    val activeTitle = aiState.activeAdvisorSession?.title ?: "新财务对话"
    val memoryRounds = remember(aiState.messages) { aiState.messages.count { it.isUser } }
    val savedSessionBadgeCount = remember(aiState.advisorSessions) {
        aiState.advisorSessions.count { it.messages.isNotEmpty() }
    }
    val localMode = aiState.advisorLocalRuleMode

    // Live Financial Health Snapshot numbers
    val savingsRatePct = remember(state.monthlyIncome, state.monthlyBalance) {
        if (state.monthlyIncome > 0.01) {
            ((state.monthlyBalance / state.monthlyIncome) * 100.0).coerceIn(-100.0, 100.0)
        } else null
    }
    val topExpenseCatName = remember(state.cycleTransactions) {
        state.cycleTransactions
            .filter { it.type == "EXPENSE" }
            .groupBy { FinanceCatalog.findCategoryForType(it.categoryId, "EXPENSE").id }
            .maxByOrNull { (_, list) -> list.sumOf { it.netExpenseCny } }
            ?.key
            ?.let { FinanceCatalog.findCategoryForType(it, "EXPENSE").name }
            ?: "暂无"
    }

    val bentoTools = remember {
        listOf(
            AdvisorBentoTool(
                title = "收支对照表",
                subtitle = "分类结构 · 削减目标",
                icon = LumaIcons.PieChart,
                accentKind = 0,
                prompt = "请根据我的真实账本数据，用 Markdown 表格输出一份【收支结构与优化对照表】，包含 Top 支出分类、金额、占比、健康度评级和可执行削减目标，并附 3 条具体行动建议。"
            ),
            AdvisorBentoTool(
                title = "买前冷静评估",
                subtitle = "现金流 · 值不值得买",
                icon = LumaIcons.ShoppingBag,
                accentKind = 3,
                isPurchaseCheck = true
            ),
            AdvisorBentoTool(
                title = "下月预算方案",
                subtitle = "习惯定制 · 日均限额",
                icon = LumaIcons.AccountBalanceWallet,
                accentKind = 1,
                prompt = "请结合我近期的消费结构和结余目标，用 Markdown 表格帮我制定一份【下周期分类预算分配方案】（含必须支出/弹性支出/储蓄目标、建议金额、日均限额与执行要点）。"
            ),
            AdvisorBentoTool(
                title = "小额高频体检",
                subtitle = "外卖饮品 · 零碎开支",
                icon = LumaIcons.Speed,
                accentKind = 2,
                prompt = "请重点排查我高频消费标签和中小额支出，帮我找出容易被忽略的隐形漏财和零碎消费项，用 Markdown 表格测算如果优化后每月与每年能多存多少钱。"
            )
        )
    }

    // Smooth auto-scroll on new messages; during rapid streaming tokens only follow if user is already at bottom
    LaunchedEffect(aiState.messages.size) {
        if (aiState.messages.isNotEmpty() && !listState.isScrollInProgress) {
            listState.animateScrollToItem(aiState.messages.lastIndex)
        }
    }
    LaunchedEffect(aiState.messages.lastOrNull()?.text?.length) {
        val lastIdx = aiState.messages.lastIndex
        if (lastIdx >= 0 && !listState.isScrollInProgress) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (lastVisible >= lastIdx - 1) {
                listState.scrollToItem(lastIdx)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .lumaImeBottomPadding()
    ) {
        // Top Header: Title + 3 Clean Circular Glass Buttons (no bottom white glare, unclipped badge)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { sessionSheetOpen = true }
                    .padding(end = 8.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "私人财务顾问",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = luma.textPrimary,
                        maxLines = 1
                    )
                    if (memoryRounds > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(luma.champagne.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "记忆 ${memoryRounds} 轮",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Text(
                    text = if (aiState.advisorSessions.isEmpty()) "支持表格分析 · 离线规则与 AI 双引擎" else "当前：$activeTitle",
                    style = MaterialTheme.typography.bodySmall,
                    color = luma.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                AdvisorHeaderCircleButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "新开对话",
                    tint = luma.champagne,
                    testTag = "advisor_new_session_btn",
                    onClick = onStartNewSession
                )

                AdvisorHeaderCircleButton(
                    icon = LumaIcons.FormatListBulleted,
                    contentDescription = "历史会话管理",
                    tint = luma.textPrimary,
                    badgeCount = savedSessionBadgeCount,
                    testTag = "advisor_sessions_btn",
                    onClick = { sessionSheetOpen = true }
                )

                AdvisorHeaderCircleButton(
                    icon = LumaIcons.Tune,
                    contentDescription = "AI 引擎中心",
                    tint = luma.textPrimary,
                    testTag = "advisor_api_hub_btn",
                    onClick = onOpenApiHub
                )
            }
        }

        // Auto-collapsing Engine & Scope Control Deck:
        // Expands in full on empty welcome screen; collapses into a compact ~42dp Liquid Glass bar
        // once a conversation begins so the scrollable chat area gains ~200dp of reading height!
        val showCompactControlBar = aiState.messages.isNotEmpty() && !controlsExpanded
        if (showCompactControlBar) {
            val isPinnedCloud = !localMode && pinnedRouteId != null
            val badgeTint = when {
                localMode -> luma.incomeGreen
                isPinnedCloud -> luma.sapphire
                else -> luma.champagne
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("advisor_compact_control_bar")
                    .lumaLiquidGlass(
                        shape = RoundedCornerShape(16.dp),
                        elevation = 4.dp,
                        tintAlpha = if (luma.isDark) 0.78f else 0.90f,
                        borderWidth = 0.75.dp
                    )
                    .clickable { controlsExpanded = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = when {
                            localMode -> LumaIcons.Speed
                            isPinnedCloud -> LumaIcons.Lock
                            else -> LumaIcons.AutoAwesome
                        },
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (localMode) "本地速算规则" else routeInfo.modelLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "· ${aiState.advisorContextScope.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary,
                        maxLines = 1
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "展开配置",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.champagne,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "展开引擎与数据配置",
                        tint = luma.champagne,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = !showCompactControlBar,
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(140)) + shrinkVertically(
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMedium)
            )
        ) {
            LumaGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                cornerRadius = 20.dp,
                contentPadding = 13.dp
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                // Row 1: Full-width Engine Status + Batch Organizer Pill (zero awkward title ellipsis)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isPinnedCloud = !localMode && pinnedRouteId != null
                    val badgeTint = when {
                        localMode -> luma.incomeGreen
                        isPinnedCloud -> luma.sapphire
                        else -> luma.champagne
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                when {
                                    localMode -> onToggleLocalRuleMode(false)
                                    isPinnedCloud -> pinCloudModelPickerOpen = true
                                    else -> modelPickerOpen = true
                                }
                            }
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            badgeTint.copy(alpha = 0.24f),
                                            badgeTint.copy(alpha = 0.08f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    localMode -> LumaIcons.Speed
                                    isPinnedCloud -> LumaIcons.Lock
                                    else -> LumaIcons.AutoAwesome
                                },
                                contentDescription = null,
                                tint = badgeTint,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    localMode -> "本地智能规则 · 0ms 直出"
                                    isPinnedCloud -> routeInfo.modelLabel
                                    else -> routeInfo.modelLabel
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = luma.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    localMode -> "纯离线计算表格 · 点此切回 AI"
                                    isPinnedCloud -> "已固定单云端模型 · 上下文连续不切换"
                                    else -> "${routeInfo.providerTag} · 点此切换场景路由"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.champagne.copy(alpha = 0.14f))
                            .border(0.65.dp, luma.champagne.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenBatchOrganizer)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "一段话整理",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Row 2: Dedicated Quick Engine Switch Bar (固定云端模型 + 本地速算)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isPinnedCloud = !localMode && pinnedRouteId != null
                    val pinBg by animateColorAsState(
                        targetValue = if (isPinnedCloud) luma.sapphire.copy(alpha = if (luma.isDark) 0.24f else 0.14f)
                        else luma.subtleFill,
                        animationSpec = tween(180),
                        label = "pin_cloud_bg"
                    )
                    val pinBorder by animateColorAsState(
                        targetValue = if (isPinnedCloud) luma.sapphire.copy(alpha = 0.55f) else luma.glassBorderSubtle,
                        animationSpec = tween(180),
                        label = "pin_cloud_border"
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("advisor_pin_cloud_model_btn")
                            .minimumInteractiveComponentSize()
                            .lumaTactilePress(onClick = { pinCloudModelPickerOpen = true })
                            .clip(RoundedCornerShape(12.dp))
                            .background(pinBg)
                            .border(0.8.dp, pinBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (isPinnedCloud) LumaIcons.Lock else LumaIcons.LockOpen,
                            contentDescription = null,
                            tint = if (isPinnedCloud) luma.sapphire else luma.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isPinnedCloud) "已固定云端 · 换模型" else "固定云端模型",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPinnedCloud) luma.sapphire else luma.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (pinnedRouteId != null) {
                        Box(
                            modifier = Modifier
                                .testTag("advisor_unpin_cloud_model_btn")
                                .minimumInteractiveComponentSize()
                                .lumaTactilePress(onClick = { onPinCloudModel(null) })
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.subtleFill)
                                .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "解锁轮换",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.textSecondary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // 1-Tap Quick Switch: 极速本地规则 vs AI 模型
                    val localBtnBg by animateColorAsState(
                        targetValue = if (localMode) luma.incomeGreen.copy(alpha = if (luma.isDark) 0.24f else 0.15f)
                        else luma.subtleFill,
                        animationSpec = tween(180),
                        label = "local_rule_btn_bg"
                    )
                    val localBtnBorder by animateColorAsState(
                        targetValue = if (localMode) luma.incomeGreen.copy(alpha = 0.55f) else luma.glassBorderSubtle,
                        animationSpec = tween(180),
                        label = "local_rule_btn_border"
                    )
                    Row(
                        modifier = Modifier
                            .weight(if (pinnedRouteId != null) 0.85f else 1f)
                            .testTag("advisor_local_rule_toggle")
                            .minimumInteractiveComponentSize()
                            .lumaTactilePress(onClick = { onToggleLocalRuleMode(!localMode) })
                            .clip(RoundedCornerShape(12.dp))
                            .background(localBtnBg)
                            .border(0.8.dp, localBtnBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.Bolt,
                            contentDescription = null,
                            tint = if (localMode) luma.incomeGreen else luma.champagne,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (localMode) "本地规则中" else "本地速算",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (localMode) luma.incomeGreen else luma.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // Live Financial Health Snapshot
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val rateLabel = savingsRatePct?.let { "${String.format(Locale.US, "%.0f", it)}%" } ?: "--"
                    Text(
                        text = "储蓄率 $rateLabel · 结余 ${formatMoney(state.monthlyBalance, state.prefs.privacyMask)} · Top $topExpenseCatName",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = luma.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Data Scope Selector Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "数据范围",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary
                    )
                    AdvisorContextScope.entries.forEach { scope ->
                        val active = aiState.advisorContextScope == scope
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (active) luma.champagne.copy(alpha = if (luma.isDark) 0.22f else 0.15f)
                                    else luma.subtleFill
                                )
                                .border(
                                    width = if (active) 0.9.dp else 0.5.dp,
                                    color = if (active) luma.champagne.copy(alpha = 0.55f) else luma.glassBorderSubtle,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onChangeContextScope(scope) }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = scope.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) luma.champagne else luma.textSecondary,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }

                // High-Contrast Dynamic Data-Scope Declaration (crisp legibility in both Light & Dark themes)
                AnimatedContent(
                    targetState = aiState.advisorContextScope,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "advisor_scope_desc"
                ) { scope ->
                    val isPrivacy = scope == AdvisorContextScope.MINIMAL
                    val accent = if (isPrivacy) luma.incomeGreen else luma.champagne
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                accent.copy(alpha = if (luma.isDark) 0.16f else 0.09f)
                            )
                            .border(
                                width = 0.65.dp,
                                color = accent.copy(alpha = if (luma.isDark) 0.30f else 0.22f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Text(
                            text = scope.detailDescription,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isPrivacy) luma.incomeGreen else luma.textPrimary,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 16.sp
                        )
                    }
                }
                    if (aiState.messages.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { controlsExpanded = false }
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "收起配置以扩大阅读区",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "收起配置",
                                tint = luma.champagne,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // High-density 120Hz Chat Stream Viewport (zero offscreen GPU DstIn stalls on long chats)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .clip(RoundedCornerShape(20.dp))
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("advisor_chat_list"),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            if (aiState.messages.isEmpty()) {
                item(key = "advisor_welcome_bento") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "快捷财务工具",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textSecondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (localMode) "⚡ 点击即秒出离线表格" else "支持 Markdown 表格 · 多轮记忆",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (localMode) luma.incomeGreen else luma.textTertiary
                            )
                        }

                        // 2x2 Airy Bento Glass Grid (visually balanced, breathable, 1-tap efficient)
                        bentoTools.chunked(2).forEachIndexed { rowIdx, rowTools ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowTools.forEachIndexed { colIdx, tool ->
                                    val accent = when (tool.accentKind) {
                                        1 -> luma.incomeGreen
                                        2 -> luma.warningAmber
                                        3 -> luma.expenseCoral
                                        else -> luma.champagne
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .lumaElasticEntrance(index = rowIdx * 2 + colIdx)
                                            .lumaTactilePress(onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                if (tool.isPurchaseCheck) {
                                                    purchaseDialogOpen = true
                                                } else if (tool.prompt != null) {
                                                    onSendPrompt(tool.prompt)
                                                }
                                            })
                                            .lumaLiquidGlass(
                                                shape = RoundedCornerShape(20.dp),
                                                elevation = 2.dp,
                                                tintAlpha = if (luma.isDark) 0.50f else 0.78f,
                                                borderWidth = 0.75.dp
                                            )
                                            .padding(13.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(accent.copy(alpha = if (luma.isDark) 0.18f else 0.13f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = tool.icon,
                                                    contentDescription = null,
                                                    tint = accent,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                            Text(
                                                text = if (tool.isPurchaseCheck) "测算" else "生成",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = accent,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = tool.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = luma.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = tool.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Compact Featured Action Pill for Savings Goal Roadmap + Quick Local Instant Audit
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .lumaTactilePress(onClick = {
                                    onSendPrompt("请结合我当前的储蓄率、净结余和心愿罐目标，用 Markdown 表格制定【存钱达标路线图】，测算保守/平衡/加速三档方案各自的达成周期与每月储蓄额。")
                                })
                                .lumaLiquidGlass(
                                    shape = RoundedCornerShape(18.dp),
                                    elevation = 2.dp,
                                    tintAlpha = if (luma.isDark) 0.48f else 0.76f,
                                    borderWidth = 0.75.dp
                                )
                                .padding(horizontal = 14.dp, vertical = 11.dp),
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
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(luma.champagne.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = LumaIcons.Savings,
                                        contentDescription = null,
                                        tint = luma.champagne,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "心愿存钱达标测算",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = luma.textPrimary
                                    )
                                    Text(
                                        text = "按储蓄率自动生成保守 / 平衡 / 加速路线图",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = "测算 →",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.champagne,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(aiState.messages, key = { _, msg -> msg.id }) { idx, msg ->
                    val isLastAssistant = !msg.isUser && idx == aiState.messages.lastIndex
                    val bubbleBg = if (msg.isUser) {
                        Brush.linearGradient(listOf(luma.fabContainer, luma.fabContainer.copy(alpha = 0.90f)))
                    } else {
                        Brush.verticalGradient(listOf(luma.glassStrong, luma.glassSurface))
                    }
                    val bubbleShape = RoundedCornerShape(
                        topStart = 22.dp,
                        topEnd = 22.dp,
                        bottomStart = if (msg.isUser) 22.dp else 14.dp,
                        bottomEnd = if (msg.isUser) 14.dp else 22.dp
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(
                                fadeInSpec = tween(260),
                                placementSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ),
                        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = if (msg.isUser) 304.dp else 360.dp)
                                .clip(bubbleShape)
                                .background(bubbleBg)
                                .border(
                                    width = 0.75.dp,
                                    color = if (msg.isUser) Color.White.copy(alpha = 0.14f) else luma.glassBorderSubtle,
                                    shape = bubbleShape
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            if (msg.isUser) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = luma.fabContent
                                )
                            } else if (msg.text.isBlank()) {
                                ThinkingPulseRow()
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LumaMarkdownText(
                                        markdown = msg.text,
                                        textColor = luma.textPrimary
                                    )
                                    // Message footer: Engine label + Copy / Regenerate actions
                                    if (!aiState.isAdvisorStreaming || !isLastAssistant) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = msg.engineLabel.ifBlank { "私人财务顾问" },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.textTertiary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                IconButton(
                                                    onClick = {
                                                        clipboard.setText(AnnotatedString(msg.text))
                                                        onCopyMessageToast("已复制回复内容")
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = LumaIcons.ContentCopy,
                                                        contentDescription = "复制回复",
                                                        tint = luma.textSecondary,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                if (isLastAssistant) {
                                                    IconButton(onClick = onRegenerateLast) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Refresh,
                                                            contentDescription = "重新生成",
                                                            tint = luma.champagne,
                                                            modifier = Modifier.size(17.dp)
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

            aiState.advisorError?.let { err ->
                item(key = "advisor_error") {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.expenseCoral,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(luma.expenseCoral.copy(alpha = 0.10f))
                            .border(0.7.dp, luma.expenseCoral.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                    )
                }
            }
        }
        }

        // Compact Follow-up Tool Strip when already chatting — tactile rounded glass pills
        if (aiState.messages.isNotEmpty() && !aiState.isAdvisorStreaming) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    "买前冷静评估" to null,
                    "用表格总结" to "请把刚才的重点分析整理成一张精炼的 Markdown 表格，方便我直接对照执行。",
                    "给3条省钱行动" to "结合刚才的讨论，给我 3 条下周就能落地、量化到具体金额的行动步骤。",
                    "账户资产一览" to "请帮我汇总当前所有账户余额、负债情况和净资产健康度。"
                ).forEach { (label, prompt) ->
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .lumaTactilePress(onClick = {
                                if (prompt == null) purchaseDialogOpen = true else onSendPrompt(prompt)
                            })
                            .lumaLiquidGlass(
                                shape = RoundedCornerShape(16.dp),
                                elevation = 2.dp,
                                tintAlpha = if (luma.isDark) 0.56f else 0.84f,
                                borderWidth = 0.7.dp
                            )
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Liquid Glass Input Bar — dynamically collapses bottom padding to 8.dp when IME opens (zero gap!)
        val canSend = inputText.isNotBlank() && !aiState.isAdvisorStreaming
        val actionBg by animateColorAsState(
            targetValue = when {
                aiState.isAdvisorStreaming -> luma.expenseCoral
                canSend -> if (localMode) luma.incomeGreen else luma.fabContainer
                else -> luma.subtleFill
            },
            animationSpec = tween(220),
            label = "advisor_action_bg"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = inputBarBottomPad)
                .lumaLiquidGlass(
                    shape = RoundedCornerShape(28.dp),
                    elevation = 10.dp,
                    tintAlpha = if (luma.isDark) 0.72f else 0.88f,
                    borderWidth = 0.85.dp
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        text = when {
                            localMode -> "⚡ 本地规则速算：问餐饮、买前评估、漏财或预算…"
                            memoryRounds > 0 -> "继续追问，顾问记得前文…"
                            else -> "问问顾问：收支对照表、预算或买前评估…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = luma.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("advisor_prompt_input")
            )
            Box(
                modifier = Modifier
                    .testTag("advisor_send_button")
                    .size(48.dp)
                    .lumaTactilePress(
                        enabled = canSend || aiState.isAdvisorStreaming,
                        onClick = {
                            if (aiState.isAdvisorStreaming) {
                                onStopStreaming()
                            } else if (canSend) {
                                onSendPrompt(inputText)
                                inputText = ""
                            }
                        }
                    )
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(actionBg)
                    .border(
                        width = if (canSend || aiState.isAdvisorStreaming) 0.8.dp else 0.dp,
                        color = if (canSend || aiState.isAdvisorStreaming) Color.White.copy(alpha = 0.25f) else Color.Transparent,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (aiState.isAdvisorStreaming) LumaIcons.Close else Icons.AutoMirrored.Rounded.Send,
                    contentDescription = if (aiState.isAdvisorStreaming) "停止生成" else "发送问题",
                    tint = if (aiState.isAdvisorStreaming || (localMode && canSend)) Color.White
                    else if (canSend) luma.fabContent else luma.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (modelPickerOpen) {
        ModelRoutePickerDialog(
            title = "切换私人财务顾问场景路由",
            eyebrow = "ADVISOR ENGINE",
            prefs = state.prefs,
            selectedRouteId = advisorRouteId,
            scenario = AiScenario.ADVISOR,
            cloudOnly = false,
            onSelectRoute = { routeId ->
                onPinCloudModel(null)
                onSelectAdvisorRoute(routeId)
                modelPickerOpen = false
            },
            onDismiss = { modelPickerOpen = false }
        )
    }

    if (pinCloudModelPickerOpen) {
        ModelRoutePickerDialog(
            title = "固定单个云端模型（稳定上下文）",
            eyebrow = "LOCK SINGLE CLOUD MODEL",
            prefs = state.prefs,
            selectedRouteId = pinnedRouteId,
            scenario = AiScenario.ADVISOR,
            cloudOnly = true,
            includeBuiltInGeminiWhenCloudOnly = true,
            onSelectRoute = { routeId ->
                onPinCloudModel(routeId)
                pinCloudModelPickerOpen = false
            },
            onDismiss = { pinCloudModelPickerOpen = false }
        )
    }

    if (sessionSheetOpen) {
        AdvisorSessionManagerSheet(
            sessions = aiState.advisorSessions,
            activeSessionId = aiState.activeAdvisorSessionId,
            onSelectSession = onSelectSession,
            onStartNewSession = onStartNewSession,
            onRenameSession = onRenameSession,
            onTogglePinSession = onTogglePinSession,
            onDeleteSession = onDeleteSession,
            onClearAllSessions = onClearAllSessions,
            onDismiss = { sessionSheetOpen = false }
        )
    }

    if (purchaseDialogOpen) {
        PurchaseSanityCheckDialog(
            monthlyBalance = state.monthlyBalance,
            dailyAllowance = state.dailyAllowance?.dailyAllowance,
            privacyMask = state.prefs.privacyMask,
            onSubmitPrompt = onSendPrompt,
            onDismiss = { purchaseDialogOpen = false }
        )
    }
}

/**
 * Cleanly aligned 48dp touch-target circular glass header action button.
 * The count badge is rendered OUTSIDE the circular glass button and WITHOUT Material IconButton's
 * internal 40dp CircleShape clip, elevated with explicit zIndex(10f) so zero pixels are ever cut off.
 */
@Composable
private fun AdvisorHeaderCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    testTag: String,
    badgeCount: Int = 0,
    onClick: () -> Unit
) {
    val luma = LocalLumaColors.current
    Box(
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
            .lumaTactilePress(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .lumaLiquidGlass(
                    shape = CircleShape,
                    elevation = 2.dp,
                    tintAlpha = if (luma.isDark) 0.56f else 0.86f,
                    borderWidth = 0.8.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        if (badgeCount > 0) {
            val badgeText = if (badgeCount > 99) "99+" else badgeCount.toString()
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .zIndex(10f)
                    .offset(x = (-1).dp, y = 2.dp)
                    .clip(CircleShape)
                    .background(luma.champagne)
                    .border(
                        width = 1.6.dp,
                        color = if (luma.isDark) Color(0xFF161B26) else Color.White,
                        shape = CircleShape
                    )
                    .padding(horizontal = if (badgeText.length > 1) 4.dp else 0.dp)
                    .size(width = if (badgeText.length > 1) 22.dp else 18.dp, height = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 10.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = luma.fabContent,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ThinkingPulseRow() {
    val luma = LocalLumaColors.current
    val transition = rememberInfiniteTransition(label = "thinking_pulse")
    val dot1 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 0), RepeatMode.Reverse),
        label = "dot1"
    )
    val dot2 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 160), RepeatMode.Reverse),
        label = "dot2"
    )
    val dot3 by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 320), RepeatMode.Reverse),
        label = "dot3"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(dot1, dot2, dot3).forEach { factor ->
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .graphicsLayer {
                            alpha = factor
                            val s = 0.8f + 0.35f * factor
                            scaleX = s
                            scaleY = s
                        }
                        .clip(CircleShape)
                        .background(luma.champagne)
                )
            }
        }
        Text("正在结合账本数据深度分析…", style = MaterialTheme.typography.bodyMedium, color = luma.champagne)
    }
}
