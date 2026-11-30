package com.tvcontroller.app

import android.content.Context
import android.content.pm.ApplicationInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val notes: String)

/** 读 GitHub latest Release 的 body 版本标记，与本地 versionCode 比较。失败不写检查时间，下次启动可重试。 */
object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/xu-bu/tv-controller/releases/tags/latest"
    private const val DOWNLOAD_PREFIX = "https://github.com/xu-bu/tv-controller/releases/download/latest/"
    private const val APK_NAME = "TvController.apk"
    private val CODE_REGEX = Regex("""VERSION_CODE=(\d+)""")
    private val NAME_REGEX = Regex("""VERSION_NAME=([\d.]+)""")
    private const val CHECK_INTERVAL_MS = 86_400_000L
    private const val PREFS_NAME = "app_updates"
    private const val KEY_LAST_CHECK = "last_check"

    suspend fun checkOnStartup(context: Context, force: Boolean = false): UpdateInfo? = withContext(Dispatchers.IO) {
        // 调试包不自动检查，避免开发时反复弹窗；手动点击仍可检查
        if (!force && context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            return@withContext null
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (!force && System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) {
            return@withContext null
        }

        val json = fetchLatestRelease()
        prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()

        val release = JSONObject(json)
        val body = release.optString("body")
        val code = CODE_REGEX.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: return@withContext null
        val versionName = NAME_REGEX.find(body)?.groupValues?.get(1) ?: return@withContext null
        @Suppress("DEPRECATION")
        val currentCode = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        if (code <= currentCode) return@withContext null

        val assets = release.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name") != APK_NAME) continue
            val url = asset.optString("browser_download_url")
            if (!isReleaseDownloadUrl(url)) continue
            return@withContext UpdateInfo(code, versionName, url, body)
        }
        null
    }

    /** 只放行本仓库 latest 发布的 APK，防止解析到被篡改的下载地址。 */
    fun isReleaseDownloadUrl(url: String): Boolean =
        url.startsWith(DOWNLOAD_PREFIX, ignoreCase = true) && url.endsWith(".apk", ignoreCase = true)

    private fun fetchLatestRelease(): String {
        val connection = URL(API_URL).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "tv-controller-android")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        try {
            val code = connection.responseCode
            check(code == HttpURLConnection.HTTP_OK) { "GitHub HTTP $code" }
            return connection.inputStream.use { it.bufferedReader().readText() }
        } finally {
            connection.disconnect()
        }
    }
}
