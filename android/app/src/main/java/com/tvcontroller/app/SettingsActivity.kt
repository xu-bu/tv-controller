package com.tvcontroller.app

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {
    private lateinit var versionText: TextView
    private lateinit var updateStatusText: TextView
    private lateinit var btnCheckUpdate: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        // 无 ActionBar（它在强制全面屏下会盖住内容），返回走系统返回手势/键。
        findViewById<View>(R.id.settingsRoot).padForSystemBars(0)

        versionText = findViewById(R.id.versionText)
        updateStatusText = findViewById(R.id.updateStatusText)
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate)

        @Suppress("DEPRECATION")
        val info = packageManager.getPackageInfo(packageName, 0)
        versionText.text = "${info.versionName} (${info.longVersionCode})"

        btnCheckUpdate.setOnClickListener { checkUpdate() }
    }

    private fun checkUpdate() {
        btnCheckUpdate.isEnabled = false
        updateStatusText.text = "正在检查…"
        lifecycleScope.launch {
            try {
                val update = UpdateChecker.checkOnStartup(this@SettingsActivity, force = true)
                if (update != null) {
                    updateStatusText.text = "发现新版本 ${update.versionName}"
                    UpdatePrompt.show(this@SettingsActivity, update)
                } else {
                    val local = UpdateChecker.currentVersionCode(this@SettingsActivity)
                    updateStatusText.text = "已是最新版本（当前 $local）"
                }
            } catch (e: Exception) {
                updateStatusText.text = "检查更新失败：${e.message}"
            } finally {
                btnCheckUpdate.isEnabled = true
            }
        }
    }
}
