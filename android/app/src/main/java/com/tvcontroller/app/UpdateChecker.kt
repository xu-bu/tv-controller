package com.tvcontroller.app

import android.content.Context
import android.content.pm.ApplicationInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val notes: String)

/**
 * 读 latest Release 附件里的 update.json 判断版本。
 * 不用 api.github.com：未认证请求限流 60 次/小时，手机走共享代理出口极易 403。
 * Release 附件走 CDN，不受 API 限流；加时间戳绕开缓存。
 */
object UpdateChecker {
    private const val METADATA_URL = "https://github.com/xu-bu/tv-controller/releases/download/latest/update.json"
    private const val DOWNLOAD_PREFIX = "https://github.com/xu-bu/tv-controller/releases/download/latest/"
    private const val APK_NAME = "TvController.apk"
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

        val release = JSONObject(fetchUpdateMetadata())
        val code = release.optInt("versionCode", 0)
        val versionName = release.optString("versionName")
        if (code <= 0 || versionName.isBlank()) return@withContext null

        // 只有成功取到元数据才写检查时间，失败下次启动可重试
        prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()

        @Suppress("DEPRECATION")
        val currentCode = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        if (code <= currentCode) return@withContext null

        val apkUrl = DOWNLOAD_PREFIX + APK_NAME
        UpdateInfo(code, versionName, apkUrl, release.optString("notes"))
    }

    /** 只放行本仓库 latest 发布的 APK，防止下载地址被篡改。 */
    fun isReleaseDownloadUrl(url: String): Boolean =
        url.equals(DOWNLOAD_PREFIX + APK_NAME, ignoreCase = true)

    private fun fetchUpdateMetadata(): String {
        // 时间戳绕开 CDN 缓存，确保拿到刚发布的最新版本信息
        val url = "$METADATA_URL?t=${System.currentTimeMillis()}"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("User-Agent", "tv-controller-android")
        try {
            val code = connection.responseCode
            check(code == HttpURLConnection.HTTP_OK) { "更新信息 HTTP $code" }
            return connection.inputStream.use { it.bufferedReader().readText() }
        } finally {
            connection.disconnect()
        }
    }
}
