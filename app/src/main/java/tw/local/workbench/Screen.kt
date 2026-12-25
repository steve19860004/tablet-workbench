package tw.local.workbench

import android.content.Context
import android.view.WindowInsets
import android.view.WindowManager

object Screen {
    /** 可用範圍：扣掉狀態列、工作列與挖孔。 */
    fun area(c: Context): Box {
        val m = c.getSystemService(WindowManager::class.java).maximumWindowMetrics
        val i = m.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        val b = m.bounds
        return Box(b.left + i.left, b.top + i.top, b.right - i.right, b.bottom - i.bottom)
    }

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun slots(c: Context, smallCount: Int) = Layout.slots(area(c), smallCount, dp(c, 6))
}
