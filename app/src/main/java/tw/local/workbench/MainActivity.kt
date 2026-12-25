package tw.local.workbench

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.*
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var root: LinearLayout
    private var logView: TextView? = null
    private val ui = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()

    private val permL = Shizuku.OnRequestPermissionResultListener { _, _ -> render() }
    private val upL = Shizuku.OnBinderReceivedListener { ui.post { render() } }
    private val downL = Shizuku.OnBinderDeadListener { ui.post { render() } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sc = ScrollView(this).apply { addView(root); clipToPadding = false }
        sc.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val p = Screen.dp(this, 20)
            v.setPadding(s.left + p, s.top + p, s.right + p, s.bottom + p)
            i
        }
        setContentView(sc)
        Shizuku.addRequestPermissionResultListener(permL)
        Shizuku.addBinderReceivedListenerSticky(upL)
        Shizuku.addBinderDeadListener(downL)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        Log.onChange = { ui.post { logView?.text = logText() } }
        render()
    }

    override fun onDestroy() {
        Log.onChange = null
        ui.removeCallbacksAndMessages(null)
        Shizuku.removeRequestPermissionResultListener(permL)
        Shizuku.removeBinderReceivedListener(upL)
        Shizuku.removeBinderDeadListener(downL)
        bg.shutdown()
        super.onDestroy()
    }

    // ── 畫面 ─────────────────────────────

    private fun text(s: String, size: Float = 15f, top: Int = 6) = TextView(this).apply {
        text = s; textSize = size; setPadding(0, Screen.dp(this@MainActivity, top), 0, Screen.dp(this@MainActivity, 4))
        root.addView(this)
    }

    private fun button(s: String, f: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; setOnClickListener { f() }
        root.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    private fun label(pkg: String?): String = pkg?.let {
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it, 0)).toString() }.getOrNull()
    } ?: "（點這裡選 App）"

    private fun render() {
        root.removeAllViews()
        text("平板工作台", 26f)
        text("測試版：一個大窗配幾個小窗，點小窗就換到主位。")

        text("1. 準備", 19f, 18)
        val sz = Shell.ready()
        when {
            sz -> text("✓ Shizuku 已連線並授權")
            Shell.running() -> button("授權 Shizuku") {
                runCatching { Shizuku.requestPermission(1) }.onFailure { toast("授權失敗：$it") }
            }
            else -> text("✗ Shizuku 沒有啟動。請先打開 Shizuku App 按「啟動」，再回來這裡。")
        }
        if (Settings.canDrawOverlays(this)) text("✓ 懸浮窗權限已開")
        else button("開啟懸浮窗權限") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        text("2. 選 App", 19f, 18)
        val g = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        listOf(3 to "一大三小（建議）", 4 to "一大四小").forEach { (n, t) ->
            g.addView(RadioButton(this).apply {
                id = 100 + n; text = t; isChecked = store.smallCount == n
                setOnClickListener { store.smallCount = n; render() }
            })
        }
        root.addView(g)
        for (i in 0..store.smallCount)
            button((if (i == 0) "主視窗：" else "小窗 $i：") + label(store.app(i))) { pick(i) }

        text("3. 開始", 19f, 18)
        root.addView(CheckBox(this).apply {
            text = "先重開 App 再排（排不動時才勾；App 裡還沒存的內容會不見）"
            isChecked = store.restartApps
            setOnCheckedChangeListener { _, c -> store.restartApps = c }
        })
        button(if (sz) "開始排列" else "開始排列（沒有 Shizuku：只能打開並排好，不能換位）") { start() }

        text("排不動時再試", 19f, 18)
        text("聯想如果擋住浮動視窗，可以打開 Android 內建的支援，開完要重新開機。隨時可以還原。", 14f)
        if (store.hasBackup()) button("還原系統浮動視窗設定") { freeform(false) }
        else button("開啟系統浮動視窗支援") { freeform(true) }

        text("測試結果", 19f, 18)
        button("複製測試結果") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("log", logText()))
            toast("已複製")
        }
        button("清除") { Log.clear() }
        logView = text(logText(), 13f).apply { setTextIsSelectable(true) }
    }

    private fun logText(): String {
        val f = packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        fun g(k: String) = Settings.Global.getString(contentResolver, k) ?: "未設定"
        val ver = packageManager.getPackageInfo(packageName, 0).versionName
        return "平板工作台 $ver｜${Build.MANUFACTURER} ${Build.MODEL}｜Android ${Build.VERSION.RELEASE}｜${Build.DISPLAY}\n" +
            "系統宣告支援浮動視窗：${if (f) "是" else "否"}｜enable_freeform_support=${g("enable_freeform_support")}" +
            "｜force_resizable_activities=${g("force_resizable_activities")}\n" +
            "可用範圍 ${Screen.area(this)}｜密度 ${resources.displayMetrics.densityDpi}\n\n" + Log.text()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun pick(i: Int) {
        val pm = packageManager
        val list = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }.filter { it.first != packageName }.sortedBy { it.second }
        AlertDialog.Builder(this)
            .setTitle(if (i == 0) "選主視窗的 App" else "選小窗 $i 的 App")
            .setItems(list.map { it.second }.toTypedArray()) { _, w ->
                val pkg = list[w].first
                if ((0..store.smallCount).any { it != i && store.app(it) == pkg }) toast("這個 App 已經選過了")
                else { store.setApp(i, pkg); render() }
            }.setNegativeButton("取消", null).show()
    }

    // ── 動作 ─────────────────────────────

    private fun start() {
        val apps = store.chosen()
        if (apps.size != store.smallCount + 1) return toast("請先把每一格的 App 都選好")
        if (apps.toSet().size != apps.size) return toast("有重複的 App，請換一個")
        if (!Settings.canDrawOverlays(this)) return toast("請先開啟懸浮窗權限")
        Log.clear()
        if (Shell.ready()) {
            startForegroundService(Intent(this, WorkbenchService::class.java).setAction(WorkbenchService.ACTION_START))
        } else startPlain(apps)
    }

    /** 沒有 Shizuku：用一般 API 指定位置開啟，成不成看系統。 */
    private fun startPlain(apps: List<String>) {
        val slots = Screen.slots(this, apps.size - 1)
        Log.add("── 一般模式（沒有 Shizuku），請直接截圖看排列結果")
        apps.indices.reversed().forEachIndexed { n, i ->
            ui.postDelayed({
                val it = packageManager.getLaunchIntentForPackage(apps[i])
                if (it == null) { Log.add("✗ ${apps[i]} 找不到啟動畫面"); return@postDelayed }
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val s = slots[i]
                val o = ActivityOptions.makeBasic().setLaunchBounds(Rect(s.l, s.t, s.r, s.b)).toBundle()
                o.putInt("android.activity.windowingMode", 5)
                runCatching { applicationContext.startActivity(it, o) }
                    .onSuccess { Log.add("已開啟 ${apps[i]}，要求 $s") }
                    .onFailure { e -> Log.add("✗ ${apps[i]}：$e") }
            }, n * 800L)
        }
    }

    private fun freeform(on: Boolean) {
        if (!Shell.ready()) return toast("這個功能需要 Shizuku")
        val keys = listOf("enable_freeform_support", "force_resizable_activities")
        bg.execute {
            var ok = true
            for (k in keys) {
                if (on) {
                    val old = Shell.exec("settings get global $k")
                    if (old.code != 0) { ok = false; continue }
                    store.backup(k, old.out)
                    ok = Shell.exec("settings put global $k 1").code == 0 && ok
                } else {
                    val old = store.backup(k) ?: continue
                    val r = if (old == "null" || old.isEmpty()) Shell.exec("settings delete global $k")
                    else Shell.exec("settings put global $k ${Shell.q(old)}")
                    if (r.code == 0) store.clearBackup(k) else ok = false
                }
            }
            ui.post {
                toast(if (!ok) "有設定沒改成功" else if (on) "已開啟，請重新開機" else "已還原，請重新開機")
                render()
            }
        }
    }
}
