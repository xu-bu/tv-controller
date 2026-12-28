package com.tvcontroller.app

import android.content.Context
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath

class TvClient(private val log: (String) -> Unit) {
    companion object {
        private const val HOST = "192.168.3.126"
        private const val PORT = 5555
        private const val BILIBILI = "com.xiaodianshi.tv.yst"
        // 官方 YouTube TV 在无 GMS 的电视上联不了网，用 SmartTube
        private const val SMARTTUBE = "org.smarttube.stable"
        private const val STANDBY = "SoundBoxDefaultActivity"
    }

    private var identityReady = false

    private fun writeLog(message: String) {
        log("[${java.time.LocalTime.now()}] $message")
    }

    private fun ensureIdentity(context: Context) {
        if (identityReady) return
        try {
            val store = OkioFilePrivateKeyStore(
                privateKeyPath = "${context.filesDir.absolutePath}/adbkey.pem".toPath()
            )
            KadbCert.configure(store = store)
            context.assets.open("adbkey").use { input ->
                val snapshot = KadbCert.importPrivateKey(input.readBytes())
                writeLog("已导入主机密钥 fingerprint=${snapshot.fingerprintSha256.take(16)}…")
            }
            identityReady = true
        } catch (e: Exception) {
            // 不吞异常：把真实原因显示出来，避免误判为"电视关机"
            writeLog("密钥导入失败 ${e::class.simpleName}: ${e.message}")
            throw IllegalStateException("密钥导入失败：${e.message}", e)
        }
    }

    /** 单次 TCP 连接跑完所有命令，避免每条 shell 都重连（手机上重连成本很高）。 */
    private suspend fun <T> withKadb(context: Context, block: suspend (Kadb) -> T): T =
        withContext(Dispatchers.IO) {
            ensureIdentity(context)
            writeLog("连接 $HOST:$PORT")
            val kadb = Kadb.create(HOST, PORT)
            try {
                block(kadb)
            } catch (e: Exception) {
                val detail = "${e::class.simpleName}: ${e.message}"
                writeLog("ADB 通信失败 $detail")
                throw IllegalStateException(describeConnectError(detail), e)
            } finally {
                kadb.close()
            }
        }

    private fun describeConnectError(detail: String): String = when {
        detail.contains("Auth", true) || detail.contains("Unauthorized", true) ||
            detail.contains("authentication", true) ->
            "电视拒绝了连接（ADB 未授权）。请在电视开发者选项里重新确认调试授权，或重启电视后重试。原始错误：$detail"
        // refused = 主机活着但端口没监听，典型是 adbd 开关被关；不是网络问题，别提示 AP 隔离。
        detail.contains("refused", true) ->
            "电视有网络响应但 ADB 端口未开启（主动拒绝）。请在电视「设置 → 开发者选项」里重新打开 ADB/USB 调试开关，再试一次。原始错误：$detail"
        detail.contains("Timeout", true) || detail.contains("closed", true) ||
            detail.contains("unreachable", true) ->
            "连不上电视：$detail。确认手机和电视在同一 WiFi；若路由器开了「AP 隔离/无线隔离」，WiFi 设备之间会无法互访。"
        else -> "连接失败：$detail"
    }

    private fun shell(kadb: Kadb, command: String): String {
        val response = kadb.shell(command)
        if (response.exitCode != 0) {
            writeLog("命令 [$command] exit=${response.exitCode}: ${response.output.trim().take(120)}")
        }
        return response.output
    }

    suspend fun open(context: Context, target: OpenTarget): String = when (target) {
        OpenTarget.BILIBILI ->
            launchApp(context, "哔哩哔哩", BILIBILI, "am start -n $BILIBILI/.ui.main.MainActivity")
        // monkey 按包名找启动 Activity，不依赖 SmartTube 的类名；电视无实体键，不加 --pct-syskeys 0 可能直接退出
        OpenTarget.YOUTUBE -> launchApp(
            context, "YouTube（SmartTube）", SMARTTUBE,
            "monkey -p $SMARTTUBE -c android.intent.category.LAUNCHER " +
                "-c android.intent.category.LEANBACK_LAUNCHER --pct-syskeys 0 1"
        )
        OpenTarget.TV -> wake(context)
    }

