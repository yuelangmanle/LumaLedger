package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ai.CustomLocalRule
import com.example.ai.DraftMatchOrigin
import com.example.ai.LearnedCorrectionRule
import com.example.ai.LocalRuleEngine
import com.example.ai.RuleMatchMode
import com.example.ai.RuleTraceReport
import com.example.data.FinanceCatalog
import com.example.ui.components.LumaAmbientBackdrop
import com.example.ui.components.LumaEdgeToEdgeDialogWindowEffect
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaGlassCard
import com.example.ui.components.LumaGlassDialog
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaModalHeader
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.LumaSegmentedControl
import com.example.ui.components.LumaTextField
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState
import java.util.Locale
import java.util.UUID

/**
 * Visual Rule Studio & Live Sandbox ("本地规则工坊与自学习记忆").
 * Allows power users to author deterministic O(L) Aho-Corasick rules, promote self-learned
 * corrections into permanent rules, share JSON Rule Packs, and trace rule matching in 0ms.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleStudioDialog(
    state: FinanceDashboardState,
    onDismiss: () -> Unit,
    onPreviewRules: (String) -> RuleTraceReport,
    onSaveCustomRule: (CustomLocalRule) -> Unit,
    onToggleCustomRule: (String, Boolean) -> Unit,
    onDeleteCustomRule: (String) -> Unit,
    onPromoteLearnedRule: (LearnedCorrectionRule) -> Unit,
    onDeleteLearnedRule: (String) -> Unit,
    onClearAllLearnedRules: () -> Unit,
    onExportCustomRulesJson: () -> String,
    onImportCustomRulesJson: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    val context = LocalContext.current

    var activeTabIdx by remember { mutableIntStateOf(0) } // 0=我的规则, 1=自学习记忆, 2=实时沙盒
    var editingRule by remember { mutableStateOf<CustomLocalRule?>(null) }
    var showRuleEditor by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var exportCopiedNotice by remember { mutableStateOf(false) }
    var sandboxInput by remember { mutableStateOf("昨天中午吃黄焖鸡18块，爸爸转了200块") }

    val sortedRules = remember(state.prefs.customRules) {
        state.prefs.customRules.sortedByDescending { it.priority }
    }
    val enabledCount = remember(sortedRules) { sortedRules.count { it.enabled } }
    val totalHits = remember(sortedRules) { sortedRules.sumOf { it.hitCount } }

    val sandboxReport = remember(sandboxInput, state.prefs.customRules, state.prefs.learnedRules) {
        if (sandboxInput.isBlank()) null else onPreviewRules(sandboxInput)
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
                LumaModalHeader(
                    eyebrow = "LOCAL RULE ENGINE · O(L) AHO-CORASICK",
                    title = "本地规则工坊",
                    subtitle = "零延迟关键词规则 · 自学习记忆 · 实时沙盒追踪",
                    onDismiss = onDismiss,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )

                LumaSegmentedControl(
                    items = listOf(
                        "我的规则 (${sortedRules.size})",
                        "自学习 (${state.prefs.learnedRules.size})",
                        "实时沙盒"
                    ),
                    selectedIndex = activeTabIdx,
                    onSelect = { activeTabIdx = it },
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag("rule_studio_tab_control")
                )

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (activeTabIdx) {
                        // ==============================================================
                        // TAB 0: CUSTOM RULES MANAGER + JSON PACK IMPORT/EXPORT
                        // ==============================================================
                        0 -> {
                            item(key = "rules_summary_bar") {
                                LumaGlassCard(contentPadding = 14.dp) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "已启用 $enabledCount / ${sortedRules.size} 条本地规则",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "自动机单次扫描优先于 AI 触发 · 累计命中 $totalHits 次",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(luma.incomeGreen.copy(alpha = 0.14f))
                                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "0ms 直出",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.incomeGreen,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LumaPrimaryButton(
                                            text = "新建规则",
                                            icon = Icons.Rounded.Add,
                                            onClick = {
                                                editingRule = null
                                                showRuleEditor = true
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("add_custom_rule_button")
                                        )
                                        LumaFrostedButton(
                                            text = if (exportCopiedNotice) "已复制 JSON" else "导出规则包",
                                            onClick = {
                                                val json = onExportCustomRulesJson()
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("LumaLedgerRulePack", json))
                                                exportCopiedNotice = true
                                            },
                                            modifier = Modifier.testTag("export_rules_button")
                                        )
                                        LumaFrostedButton(
                                            text = "导入",
                                            onClick = { showImportDialog = true },
                                            modifier = Modifier.testTag("import_rules_button")
                                        )
                                    }
                                }
                            }

                            if (sortedRules.isEmpty()) {
                                item(key = "empty_custom_rules") {
                                    LumaGlassCard(contentPadding = 18.dp) {
                                        Text(
                                            text = "还没有自定义规则",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = luma.textPrimary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "可为常买商户、家人转账、公司报销或固定划转创建专属关键词规则，记账与通知捕获得到 100% 确定性命中。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                }
                            } else {
                                items(sortedRules, key = { "rule_${it.id}" }) { rule ->
                                    CustomRuleCard(
                                        rule = rule,
                                        onToggle = { enabled -> onToggleCustomRule(rule.id, enabled) },
                                        onEdit = {
                                            editingRule = rule
                                            showRuleEditor = true
                                        },
                                        onDelete = { onDeleteCustomRule(rule.id) }
                                    )
                                }
                            }
                        }

                        // ==============================================================
                        // TAB 1: SELF-LEARNING MEMORY + PROMOTE TO PERMANENT RULE
                        // ==============================================================
                        1 -> {
                            item(key = "learned_memory_header") {
                                LumaGlassCard(contentPadding = 14.dp) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "个人自学习纠错记忆",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "每次你在记账草稿中修改「收支方向」「分类」或「#标签」，系统都会自动记住。点「转正」可升级为可编辑的固定规则。",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.textSecondary
                                            )
                                        }
                                    }
                                    if (state.prefs.learnedRules.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        LumaFrostedButton(
                                            text = "清空全部自学习记忆 (${state.prefs.learnedRules.size})",
                                            onClick = onClearAllLearnedRules,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            if (state.prefs.learnedRules.isEmpty()) {
                                item(key = "empty_learned_rules") {
                                    LumaGlassCard(contentPadding = 18.dp) {
                                        Text(
                                            text = "暂无自学习记录",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = luma.textPrimary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "用一句话或小票记账时，若发现分类或收支方向不合习惯，直接点草稿上的标签纠错，下一次就会越用越准。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = luma.textSecondary
                                        )
                                    }
                                }
                            } else {
                                items(state.prefs.learnedRules, key = { "learned_${it.pattern}" }) { mem ->
                                    val cat = FinanceCatalog.findCategory(mem.preferredCategoryId)
                                    LumaGlassCard(contentPadding = 14.dp) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "「${mem.pattern}」",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = luma.textPrimary,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    val isInc = mem.preferredType == "INCOME"
                                                    Text(
                                                        text = if (isInc) "收入" else "支出",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (isInc) luma.incomeGreen else luma.expenseCoral,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background((if (isInc) luma.incomeGreen else luma.expenseCoral).copy(alpha = 0.14f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                    Text(
                                                        text = cat.name,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = cat.color,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(cat.color.copy(alpha = 0.12f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = buildString {
                                                        append("纠错记忆 ${mem.hitCount} 次")
                                                        if (mem.preferredTags.isNotEmpty()) {
                                                            append(" · ")
                                                            append(mem.preferredTags.joinToString(" ") { "#$it" })
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = luma.textSecondary
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(luma.champagne.copy(alpha = 0.16f))
                                                        .border(0.7.dp, luma.champagne.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                                        .clickable {
                                                            onPromoteLearnedRule(mem)
                                                            activeTabIdx = 0
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                                ) {
                                                    Text(
                                                        text = "转正规则",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = luma.champagne,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                IconButton(onClick = { onDeleteLearnedRule(mem.pattern) }) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Delete,
                                                        contentDescription = "删除自学习记忆",
                                                        tint = luma.textTertiary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // ==============================================================
                        // TAB 2: LIVE RULE SANDBOX & EXECUTION TRACER
                        // ==============================================================
                        2 -> {
                            item(key = "sandbox_input_card") {
                                LumaGlassCard(contentPadding = 14.dp) {
                                    Text(
                                        text = "实时规则测试沙盒",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = luma.textPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "边输入边透视命中规则、相对日期回填、数量词剔除、内部转账与 AA 计算过程。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = luma.textSecondary
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    LumaTextField(
                                        value = sandboxInput,
                                        onValueChange = { sandboxInput = it },
                                        label = "测试语句",
                                        placeholder = "输入任意记账句子或段落…",
                                        singleLine = false,
                                        minLines = 2,
                                        modifier = Modifier.testTag("rule_sandbox_input")
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    val quickSamples = listOf(
                                        "爸爸转了200块",
                                        "昨天中午吃黄焖鸡18块",
                                        "储蓄卡还信用卡2000",
                                        "3人吃火锅AA我付了180",
                                        "买了3瓶水花了9块"
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        quickSamples.forEach { sample ->
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(luma.glassSurface)
                                                    .border(0.7.dp, luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                                                    .clickable { sandboxInput = sample }
                                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = sample,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = luma.textPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            sandboxReport?.let { report ->
                                item(key = "sandbox_verdict") {
                                    LumaGlassCard(contentPadding = 14.dp) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = if (report.shouldBypassAi) "⚡ 规则高置信直出" else "✨ 复杂语句 · 转 AI 升维",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = if (report.shouldBypassAi) luma.incomeGreen else luma.champagne,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            Text(
                                                text = "耗时 ${report.elapsedLabel} · 置信 ${(report.averageConfidence * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                color = luma.textSecondary
                                            )
                                        }
                                        if (report.drafts.isEmpty()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = "未提取到有效金额（如仅含数量词“3瓶水”已被自动过滤防误判）。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = luma.warningAmber
                                            )
                                        }
                                    }
                                }

                                items(report.clauseTraces.indices.toList(), key = { "trace_$it" }) { idx ->
                                    val trace = report.clauseTraces[idx]
                                    LumaGlassCard(contentPadding = 13.dp) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "分句 ${idx + 1}：${trace.rawClause}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = luma.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            val layerLabel = when (trace.matchedLayer) {
                                                DraftMatchOrigin.CUSTOM_RULE -> "自定义规则"
                                                DraftMatchOrigin.LEARNED_MEMORY -> "自学习"
                                                DraftMatchOrigin.BUILTIN_RULE -> "内置规则"
                                                DraftMatchOrigin.AI_MODEL -> "AI 模型"
                                            }
                                            val layerColor = when (trace.matchedLayer) {
                                                DraftMatchOrigin.CUSTOM_RULE -> luma.champagne
                                                DraftMatchOrigin.LEARNED_MEMORY -> luma.sapphire
                                                DraftMatchOrigin.BUILTIN_RULE -> luma.incomeGreen
                                                DraftMatchOrigin.AI_MODEL -> luma.textSecondary
                                            }
                                            Text(
                                                text = "$layerLabel · ${(trace.confidence * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = layerColor,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(layerColor.copy(alpha = 0.14f))
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = "命中策略：${trace.matchedRuleName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = luma.textSecondary
                                        )
                                        if (trace.dateLabel.isNotBlank()) {
                                            Text(
                                                text = "相对日期回填：${trace.dateLabel}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.sapphire
                                            )
                                        }
                                        if (trace.strippedQuantities.isNotEmpty()) {
                                            Text(
                                                text = "剔除数量词防误判：${trace.strippedQuantities.joinToString("、")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.champagne
                                            )
                                        }
                                        if (trace.transferSummary.isNotBlank()) {
                                            Text(
                                                text = "内部资金划转：${trace.transferSummary}（不计入收支）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.champagne
                                            )
                                        }
                                        if (trace.aaSummary.isNotBlank()) {
                                            Text(
                                                text = "AA 分摊计算：${trace.aaSummary}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = luma.warningAmber
                                            )
                                        }
                                        trace.draft?.let { d ->
                                            Spacer(Modifier.height(6.dp))
                                            val cat = FinanceCatalog.findCategory(d.categoryId)
                                            val typeText = when (d.type) {
                                                "INCOME" -> "收入"
                                                "TRANSFER" -> "划转"
                                                else -> "支出"
                                            }
                                            val sign = when (d.type) {
                                                "INCOME" -> "+"
                                                "TRANSFER" -> "⇄"
                                                else -> "-"
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(luma.hairline.copy(alpha = 0.35f))
                                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = buildString {
                                                        append("[$typeText] ")
                                                        if (d.type == "TRANSFER") {
                                                            append("${d.accountHint.ifBlank { "默认账户" }} → ${d.toAccountHint.ifBlank { "目标账户" }}")
                                                        } else {
                                                            append(cat.name)
                                                            if (d.tags.isNotEmpty()) {
                                                                append(" ")
                                                                append(d.tags.joinToString(" ") { "#$it" })
                                                            }
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = luma.textPrimary,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$sign¥${String.format(Locale.US, "%.2f", d.amount)}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = when (d.type) {
                                                        "INCOME" -> luma.incomeGreen
                                                        "TRANSFER" -> luma.champagne
                                                        else -> luma.expenseCoral
                                                    },
                                                    fontWeight = FontWeight.Bold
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

    if (showRuleEditor) {
        RuleEditorDialog(
            initial = editingRule,
            onDismiss = { showRuleEditor = false },
            onSave = { rule ->
                onSaveCustomRule(rule)
                showRuleEditor = false
            }
        )
    }

    if (showImportDialog) {
        RulePackImportDialog(
            onDismiss = { showImportDialog = false },
            onImport = { rawJson ->
                onImportCustomRulesJson(rawJson)
                showImportDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomRuleCard(
    rule: CustomLocalRule,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val luma = LocalLumaColors.current
    val cat = FinanceCatalog.findCategory(rule.targetCategoryId)
    val typeColor = when (rule.targetType) {
        "INCOME" -> luma.incomeGreen
        "TRANSFER" -> luma.champagne
        else -> luma.expenseCoral
    }
    val typeLabel = when (rule.targetType) {
        "INCOME" -> "收入"
        "TRANSFER" -> "划转"
        else -> "支出"
    }

    LumaGlassCard(contentPadding = 13.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "P${rule.priority}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = luma.champagne,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(luma.champagne.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (rule.enabled) luma.textPrimary else luma.textTertiary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (rule.hitCount > 0) {
                    Text(
                        text = "命中 ${rule.hitCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textTertiary
                    )
                }
            }
            Switch(checked = rule.enabled, onCheckedChange = onToggle)
        }

        Spacer(Modifier.height(6.dp))

        // Match Mode + Keywords + Exclude Keywords
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = rule.matchMode.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = luma.sapphire,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(luma.sapphire.copy(alpha = 0.12f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            rule.keywords.forEach { kw ->
                Text(
                    text = kw,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.textPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(luma.hairline.copy(alpha = 0.45f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            rule.excludeKeywords.forEach { ex ->
                Text(
                    text = "排除:$ex",
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.expenseCoral,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(luma.expenseCoral.copy(alpha = 0.10f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Target outcome + Edit/Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "→ $typeLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = typeColor,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(typeColor.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                if (rule.targetType == "TRANSFER") {
                    Text(
                        text = "${rule.targetAccountHint.ifBlank { "源账户" }} → ${rule.targetToAccountHint.ifBlank { "目标账户" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                } else {
                    Text(
                        text = cat.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = cat.color
                    )
                    if (rule.targetAccountHint.isNotBlank()) {
                        Text("· ${rule.targetAccountHint}", style = MaterialTheme.typography.labelSmall, color = luma.textTertiary)
                    }
                    rule.autoTags.forEach { t ->
                        Text("#$t", style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = "编辑规则", tint = luma.textSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "删除规则", tint = luma.textTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorDialog(
    initial: CustomLocalRule?,
    onDismiss: () -> Unit,
    onSave: (CustomLocalRule) -> Unit
) {
    val luma = LocalLumaColors.current
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var priority by remember(initial) { mutableIntStateOf(initial?.priority ?: 200) }
    var matchMode by remember(initial) { mutableStateOf(initial?.matchMode ?: RuleMatchMode.ANY_KEYWORD) }
    var keywordsText by remember(initial) { mutableStateOf(initial?.keywords?.joinToString("，") ?: "") }
    var excludeText by remember(initial) { mutableStateOf(initial?.excludeKeywords?.joinToString("，") ?: "") }
    var targetTypeIdx by remember(initial) {
        mutableIntStateOf(
            when (initial?.targetType) {
                "INCOME" -> 1
                "TRANSFER" -> 2
                else -> 0
            }
        )
    }
    var targetCategoryId by remember(initial) { mutableStateOf(initial?.targetCategoryId ?: "food") }
    var targetAccountHint by remember(initial) { mutableStateOf(initial?.targetAccountHint ?: "") }
    var targetToAccountHint by remember(initial) { mutableStateOf(initial?.targetToAccountHint ?: "") }
    var autoTagsText by remember(initial) { mutableStateOf(initial?.autoTags?.joinToString("，") ?: "") }

    val parsedKeywords = remember(keywordsText) {
        keywordsText.split(Regex("[,，、\\n]+")).map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val parsedExclude = remember(excludeText) {
        excludeText.split(Regex("[,，、\\n]+")).map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val parsedTags = remember(autoTagsText) {
        autoTagsText.split(Regex("[,，、\\s#]+")).map { it.trim() }.filter { it.isNotBlank() }.distinct().take(5)
    }
    val regexUnsafe = matchMode == RuleMatchMode.REGEX &&
        parsedKeywords.isNotEmpty() &&
        !LocalRuleEngine.isSafeCustomRegex(parsedKeywords.first())

    LumaGlassDialog(
        title = if (initial == null) "新建本地规则" else "编辑本地规则",
        eyebrow = "RULE EDITOR",
        subtitle = "优先级越高越先命中，自动编译为 O(L) 自动机",
        onDismiss = onDismiss
    ) {
        LumaTextField(
            value = name,
            onValueChange = { if (it.length <= 28) name = it },
            label = "规则名称",
            placeholder = "如：家人转钱入账 / 公司班车 / 还信用卡",
            modifier = Modifier.testTag("rule_name_input")
        )
        Spacer(Modifier.height(8.dp))

        // Priority selector
        Text("优先级", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(100 to "普通 100", 300 to "高 300", 900 to "置顶 900").forEach { (p, lbl) ->
                val active = priority == p
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) luma.champagne else luma.glassSurface)
                        .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                        .clickable { priority = p }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(lbl, style = MaterialTheme.typography.labelSmall, color = if (active) Color.White else luma.textPrimary)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Match Mode
        Text("匹配方式", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            RuleMatchMode.entries.forEach { mode ->
                val active = matchMode == mode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) luma.sapphire else luma.glassSurface)
                        .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                        .clickable { matchMode = mode }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(mode.displayName, style = MaterialTheme.typography.labelSmall, color = if (active) Color.White else luma.textPrimary)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        LumaTextField(
            value = keywordsText,
            onValueChange = { keywordsText = it },
            label = if (matchMode == RuleMatchMode.REGEX) "安全正则表达式（限 96 字以内）" else "触发关键词（逗号或顿号分隔）",
            placeholder = if (matchMode == RuleMatchMode.REGEX) "如：爸爸.*转\\d+" else "如：黄焖鸡，沙县，兰拉",
            modifier = Modifier.testTag("rule_keywords_input")
        )
        if (regexUnsafe) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "该正则包含不安全嵌套量词或语法错误，已拦截以防 ReDoS 卡顿。",
                style = MaterialTheme.typography.labelSmall,
                color = luma.expenseCoral
            )
        }
        Spacer(Modifier.height(8.dp))

        LumaTextField(
            value = excludeText,
            onValueChange = { excludeText = it },
            label = "排除词（可选，出现则不触发）",
            placeholder = "如：转给，给爸爸，请客"
        )
        Spacer(Modifier.height(10.dp))

        LumaSegmentedControl(
            items = listOf("记为支出", "记为收入", "内部划转"),
            selectedIndex = targetTypeIdx,
            onSelect = { idx ->
                targetTypeIdx = idx
                if (idx == 1 && FinanceCatalog.incomeCategories.none { it.id == targetCategoryId }) {
                    targetCategoryId = "allowance"
                } else if (idx == 0 && FinanceCatalog.expenseCategories.none { it.id == targetCategoryId }) {
                    targetCategoryId = "food"
                }
            }
        )
        Spacer(Modifier.height(8.dp))

        if (targetTypeIdx != 2) {
            Text("命中分类", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
            Spacer(Modifier.height(4.dp))
            val cats = if (targetTypeIdx == 1) FinanceCatalog.incomeCategories else FinanceCatalog.expenseCategories
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(cats, key = { "ed_cat_${it.id}" }) { cat ->
                    val active = cat.id == targetCategoryId
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) cat.color else luma.glassSurface)
                            .border(0.7.dp, if (active) Color.Transparent else luma.glassBorderSubtle, RoundedCornerShape(10.dp))
                            .clickable { targetCategoryId = cat.id }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(cat.name, style = MaterialTheme.typography.labelSmall, color = if (active) Color.White else luma.textPrimary)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            LumaTextField(
                value = autoTagsText,
                onValueChange = { autoTagsText = it },
                label = "自动附加标签（可选，逗号分隔）",
                placeholder = "如：吃饭，午餐，报销"
            )
            Spacer(Modifier.height(8.dp))
            LumaTextField(
                value = targetAccountHint,
                onValueChange = { targetAccountHint = it },
                label = "默认账户关键词（可选）",
                placeholder = "如：微信 / 支付宝 / 储蓄卡"
            )
        } else {
            LumaTextField(
                value = targetAccountHint,
                onValueChange = { targetAccountHint = it },
                label = "转出账户关键词",
                placeholder = "如：储蓄卡 / 微信"
            )
            Spacer(Modifier.height(8.dp))
            LumaTextField(
                value = targetToAccountHint,
                onValueChange = { targetToAccountHint = it },
                label = "转入账户关键词",
                placeholder = "如：信用卡 / 招行"
            )
        }

        Spacer(Modifier.height(14.dp))
        LumaPrimaryButton(
            text = "保存并即时生效",
            icon = Icons.Rounded.Check,
            enabled = name.trim().isNotEmpty() && parsedKeywords.isNotEmpty() && !regexUnsafe,
            onClick = {
                val targetType = when (targetTypeIdx) {
                    1 -> "INCOME"
                    2 -> "TRANSFER"
                    else -> "EXPENSE"
                }
                onSave(
                    CustomLocalRule(
                        id = initial?.id ?: UUID.randomUUID().toString().take(10),
                        name = name.trim(),
                        priority = priority,
                        enabled = initial?.enabled ?: true,
                        matchMode = matchMode,
                        keywords = parsedKeywords,
                        excludeKeywords = parsedExclude,
                        targetType = targetType,
                        targetCategoryId = if (targetType == "TRANSFER") "transfer" else targetCategoryId,
                        targetAccountHint = targetAccountHint.trim(),
                        targetToAccountHint = if (targetType == "TRANSFER") targetToAccountHint.trim() else "",
                        autoTags = if (targetType == "TRANSFER") emptyList() else parsedTags,
                        hitCount = initial?.hitCount ?: 0,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_custom_rule_button")
        )
    }
}

@Composable
private fun RulePackImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    val luma = LocalLumaColors.current
    var rawJson by remember { mutableStateOf("") }
    val previewCount = remember(rawJson) {
        if (rawJson.isBlank()) 0 else LocalRuleEngine.deserializeCustomRules(rawJson).size
    }

    LumaGlassDialog(
        title = "导入本地规则包 (JSON)",
        eyebrow = "RULE PACK IMPORT",
        subtitle = "粘贴好友或备份导出的规则 JSON，将自动合并进现有规则库",
        onDismiss = onDismiss
    ) {
        LumaTextField(
            value = rawJson,
            onValueChange = { rawJson = it },
            label = "规则包 JSON 内容",
            placeholder = "{\"schemaVersion\": 1, \"rules\": [...]}",
            singleLine = false,
            minLines = 5,
            modifier = Modifier.testTag("import_rules_json_input")
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (rawJson.isBlank()) {
                "支持标准 LumaLedgerRulePack JSON 格式，自动拦截不安全正则。"
            } else if (previewCount > 0) {
                "已识别 $previewCount 条有效规则，点击下方按钮合并导入。"
            } else {
                "未解析到有效规则，请检查 JSON 格式是否完整。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (previewCount > 0) luma.incomeGreen else luma.textSecondary
        )
        Spacer(Modifier.height(12.dp))
        LumaPrimaryButton(
            text = if (previewCount > 0) "合并导入 $previewCount 条规则" else "导入规则包",
            icon = Icons.Rounded.Check,
            enabled = previewCount > 0,
            onClick = { onImport(rawJson) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("confirm_import_rules_button")
        )
    }
}
