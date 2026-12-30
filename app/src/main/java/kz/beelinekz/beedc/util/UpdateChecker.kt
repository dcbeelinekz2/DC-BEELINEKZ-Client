package kz.beelinekz.beedc.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data class UpToDate(val currentVersion: String, val latestTag: String?) : UpdateCheckResult
    data class UpdateAvailable(
        val latestTag: String,
        val notes: String,
        val releaseUrl: String,
        val apkDownloadUrl: String?,
        val sha256Url: String? = null
    ) : UpdateCheckResult
    data class NeedsRepo(val message: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Checks GitHub Releases API (`https://api.github.com/repos/<owner>/<repo>/releases/latest`)
 * for newer BeeDC builds. Validates repository slug and HTTPS links strictly.
 */
object UpdateChecker {
    private val RepoSlugRegex = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 12_000

    fun normalizeRepoSlug(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        return if (RepoSlugRegex.matches(cleaned)) cleaned else null
    }

    fun isVersionNewer(current: String, candidate: String): Boolean {
        val curParts = parseVersionParts(current)
        val candParts = parseVersionParts(candidate)
        val maxLen = maxOf(curParts.size, candParts.size)
        for (i in 0 until maxLen) {
            val c = curParts.getOrElse(i) { 0 }
            val r = candParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> {
        val stripped = version.trim().removePrefix("v").removePrefix("V")
        return stripped
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }

    suspend fun checkLatestRelease(rawRepo: String, currentVersion: String): UpdateCheckResult {
        val slug = normalizeRepoSlug(rawRepo)
            ?: return UpdateCheckResult.NeedsRepo("Укажите репозиторий GitHub в формате owner/repo (например, username/BeeDC).")

        return withContext(Dispatchers.IO) {
            var connection: HttpsURLConnection? = null
            try {
                val url = URL("https://api.github.com/repos/$slug/releases/latest")
                connection = (url.openConnection() as HttpsURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "BeeDC-Android/$currentVersion")
                }

                val code = connection.responseCode
                when (code) {
                    404 -> {
                        AppDebugLog.info("Update", "Релизов в $slug не найдено (404)")
                        UpdateCheckResult.Error("В репозитории $slug пока нет опубликованных релизов.")
                    }
                    403, 429 -> {
                        AppDebugLog.warn("Update", "Ограничение GitHub API: HTTP $code")
                        UpdateCheckResult.Error("Превышен лимит запросов GitHub API (HTTP $code). Попробуйте позже.")
                    }
                    !in 200..299 -> {
                        AppDebugLog.warn("Update", "Ошибка GitHub API: HTTP $code")
                        UpdateCheckResult.Error("Ошибка проверки обновлений: HTTP $code")
                    }
                    else -> {
                        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        if (body.isBlank()) {
                            return@withContext UpdateCheckResult.Error("Пустой ответ от сервера обновлений.")
                        }
                        val json = JSONObject(body)
                        val tag = json.optString("tag_name").trim().ifEmpty { json.optString("name").trim() }
                        val notes = json.optString("body").trim().take(400)
                        val htmlUrl = json.optString("html_url").trim()
                            .takeIf { it.startsWith("https://", ignoreCase = true) }
                            ?: "https://github.com/$slug/releases"

                        var apkUrl: String? = null
                        var shaUrl: String? = null
                        val assets = json.optJSONArray("assets")
                        if (assets != null) {
                            for (i in 0 until assets.length()) {
                                val asset = assets.optJSONObject(i) ?: continue
                                val name = asset.optString("name")
                                val dl = asset.optString("browser_download_url").trim()
                                if (!dl.startsWith("https://", ignoreCase = true)) continue
                                if (name.endsWith(".apk", ignoreCase = true)) apkUrl = dl
                                if (name.endsWith(".apk.sha256", ignoreCase = true)) shaUrl = dl
                            }
                        }

                        if (tag.isNotEmpty() && isVersionNewer(currentVersion, tag)) {
                            AppDebugLog.info("Update", "Доступно обновление: $tag (текущая: $currentVersion)")
                            UpdateCheckResult.UpdateAvailable(
                                latestTag = tag,
                                notes = notes,
                                releaseUrl = htmlUrl,
                                apkDownloadUrl = apkUrl,
                                sha256Url = shaUrl
                            )
                        } else {
                            AppDebugLog.info("Update", "Установлена актуальная версия: $currentVersion (latest=$tag)")
                            UpdateCheckResult.UpToDate(
                                currentVersion = currentVersion,
                                latestTag = tag.ifEmpty { null }
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                val msg = e.message?.ifBlank { e.javaClass.simpleName } ?: "Ошибка сети"
                AppDebugLog.error("Update", "Сбой проверки обновлений ($slug): $msg", e)
                UpdateCheckResult.Error("Не удалось проверить обновления: $msg")
            } finally {
                connection?.disconnect()
            }
        }
    }
}
