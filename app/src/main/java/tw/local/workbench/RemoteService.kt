package tw.local.workbench

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * 跑在 Shizuku 裡（shell 身分，免 Root）。
 * 每個 App 放進自己的虛擬螢幕，畫面送回工作台顯示，所以小窗能等比例縮小、換位也不用重排。
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
class RemoteService(ctx: Context) : IRemote.Stub() {
    private val shellCtx = ShellContext(ctx)
    private val displays = ConcurrentHashMap<Int, VirtualDisplay>()

    private class ShellContext(base: Context) : ContextWrapper(base) {
        override fun getPackageName() = "com.android.shell"
        override fun getOpPackageName() = "com.android.shell"
        override fun getApplicationContext(): Context = this
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(2000).setPackageName("com.android.shell").build()
    }

    private val wms by lazy {
        Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null)!!
    }
    private val atms by lazy {
        Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)!!
    }
    private val setDisplay by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }
    private val injector: (InputEvent) -> Unit by lazy {
        val c = runCatching { Class.forName("android.hardware.input.InputManagerGlobal") }
            .getOrElse { Class.forName("android.hardware.input.InputManager") }
        val o = c.getMethod("getInstance").invoke(null)
        val m = c.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType);
        { e: InputEvent -> m.invoke(o, e, 0) }
    }

    override fun create(surface: Surface, w: Int, h: Int, dpi: Int): Int {
        val dm = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            .apply { isAccessible = true }.newInstance(shellCtx)
        var flags = 1 or 8 or (1 shl 6)                       // 公開、只放自己的內容、可觸控
        if (Build.VERSION.SDK_INT >= 33) flags = flags or (1 shl 10) or (1 shl 13) // 受信任、不出觸控聲
        // 不要加「有自己的焦點」（1 shl 14）：每個視窗都自認有焦點時，換位後系統不知道輸入法該給誰，鍵盤就不出來
        val d = dm.createVirtualDisplay("workbench", w, h, dpi, surface, flags)
            ?: throw IllegalStateException("建立虛擬螢幕失敗")
        val id = d.display.displayId
        displays[id] = d
        recorder.start()
        // 鍵盤顯示在該視窗裡；App 要求直橫向時不要把整個虛擬螢幕轉過去
        call(wms, "setDisplayImePolicy", id, 0)
        call(wms, "setIgnoreOrientationRequest", id, true)
        return id
    }

    private fun call(o: Any, name: String, vararg a: Any) {
        runCatching {
            o.javaClass.methods.first { it.name == name && it.parameterTypes.size == a.size }.invoke(o, *a)
        }.onFailure { Log.w("Workbench", "$name: ${it.cause ?: it}") }
    }

    override fun resize(displayId: Int, w: Int, h: Int, dpi: Int) { displays[displayId]?.resize(w, h, dpi) }

    override fun release(displayId: Int) { displays.remove(displayId)?.release() }

    /** 關掉畫面但留著 App，等退出工作台時再一起放回平板 */
    override fun park(displayId: Int) { displays[displayId]?.surface = null }

    override fun touch(displayId: Int, e: MotionEvent) { recorder.lastTouch = SystemClock.uptimeMillis(); inject(displayId, e) }

    private val recorder = PauseRecorder(::exec) { displays.isNotEmpty() }
    override fun report(): String = recorder.report()

    override fun key(displayId: Int, code: Int) {
        val t = SystemClock.uptimeMillis()
        for (a in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
            inject(displayId, KeyEvent(t, t, a, code, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD))
    }

    private fun inject(id: Int, e: InputEvent) {
        runCatching { setDisplay.invoke(e, id); injector(e) }
            .onFailure { Log.w("Workbench", "inject: ${it.cause ?: it}") }
    }

    override fun exec(cmd: String): String = try {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(8, TimeUnit.SECONDS)
        out
    } catch (e: Throwable) { "Error: $e" }

    override fun front(taskId: Int) {
        runCatching {
            val m = atms.javaClass.methods.first { it.name == "moveTaskToFront" }
            m.invoke(atms, null, "com.android.shell", taskId, 0, null)
        }.onFailure { Log.w("Workbench", "front: ${it.cause ?: it}") }
    }

    override fun focus(taskId: Int) = call(atms, "setFocusedTask", taskId)

    /**
     * Android 內建的「多個 App 可以同時出聲」，平常是關的，所以後播的會讓先播的暫停。
     * 每切換一次系統都會讓正在播的停一下，所以只在使用者按開關時才切，不跟著工作台開關。
     */
    override fun setMultiAudio(on: Boolean): Int {
        val want = if (on) "1" else "0"
        fun now() = exec("settings get system multi_audio_focus_enabled").trim()
        runCatching {
            val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, "audio") as android.os.IBinder
            val s = Class.forName("android.media.IAudioService\$Stub")
                .getMethod("asInterface", android.os.IBinder::class.java).invoke(null, b)!!
            s.javaClass.methods.first { it.name == "setMultiAudioFocusEnabled" }.apply { isAccessible = true }.invoke(s, on)
        }.onFailure { Log.w("Workbench", "multiAudio: ${it.cause ?: it}") }
        val v = now()
        if (v == want || (!on && v != "1")) return 0
        // 直接切不行就寫設定，下次開機時系統會讀
        exec("settings put system multi_audio_focus_enabled $want")
        return if (now() == want) 1 else -1
    }

    /** 跟觸控走同一條排隊的路，保證「先切焦點、再點下去」，鍵盤才會每次都出來。 */
    override fun focusDisplay(displayId: Int) {
        val m = atms.javaClass.methods.firstOrNull { it.name == "focusTopTask" && it.parameterTypes.size == 1 }
        if (m != null && runCatching { m.invoke(atms, displayId) }.isSuccess) return
        TaskParser.parse(exec("am stack list")).firstOrNull { it.display == displayId }?.let { focus(it.id) }
    }

    override fun destroy() {
        displays.values.forEach { runCatching { it.release() } }
        exitProcess(0)
    }
}
