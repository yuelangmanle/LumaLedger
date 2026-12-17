package com.example.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AdvisorChatSession
import com.example.ui.components.LumaIcons
import com.example.ui.components.formatMoney
import com.example.ui.theme.LocalLumaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvisorSessionManagerSheet(
    sessions: List<AdvisorChatSession>,
    activeSessionId: String,
    onSelectSession: (String) -> Unit,
    onStartNewSession: () -> Unit,
    onRenameSession: (String, String) -> Unit,
    onTogglePinSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onClearAllSessions: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var renamingSession by remember { mutableStateOf<AdvisorChatSession?>(null) }
    var renameText by remember { mutableStateOf("") }
    var confirmClearAll by remember { mutableStateOf(false) }

    val filtered = remember(sessions, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) sessions
        else sessions.filter { s ->
            s.title.contains(q, ignoreCase = true) ||
                s.messages.any { it.text.contains(q, ignoreCase = true) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "历史财务会话",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = luma.textPrimary
                    )
                    Text(
                        text = "共 ${sessions.size} 个本地持久会话 · 支持上下文记忆",
                        style = MaterialTheme.typography.bodySmall,
                        color = luma.textSecondary
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (sessions.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmClearAll = true },
                            modifier = Modifier.testTag("advisor_sheet_clear_all_sessions")
                        ) {
                            Icon(
                                imageVector = LumaIcons.DeleteSweep,
                                contentDescription = null,
                                tint = luma.expenseCoral,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "清空",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.expenseCoral,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onStartNewSession()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = luma.fabContainer,
                            contentColor = luma.fabContent
                        ),
                        modifier = Modifier.testTag("advisor_sheet_new_session")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新对话", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (sessions.size >= 4) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索会话标题或聊天内容…", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (searchQuery.isNotBlank()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空搜索", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = luma.champagne,
                        unfocusedBorderColor = luma.glassBorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (sessions.isEmpty()) "还没有历史对话，开启你的第一次财务诊断吧" else "未找到匹配的会话记录",
                        style = MaterialTheme.typography.bodyMedium,
                        color = luma.textSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { session ->
                        val isActive = session.id == activeSessionId
                        val turnCount = session.messages.count { it.isUser }
                        val preview = session.messages.lastOrNull()?.text
                            ?.replace(Regex("[#*`|>-]+"), " ")
                            ?.replace(Regex("\\s+"), " ")
                            ?.trim()
                            ?.ifBlank { "空白对话" }
                            ?: "空白对话"
                        val timeText = remember(session.updatedAt) {
                            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(session.updatedAt))
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isActive) luma.champagne.copy(alpha = if (luma.isDark) 0.16f else 0.11f)
                                    else luma.subtleFill
                                )
                                .border(
                                    width = if (isActive) 1.dp else 0.65.dp,
                                    color = if (isActive) luma.champagne.copy(alpha = 0.55f) else luma.glassBorderSubtle,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    onSelectSession(session.id)
                                    onDismiss()
                                }
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (session.pinned) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(luma.champagne.copy(alpha = 0.20f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("置顶", style = MaterialTheme.typography.labelSmall, color = luma.champagne)
                                        }
                                    }
                                    Text(
                                        text = session.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                        color = luma.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = luma.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$timeText · ${turnCount}轮问答 · ${session.scope.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary
                                )
                            }

                            IconButton(
                                onClick = { onTogglePinSession(session.id) }
                            ) {
                                Icon(
                                    imageVector = LumaIcons.Star,
                                    contentDescription = if (session.pinned) "取消置顶" else "置顶会话",
                                    tint = if (session.pinned) luma.champagne else luma.textTertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    renamingSession = session
                                    renameText = session.title
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "重命名会话",
                                    tint = luma.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onDeleteSession(session.id) }
                            ) {
                                Icon(
                                    imageVector = LumaIcons.DeleteOutline,
                                    contentDescription = "删除会话",
                                    tint = luma.expenseCoral,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renamingSession?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingSession = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("重命名会话", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(28) },
                    singleLine = true,
                    placeholder = { Text("输入会话标题") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameSession(target.id, renameText)
                        renamingSession = null
                    }
                ) {
                    Text("保存", color = luma.champagne, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingSession = null }) {
                    Text("取消", color = luma.textSecondary)
                }
            }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "清空全部历史会话？",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = luma.textPrimary
                )
            },
            text = {
                Text(
                    text = "将删除当前保存的 ${sessions.size} 条私人财务顾问对话记录并归零右上角数字角标，不会影响任何账单数据。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = luma.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        onClearAllSessions()
                        onDismiss()
                    }
                ) {
                    Text("确认清空", color = luma.expenseCoral, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) {
                    Text("取消", color = luma.textSecondary)
                }
            }
        )
    }
}

/**
 * Practical "买前冷静评估" (Pre-Purchase Sanity Check) dialog:
 * Lets user enter an item + price + urgency and dispatches a structured prompt asking the AI
 * to produce a cashflow impact & buy-decision Markdown table grounded in their live balance.
 */
@Composable
fun PurchaseSanityCheckDialog(
    monthlyBalance: Double,
    dailyAllowance: Double?,
    privacyMask: Boolean,
    onSubmitPrompt: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var itemName by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    var useFreq by remember { mutableStateOf("高频刚需") }

    val freqOptions = listOf("高频刚需", "偶尔提升幸福感", "一时冲动/种草")
    val price = priceText.toDoubleOrNull() ?: 0.0
    val canSubmit = itemName.isNotBlank() && price > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(luma.champagne.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(LumaIcons.AutoAwesome, contentDescription = null, tint = luma.champagne, modifier = Modifier.size(16.dp))
                }
                Column {
                    Text("买前冷静评估", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "当前周期结余 ${formatMoney(monthlyBalance, privacyMask)}" +
                            (dailyAllowance?.let { " · 日均可用 ${formatMoney(it, privacyMask)}" }.orEmpty()),
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = itemName,
                    onValueChange = { itemName = it },
                    label = { Text("想买什么？") },
                    placeholder = { Text("例如：降噪耳机 / 冲锋衣 / 新款平板") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { raw -> priceText = raw.filter { it.isDigit() || it == '.' } },
                    label = { Text("预计金额 (¥)") },
                    placeholder = { Text("例如：899") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("使用频率 / 真实需求度", style = MaterialTheme.typography.labelMedium, color = luma.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    freqOptions.forEach { opt ->
                        val active = useFreq == opt
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) luma.champagne.copy(alpha = 0.18f) else luma.subtleFill)
                                .border(
                                    width = if (active) 1.dp else 0.6.dp,
                                    color = if (active) luma.champagne else luma.glassBorderSubtle,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { useFreq = opt }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = opt,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) luma.champagne else luma.textPrimary,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSubmit,
                onClick = {
                    val prompt = "我想买「${itemName.trim()}」，预计花费 ¥${String.format(Locale.US, "%.2f", price)}，属于「$useFreq」。" +
                        "请结合我真实的本周期收支结余、日均可用预算、账户净资产和心愿罐目标，" +
                        "用 Markdown 表格对比【立即购买 / 延期到下周期 / 平替或二手】三种方案对现金流的影响，并给出明确的购买建议（推荐买 / 冷静72小时 / 建议放弃）。"
                    onSubmitPrompt(prompt)
                    onDismiss()
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = luma.fabContainer,
                    contentColor = luma.fabContent
                )
            ) {
                Text("开始冷静评估", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("再想想", color = luma.textSecondary)
            }
        }
    )
}
