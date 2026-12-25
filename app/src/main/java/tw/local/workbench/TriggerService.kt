package tw.local.workbench

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.IBinder
import android.view.*
import kotlin.math.hypot

/** 守在右下角：往內滑就把目前的 App 收進工作台。 */
class TriggerService : Service() {
    private lateinit var wm: WindowManager
    private var corner: View? = null
    private var opening = false
    private val listener: () -> Unit = { update() }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("on", "右下角手勢", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "on").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("平板工作台").setContentText("從右下角往內滑就能打開")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "打開工作台", PendingIntent.getService(this, 2,
                Intent(this, TriggerService::class.java).setAction("open"), PendingIntent.FLAG_IMMUTABLE)).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        Hub.listeners += listener
        Hub.bind()
        update()
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "open") open()
        return START_STICKY
    }

    override fun onDestroy() { Hub.listeners -= listener; hide(); super.onDestroy() }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); hide(); update() }

    private fun hide() { corner?.let { runCatching { wm.removeView(it) } }; corner = null }

    private fun update() {
        if (!Hub.enabled) { stopSelf(); return }
        if (Hub.showing) hide() else show()
    }

    private fun show() {
        if (corner != null) return
        val s = Hub.dp(44)
        val v = Corner(this)
        val p = WindowManager.LayoutParams(
            s, s, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.BOTTOM or Gravity.END; title = "工作台角落" }
        if (runCatching { wm.addView(v, p) }.isSuccess) corner = v
    }

    private inner class Corner(c: Context) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = Hub.dp(3).toFloat(); strokeCap = Paint.Cap.ROUND
        }
        private var x0 = 0f; private var y0 = 0f; private var fired = false

        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
            systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
        }

        // 一小段圓弧提示位置：深淺各畫一次，任何底色都看得到
        override fun onDraw(c: Canvas) {
            val m = Hub.dp(7).toFloat(); val d = Hub.dp(30).toFloat()
            paint.color = 0x40000000; paint.strokeWidth = Hub.dp(5).toFloat()
            c.drawArc(width - m - d, height - m - d, width - m, height - m, 10f, 70f, false, paint)
            paint.color = 0xB3FFFFFF.toInt(); paint.strokeWidth = Hub.dp(3).toFloat()
            c.drawArc(width - m - d, height - m - d, width - m, height - m, 10f, 70f, false, paint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; fired = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = x0 - e.rawX; val dy = y0 - e.rawY
                    if (!fired && dx > Hub.dp(16) && hypot(dx, dy) > Hub.dp(36)) {
                        fired = true
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        open()
                    }
                }
            }
            return true
        }
    }

    private fun open() {
        if (opening) return
        if (Hub.remote == null) {
            Hub.bind()
            Hub.toast(if (Hub.running()) "正在連線 Shizuku，請再滑一次" else "Shizuku 沒有啟動，請先打開 Shizuku 按「啟動」")
            return
        }
        opening = true
        Hub.io.execute {
            val top = Hub.tasks().firstOrNull { it.display == 0 && it.visible && it.type != "undefined" }
            val i = Intent(this, WorkbenchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (top != null && top.type == "standard" && top.pkg != packageName)
                i.putExtra("task", top.id).putExtra("pkg", top.pkg)
            Hub.ui.post { opening = false; startActivity(i) }
        }
    }
}