    private suspend fun launchApp(
        context: Context, name: String, packageName: String, command: String
    ): String = withKadb(context) { kadb ->
        writeLog("探测 ADB 通道")
        val probe = shell(kadb, "echo KADB_OK")
        if (!probe.contains("KADB_OK")) {
            throw IllegalStateException("ADB 通道探测失败：${probe.trim().take(120)}")
        }
        writeLog("通道正常，启动$name $packageName")
        if (shell(kadb, command).contains("No activities found")) {
            return@withKadb "电视上没有安装$name"
        }
        var entered = false
        for (i in 0 until 10) {
            delay(300)
            if (isForeground(shell(kadb, "dumpsys window"), packageName)) {
                entered = true
                break
            }
        }
        if (entered) "已进入$name" else "启动指令已发送，请查看电视屏幕"
    }

    /** 从小程序待机唤醒，流程与桌面版 WakeAsync 一致。 */
    private suspend fun wake(context: Context): String = withKadb(context) { kadb ->
        val probe = shell(kadb, "echo KADB_OK")
        if (!probe.contains("KADB_OK")) {
            throw IllegalStateException("ADB 通道探测失败：${probe.trim().take(120)}")
        }
        // 非待机时按电源键会弹出电源菜单并倒计时熄屏，所以必须先判断
        if (!shell(kadb, "dumpsys window").contains(STANDBY)) {
            return@withKadb "电视已经是唤醒状态"
        }
        writeLog("发送电源键")
        shell(kadb, "input keyevent 26")
        delay(12_000)
        var dump = shell(kadb, "dumpsys window")
        if (dump.contains(STANDBY)) {
            writeLog("仍在待机画面，再发一次电源键")
            shell(kadb, "input keyevent 26")
            delay(9_000)
            dump = shell(kadb, "dumpsys window")
        }
        if (dump.contains("shutdowndialog")) {
            writeLog("检测到电源菜单，按返回关闭")
            shell(kadb, "input keyevent 4")
            delay(2_000)
            dump = shell(kadb, "dumpsys window")
        }
        if (dump.contains(STANDBY)) "开机指令已发送，但电视仍停留在待机画面" else "电视已唤醒"
    }

    suspend fun sleep(context: Context): String = withKadb(context) { kadb ->
        val probe = shell(kadb, "echo KADB_OK")
        if (!probe.contains("KADB_OK")) {
            throw IllegalStateException("ADB 通道探测失败：${probe.trim().take(120)}")
        }
        val initial = shell(kadb, "dumpsys window")
        if (initial.contains("SoundBoxDefaultActivity")) {
            return@withKadb "电视已处于待机状态"
        }
        writeLog("发送电源键，打开电源菜单")
        shell(kadb, "input keyevent 26")
        // 菜单默认高亮「熄屏」，一出现就立刻确认，让菜单一闪而过。
        // 手机端每次 dumpsys 往返约 3 秒，命中后必须立即退出，不能跑满 20 次——
        // 否则菜单 13 秒倒计时早就自己熄屏，App 还会晚几十秒才发出确认键。
        var dialogShown = false
        for (i in 0 until 20) {
            delay(200)
            val dump = shell(kadb, "dumpsys window")
            // 电视可能已自己倒计时进了待机，直接算成功，不再发确认键
            if (dump.contains("SoundBoxDefaultActivity")) {
                writeLog("电视已自行进入小程序待机")
                return@withKadb "电视已进入待机（网络保持在线）"
            }
            if (dump.contains("shutdowndialog")) {
                dialogShown = true
                break
            }
        }
        if (!dialogShown) return@withKadb "未能打开电源菜单，请查看电视屏幕"
        writeLog("确认熄屏")
        shell(kadb, "input keyevent 66")
        repeat(20) {
            delay(400)
            if (shell(kadb, "dumpsys window").contains("SoundBoxDefaultActivity")) {
                writeLog("已进入小程序待机")
                return@withKadb "电视已进入待机（网络保持在线）"
            }
        }
        "未能确认电视进入待机，请查看电视屏幕"
    }

    suspend fun back(context: Context) = sendKey(context, 4, "返回键")
    suspend fun home(context: Context) = sendKey(context, 3, "主页键")
    suspend fun volumeUp(context: Context) = sendKey(context, 24, "音量+")
    suspend fun volumeDown(context: Context) = sendKey(context, 25, "音量-")
    suspend fun mute(context: Context) = sendKey(context, 113, "静音切换")

    private suspend fun sendKey(context: Context, keyCode: Int, name: String): String = withKadb(context) { kadb ->
        val probe = shell(kadb, "echo KADB_OK")
        if (!probe.contains("KADB_OK")) {
            throw IllegalStateException("ADB 通道探测失败：${probe.trim().take(120)}")
        }
        writeLog("发送$name")
        shell(kadb, "input keyevent $keyCode")
        "$name 已发送"
    }

    private fun isForeground(dump: String, packageName: String): Boolean =
        dump.lines().any { it.contains("mCurrentFocus") && it.contains(packageName) }
}
