package tw.local.workbench

import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private fun overlap(a: Box, b: Box) = a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b

    @Test fun planFitsAndKeepsRatio() {
        for (area in listOf(Box(0, 60, 2560, 1480), Box(0, 60, 1600, 2440), Box(0, 80, 1080, 2300)))
            for (side in listOf(true, false)) {
                val p = Plan(area, side, 16, 48)
                val all = p.slots + p.main
                assertEquals(5, all.size)
                all.forEach {
                    assertTrue("$it 超出 $area", it.l >= area.l && it.t >= area.t && it.r <= area.r && it.b <= area.b)
                }
                for (i in all.indices) for (j in i + 1 until all.size) assertFalse(overlap(all[i], all[j]))
                p.slots.forEach {
                    assertEquals(p.main.w.toFloat() / p.main.h, it.w.toFloat() / it.h, 0.03f)
                }
            }
    }

    @Test fun parsesStackList() {
        val l = TaskParser.parse("""
RootTask id=41 bounds=[0,0][2560,1600] displayId=7 userId=0
 configuration={1.0 winConfig={ mBounds=Rect(0, 0 - 1, 1) mWindowingMode=fullscreen mActivityType=standard} s.7}
  taskId=41: com.android.chrome/com.google.android.apps.chrome.Main bounds=[0,0][1,1] userId=0 visible=true

RootTask id=1 bounds=[0,0][2560,1600] displayId=0 userId=0
 configuration={1.0 winConfig={ mWindowingMode=fullscreen mActivityType=home}}
  taskId=30: com.zui.launcher/.Launcher bounds=[0,0][2560,1600] userId=0 visible=false
""")
        assertEquals(TaskInfo(41, "com.android.chrome", 7, true, "standard"), l[0])
        assertEquals(TaskInfo(30, "com.zui.launcher", 0, false, "home"), l[1])
    }
}
