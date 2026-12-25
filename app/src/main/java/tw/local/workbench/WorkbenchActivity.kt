package tw.local.workbench

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.*
import android.view.animation.PathInterpolator
import android.widget.*
import kotlin.math.abs
import kotlin.math.hypot

/** 工作台畫面：panes[0] 是主視窗，其餘是小窗。 */
class WorkbenchActivity : Activity() {
    private inner class Pane(var pkg: String, var task: Int, var pinned: Boolean) {
        var display = -1
        var born = SystemClock.uptimeMillis()
        var closed = false
        val tex = TextureView(this@WorkbenchActivity)
        val icon = ImageView(this@WorkbenchActivity)
        val pin = View(this@WorkbenchActivity)
        val view = FrameLayout(this@WorkbenchActivity)
        var surface: Surface? = null
    }

    private val panes = mutableListOf<Pane>()
    /** 已從工作台移除、但 App 還活著的螢幕 */
    private val parked = java.util.concurrent.CopyOnWriteArraySet<Int>()
    private lateinit var root: FrameLayout
    private lateinit var bar: TextView
    private lateinit var plus: TextView
    private lateinit var cornerMark: View
    private var plan: Plan? = null
    private var picker: View? = null
    private var glass: Glass? = null
    private var leaving = false
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Hub.remote == null) { Hub.toast("Shizuku 還沒連線"); finish(); return }
        Hub.deskOpen = true
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF26323B.toInt(), 0xFF11171C.toInt())
            )
            clipChildren = false
        }
        bar = TextView(this).apply {
            text = "•••"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(0xCCFFFFFF.toInt())
            includeFontPadding = false; contentDescription = "主視窗選單"
            setOnClickListener { mainMenu() }
        }
        plus = TextView(this).apply {
            text = "＋"; textSize = 30f; gravity = Gravity.CENTER; setTextColor(0xCCFFFFFF.toInt())
            background = GradientDrawable().apply { setColor(0x1FFFFFFF); cornerRadius = Hub.dp(12).toFloat() }
            contentDescription = "加入 App"
            setOnClickListener { showPicker() }
        }
        cornerMark = object : View(this) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
                strokeWidth = Hub.dp(4).toFloat(); color = 0xE6FFFFFF.toInt()
            }
            override fun onDraw(c: Canvas) {
                val m = p.strokeWidth
                c.drawArc(m - width, m - height, width - m, height - m, 12f, 66f, false, p)
            }
        }
        root.addView(bar); root.addView(plus)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, i -> root.post { relayout(false) }; i }
        root.addOnLayoutChangeListener { _, l, t, r, bt, ol, ot, or, ob ->
            if (r - l != or - ol || bt - t != ob - ot) root.post { relayout(false) }
        }
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { back() }
        root.background.alpha = 0
        android.animation.ObjectAnimator.ofInt(root.background, "alpha", 0, 255).setDuration(200).start()
        root.post { relayout(false); enter(intent) }
        if (Build.VERSION.SDK_INT >= 30) root.postDelayed({ if (!leaving) setTranslucent(false) }, 600)
    }

    @Deprecated("Android 12 以下用")
    override fun onBackPressed() = back()

    private fun back() {
        if (picker != null) { closePicker(); return }
        panes.firstOrNull()?.let { p -> Hub.io.execute { runCatching { Hub.remote?.key(p.display, KeyEvent.KEYCODE_BACK) } } }
        // 返回鍵可能把 App 關掉了，快點把空的視窗收起來
        root.postDelayed({ check() }, 500); root.postDelayed({ check() }, 1000)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); enter(i) }

    override fun onResume() {
        super.onResume()
        if (leaving || isFinishing) return
        Hub.showing = true
        Hub.ui.removeCallbacks(poll); Hub.ui.postDelayed(poll, 2000)
        focusMain()
    }

    override fun onPause() { super.onPause(); Hub.showing = false; Hub.ui.removeCallbacks(poll) }

    override fun onDestroy() {
        Hub.showing = false
        Hub.deskOpen = false
        Hub.io.execute { if (!Hub.deskOpen) Hub.restoreQuiet() }
        Hub.ui.removeCallbacks(poll)
        glass?.remove()
        panes.forEach { it.closed = true }
        val ids = panes.map { it.display }.filter { it > 0 } + parked
        parked.clear()
        if (ids.isNotEmpty()) Hub.io.execute {
            // 不是用手勢退出（例如從最近使用滑掉）：App 放回背景，畫面停在桌面
            letGo(ids)
            runCatching { Hub.remote?.exec("am start -a android.intent.action.MAIN -c android.intent.category.HOME --display 0") }
        }
        super.onDestroy()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        if (picker?.tag == "menu") closePicker() // 轉螢幕後選單位置就不對了
        root.post { relayout(false) }
    }

    // ── 進出 ─────────────────────────────

    private fun enter(i: Intent) {
        val task = i.getIntExtra("task", -1)
        val pkg = i.getStringExtra("pkg")
        i.removeExtra("task"); i.removeExtra("pkg")
        val first = panes.isEmpty()
        if (pkg != null) {
            val old = panes.indexOfFirst { it.pkg == pkg }
            if (old > 0) { makeMain(old) } else if (old < 0) add(pkg, task, false, true)
        }
        if (!first) return
        Hub.io.execute {
            // 小窗：先放上次那一組；第一次用就放最近開過的
            val saved = Hub.group
            val list = if (saved.isNotEmpty()) saved else Hub.tasks()
                .filter { it.display == 0 && it.type == "standard" && it.pkg != packageName && it.pkg != "com.android.settings" }
                .map { it.pkg }.distinct().filter { it != pkg }.take(3)
            Hub.ui.post {
                if (isFinishing) return@post
                list.filter { it.removePrefix("!") != pkg }.take(Plan.MAX_SMALL).forEach {
                    val p = it.removePrefix("!")
                    if (packageManager.getLaunchIntentForPackage(p) != null) add(p, -1, it.startsWith("!"), false)
                }
                if (panes.isEmpty()) showPicker()
            }
        }
    }

    private fun saveGroup() {
        if (panes.isNotEmpty()) Hub.group = panes.drop(1).map { (if (it.pinned) "!" else "") + it.pkg }
    }

    /** 結束工作台，主視窗的 App 回到全螢幕。 */
    private fun exit(full: Int = 0) {
        if (leaving) return
        leaving = true
        saveGroup()
        glass?.remove(); glass = null
        val keep = panes.getOrNull(full)
        val v = keep?.view
        plus.animate().alpha(0f).duration = 150
        bar.animate().alpha(0f).duration = 150
        cornerMark.animate().alpha(0f).duration = 150
        panes.filter { it !== keep }.forEach { it.view.animate().alpha(0f).setDuration(150).start() }
        if (v != null) {
            val s = root.width.toFloat() / plan!!.main.w
            v.animate().x(0f).y(0f).scaleX(s).scaleY(root.height.toFloat() / plan!!.main.h)
                .setDuration(220).setInterpolator(ease).start()
        }
        val all = panes.toList()
        Log.i("Workbench", "exit")
        if (Build.VERSION.SDK_INT >= 30) setTranslucent(true)
        Hub.ui.postDelayed({
            // App 搬回平板時會閃過別的畫面，先用同一張畫面蓋住，搬好再淡出
            val cover = cover(keep)
            Hub.io.execute {
                val r = Hub.remote
                val task = keep?.let { k -> Hub.tasks().firstOrNull { it.display == k.display }?.id }
                all.forEach { it.closed = true }
                letGo(all.filter { it !== keep }.map { it.display }.filter { it > 0 } + parked)
                parked.clear()
                if (task != null) {
                    runCatching { r?.exec("am display move-stack $task 0"); r?.front(task) }
                    waitFor { t -> t.firstOrNull { it.display == 0 }?.id == task }
                }
                if (keep != null && keep.display > 0) runCatching { r?.release(keep.display) }
                Hub.ui.post {
                    panes.clear()
                    finish()
                    @Suppress("DEPRECATION") overridePendingTransition(0, 0)
                    cover?.animate()?.alpha(0f)?.setStartDelay(250)?.setDuration(180)
                        ?.withEndAction { runCatching { overlayWm.removeViewImmediate(cover) } }?.start()
                }
            }
        }, 220)
    }

    private val overlayWm get() = Hub.app.getSystemService(WindowManager::class.java)

    private fun cover(p: Pane?): View? {
        val bmp = p?.tex?.bitmap ?: return null
        val v = ImageView(Hub.app).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_XY }
        val lp = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply { fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        return if (runCatching { overlayWm.addView(v, lp) }.isSuccess) v else null
    }

    /** 放掉螢幕，並等裡面的 App 真的都回到平板（系統是慢慢搬的）。背景執行緒用。 */
    private fun letGo(ids: List<Int>) {
        if (ids.isEmpty()) return
        ids.forEach { runCatching { Hub.remote?.release(it) } }
        waitFor { t -> t.none { it.display in ids } }
    }

    private fun waitFor(ok: (List<TaskInfo>) -> Boolean) {
        for (i in 0 until 20) {
            val t = Hub.tasks()
            if (t.isNotEmpty() && ok(t)) return
            Thread.sleep(50)
        }
    }

    // ── 視窗 ─────────────────────────────

    private fun add(pkg: String, task: Int, pinned: Boolean, asMain: Boolean) {
        val pl = plan ?: return
        if (panes.size > Plan.MAX_SMALL) {
            // 滿了：換掉最後一個沒固定的小窗
            val out = panes.drop(1).lastOrNull { !it.pinned } ?: return Hub.toast("小窗都固定住了，請先移除一個").let {}
            close(out)
        }
        val p = Pane(pkg, task, pinned)
        p.icon.setImageDrawable(runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull())
        p.pin.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFBBF24.toInt()) }
        p.view.apply {
            setBackgroundColor(0xFF1C252C.toInt())
            addView(p.icon, FrameLayout.LayoutParams(Hub.dp(96), Hub.dp(96), Gravity.CENTER))
            addView(p.tex, FrameLayout.LayoutParams(-1, -1))
            addView(p.pin, FrameLayout.LayoutParams(Hub.dp(36), Hub.dp(36), Gravity.TOP or Gravity.END).apply {
                topMargin = Hub.dp(20); marginEnd = Hub.dp(20)
            })
            pivotX = 0f; pivotY = 0f
            clipToOutline = true
            contentDescription = label(pkg)
        }
        p.tex.isOpaque = false
        p.tex.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = start(p, st, w, h)
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                val dpi = resources.displayMetrics.densityDpi
                Hub.io.execute { if (p.display > 0) runCatching { Hub.remote?.resize(p.display, w, h, dpi) } }
            }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        p.view.setOnTouchListener(SmallTouch(p))
        root.addView(p.view, FrameLayout.LayoutParams(pl.main.w, pl.main.h))
        if (asMain) panes.add(0, p) else panes.add(p)
        if (asMain) {
            // 目前的 App：從全螢幕縮進主視窗
            p.view.x = 0f; p.view.y = 0f
            p.view.scaleX = root.width.toFloat() / pl.main.w; p.view.scaleY = root.height.toFloat() / pl.main.h
        } else {
            val s = pl.slots[(panes.size - 2).coerceIn(0, Plan.MAX_SMALL - 1)]
            p.view.x = s.l - s.w.toFloat(); p.view.y = s.t.toFloat()
            p.view.scaleX = pl.scale; p.view.scaleY = pl.scale; p.view.alpha = 0f
        }
        relayout(true)
    }

    private fun start(p: Pane, st: SurfaceTexture, w: Int, h: Int) {
        val dpi = resources.displayMetrics.densityDpi
        val sf = Surface(st); p.surface = sf
        Hub.io.execute {
            if (p.closed) return@execute
            try {
                val r = Hub.remote ?: throw IllegalStateException("Shizuku 斷線")
                if (p.pkg in Hub.quiet) Hub.applyQuiet(p.pkg, true)
                p.display = r.create(sf, w, h, dpi)
                p.born = SystemClock.uptimeMillis()
                val task = if (p.task > 0) p.task else
                    Hub.tasks().firstOrNull {
                        it.pkg == p.pkg && it.type == "standard" && (it.display == 0 || it.display in parked)
                    }?.id ?: -1
                val out = if (task > 0) r.exec("am display move-stack $task ${p.display}") else {
                    val c = packageManager.getLaunchIntentForPackage(p.pkg)!!.component!!.flattenToString()
                    r.exec("am start --display ${p.display} -a android.intent.action.MAIN " +
                        "-c android.intent.category.LAUNCHER -f 0x10200000 -n '$c'")
                }
                if (out.contains("Error") || out.contains("Exception")) Log.w("Workbench", "${p.pkg}: $out")
                // 開小窗會把焦點帶走，所以不管開的是哪一個，都把焦點還給主視窗
                Hub.ui.postDelayed({ if (!leaving) focusMain() }, 250)
                Hub.ui.postDelayed({ if (!leaving && picker == null) focusMain() }, 1500)
            } catch (e: Throwable) {
                Log.e("Workbench", "start ${p.pkg}", e)
                Hub.toast("${label(p.pkg)} 打不開：${e.message}")
                Hub.ui.post { close(p) }
            }
        }
    }

    /** 從工作台拿掉，App 留在背景。 */
    private fun close(p: Pane) {
        if (p.closed) return
        p.closed = true
        val wasMain = panes.firstOrNull() === p
        panes.remove(p)
        p.view.setOnTouchListener(null)
        val a = p.view.animate().alpha(0f).setDuration(180)
        if (plan?.side == true) a.translationXBy(-Hub.dp(120).toFloat()) else a.translationYBy(-Hub.dp(120).toFloat())
        a.withEndAction { root.removeView(p.view) }.start()
        val id = p.display
        if (id > 0) { parked += id; Hub.io.execute { runCatching { Hub.remote?.park(id) } } }
        if (p.pkg in Hub.quiet) Hub.io.execute { Hub.applyQuiet(p.pkg, false) }
        if (panes.isEmpty()) { if (!leaving) finish(); return }
        relayout(true)
        if (wasMain) focusMain()
    }

    private fun makeMain(i: Int) {
        if (i !in 1 until panes.size) return
        val a = panes[0]; panes[0] = panes[i]; panes[i] = a
        relayout(true)
        focusMain()
    }

    private fun focusMain() {
        val p = panes.firstOrNull() ?: return
        if (p.display > 0) runCatching { Hub.remote?.focusDisplay(p.display) }
    }

    private fun area(): Box {
        val i = root.rootWindowInsets?.getInsets(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        ) ?: Insets.NONE
        return Box(i.left, i.top, root.width - i.right, root.height - i.bottom)
    }

    private fun relayout(anim: Boolean) {
        if (root.width == 0 || leaving) return
        val pl = Plan(area(), Hub.side, Hub.dp(8), Hub.dp(26))
        plan = pl
        panes.forEachIndexed { i, p ->
            val s = if (i == 0) pl.main else pl.slots[i - 1]
            val k = if (i == 0) 1f else pl.scale
            val lp = p.view.layoutParams
            if (lp.width != pl.main.w || lp.height != pl.main.h) {
                lp.width = pl.main.w; lp.height = pl.main.h; p.view.layoutParams = lp
            }
            // 圓角跟著縮放補正，大小窗看起來一樣圓
            p.view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, Hub.dp(14) / k)
            }
            p.view.invalidateOutline()
            p.pin.visibility = if (p.pinned && i > 0) View.VISIBLE else View.GONE
            p.view.animate().cancel()
            if (anim) p.view.animate().x(s.l.toFloat()).y(s.t.toFloat()).scaleX(k).scaleY(k).alpha(1f)
                .setDuration(300).setInterpolator(ease).start()
            else p.view.apply { x = s.l.toFloat(); y = s.t.toFloat(); scaleX = k; scaleY = k; alpha = 1f }
        }
        panes.firstOrNull()?.view?.bringToFront()
        bar.layoutParams = FrameLayout.LayoutParams(Hub.dp(96), Hub.dp(26))
        bar.x = pl.main.l + (pl.main.w - Hub.dp(96)) / 2f
        bar.y = (pl.main.t - Hub.dp(26)).toFloat()
        bar.bringToFront()
        val free = pl.slots.getOrNull((panes.size - 1).coerceAtLeast(0))
        plus.visibility = if (free == null) View.GONE else View.VISIBLE
        if (free != null) {
            plus.layoutParams = FrameLayout.LayoutParams(free.w, free.h)
            plus.x = free.l.toFloat(); plus.y = free.t.toFloat()
        }
        picker?.bringToFront()
        if (glass == null && root.isAttachedToWindow) glass = Glass()
        glass?.place(pl.main)
        Log.i("Workbench", "layout " + panes.mapIndexed { i, p -> "${p.pkg}=${if (i == 0) pl.main else pl.slots[i - 1]}" }
            .joinToString(";") + ";plus=" + (free ?: "none") + ";bar=${pl.main.l + pl.main.w / 2},${pl.main.t - Hub.dp(13)}")
    }

    /** 主視窗裡的 App 被關掉，或被別的地方叫走時，把空的視窗收掉。 */
    private val poll = object : Runnable {
        override fun run() { check(); if (!leaving) Hub.ui.postDelayed(this, 2000) }
    }

    private fun check() {
        if (leaving) return
        val snap = panes.toList()
        Hub.io.execute {
            if (Hub.remote == null) {
                Hub.ui.post { Hub.toast("Shizuku 斷線了，工作台已結束"); finish() }
                return@execute
            }
            val t = Hub.tasks()
            if (t.isNotEmpty()) parked.filter { d -> t.none { it.display == d } }.forEach { d ->
                parked -= d; runCatching { Hub.remote?.release(d) }
            }
            Hub.ui.post {
                if (leaving || t.isEmpty()) return@post
                val now = SystemClock.uptimeMillis()
                snap.filter { p -> !p.closed && p.display > 0 && now - p.born > 5000 && t.none { it.display == p.display } }
                    .forEach { close(it) }
            }
        }
    }

    // ── 觸控 ─────────────────────────────

    /**
     * 蓋在主視窗上的透明玻璃，把觸控原封不動轉給裡面的 App。
     * 用不搶焦點的子視窗，這樣打字時鍵盤才不會一碰就收起來。
     */
    private inner class Glass {
        private val v = object : FrameLayout(this@WorkbenchActivity) {
            private var hold: MotionEvent? = null
            private var corner = false
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                    corner = e.x > width - Hub.dp(40) && e.y > height - Hub.dp(40)
                    hold = if (corner) MotionEvent.obtain(e) else null
                }
                if (!corner) { send(e); return true }
                val h = hold ?: return true
                when (e.actionMasked) {
                    // 角落往外滑：退出；往內滑：當一般觸控放行
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.x - h.x; val dy = e.y - h.y
                        if (hypot(dx, dy) > Hub.dp(12)) {
                            hold = null
                            if (dx + dy > 0) { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); exit() }
                            else { corner = false; send(h); send(e) }
                        }
                    }
                    MotionEvent.ACTION_UP -> { send(h); send(e); hold = null }
                    MotionEvent.ACTION_CANCEL -> hold = null
                }
                return true
            }
        }
        private val lp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; token = window.decorView.windowToken; fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        private var added = false

        init { v.addView(cornerMark, FrameLayout.LayoutParams(Hub.dp(26), Hub.dp(26), Gravity.BOTTOM or Gravity.END)) }

        fun place(b: Box) {
            lp.width = b.w; lp.height = b.h; lp.x = b.l; lp.y = b.t
            if (added) runCatching { windowManager.updateViewLayout(v, lp) }
            else added = runCatching { windowManager.addView(v, lp) }
                .onFailure { Log.w("Workbench", "glass: $it") }.isSuccess
        }
        fun show(on: Boolean) { v.visibility = if (on) View.VISIBLE else View.GONE }
        fun remove() { if (added) runCatching { windowManager.removeViewImmediate(v) }; added = false; v.removeAllViews() }
    }

    private fun send(e: MotionEvent) {
        val p = panes.firstOrNull() ?: return
        if (p.display <= 0) return
        val n = e.pointerCount
        val pr = Array(n) { i -> MotionEvent.PointerProperties().also { e.getPointerProperties(i, it) } }
        val co = Array(n) { i -> MotionEvent.PointerCoords().also { e.getPointerCoords(i, it) } }
        val m = MotionEvent.obtain(
            e.downTime, e.eventTime, e.action, n, pr, co, e.metaState, e.buttonState,
            1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
        runCatching { Hub.remote?.touch(p.display, m) }
        m.recycle()
    }

    /** 小窗：點一下換到主位、往左（或往上）滑移除、長按拖動或叫出選單。 */
    private inner class SmallTouch(val p: Pane) : View.OnTouchListener {
        private var x0 = 0f; private var y0 = 0f; private var vx = 0f; private var vy = 0f
        private var drag = false; private var moved = false; private var swipe = false; private var down = false
        private val slop = ViewConfiguration.get(this@WorkbenchActivity).scaledTouchSlop
        private val long = Runnable {
            if (!down || moved) return@Runnable
            drag = true
            p.view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            p.view.bringToFront()
            val k = plan!!.scale * 1.08f
            p.view.animate().scaleX(k).scaleY(k).setDuration(120).start()
        }

        private fun track(pl: Plan, dx: Float, dy: Float) {
            if (moved || hypot(dx, dy) <= slop) return
            moved = true; Hub.ui.removeCallbacks(long)
            swipe = !drag && (if (pl.side) dx < 0 && abs(dx) > abs(dy) else dy < 0 && abs(dy) > abs(dx))
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val pl = plan ?: return true
            val at = panes.indexOf(p)
            if (at <= 0) return true
            val dx = e.rawX - x0; val dy = e.rawY - y0
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; vx = v.x; vy = v.y
                    drag = false; moved = false; swipe = false; down = true
                    Hub.ui.postDelayed(long, 380)
                }
                MotionEvent.ACTION_MOVE -> {
                    track(pl, dx, dy)
                    if (drag) { v.x = vx + dx; v.y = vy + dy }
                    else if (swipe) {
                        val d = if (pl.side) minOf(dx, 0f) else minOf(dy, 0f)
                        if (pl.side) v.x = vx + d else v.y = vy + d
                        v.alpha = 1f - minOf(0.7f, abs(d) / pl.slots[0].w)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    down = false; Hub.ui.removeCallbacks(long)
                    track(pl, dx, dy) // 滑很快時可能沒收到中間的移動，放開時再算一次
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    when {
                        up && drag && !moved -> { relayout(true); smallMenu(p) }
                        up && drag -> {
                            if (pl.main.has(e.rawX, e.rawY)) makeMain(at) else {
                                val to = pl.slots.indices.minBy { i ->
                                    val s = pl.slots[i]; hypot(e.rawX - (s.l + s.r) / 2f, e.rawY - (s.t + s.b) / 2f)
                                }.plus(1).coerceAtMost(panes.size - 1)
                                panes.remove(p); panes.add(to, p); relayout(true)
                            }
                        }
                        up && swipe && abs(if (pl.side) dx else dy) > (if (pl.side) pl.slots[0].w else pl.slots[0].h) / 3 -> close(p)
                        up && !moved -> makeMain(at)
                        else -> relayout(true)
                    }
                }
            }
            return true
        }
    }

    // ── 選單與選 App ─────────────────────────────

    private fun label(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun smallMenu(p: Pane) {
        val pl = plan ?: return
        val i = panes.indexOf(p)
        if (i < 1) return
        val b = pl.slots[i - 1]
        menu(if (pl.side) b.r + Hub.dp(8) else b.l, if (pl.side) b.t else b.b + Hub.dp(8), listOf(
            (if (p.pinned) "取消固定" else "固定（不會被新 App 換掉）") to { p.pinned = !p.pinned; relayout(true); saveGroup() },
            quietItem(p),
            "全螢幕打開" to { exit(panes.indexOf(p)) },
            "移除" to { close(p) }
        ))
    }

    /** 兩個 App 都在播時，後開始的會讓前一個暫停。打開這個，它就不會停掉別人。 */
    private fun quietItem(p: Pane): Pair<String, () -> Unit> {
        val on = p.pkg in Hub.quiet
        return ((if (on) "✓ " else "") + "不停掉別人的聲音") to {
            Hub.io.execute {
                if (!Hub.applyQuiet(p.pkg, !on)) return@execute Hub.toast("系統不讓改，沒有變更").let {}
                Hub.quiet = if (on) Hub.quiet - p.pkg else Hub.quiet + p.pkg
                Hub.toast(if (on) "${label(p.pkg)}：恢復原樣" else "${label(p.pkg)} 不會再停掉別人的聲音")
            }
        }
    }

    private fun mainMenu() {
        val pl = plan ?: return
        if (panes.isEmpty()) return
        menu(pl.main.l + pl.main.w / 2 - Hub.dp(110), pl.main.t, listOf(
            "加入 App" to { showPicker() },
            "全螢幕" to { exit() },
            (if (Hub.side) "小窗改放上面" else "小窗改放左邊") to { Hub.side = !Hub.side; relayout(true) },
            quietItem(panes[0]),
            "移除這個視窗" to { panes.firstOrNull()?.let { close(it) } ?: Unit }
        ))
    }

    private fun menu(x: Int, y: Int, items: List<Pair<String, () -> Unit>>) {
        if (picker != null) return
        val layer = FrameLayout(this).apply { tag = "menu"; setOnClickListener { closePicker() } }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; elevation = Hub.dp(12).toFloat()
            background = GradientDrawable().apply { setColor(0xFF33424D.toInt()); cornerRadius = Hub.dp(14).toFloat() }
            clipToOutline = true
        }
        val tv = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        items.forEach { (t, f) ->
            card.addView(TextView(this).apply {
                text = t; textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL
                setPadding(Hub.dp(18), 0, Hub.dp(18), 0); setBackgroundResource(tv.resourceId)
                setOnClickListener { closePicker(); f() }
            }, LinearLayout.LayoutParams(-1, Hub.dp(50)))
        }
        val w = Hub.dp(240)
        layer.addView(card, FrameLayout.LayoutParams(w, -2).apply {
            leftMargin = x.coerceIn(0, root.width - w); topMargin = y.coerceIn(0, root.height - Hub.dp(50) * items.size)
        })
        openLayer(layer)
    }

    private fun openLayer(v: View) {
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        picker = v
        glass?.show(false)
        v.alpha = 0f; v.animate().alpha(1f).setDuration(140).start()
    }

    private class Item(val pkg: String, val name: String, val icon: android.graphics.drawable.Drawable)

    private fun showPicker() {
        if (picker != null) return
        val dim = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()); setOnClickListener { closePicker() } }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true
            background = GradientDrawable().apply { setColor(0xFF26323B.toInt()); cornerRadius = Hub.dp(20).toFloat() }
            val q = Hub.dp(18); setPadding(q, q, q, q)
        }
        val search = EditText(this).apply {
            hint = "搜尋 App"; textSize = 17f; setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt())
            background = GradientDrawable().apply { setColor(0x1FFFFFFF); cornerRadius = Hub.dp(24).toFloat() }
            setPadding(Hub.dp(20), 0, Hub.dp(20), 0)
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        card.addView(search, LinearLayout.LayoutParams(-1, Hub.dp(48)).apply { bottomMargin = Hub.dp(16) })
        val none = TextView(this).apply {
            text = "找不到這個 App"; textSize = 16f; setTextColor(0xB3FFFFFF.toInt()); gravity = Gravity.CENTER
        }
        val grid = GridView(this).apply {
            columnWidth = Hub.dp(92); numColumns = GridView.AUTO_FIT; stretchMode = GridView.STRETCH_SPACING_UNIFORM
            verticalSpacing = Hub.dp(14); isVerticalScrollBarEnabled = false
        }
        val body = FrameLayout(this)
        body.addView(grid, FrameLayout.LayoutParams(-1, -1))
        body.addView(none, FrameLayout.LayoutParams(-1, Hub.dp(80)))
        none.visibility = View.GONE
        card.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        // 鍵盤跳出來時，把清單縮短到鍵盤上面，結果才不會被蓋住
        fun size(ins: WindowInsets?): FrameLayout.LayoutParams {
            val bars = ins?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()) ?: Insets.NONE
            val ime = ins?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0
            val top = bars.top + Hub.dp(12)
            val room = root.height - top - maxOf(ime, bars.bottom) - Hub.dp(12)
            val h = if (ime > bars.bottom) room else minOf(room, Hub.dp(620))
            return FrameLayout.LayoutParams(minOf(root.width * 8 / 10, Hub.dp(720)), h, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                .apply { topMargin = top + (room - h) / 2 }
        }
        dim.addView(card, size(root.rootWindowInsets))
        dim.setOnApplyWindowInsetsListener { _, i -> card.layoutParams = size(i); i }
        openLayer(dim)
        val used = panes.map { it.pkg }.toSet()
        Thread {
            val recent = Hub.tasks().map { it.pkg }.distinct()
            val list = packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).asSequence().map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
                .filter { it.packageName != packageName && it.packageName !in used }
                .map { Item(it.packageName, it.loadLabel(packageManager).toString(), it.loadIcon(packageManager)) }
                .sortedWith(compareBy({ i -> recent.indexOf(i.pkg).let { if (it < 0) 999 else it } }, { it.name })).toList()
            Hub.ui.post {
                if (picker !== dim) return@post
                fun filter() {
                    val hit = search(list, search.text.toString())
                    grid.adapter = Apps(hit)
                    none.visibility = if (hit.isEmpty()) View.VISIBLE else View.GONE
                }
                search.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: android.text.Editable?) = filter()
                })
                filter()
            }
        }.start()
        fun choose(i: Int) {
            val it = grid.adapter?.takeIf { a -> i < a.count }?.getItem(i) as? Item ?: return
            closePicker()
            openNew(it.pkg)
        }
        grid.setOnItemClickListener { _, _, i, _ -> choose(i) }
        // 按鍵盤上的「搜尋」直接開第一個
        search.setOnEditorActionListener { _, _, _ -> if (search.text.isNotBlank()) choose(0); true }
        // 外接鍵盤的 Enter：輸入法有時會吃掉「按下」，所以看「放開」
        search.setOnKeyListener { _, k, e ->
            if (k != KeyEvent.KEYCODE_ENTER && k != KeyEvent.KEYCODE_NUMPAD_ENTER) return@setOnKeyListener false
            if (e.action == KeyEvent.ACTION_UP && search.text.isNotBlank()) choose(0)
            true
        }
    }

    private fun search(all: List<Item>, text: String): List<Item> {
        val order = AppSearch.rank(all.map { it.name to it.pkg }, text)
        return order.map { all[it] }
    }

    /** 新加的 App 直接放主位，原本的主視窗退到小窗。 */
    private fun openNew(pkg: String) {
        val had = panes.isNotEmpty()
        add(pkg, -1, false, true)
        if (had && panes.size > 2) { val prev = panes.removeAt(1); panes.add(prev); relayout(true) }
    }

    private fun closePicker() {
        val v = picker ?: return
        picker = null
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            .hideSoftInputFromWindow(root.windowToken, 0)
        root.findFocus()?.clearFocus()
        glass?.show(true)
        focusMain()
        v.animate().alpha(0f).setDuration(140).withEndAction { root.removeView(v) }.start()
        if (panes.isEmpty()) root.post { if (panes.isEmpty() && !leaving) finish() }
    }

    private inner class Apps(val list: List<Item>) : BaseAdapter() {
        override fun getCount() = list.size
        override fun getItem(i: Int) = list[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = (old as? LinearLayout) ?: LinearLayout(this@WorkbenchActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                addView(ImageView(context), LinearLayout.LayoutParams(Hub.dp(54), Hub.dp(54)))
                addView(TextView(context).apply {
                    textSize = 13f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Hub.dp(6), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            (v.getChildAt(0) as ImageView).setImageDrawable(list[i].icon)
            (v.getChildAt(1) as TextView).text = list[i].name
            return v
        }
    }
}
