package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.ui.components.LumaFrostedButton
import com.example.ui.components.LumaIcons
import com.example.ui.components.LumaPrimaryButton
import com.example.ui.components.lumaFrostedGlass
import com.example.ui.theme.LocalLumaColors
import com.example.update.ReleaseInfo
import com.example.viewmodel.UpdateCheckUiState
import java.util.Locale

@Composable
fun UpdateCheckDialog(
    state: UpdateCheckUiState,
    repoSlug: String,
    onSaveRepoAndCheck: (String) -> Unit,
    onRetryCheck: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onOpenChangelog: () -> Unit,
    onDismiss: () -> Unit
) {
    val luma = LocalLumaColors.current
    var slugDraft by remember(repoSlug) { mutableStateOf(repoSlug) }
    var editingRepo by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .lumaFrostedGlass(
                    shape = RoundedCornerShape(28.dp),
                    elevation = 20.dp,
                    tintAlpha = if (luma.isDark) 0.92f else 0.94f,
                    elevated = true
                )
                .padding(22.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(luma.champagne.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = LumaIcons.SystemUpdate,
                            contentDescription = null,
                            tint = luma.champagne,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "软件更新",
                            style = MaterialTheme.typography.titleLarge,
                            color = luma.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "当前版本 v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_update_dialog_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = luma.textSecondary)
                }
            }

            Spacer(Modifier.height(16.dp))

            when (state) {
                is UpdateCheckUiState.Idle,
                is UpdateCheckUiState.Checking -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(luma.hairline.copy(alpha = 0.35f))
                            .padding(vertical = 26.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.4.dp,
                            color = luma.champagne
                        )
                        Text(
                            text = "正在检查 GitHub Releases 最新版本…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = luma.textSecondary
                        )
                        Text(
                            text = "源仓库：$repoSlug",
                            style = MaterialTheme.typography.labelSmall,
                            color = luma.textTertiary
                        )
                    }
                }

                is UpdateCheckUiState.UpdateAvailable -> {
                    val release = state.release
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(luma.champagne.copy(alpha = 0.10f))
                            .border(0.75.dp, luma.champagne.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                LumaIcons.NewReleases,
                                contentDescription = null,
                                tint = luma.champagne,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "发现新版本 ${release.versionTag}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = luma.textPrimary
                            )
                        }
                        if (release.publishedAt.isNotBlank() || release.assetSizeBytes > 0L) {
                            val sizeMb = if (release.assetSizeBytes > 0L) {
                                String.format(Locale.US, " · %.1f MB", release.assetSizeBytes / (1024.0 * 1024.0))
                            } else ""
                            Text(
                                text = "发布日期：${release.publishedAt.ifBlank { "最新" }}$sizeMb",
                                style = MaterialTheme.typography.labelMedium,
                                color = luma.textSecondary
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(12.dp))
                                .background(luma.glassSurface.copy(alpha = 0.6f))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = luma.textPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    LumaPrimaryButton(
                        text = if (release.assetFileName != null) "一键下载更新 (${release.versionTag})" else "前往下载页 (${release.versionTag})",
                        icon = LumaIcons.CloudDownload,
                        onClick = { onDownloadUpdate(release) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("download_update_button")
                    )
                }

                is UpdateCheckUiState.UpToDate -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(luma.incomeGreen.copy(alpha = 0.10f))
                            .border(0.75.dp, luma.incomeGreen.copy(alpha = 0.30f), RoundedCornerShape(18.dp))
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = luma.incomeGreen,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = "已是最新版本",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = luma.textPrimary
                        )
                        Text(
                            text = "当前 v${state.currentVersion} 已与远端最新版本${state.latestTag?.let { " ($it)" }.orEmpty()}同步。",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                }

                is UpdateCheckUiState.NoReleasePublished -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(luma.hairline.copy(alpha = 0.35f))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "仓库尚未发布 Release",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = luma.textPrimary
                        )
                        Text(
                            text = "当前检测源 ${state.repoSlug} 还没有公开 Release。推送代码至 GitHub 并创建首个 Release（附带 APK 附件）后，即可在此一键检测与下载更新。",
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                }

                is UpdateCheckUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(luma.expenseCoral.copy(alpha = 0.10f))
                            .border(0.75.dp, luma.expenseCoral.copy(alpha = 0.30f), RoundedCornerShape(18.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                LumaIcons.ErrorOutline,
                                contentDescription = null,
                                tint = luma.expenseCoral,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "检测未完成",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = luma.textPrimary
                            )
                        }
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = luma.textSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Editable GitHub Release source repository
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(luma.hairline.copy(alpha = 0.25f))
                    .clickable { editingRepo = !editingRepo }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "GitHub 更新源仓库",
                        style = MaterialTheme.typography.labelMedium,
                        color = luma.textSecondary
                    )
                    Text(
                        text = repoSlug,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = luma.textPrimary
                    )
                }
                Text(
                    text = if (editingRepo) "收起" else "修改",
                    style = MaterialTheme.typography.labelMedium,
                    color = luma.champagne,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (editingRepo) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = slugDraft,
                    onValueChange = { slugDraft = it },
                    label = { Text("GitHub owner/repo") },
                    placeholder = { Text("yuelangmanle/LumaLedger") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("update_repo_slug_input")
                )
                Spacer(Modifier.height(8.dp))
                LumaPrimaryButton(
                    text = "保存仓库并重新检查",
                    onClick = {
                        editingRepo = false
                        onSaveRepoAndCheck(slugDraft.trim())
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LumaFrostedButton(
                    text = "重新检查",
                    icon = Icons.Rounded.Refresh,
                    onClick = onRetryCheck,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("retry_update_check_button")
                )
                LumaFrostedButton(
                    text = "更新日志",
                    onClick = {
                        onDismiss()
                        onOpenChangelog()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
