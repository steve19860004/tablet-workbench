package tw.local.workbench

/** 純計算，不碰 Android，方便在電腦上測試。 */
data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w get() = r - l
    val h get() = b - t
    fun near(o: Box, tol: Int) = kotlin.math.abs(l - o.l) <= tol && kotlin.math.abs(t - o.t) <= tol &&
        kotlin.math.abs(r - o.r) <= tol && kotlin.math.abs(b - o.b) <= tol
    override fun toString() = "($l,$t)-($r,$b)"
}

object Layout {
    /** 回傳 [主視窗, 小窗1, 小窗2…]。橫放：小窗在左邊一排；直放：小窗在下面一排。 */
    fun slots(area: Box, smallCount: Int, gap: Int): List<Box> {
        val a = Box(area.l + gap, area.t + gap, area.r - gap, area.b - gap)
        if (smallCount <= 0) return listOf(a)
        val out = ArrayList<Box>()
        if (area.w >= area.h) {
            val sw = a.w * 27 / 100
            out += Box(a.l + sw + gap, a.t, a.r, a.b)
            val each = (a.h - gap * (smallCount - 1)) / smallCount
            for (i in 0 until smallCount) {
                val t = a.t + i * (each + gap)
                out += Box(a.l, t, a.l + sw, t + each)
            }
        } else {
            val sh = a.h * 27 / 100
            out += Box(a.l, a.t, a.r, a.b - sh - gap)
            val each = (a.w - gap * (smallCount - 1)) / smallCount
            for (i in 0 until smallCount) {
                val l = a.l + i * (each + gap)
                out += Box(l, a.b - sh, l + each, a.b)
            }
        }
        return out
    }
}

data class TaskInfo(val id: Int, val pkg: String, val bounds: Box, val visible: Boolean, val mode: String)

object TaskParser {
    private val rootRe = Regex("""RootTask id=|Stack id=""")
    private val modeRe = Regex("""mWindowingMode=([\w-]+)""")
    private val taskRe = Regex("""taskId=(\d+): ([^/\s]+)/\S*.*?bounds=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    /** 解析 `am stack list` 的輸出，順序為前面的在上層。 */
    fun parse(text: String): List<TaskInfo> {
        val out = ArrayList<TaskInfo>()
        var mode = "?"
        for (line in text.lines()) {
            if (rootRe.containsMatchIn(line)) mode = "?"
            modeRe.find(line)?.let { mode = it.groupValues[1] }
            val m = taskRe.find(line) ?: continue
            val g = m.groupValues
            out += TaskInfo(
                g[1].toInt(), g[2],
                Box(g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt()),
                line.contains("visible=true"), mode
            )
        }
        return out
    }

    /** 同一個 App 有好幾個視窗時，優先挑看得到的。 */
    fun find(list: List<TaskInfo>, pkg: String): TaskInfo? =
        list.firstOrNull { it.pkg == pkg && it.visible } ?: list.firstOrNull { it.pkg == pkg }
}
