package com.tvcontroller.app

import android.app.AlertDialog
import android.app.DownloadManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var client: TvClient
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var busyRing: ProgressBar
    private lateinit var buttons: List<Button>
    private var job: Job? = null
    private val logBuilder = StringBuilder()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        logText = findViewById(R.id.logText)
        busyRing = findViewById(R.id.busyRing)
        buttons = listOf(
            findViewById(R.id.btnOpenBili),
            findViewById(R.id.btnSleep),
            findViewById(R.id.btnBack),
            findViewById(R.id.btnHome),
            findViewById(R.id.btnVolumeDown),
            findViewById(R.id.btnMute),
            findViewById(R.id.btnVolumeUp),
        )

        client = TvClient { appendLog(it) }

        findViewById<Button>(R.id.btnOpenBili).setOnClickListener { run { client.openBilibili(this) } }
        findViewById<Button>(R.id.btnSleep).setOnClickListener { run { client.sleep(this) } }
        findViewById<Button>(R.id.btnBack).setOnClickListener { run { client.back(this) } }
        findViewById<Button>(R.id.btnHome).setOnClickListener { run { client.home(this) } }
        findViewById<Button>(R.id.btnVolumeDown).setOnClickListener { run { client.volumeDown(this) } }
        findViewById<Button>(R.id.btnMute).setOnClickListener { run { client.mute(this) } }
        findViewById<Button>(R.id.btnVolumeUp).setOnClickListener { run { client.volumeUp(this) } }
        findViewById<Button>(R.id.btnCheckUpdate).setOnClickListener { checkUpdate(force = true) }

        if (savedInstanceState == null) checkUpdate(force = false)
    }

    private fun checkUpdate(force: Boolean) {
        lifecycleScope.launch {
            try {
                val update = UpdateChecker.checkOnStartup(this@MainActivity, force)
                if (update != null) showUpdateDialog(update)
                else if (force) statusText.text = "已是最新版本"
            } catch (e: Exception) {
                appendLog("检查更新失败：${e.message}")
                if (force) statusText.text = "检查更新失败：${e.message}"
            }
        }
    }

    private fun showUpdateDialog(update: UpdateInfo) {
        if (isFinishing || isDestroyed) return
        val notes = update.notes.lineSequence()
            .map { it.trim().removePrefix("-").trim() }
            .filter { it.isNotBlank() && !it.startsWith("版本：") }
            .take(6)
            .joinToString("\n")
            .take(300)
        AlertDialog.Builder(this)
            .setTitle("发现新版本 ${update.versionName}")
            .setMessage(if (notes.isBlank()) "有新版本可下载，是否现在更新？" else "$notes\n\n有新版本可下载，是否现在更新？")
            .setNegativeButton("稍后", null)
            .setPositiveButton("下载更新") { _, _ -> downloadUpdate(update) }
            .show()
    }

    private fun downloadUpdate(update: UpdateInfo) {
        if (!UpdateChecker.isReleaseDownloadUrl(update.apkUrl)) {
            statusText.text = "下载地址不合法，已取消"
            return
        }
        try {
            val manager = getSystemService(DownloadManager::class.java)
            val id = manager.enqueue(
                DownloadManager.Request(Uri.parse(update.apkUrl))
                    .setTitle("电视遥控 ${update.versionName}")
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS,
                        "TvController-${update.versionName}.apk"
                    )
            )
            statusText.text = "已开始下载，完成后点击通知安装"
            appendLog("更新下载任务 $id：${update.versionName}")
        } catch (e: Exception) {
            statusText.text = "下载启动失败：${e.message}"
        }
    }

    private fun run(action: suspend () -> String) {
        if (job?.isActive == true) return
        setBusy(true, "执行中…")
        job = lifecycleScope.launch {
            try {
                statusText.text = action()
            } catch (e: Exception) {
                statusText.text = "失败：${e.message}"
                appendLog("ERROR ${e.message}")
            } finally {
                setBusy(false, null)
                delay(2500)
                if (job?.isActive != true) statusText.text = getString(R.string.ready)
            }
        }
    }

    private fun setBusy(busy: Boolean, status: String?) {
        buttons.forEach { it.isEnabled = !busy }
        busyRing.visibility = if (busy) View.VISIBLE else View.GONE
        status?.let { statusText.text = it }
    }

    private fun appendLog(line: String) {
        logBuilder.append(line).append('\n')
        logText.text = logBuilder.toString()
    }
}
