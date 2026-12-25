package tw.local.workbench

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class App : Application() {
    override fun onCreate() { super.onCreate(); Hub.init(this) }
}

/** 全 App 共用：Shizuku 連線、設定、工作台是否開著。 */
object Hub {
    lateinit var app: Context
    val ui = Handler(Looper.getMainLooper())
    val io = Executors.newSingleThreadExecutor()
    @Volatile var remote: IRemote? = null
    private var binding = false
    val listeners = mutableSetOf<() -> Unit>()

    /** 工作台目前在畫面上 */
    var showing = false
        set(v) { field = v; changed() }

    private val prefs get() = app.getSharedPreferences("workbench", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(v) { prefs.edit().putBoolean("enabled", v).apply(); changed() }
    var side: Boolean
        get() = prefs.getBoolean("side", true)
        set(v) = prefs.edit().putBoolean("side", v).apply()
    /** 上次的小窗組合；固定的前面加 ! */
    var group: List<String>
        get() = prefs.getString("group", "")!!.split(",").filter { it.isNotBlank() }
        set(v) = prefs.edit().putString("group", v.joinToString(",")).apply()

    /** 多個 App 可以同時播放（系統設定，整台平板都有效） */
    val together: Boolean
        get() = android.provider.Settings.System.getString(app.contentResolver, "multi_audio_focus_enabled") == "1"

    fun setTogether(on: Boolean) = io.execute {
        val r = runCatching { remote!!.setMultiAudio(on) }.getOrDefault(-1)
        Log.i("Workbench", "multiAudio $on -> $r")
        toast(when {
            r < 0 -> "這台平板不讓改，沒有變更"
            r == 1 -> "已設定，重新開機後生效"
            on -> "可以同時播放了。正在播的會先停一下，再按播放就好"
            else -> "恢復成一次只播一個"
        })
        ui.post { changed() }
    }

    fun init(c: Context) {
        app = c
        Shizuku.addBinderReceivedListenerSticky { ui.post { bind(); changed() } }
        Shizuku.addBinderDeadListener { ui.post { remote = null; binding = false; changed() } }
        Shizuku.addRequestPermissionResultListener { _, _ -> ui.post { bind(); changed() } }
    }

    fun changed() { listeners.toList().forEach { it() } }

    fun running() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun granted() = running() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            binding = false
            remote = if (b != null && b.pingBinder()) IRemote.Stub.asInterface(b) else null
            ui.post { changed() }
        }
        override fun onServiceDisconnected(n: ComponentName?) {
            remote = null; binding = false
            ui.post { changed() }
        }
    }

    fun bind() {
        if (remote != null || binding || !granted()) return
        val ver = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode.toInt()
        val args = Shizuku.UserServiceArgs(ComponentName(app, RemoteService::class.java))
            .daemon(false).processNameSuffix("remote").debuggable(false).version(ver)
        binding = true
        runCatching { Shizuku.bindUserService(args, conn) }
            .onFailure { binding = false; Log.w("Workbench", "bind: $it") }
    }

    /** 請在背景執行緒呼叫 */
    fun tasks(): List<TaskInfo> = TaskParser.parse(remote?.exec("am stack list") ?: "")

    fun toast(s: String) = ui.post { Toast.makeText(app, s, Toast.LENGTH_LONG).show() }
    fun dp(v: Int) = (v * app.resources.displayMetrics.density).toInt()
}
