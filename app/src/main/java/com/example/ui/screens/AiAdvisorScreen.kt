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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import com.example.ai.AiScenario
import com.example.ui.components.LumaAuroraHeroCard
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaScreenHeader
import com.example.ui.components.ModelRoutePickerDialog
import com.example.ui.components.lumaFrostedGlass
import com.example.ui.components.lumaLiquidGlass
import com.example.ui.components.lumaTactilePress
import com.example.ui.components.resolveRouteDisplayInfo
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.AiUiState
import com.example.viewmodel.FinanceDashboardState

@Composable
fun AiAdvisorScreen(
    state: FinanceDashboardState,
    aiState: AiUiState,
    onSendPrompt: (String) -> Unit,
    onClearChat: () -> Unit,
    onOpenApiHub: () -> Unit,
    onOpenBatchOrganizer: () -> Unit,
    onSelectAdvisorRoute: (String) -> Unit = {}
) {
    val luma = LocalLumaColors.current
    var inputText by remember { mutableStateOf("") }
    var modelPickerOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val advisorRouteId = state.prefs.routing.profileIdFor(AiScenario.ADVISOR)
    val routeDisplay = remember(advisorRouteId, state.prefs) {
        resolveRouteDisplayInfo(advisorRouteId, state.prefs)
    }

    LaunchedEffect(aiState.messages.size) {
        if (aiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(aiState.messages.lastIndex + 2)
        }
    }

    val topCategoryName = remember(state.cycleTransactions) {
        state.cycleTransactions
            .filter { it.type == "EXPENSE" }
            .groupBy { it.categoryId }
            .maxByOrNull { (_, list) -> list.sumOf { it.netExpenseCny } }
            ?.key
            ?.let { com.example.data.FinanceCatalog.findCategory(it).name }
    }

    val quickPrompts = remember(topCategoryName) {
        buildList {
            if (!topCategoryName.isNullOrBlank()) {
                add("复盘「$topCategoryName」花销" to "请结合我本周期的真实流水，深入剖析「$topCategoryName」分类支出偏高的具体原因与高频消费规律，给出可执行的降本建议。")
            }
            add("本月深度财务复盘" to "请结合我本月的真实账本数据，做一次深度消费归因复盘，指出最值得优化的 3 项支出。")
            add("每日可花与结余诊断" to "帮我评估当前周期的收支结余和每日可花预算是否健康，是否存在月底超支风险，并排查高频小额隐形消费。")
            add("下月预算与存钱规划" to "结合我的收入、分类支出和心愿储蓄罐，帮我规划下个月的分类预算与攒钱节奏。")
        }
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeBottomPadding = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val effectiveBottomPadding = if (imeBottomPadding > navBottomPadding + 12.dp) {
        imeBottomPadding + 8.dp
    } else {
        navBottomPadding + 98.dp
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(bottom = effectiveBottomPadding)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LumaScreenHeader(
                    eyebrow = "PRIVATE ADVISOR · ${routeDisplay.fullLabel}",
                    title = "私人财务顾问",
                    trailing = {
                        if (aiState.messages.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .lumaTactilePress(onClick = onClearChat)
                                    .lumaFrostedGlass(shape = CircleShape, elevation = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(LumaIcons.DeleteSweep, contentDescription = "清空对话", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                )
            }

            // Architectural Matte Obsidian Private Financial Advisor Card
            item {
                LumaAuroraHeroCard(accentPrimary = luma.champagne) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .testTag("advisor_route_pill")
                                .lumaTactilePress(pressedScale = 0.96f, onClick = { modelPickerOpen = true })
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.11f))
                                .border(0.7.dp, Color(0x55D4B98C), RoundedCornerShape(14.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(LumaIcons.Tune, contentDescription = null, tint = Color(0xFFD4B98C), modifier = Modifier.size(14.dp))
                            Text(
                                text = "引擎：${routeDisplay.fullLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFF4F2EC),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 220.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "快速切换顾问模型",
                                tint = Color(0xFFD4B98C),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Text(
                            text = "配置",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFD4B98C),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable { onOpenApiHub() }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "私人财务分析顾问",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color(0xFFF6F5F1),
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "实时读取「${state.selectedLedger?.name ?: "日常账本"}」${state.activeCycle.displayTitle} 现金流、预算与净资产快照",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.68f)
                    )
                }
            }

            // Quick Analysis & Batch Organizer Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(quickPrompts) { (label, prompt) ->
                        Box(
                            modifier = Modifier
                                .lumaTactilePress(
                                    enabled = !aiState.isAdvisorStreaming,
                                    onClick = { onSendPrompt(prompt) }
                                )
                                .lumaLiquidGlass(shape = RoundedCornerShape(15.dp), elevation = 2.dp)
                                .padding(horizontal = 13.dp, vertical = 9.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(LumaIcons.Insights, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(15.dp))
                                Text(label, style = MaterialTheme.typography.labelLarge, color = luma.textPrimary, maxLines = 1)
                            }
                        }
                    }
                    item {
                        Box(
                            modifier = Modifier
                                .lumaTactilePress(onClick = onOpenBatchOrganizer)
                                .clip(RoundedCornerShape(15.dp))
                                .background(luma.champagne.copy(alpha = 0.12f))
                                .border(0.65.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(15.dp))
                                .padding(horizontal = 13.dp, vertical = 9.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(LumaIcons.FormatListBulleted, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(15.dp))
                                Text("一段话批量整理账单", style = MaterialTheme.typography.labelLarge, color = luma.champagne, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Chat Messages
            if (aiState.messages.isEmpty()) {
                item {
                    LumaGlassCard {
                        Text("随时向私人顾问发问", style = MaterialTheme.typography.titleMedium, color = luma.textPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "· 「分析一下我这个月哪一类花超了，怎么调整下月预算？」\n· 「按我目前的结余速度，多久能存够京都旅行心愿罐？」\n· 「给我制定一份克制且可持续的 30 天现金流优化方案」",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textSecondary
                        )
                    }
                }
            } else {
                items(aiState.messages, key = { it.id }) { msg ->
                    if (msg.isUser) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 304.dp)
                                    .clip(RoundedCornerShape(18.dp, 18.dp, 5.dp, 18.dp))
                                    .background(luma.fabContainer)
                                    .padding(horizontal = 15.dp, vertical = 11.dp)
                            ) {
                                Text(msg.text, style = MaterialTheme.typography.bodyLarge, color = luma.fabContent)
                            }
                        }
                    } else {
                        LumaGlassCard(
                            cornerRadius = 20.dp,
                            contentPadding = 16.dp
                        ) {
                            if (msg.engineLabel.isNotBlank()) {
                                Text(
                                    text = msg.engineLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.champagne,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            if (msg.text.isBlank() && aiState.isAdvisorStreaming) {
                                ThinkingPulseRow()
                            } else {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = luma.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            aiState.advisorError?.let { err ->
                item {
                    LumaGlassCard(
                        modifier = Modifier.border(0.8.dp, luma.expenseCoral.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
                        contentPadding = 16.dp
                    ) {
                        Text("分析请求失败：$err", style = MaterialTheme.typography.bodyMedium, color = luma.expenseCoral)
                        Spacer(Modifier.height(10.dp))
                        LumaFrostedButton(
                            text = "前往 AI 引擎中心 · 切换国内直连或离线模型",
                            icon = LumaIcons.Tune,
                            onClick = onOpenApiHub,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("advisor_error_open_hub_button")
                        )
                    }
                }
            }
        }

        // Bottom Architectural Input Bar
        val canSend = inputText.isNotBlank() && !aiState.isAdvisorStreaming
        val sendBg by animateColorAsState(
            targetValue = if (canSend) luma.fabContainer else luma.hairline,
            animationSpec = tween(200),
            label = "advisor_send_bg"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .lumaFrostedGlass(
                    shape = RoundedCornerShape(28.dp),
                    elevation = 10.dp,
                    tintAlpha = if (luma.isDark) 0.84f else 0.88f,
                    elevated = true
                )
                .padding(start = 6.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        text = "输入财务问题，例如消费归因或预算建议…",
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
                    .size(44.dp)
                    .lumaTactilePress(
                        enabled = canSend,
                        onClick = {
                            onSendPrompt(inputText)
                            inputText = ""
                        }
                    )
                    .clip(CircleShape)
                    .background(sendBg)
                    .border(
                        width = if (canSend) 0.8.dp else 0.dp,
                        color = if (canSend) Color.White.copy(alpha = 0.25f) else Color.Transparent,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "发送问题",
                    tint = if (canSend) luma.fabContent else luma.textTertiary,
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
        Text("正在梳理账单结构并生成洞察…", style = MaterialTheme.typography.bodyMedium, color = luma.champagne)
    }
}
