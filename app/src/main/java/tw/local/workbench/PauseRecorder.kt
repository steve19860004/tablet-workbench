package tw.local.workbench

import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 影片自己停掉時，記下前後發生什麼事，才查得出是螢幕休眠、聲音被別的 App 搶走，還是系統把 App 停掉。
 * 只在工作台開著時記錄，只留在記憶體裡，使用者按「複製」才會拿出來。
 */
class PauseRecorder(private val exec: (String) -> String, private val active: () -> Boolean) {
    @Volatile var lastTouch = 0L
    @Volatile private var running = false
    private val out = ArrayDeque<String>()
    private var last = mapOf<String, String>()

    @Synchronized fun start() {
        if (running) return
        running = true
        Thread({
            while (active()) {
                runCatching { tick() }
                Thread.sleep(1500)
            }
            running = false
        }, "pause-recorder").apply { isDaemon = true }.start()
    }

    private fun tick() {
        val now = MediaParser.parse(exec("dumpsys media_session"))
        val before = last
        last = now
        val stopped = before.filter { (p, s) -> s == "PLAYING" && now[p] != "PLAYING" && now[p] != "BUFFERING" }.keys
        if (stopped.isEmpty()) return
        val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(System.currentTimeMillis() - 7000))
        val touch = (SystemClock.uptimeMillis() - lastTouch) / 1000
        val power = exec("dumpsys power | grep -E 'mWakefulness=|mUserActivityTimeoutOverrideFromWindowManager'").trim()
        val lines = exec("logcat -d -b main,system,events -T '$since'").lines()
            .filter { l -> KEYS.any { l.contains(it, true) } || stopped.any { l.contains(it) } }
            .takeLast(60).joinToString("\n") { it.take(230) }
        val head = SimpleDateFormat("MM/dd HH:mm:ss", Locale.US).format(Date())
        synchronized(out) {
            out.addLast("■ $head 停止播放：" + stopped.joinToString { "$it → ${now[it] ?: "沒了"}" } +
                "\n上次碰主視窗：" + (if (lastTouch == 0L) "沒有碰過" else "$touch 秒前") +
                "\n其他正在播的：" + now.filterValues { it == "PLAYING" }.keys + "\n$power\n$lines")
            while (out.size > 6) out.removeFirst()
        }
    }

    fun report(): String = synchronized(out) { out.joinToString("\n\n") }

    companion object {
        private val KEYS = listOf("MediaFocusControl", "am_freeze", "am_kill", "am_proc_died", "wm_stop_activity",
            "wm_pause_activity", "screen_toggled", "power_screen", "Going to sleep", "PowerManagerService", "freezer", "frozen")
    }
}
