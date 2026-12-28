package com.tvcontroller.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    companion object {
        private const val KEY_LOG = "log"
    }

    private lateinit var client: TvClient
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var busyRing: ProgressBar
    private lateinit var buttons: List<Button>
    private var job: Job? = null
    private val logBuilder = StringBuilder()
    private var pendingAction: (suspend () -> String)? = null
    private var permissionAsked = false

    // Android 17 起 targetSdk>=37 的应用默认无法访问局域网 TCP/UDP，必须先拿到运行时权限。
    private val requestLocalNetwork = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingAction
        pendingAction = null
        if (granted) {
            appendLog("本地网络权限已授予")
            if (action != null) runInternal(action)
        } else {
            appendLog("本地网络权限被拒绝")
            statusText.text = getString(R.string.local_network_denied)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString(KEY_LOG)?.let { logBuilder.append(it) }
        client = TvClient { appendLog(it) }
        bindContent()
        if (savedInstanceState == null) checkUpdateOnLaunch()
    }

    // 折叠/展开、旋转由 manifest 的 configChanges 交给这里：重新加载布局（按新宽度选 layout-w720dp），
    // 但不重建 Activity，执行中的操作和日志都保留。
    override fun onResume() {
        super.onResume()
        if (!permissionAsked) {
            permissionAsked = true
            ensureLocalNetworkPermission(null)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val status = statusText.text
        bindContent()
        statusText.text = status
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_LOG, logBuilder.toString())
    }

    private fun bindContent() {
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.root).padForSystemBars(resources.getDimensionPixelSize(R.dimen.page_padding))

        statusText = findViewById(R.id.statusText)
        logText = findViewById(R.id.logText)
        logScroll = findViewById(R.id.logScroll)
        busyRing = findViewById(R.id.busyRing)

        fun bind(id: Int, action: suspend () -> String): Button =
            findViewById<Button>(id).apply { setOnClickListener { run(action) } }
        buttons = listOf(
            bind(R.id.btnOpen) { client.open(this, OpenTarget.load(this)) }
                .apply { setText(OpenTarget.load(context).label) },
            findViewById<Button>(R.id.btnOpenMore).apply { setOnClickListener { showOpenMenu(it) } },
            bind(R.id.btnSleep) { client.sleep(this) },
            bind(R.id.btnBack) { client.back(this) },
            bind(R.id.btnHome) { client.home(this) },
            bind(R.id.btnVolumeDown) { client.volumeDown(this) },
            bind(R.id.btnMute) { client.mute(this) },
            bind(R.id.btnVolumeUp) { client.volumeUp(this) },
        )

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        logText.text = logBuilder.toString()
        scrollLogToEnd()
        setBusy(job?.isActive == true, null)
    }

    /** 选中即执行，并记住为主按钮的默认动作。 */
    private fun showOpenMenu(anchor: View) {
        val current = OpenTarget.load(this)
        PopupMenu(this, anchor).apply {
            OpenTarget.entries.forEach { target ->
                menu.add(0, target.ordinal, target.ordinal, target.label).isChecked = target == current
            }
            menu.setGroupCheckable(0, true, true)
            setOnMenuItemClickListener { item ->
                val target = OpenTarget.entries[item.itemId]
                OpenTarget.save(this@MainActivity, target)
                findViewById<Button>(R.id.btnOpen).setText(target.label)
                this@MainActivity.run { client.open(this@MainActivity, target) }
                true
            }
        }.show()
    }

    private fun checkUpdateOnLaunch() {
        lifecycleScope.launch {
            try {
                val update = UpdateChecker.checkOnStartup(this@MainActivity, force = false)
                if (update != null) UpdatePrompt.show(this@MainActivity, update)
            } catch (e: Exception) {
                appendLog("检查更新失败：${e.message}")
            }
        }
    }

    private fun run(action: suspend () -> String) {
        if (job?.isActive == true) return
        if (!ensureLocalNetworkPermission(action)) return
        runInternal(action)
    }

    /** 返回 true 表示已有权限可执行；false 表示已发起权限申请，由回调继续执行 pendingAction。 */
    private fun ensureLocalNetworkPermission(action: (suspend () -> String)?): Boolean {
        if (Build.VERSION.SDK_INT < 37 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        appendLog("请求本地网络权限")
        pendingAction = action
        requestLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        return false
    }

    private fun runInternal(action: suspend () -> String) {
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

    // TvClient 会在 IO 线程写日志，必须切回主线程再碰 View。
    private fun appendLog(line: String) = runOnUiThread {
        logBuilder.append(line).append('\n')
        logText.text = logBuilder.toString()
        scrollLogToEnd()
    }

    // 不用 fullScroll：它会把焦点移到可选中的日志 TextView 上。
    private fun scrollLogToEnd() {
        logScroll.post { logScroll.scrollTo(0, logText.height) }
    }
}
