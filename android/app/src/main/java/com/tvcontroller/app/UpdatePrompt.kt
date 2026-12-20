package com.tvcontroller.app

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri

/** 更新弹窗与跳转 Release 页，MainActivity 与 SettingsActivity 共用。 */
object UpdatePrompt {
    fun show(context: Context, update: UpdateInfo) {
        if (context is android.app.Activity && (context.isFinishing || context.isDestroyed)) return
        val notes = update.notes.lineSequence()
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.isNotBlank() && !it.startsWith("版本：") }
            .take(6)
            .joinToString("\n")
            .take(300)
        AlertDialog.Builder(context)
            .setTitle("发现新版本 ${update.versionName}")
            .setMessage(if (notes.isBlank()) "有新版本，是否前往 GitHub 下载？" else "$notes\n\n有新版本，是否前往 GitHub 下载？")
            .setNegativeButton("稍后", null)
            .setPositiveButton("前往下载") { _, _ -> openReleasePage(context, update.releaseUrl) }
            .show()
    }

    fun openReleasePage(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            android.widget.Toast.makeText(context, "无法打开浏览器：${e.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
