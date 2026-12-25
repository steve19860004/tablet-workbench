package tw.local.workbench

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Shizuku 包裝：以 adb shell 身分執行指令（免 Root）。沿用免Root百寶箱的寫法。 */
object Shell {
    data class Result(val code: Int, val out: String, val err: String) {
        val text get() = (out + "\n" + err).trim()
    }

    fun running() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun ready() = running() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun newProcess(cmd: String): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        return m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
    }

    /** 同步執行，請在背景執行緒呼叫。 */
    fun exec(cmd: String, timeoutSec: Long = 10): Result {
        if (!ready()) return Result(-1, "", "Shizuku 未連線或未授權")
        return try {
            val p = newProcess(cmd)
            var out = ""
            var err = ""
            var code: Int? = null
            val t1 = Thread { runCatching { out = p.inputStream.bufferedReader().readText() } }
            val t2 = Thread { runCatching { err = p.errorStream.bufferedReader().readText() } }
            // 遠端程序的 waitFor(timeout) 不可靠，改用另一條執行緒等
            val t3 = Thread { code = runCatching { p.waitFor() }.getOrNull() }
            t1.start(); t2.start(); t3.start()
            t3.join(timeoutSec * 1000)
            if (t3.isAlive) runCatching { p.destroy() }
            t1.join(1500); t2.join(1500)
            Result(code ?: -2, out.trim(), if (code == null) "逾時" else err.trim())
        } catch (e: Throwable) {
            Result(-1, "", e.toString())
        }
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
