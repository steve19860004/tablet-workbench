package tw.local.workbench

import org.junit.Assert.*
import org.junit.Test

class LayoutTest {
    private fun overlap(a: Box, b: Box) = a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b

    @Test fun slotsStayInsideAndNeverOverlap() {
        for (area in listOf(Box(0, 60, 2560, 1500), Box(0, 60, 1600, 2460))) for (n in 1..4) {
            val s = Layout.slots(area, n, 12)
            assertEquals(n + 1, s.size)
            s.forEach {
                assertTrue(it.w > 0 && it.h > 0)
                assertTrue(it.l >= area.l && it.t >= area.t && it.r <= area.r && it.b <= area.b)
            }
            for (i in s.indices) for (j in i + 1 until s.size) assertFalse(overlap(s[i], s[j]))
            assertTrue(s.drop(1).all { it.w.toLong() * it.h < s[0].w.toLong() * s[0].h })
        }
    }

    @Test fun parsesStackList() {
        val t = """
RootTask id=41 bounds=[100,100][900,700] displayId=0 userId=0
 configuration={1.0 ?mcc?mnc winConfig={ mBounds=Rect(100, 100 - 900, 700) mWindowingMode=freeform mActivityType=standard} s.7}
  taskId=41: com.android.chrome/com.google.android.apps.chrome.Main bounds=[100,100][900,700] userId=0 visible=true topActivity=ComponentInfo{com.android.chrome/x}

RootTask id=30 bounds=[0,0][2560,1600] displayId=0 userId=0
 configuration={1.0 winConfig={ mWindowingMode=fullscreen mActivityType=standard}}
  taskId=30: jp.naver.line.android/.activity.SplashActivity bounds=[0,0][2560,1600] userId=0 visible=false
""".trimIndent()
        val l = TaskParser.parse(t)
        assertEquals(2, l.size)
        assertEquals(TaskInfo(41, "com.android.chrome", Box(100, 100, 900, 700), true, "freeform"), l[0])
        assertEquals("fullscreen", l[1].mode)
        assertFalse(l[1].visible)
        assertEquals(30, TaskParser.find(l, "jp.naver.line.android")!!.id)
        assertNull(TaskParser.find(l, "none"))
    }
}
