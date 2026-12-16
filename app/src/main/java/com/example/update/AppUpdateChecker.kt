package com.example.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val versionTag: String,
    val releaseName: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val downloadUrl: String,
    val assetFileName: String?,
    val assetSizeBytes: Long
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestTag: String?) : UpdateCheckResult()
    data class NoReleasePublished(val repoSlug: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Pure semantic version parser & comparator (e.g. "v2.1.0", "2.10.0-beta.1").
 */
object SemVer {
    private val digitRegex = Regex("""(\d+)""")

    fun normalize(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun parseParts(raw: String): List<Int> {
        val core = normalize(raw).substringBefore("-").substringBefore("+")
        val nums = digitRegex.findAll(core).mapNotNull { it.value.toIntOrNull() }.toList()
        return if (nums.isEmpty()) listOf(0, 0, 0) else nums
    }

    /**
     * Returns > 0 if [remote] > [local], 0 if equal, < 0 if [remote] < [local].
     */
    fun compare(remote: String, local: String): Int {
        val a = parseParts(remote)
        val b = parseParts(local)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        val aPre = normalize(remote).contains("-")
        val bPre = normalize(local).contains("-")
        return when {
            !aPre && bPre -> 1
            aPre && !bPre -> -1
            else -> 0
        }
    }

    fun isNewer(remote: String, local: String): Boolean = compare(remote, local) > 0
}

/**
 * GitHub Releases live update checker + Play-Policy-compliant download dispatcher.
 *
 * Uses Android's standard system [DownloadManager] (with graceful browser [Intent.ACTION_VIEW]
 * fallback) — requires ZERO install/storage/DCL permissions.
 */
object AppUpdateChecker {
    private val repoSlugRegex = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun isValidRepoSlug(slug: String): Boolean = repoSlugRegex.matches(slug.trim())

    suspend fun checkLatestRelease(
        repoSlug: String,
        currentVersion: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanSlug = repoSlug.trim()
        if (!isValidRepoSlug(cleanSlug)) {
            return@withContext UpdateCheckResult.Error("仓库格式无效，请使用 owner/repo（例如 yuelangmanle/ww.folio）")
        }

        val headers: Request.Builder.() -> Request.Builder = {
            header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ww.folio-Android/$currentVersion")
                .header("X-GitHub-Api-Version", "2022-11-28")
        }

        runCatching {
            // 1. Try /releases/latest first
            val latestReq = Request.Builder()
                .url("https://api.github.com/repos/$cleanSlug/releases/latest")
                .headers()
                .get()
                .build()

            var releaseJson: JSONObject? = null
            client.newCall(latestReq).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val body = response.body?.string().orEmpty()
                        if (body.isNotBlank()) releaseJson = JSONObject(body)
                    }
                    403 -> return@withContext UpdateCheckResult.Error("GitHub API 请求频率受限（每小时 60 次），请稍后再试或直接打开 Releases 页面")
                    404 -> Unit // Fall through to /releases list fallback & private-repo check
                    else -> return@withContext UpdateCheckResult.Error("检查更新失败 (HTTP ${response.code})")
                }
            }

            // 2. Fallback to /releases?per_page=5 (catches prereleases & fresh releases before /latest cache updates)
            if (releaseJson == null) {
                val listReq = Request.Builder()
                    .url("https://api.github.com/repos/$cleanSlug/releases?per_page=5")
                    .headers()
                    .get()
                    .build()
                client.newCall(listReq).execute().use { response ->
                    when (response.code) {
                        200 -> {
                            val arr = org.json.JSONArray(response.body?.string().orEmpty())
                            for (i in 0 until arr.length()) {
                                val candidate = arr.optJSONObject(i) ?: continue
                                if (!candidate.optBoolean("draft", false) && candidate.optString("tag_name").isNotBlank()) {
                                    releaseJson = candidate
                                    break
                                }
                            }
                            if (releaseJson == null) {
                                return@withContext UpdateCheckResult.NoReleasePublished(cleanSlug)
                            }
                        }
                        404 -> {
                            // GitHub returns 404 for Private repositories when unauthenticated!
                            return@withContext UpdateCheckResult.Error(
                                "无法读取 $cleanSlug 的 Release（HTTP 404）。如果该 GitHub 仓库当前是 Private（私有仓库），应用无法免登录检查更新——请在 GitHub 仓库 Settings 中改为 Public 公开，或点击下方直接打开网页查看。"
                            )
                        }
                        403 -> return@withContext UpdateCheckResult.Error("GitHub API 请求频率受限，请稍后再试")
                        else -> return@withContext UpdateCheckResult.Error("检查更新失败 (HTTP ${response.code})")
                    }
                }
            }

            val json = releaseJson ?: return@withContext UpdateCheckResult.NoReleasePublished(cleanSlug)
            val tag = json.optString("tag_name").trim()
            if (tag.isBlank()) {
                return@withContext UpdateCheckResult.NoReleasePublished(cleanSlug)
            }
            val name = json.optString("name").ifBlank { tag }
            val notes = json.optString("body").ifBlank { "本次发布包含体验优化与问题修复。" }
            val published = json.optString("published_at").take(10)
            val htmlUrl = json.optString("html_url")
                .ifBlank { "https://github.com/$cleanSlug/releases/latest" }

            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val aName = asset.optString("name")
                    val dUrl = asset.optString("browser_download_url")
                    if (dUrl.isNotBlank() && aName.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = dUrl
                        apkName = aName
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            val release = ReleaseInfo(
                versionTag = tag,
                releaseName = name,
                releaseNotes = notes,
                publishedAt = published,
                htmlUrl = htmlUrl,
                downloadUrl = apkUrl ?: htmlUrl,
                assetFileName = apkName,
                assetSizeBytes = apkSize
            )

            if (SemVer.isNewer(tag, currentVersion)) {
                UpdateCheckResult.UpdateAvailable(release)
            } else {
                UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestTag = tag)
            }
        }.getOrElse { err ->
            UpdateCheckResult.Error("网络连接异常：${err.localizedMessage ?: "无法连接 GitHub Releases（中国大陆网络波动时可重试）"}")
        }
    }

    /**
     * One-tap download via Android [DownloadManager] for direct APK assets, or system browser
     * fallback when only the release webpage is available.
     */
    fun startDownloadOrOpenRelease(
        context: Context,
        release: ReleaseInfo
    ): String {
        val uri = Uri.parse(release.downloadUrl)
        val assetName = release.assetFileName
        val isDirectAsset = !assetName.isNullOrBlank() &&
            release.downloadUrl.startsWith("https://")

        if (isDirectAsset) {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            if (dm != null) {
                val safeFileName = assetName
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                val downloaded = runCatching {
                    val req = DownloadManager.Request(uri)
                        .setTitle("文文拾光 ww.folio ${release.versionTag}")
                        .setDescription("正在下载新版安装包…")
                        .setNotificationVisibility(
                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                        )
                        .setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            safeFileName
                        )
                    dm.enqueue(req)
                }.isSuccess
                if (downloaded) {
                    return "已加入系统下载队列，完成后可在通知栏查看"
                }
            }
        }

        // Clean system browser fallback
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "已在浏览器打开新版发布页"
        }.getOrElse {
            "无法拉起下载，请手动访问：${release.htmlUrl}"
        }
    }
}
