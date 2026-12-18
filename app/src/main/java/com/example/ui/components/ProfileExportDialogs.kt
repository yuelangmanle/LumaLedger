package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.LocalLumaColors
import com.example.viewmodel.FinanceDashboardState

@Composable
fun EncryptedBackupDialog(
    monthKey: String,
    mediaCount: Int,
    onExportEncryptedBackup: (Uri, String, Boolean) -> Unit,
    onRestoreEncryptedBackup: (Uri, String) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var modeIndex by remember { mutableStateOf(0) } // 0 = Export, 1 = Restore
    var passphrase by remember { mutableStateOf("") }
    var includeMedia by remember { mutableStateOf(mediaCount > 0) }
    var errorHint by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            onExportEncryptedBackup(uri, passphrase, includeMedia)
            onDismiss()
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onRestoreEncryptedBackup(uri, passphrase)
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LumaGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("encrypted_backup_dialog"),
            contentPadding = 18.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.incomeGreen.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.Lock,
                        contentDescription = null,
                        tint = luma.incomeGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "加密全量备份 (.luma.bak)",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "PBKDF2 + AES-256-GCM 端到端加密，离线安全归档",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            LumaSegmentedControl(
                items = listOf("加密导出", "解密恢复"),
                selectedIndex = modeIndex,
                onSelect = {
                    modeIndex = it
                    errorHint = null
                }
            )

            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = passphrase,
                onValueChange = {
                    passphrase = it
                    errorHint = null
                },
                label = { Text(if (modeIndex == 0) "设置备份密码（至少 4 位）" else "输入备份密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("encrypted_backup_password_input")
            )

            if (modeIndex == 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(luma.glassSurface.copy(alpha = 0.45f))
                        .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "打包加密舱媒体文件（$mediaCount 份）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "一并打包照片、实况图、视频与录音原文件",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textSecondary
                        )
                    }
                    Switch(
                        checked = includeMedia,
                        onCheckedChange = { includeMedia = it }
                    )
                }
            }

            if (errorHint != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = errorHint!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = luma.expenseCoral
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = if (modeIndex == 0) "选择保存位置" else "选择备份文件",
                    icon = if (modeIndex == 0) LumaIcons.Backup else LumaIcons.Restore,
                    onClick = {
                        if (passphrase.length < 4) {
                            errorHint = "请输入至少 4 位字符的密码"
                        } else if (modeIndex == 0) {
                            val suffix = if (includeMedia) "全量含媒体" else "账本"
                            exportLauncher.launch("文文拾光_${suffix}_${monthKey}.luma.bak")
                        } else {
                            restoreLauncher.launch(arrayOf("*/*"))
                        }
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("encrypted_backup_confirm_btn")
                )
            }
        }
    }
}

@Composable
fun MonthlyPdfExportDialog(
    state: FinanceDashboardState,
    onExportPdf: (Uri, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var scopeIndex by remember { mutableStateOf(0) } // 0 = Current Cycle, 1 = Full Year

    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            onExportPdf(uri, scopeIndex == 1)
            onDismiss()
        }
    }

    val txCount = if (scopeIndex == 0) state.cycleTransactions.size else state.yearTransactions.size
    val memoryCount = if (scopeIndex == 0) {
        state.cycleTransactions.count { it.hasRichMemory }
    } else {
        state.yearTransactions.count { it.hasRichMemory }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LumaGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("monthly_pdf_export_dialog"),
            contentPadding = 18.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(luma.champagne.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LumaIcons.Article,
                        contentDescription = null,
                        tint = luma.champagne,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "导出精美 PDF 财务月报",
                        style = MaterialTheme.typography.titleMedium,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "A4 排版 · 含收支总览、分类进度条、预测与随笔明细",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            LumaSegmentedControl(
                items = listOf("本周期月报", "${state.selectedYear} 全年账单"),
                selectedIndex = scopeIndex,
                onSelect = { scopeIndex = it }
            )

            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.glassSurface.copy(alpha = 0.45f))
                    .border(0.6.dp, luma.hairline, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (scopeIndex == 0) state.activeCycle.displayTitle else "${state.selectedYear}年 全年账单",
                        style = MaterialTheme.typography.titleSmall,
                        color = luma.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "包含 $txCount 笔收支流水 · $memoryCount 条生活随笔与记忆标记 · 自动分页打印",
                        style = MaterialTheme.typography.labelSmall,
                        color = luma.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "取消",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                LumaPrimaryButton(
                    text = "导出 PDF 文件",
                    icon = LumaIcons.Download,
                    onClick = {
                        val fileName = if (scopeIndex == 0) {
                            "文文拾光月报_${state.monthKey}.pdf"
                        } else {
                            "文文拾光年报_${state.selectedYear}.pdf"
                        }
                        pdfLauncher.launch(fileName)
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("export_pdf_confirm_btn")
                )
            }
        }
    }
}
