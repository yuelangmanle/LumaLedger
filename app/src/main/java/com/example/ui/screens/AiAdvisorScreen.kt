package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AdvisorContextScope
import com.example.ai.AiScenario
import com.example.data.FinanceCatalog
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaMarkdownText
import com.example.ui.components.ModelRoutePickerDialog
import com.example.ui.components.formatMoney
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.components.resolveRouteDisplayInfo
import com.example.ui.sheets.AdvisorSessionManagerSheet
import com.example.ui.sheets.PurchaseSanityCheckDialog
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale

private data class AdvisorQuickTool(
    val title: String,
    val subtitle: String,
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
    onChangeContextScope: (AdvisorContextScope) -> Unit,
    onCopyMessageToast: (String) -> Unit,
    onOpenApiHub: () -> Unit,
    onOpenBatchOrganizer: () -> Unit,
    onSelectAdvisorRoute: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    val clipboard = LocalClipboardManager.current
    var inputText by remember { mutableStateOf("") }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var sessionSheetOpen by remember { mutableStateOf(false) }
    var purchaseDialogOpen by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val advisorRouteId = state.prefs.routing.profileIdFor(AiScenario.ADVISOR)
    val routeInfo = remember(advisorRouteId, state.prefs) {
        resolveRouteDisplayInfo(advisorRouteId, state.prefs)
    }

    val activeTitle = aiState.activeAdvisorSession?.title ?: "新财务对话"
    val memoryRounds = remember(aiState.messages) { aiState.messages.count { it.isUser } }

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

    val quickTools = remember {
        listOf(
            AdvisorQuickTool(
                title = "收支对照表",
                subtitle = "结构拆解 · 表格呈现",
                prompt = "请根据我的真实账本数据，用 Markdown 表格输出一份【收支结构与优化对照表】，包含 Top 支出分类、金额、占比、健康度评级和可执行削减目标，并附 3 条具体行动建议。"
            ),
            AdvisorQuickTool(
                title = "买前冷静评估",
                subtitle = "值不值得买 · 现金流测算",
                isPurchaseCheck = true
            ),
            AdvisorQuickTool(
                title = "下月预算分配表",
                subtitle = "按习惯定制 · 精准限额",
                prompt = "请结合我近期的消费结构和结余目标，用 Markdown 表格帮我制定一份【下周期分类预算分配方案】（含必须支出/弹性支出/储蓄目标、建议金额、日均限额与执行要点）。"
            ),
            AdvisorQuickTool(
                title = "隐形漏财体检",
                subtitle = "奶茶外卖订阅 · 高频小额",
                prompt = "请重点排查我高频消费标签和中小额支出，帮我找出容易被忽略的“拿铁因子/隐形漏财项”，用 Markdown 表格测算如果优化后每月与每年能多存多少钱。"
            ),
            AdvisorQuickTool(
                title = "存钱达标测算",
                subtitle = "心愿罐进度 · 里程碑计划",
                prompt = "请结合我当前的储蓄率、净结余和心愿罐目标，用 Markdown 表格制定【存钱达标路线图】，测算保守/平衡/加速三档方案各自的达成周期与每月储蓄额。"
            )
        )
    }

    LaunchedEffect(aiState.messages.size, aiState.messages.lastOrNull()?.text?.length) {
        if (aiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(aiState.messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
    ) {
        // Top Header: Title + Session Switcher + New Chat + API Hub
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
                    text = if (aiState.advisorSessions.isEmpty()) "支持表格分析 · 多轮上下文记忆" else "当前：$activeTitle",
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
                IconButton(
                    onClick = onStartNewSession,
                    modifier = Modifier.testTag("advisor_new_session_btn")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .lumaLiquidGlass(
                                shape = CircleShape,
                                elevation = 2.dp,
                                tintAlpha = if (luma.isDark) 0.54f else 0.80f,
                                borderWidth = 0.7.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "新开对话",
                            tint = luma.champagne,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { sessionSheetOpen = true },
                    modifier = Modifier.testTag("advisor_sessions_btn")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .lumaLiquidGlass(
                                shape = CircleShape,
                                elevation = 2.dp,
                                tintAlpha = if (luma.isDark) 0.54f else 0.80f,
                                borderWidth = 0.7.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.FormatListBulleted,
                            contentDescription = "历史会话管理",
                            tint = luma.textPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                        if (aiState.advisorSessions.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(15.dp)
                                    .clip(CircleShape)
                                    .background(luma.champagne),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = aiState.advisorSessions.size.coerceAtMost(99).toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.fabContent,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onOpenApiHub,
                    modifier = Modifier.testTag("advisor_api_hub_btn")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .lumaLiquidGlass(
                                shape = CircleShape,
                                elevation = 2.dp,
                                tintAlpha = if (luma.isDark) 0.54f else 0.80f,
                                borderWidth = 0.7.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.Tune,
                            contentDescription = "AI 引擎中心",
                            tint = luma.textPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        // Compact Engine + Context Scope + Financial Health Strip
        LumaGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            contentPadding = 14.dp
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { modelPickerOpen = true }
                            .padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            luma.champagne.copy(alpha = 0.24f),
                                            luma.champagne.copy(alpha = 0.08f)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = LumaIcons.AutoAwesome,
                                contentDescription = null,
                                tint = luma.champagne,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = routeInfo.modelLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = luma.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${routeInfo.providerTag} · 点此切换模型",
                                style = MaterialTheme.typography.labelSmall,
                                color = luma.champagne,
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

                // Live Financial Health Snapshot + Context Scope Selector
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
            }
        }

        Spacer(Modifier.height(10.dp))

        // Chat Stream or Practical Financial Tool Showcase
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (aiState.messages.isEmpty()) {
                item(key = "advisor_welcome_tools") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "一键财务工具箱 · 支持 Markdown 表格分析",
                            style = MaterialTheme.typography.labelMedium,
                            color = luma.textSecondary,
                            fontWeight = FontWeight.Medium
                        )
                        quickTools.forEach { tool ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lumaTactilePress(onClick = {
                                        if (tool.isPurchaseCheck) {
                                            purchaseDialogOpen = true
                                        } else if (tool.prompt != null) {
                                            onSendPrompt(tool.prompt)
                                        }
                                    })
                                    .lumaLiquidGlass(
                                        shape = RoundedCornerShape(16.dp),
                                        elevation = 2.dp,
                                        tintAlpha = if (luma.isDark) 0.50f else 0.78f,
                                        borderWidth = 0.75.dp
                                    )
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tool.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = luma.textPrimary
                                    )
                                    Text(
                                        text = tool.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary
                                    )
                                }
                                Text(
                                    text = if (tool.isPurchaseCheck) "测算 →" else "生成 →",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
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
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (msg.isUser) 20.dp else 6.dp,
                        bottomEnd = if (msg.isUser) 6.dp else 20.dp
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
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

        // Compact Follow-up Tool Strip when already chatting (easy access to Buy-Decision & Table views)
        if (aiState.messages.isNotEmpty() && !aiState.isAdvisorStreaming) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "买前冷静评估" to null,
                    "用表格总结" to "请把刚才的重点分析整理成一张精炼的 Markdown 表格，方便我直接对照执行。",
                    "给3条省钱行动" to "结合刚才的讨论，给我 3 条下周就能落地、量化到具体金额的行动步骤。"
                ).forEach { (label, prompt) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(luma.subtleFill)
                            .border(0.6.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                            .clickable {
                                if (prompt == null) purchaseDialogOpen = true else onSendPrompt(prompt)
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.champagne,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Liquid Glass Input Bar (Send morphs into Stop button during streaming)
        val canSend = inputText.isNotBlank() && !aiState.isAdvisorStreaming
        val actionBg by animateColorAsState(
            targetValue = when {
                aiState.isAdvisorStreaming -> luma.expenseCoral
                canSend -> luma.fabContainer
                else -> luma.subtleFill
            },
            animationSpec = tween(220),
            label = "advisor_action_bg"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp)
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
                        text = if (memoryRounds > 0) "继续追问，顾问记得前文…" else "问问顾问：收支对照表、预算或买前评估…",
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
                    tint = if (aiState.isAdvisorStreaming) Color.White else if (canSend) luma.fabContent else luma.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    if (modelPickerOpen) {
        ModelRoutePickerDialog(
            title = "切换私人财务顾问模型",
            eyebrow = "ADVISOR ENGINE",
            prefs = state.prefs,
            selectedRouteId = advisorRouteId,
            scenario = AiScenario.ADVISOR,
            cloudOnly = false,
            onSelectRoute = { routeId ->
                onSelectAdvisorRoute(routeId)
                modelPickerOpen = false
            },
            onDismiss = { modelPickerOpen = false }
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
