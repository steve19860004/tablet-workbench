package tw.local.workbench

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.*
import rikka.shizuku.Shizuku

/** 只做一件事：把手勢打開。平常不用進來。 */
class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private val listener: () -> Unit = { render() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val holder = FrameLayout(this)
        holder.addView(root, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
        val sc = ScrollView(this).apply { setBackgroundColor(0xFF11171C.toInt()); addView(holder) }
        window.setDecorFitsSystemWindows(false)
        sc.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val side = maxOf(Hub.dp(20), (resources.displayMetrics.widthPixels - Hub.dp(600)) / 2)
            v.setPadding(side, s.top + Hub.dp(24), side, s.bottom + Hub.dp(24)); i
        }
        setContentView(sc)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        Hub.listeners += listener
        Hub.bind()
        if (Hub.enabled && Settings.canDrawOverlays(this)) startForegroundService(Intent(this, TriggerService::class.java))
        render()
    }

    override fun onPause() { Hub.listeners -= listener; super.onPause() }

    private fun text(s: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); setLineSpacing(0f, 1.2f)
    }

    private fun card(title: String, sub: String, end: View?, click: (() -> Unit)?) {
        val c = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(0xFF1F2A32.toInt()); cornerRadius = Hub.dp(16).toFloat() }
            val p = Hub.dp(18); setPadding(p, p, p, p)
        }
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(text(title, 17f))
        t.addView(text(sub, 14f, 0xFFB6C2CA.toInt()))
        c.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        if (end != null) c.addView(end)
        if (click != null) c.setOnClickListener { click() }
        root.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Hub.dp(12) })
    }

    private fun mark(ok: Boolean) = text(if (ok) "✓" else "去開啟", 16f, if (ok) 0xFF86EFAC.toInt() else 0xFFFBBF24.toInt())
        .apply { typeface = Typeface.DEFAULT_BOLD; setPadding(Hub.dp(12), 0, 0, 0) }

    private fun render() {
        root.removeAllViews()
        root.addView(text("平板工作台", 28f).apply { typeface = Typeface.DEFAULT_BOLD })
        val overlay = Settings.canDrawOverlays(this)
        val ready = overlay && Hub.granted()

        card("Shizuku", when {
            Hub.granted() -> "已連線"
            Hub.running() -> "點一下授權"
            else -> "還沒啟動。點一下打開 Shizuku，按「啟動」後再回來"
        }, mark(Hub.granted()), if (Hub.granted()) null else { {
            if (Hub.running()) runCatching { Shizuku.requestPermission(1) }
            else packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { startActivity(it) }
                ?: startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
        } })
        card("懸浮窗權限", if (overlay) "已開啟" else "用來偵測右下角的手勢", mark(overlay),
            if (overlay) null else { {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } })
        val sw = Switch(this).apply {
            isChecked = Hub.enabled && ready; isEnabled = ready; contentDescription = "啟用工作台"
            setOnCheckedChangeListener { _, on ->
                Hub.enabled = on
                if (on) startForegroundService(Intent(context, TriggerService::class.java))
            }
        }
        card("啟用工作台", if (ready) "打開後就能離開這個畫面，在任何 App 裡使用" else "先完成上面兩項", sw, null)

        if (ready && Hub.remote != null) card("可以同時播放",
            "兩個 App 的影片不會互相暫停。整台平板都有效，移除本 App 前請先關掉", Switch(this).apply {
                isChecked = Hub.together; contentDescription = "可以同時播放"
                setOnCheckedChangeListener { _, on -> Hub.setTogether(on) }
            }, null)
        if (ready) card("影片自己停掉？", "點這裡複製紀錄，貼給開發者就能查原因", null) {
            val rep = runCatching { Hub.remote?.report() }.getOrNull().orEmpty()
            if (rep.isBlank()) Hub.toast("目前沒有紀錄。等影片停掉後再來按") else {
                val v = packageManager.getPackageInfo(packageName, 0).versionName
                getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(
                    android.content.ClipData.newPlainText("log", "平板工作台 $v｜${Build.MODEL}｜Android ${Build.VERSION.RELEASE}｜${Build.DISPLAY}\n$rep"))
                Hub.toast("已複製")
            }
        }

        root.addView(text("怎麼用", 19f).apply { typeface = Typeface.DEFAULT_BOLD; setPadding(0, Hub.dp(28), 0, Hub.dp(6)) })
        listOf(
            "打開" to "在任何 App 裡，從右下角的小圓弧往內滑",
            "換位" to "點左邊的小窗",
            "加 App" to "點 ＋",
            "移除" to "小窗往左滑",
            "排順序、固定" to "長按小窗，拖動或放開",
            "回到全螢幕" to "從主視窗右下角往外滑"
        ).forEach { (a, b) ->
            val r = LinearLayout(this).apply { setPadding(0, Hub.dp(7), 0, Hub.dp(7)) }
            r.addView(text(a, 16f, 0xFFFBBF24.toInt()), LinearLayout.LayoutParams(Hub.dp(130), -2))
            r.addView(text(b, 16f), LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(r)
        }
        root.addView(text("銀行、Netflix 這類禁止截圖的 App，放進工作台可能會是黑畫面。\n「設定」和「檔案」這類系統 App 開著時會擋掉右下角手勢，可以改從通知按「打開工作台」。", 13f, 0xFF93A1AB.toInt())
            .apply { setPadding(0, Hub.dp(18), 0, 0) })
        root.addView(text("版本 " + packageManager.getPackageInfo(packageName, 0).versionName, 13f, 0xFF93A1AB.toInt()))
    }
}
