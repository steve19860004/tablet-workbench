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

    /** 工作台開著（不一定在畫面上） */
    @Volatile var deskOpen = false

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

    /** 工作台開著時，讓多個 App 可以同時播放 */
    var together: Boolean
        get() = prefs.getBoolean("together", true)
        set(v) = prefs.edit().putBoolean("together", v).apply()
    /** 是我們打開的、還沒還原；工作台意外中斷時，下次連線靠它還原 */
    private var changedAudio: Boolean
        get() = prefs.getBoolean("changedAudio", false)
        set(v) { prefs.edit().putBoolean("changedAudio", v).commit() }

    /** 請在 io 執行緒呼叫。回傳有沒有成功 */
    fun applyAudio(on: Boolean): Boolean {
        val r = remote ?: return false
        if (!on && !changedAudio) return true
        val before = runCatching { r.setMultiAudio(on) }.getOrDefault(-1)
        Log.i("Workbench", "multiAudio $before -> $on")
        if (before < 0) return false
        if (!on) changedAudio = false else if (before == 0) changedAudio = true
        return true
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
            io.execute { if (!deskOpen) applyAudio(false) }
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
