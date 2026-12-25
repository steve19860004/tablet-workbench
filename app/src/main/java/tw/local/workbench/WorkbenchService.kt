package tw.local.workbench

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.*
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/** 開啟並排列 App 視窗，在小窗上蓋一層透明的點擊區：點一下就換到主位。 */
class WorkbenchService : Service() {
    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        private const val CH = "workbench"
    }

    private val ui = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private lateinit var store: Store
    private lateinit var win: Context
    private lateinit var wm: WindowManager

    /** order[0] 是主視窗，其餘依序是小窗 */
    private var order = mutableListOf<String>()
    private var slots = listOf<Box>()
    private val covers = mutableListOf<View>()
    private var menu: LinearLayout? = null
    @Volatile private var busy = false
    @Volatile private var alive = true
    private var misses = 0

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        val d = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        win = createDisplayContext(d)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        wm = win.getSystemService(WindowManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH, "工作台執行中", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WorkbenchService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("平板工作台執行中")
            .setContentText("點小窗可換到主位")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "結束", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)

        if (i?.action != ACTION_START) { stopSelf(); return START_NOT_STICKY }
        order = store.chosen().toMutableList()
        if (order.size < 2) { stopSelf(); return START_NOT_STICKY }
        slots = Screen.slots(win, order.size - 1)
        clearCovers()
        work { launchAll() }
        ui.removeCallbacks(poll)
        ui.postDelayed(poll, 2500)
        return START_NOT_STICKY
    }

    private fun work(f: () -> Unit) {
        if (busy) return
        busy = true
        runCatching {
            bg.execute {
                try { f() } catch (e: Throwable) { Log.add("錯誤：$e") } finally { busy = false }
            }
        }.onFailure { busy = false }
    }

    private fun tasks() = TaskParser.parse(Shell.exec("am stack list").out)

    private fun launchAll() {
        val apps = order.toList()
        val sl = slots
        Log.add("── 開始排列（${sl.size} 個視窗）")
        // 先開小窗，最後開主視窗，讓主視窗拿到焦點
        for (idx in apps.indices.reversed()) {
            val pkg = apps[idx]
            val comp = packageManager.getLaunchIntentForPackage(pkg)?.component
            if (comp == null) { Log.add("✗ $pkg 找不到啟動畫面"); continue }
            val clear = if (store.restartApps) "--activity-clear-task " else ""
            val r = Shell.exec(
                "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                    "-f 0x10000000 $clear--windowingMode 5 -n ${Shell.q(comp.flattenToString())}"
            )
            if (r.code != 0 || r.text.contains("Error")) Log.add("✗ 開啟 $pkg：${r.text.take(200)}")
            Thread.sleep(700)
            if (!alive) return
        }
        Thread.sleep(500)
        place(apps, sl, true)
        // 有些 App 會先跳開場畫面再換視窗，過一下再排一次
        Thread.sleep(1200)
        if (alive) place(apps, sl, true, report = true)
        ui.post { showAll() }
    }

    /** 把每個 App 的視窗移到指定位置。 */
    private fun place(apps: List<String>, sl: List<Box>, all: Boolean, report: Boolean = false) {
        val tol = Screen.dp(this, 4)
        val now = tasks()
        if (now.isEmpty()) Log.add("✗ 讀不到視窗清單")
        apps.forEachIndexed { i, pkg ->
            val t = TaskParser.find(now, pkg) ?: return@forEachIndexed
            val s = sl[i]
            if (t.bounds.near(s, tol) && !all) return@forEachIndexed
            val r = Shell.exec("am task resize ${t.id} ${s.l} ${s.t} ${s.r} ${s.b}")
            if (r.code != 0 || r.err.isNotBlank()) Log.add("✗ 移動 $pkg：${r.text.take(200)}")
        }
        if (!report) return
        Thread.sleep(400)
        val after = tasks()
        apps.forEachIndexed { i, pkg ->
            val t = TaskParser.find(after, pkg)
            val ok = t != null && t.bounds.near(sl[i], tol)
            Log.add(
                "${if (ok) "✓" else "✗"} ${if (i == 0) "主" else "小$i"} $pkg\n" +
                    "   要求 ${sl[i]}\n   實際 ${t?.bounds ?: "沒有視窗"}　模式 ${t?.mode ?: "-"}　看得到 ${t?.visible ?: "-"}"
            )
        }
    }

    private fun swap(i: Int) {
        if (busy || i !in order.indices) return
        val t0 = SystemClock.uptimeMillis()
        val a = order[0]; order[0] = order[i]; order[i] = a
        clearCovers()
        val apps = order.toList(); val sl = slots
        work {
            place(listOf(apps[0], apps[i]), listOf(sl[0], sl[i]), true)
            Thread.sleep(150)
            val now = tasks()
            val m = TaskParser.find(now, apps[0])
            val ok = m != null && m.bounds.near(sl[0], Screen.dp(this, 4))
            Log.add("${if (ok) "✓" else "✗"} 換位：${apps[0]} → 主位（${SystemClock.uptimeMillis() - t0} 毫秒）")
            ui.post { showAll() }
        }
    }

    // ── 覆蓋層 ─────────────────────────────

    private fun params(w: Int, h: Int, x: Int, y: Int) = WindowManager.LayoutParams(
        w, h, x, y, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    private fun clearCovers() {
        covers.forEach { runCatching { wm.removeView(it) } }
        covers.clear()
        menu?.let { runCatching { wm.removeView(it) } }
        menu = null
    }

    private fun showAll() {
        clearCovers()
        if (!alive) return
        for (i in 1 until minOf(order.size, slots.size)) {
            val s = slots[i]
            val v = View(win).apply {
                background = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    setStroke(Screen.dp(win, 2), 0x99FBBF24.toInt())
                    cornerRadius = Screen.dp(win, 12).toFloat()
                }
                contentDescription = "換到主位"
                setOnClickListener { swap(i) }
            }
            if (add(v, params(s.w, s.h, s.l, s.t))) covers += v
        }
        showMenu()
    }

    private fun add(v: View, p: WindowManager.LayoutParams) =
        runCatching { wm.addView(v, p) }.onFailure { Log.add("✗ 懸浮層：$it") }.isSuccess

    private fun showMenu() {
        val box = LinearLayout(win).apply { gravity = Gravity.CENTER_VERTICAL }
        fun btn(t: String, f: () -> Unit) = TextView(win).apply {
            text = t; textSize = 14f; setTextColor(Color.WHITE)
            val p = Screen.dp(win, 10); setPadding(p, p, p, p)
            background = GradientDrawable().apply {
                setColor(0xE614532D.toInt()); cornerRadius = Screen.dp(win, 10).toFloat()
            }
            setOnClickListener { f() }
        }
        val items = listOf(
            btn("重排") { clearCovers(); val a = order.toList(); val s = slots
                work { place(a, s, true, report = true); ui.post { showAll() } } },
            btn("設定") { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            btn("結束") { stopSelf() }
        )
        items.forEach { it.visibility = View.GONE }
        box.addView(btn("⊞") {
            val show = items[0].visibility != View.VISIBLE
            items.forEach { it.visibility = if (show) View.VISIBLE else View.GONE }
        }.apply { alpha = 0.7f })
        items.forEach { box.addView(it) }
        val m = slots[0]
        val wrap = WindowManager.LayoutParams.WRAP_CONTENT
        if (add(box, params(wrap, wrap, m.l + Screen.dp(win, 6), m.b - Screen.dp(win, 50)))) menu = box
    }

    /** 回桌面或開了別的全螢幕 App 時，把覆蓋層收起來，回來再出現。 */
    private val poll = object : Runnable {
        override fun run() {
            if (!alive) return
            if (!busy) {
                val apps = order.toList()
                runCatching {
                    bg.execute {
                        val now = tasks()
                        val main = TaskParser.find(now, apps[0])
                        val seen = apps.count { p -> TaskParser.find(now, p)?.visible == true }
                        val covered = main != null && main.visible && main.mode == "fullscreen"
                        val show = seen >= 2 && !covered
                        ui.post {
                            if (!alive || busy) return@post
                            if (show) misses = 0 else misses++
                            if (misses >= 1 && (covers.isNotEmpty() || menu != null)) clearCovers()
                            else if (show && covers.isEmpty()) showAll()
                            if (!Shell.ready()) {
                                Toast.makeText(this@WorkbenchService, "Shizuku 斷線了，工作台已結束", Toast.LENGTH_LONG).show()
                                stopSelf()
                            }
                        }
                    }
                }
            }
            ui.postDelayed(this, 1500)
        }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (order.size < 2) return
        ui.postDelayed({
            val s = Screen.slots(win, order.size - 1)
            if (!alive || s == slots) return@postDelayed
            slots = s
            clearCovers()
            val a = order.toList()
            work { place(a, s, true); ui.post { showAll() } }
        }, 600)
    }

    override fun onDestroy() {
        alive = false
        ui.removeCallbacksAndMessages(null)
        clearCovers()
        bg.shutdownNow()
        super.onDestroy()
    }
}
