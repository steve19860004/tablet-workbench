package tw.local.workbench

/** 純計算，不碰 Android，方便自動測試。 */
data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
    override fun toString() = "$l,$t,$r,$b"
    val w get() = r - l
    val h get() = b - t
    fun has(x: Float, y: Float) = x >= l && x < r && y >= t && y < b
}

/**
 * 工作台的位置。小窗跟主視窗同比例，只是縮小，所以換位時 App 不用重新排版。
 * side = true：小窗在左邊；false：小窗在上面。
 */
class Plan(val area: Box, val side: Boolean, gap: Int, bar: Int) {
    val scale: Float
    val main: Box
    val slots: List<Box>

    init {
        val n = MAX_SMALL
        if (side) {
            val mh = area.h - bar - gap
            val s = minOf(0.22f, (area.h - gap * (n + 1f)) / (n * mh))
            val mw = ((area.w - 3 * gap) / (1 + s)).toInt()
            scale = s
            main = Box(area.r - gap - mw, area.t + bar, area.r - gap, area.t + bar + mh)
            val w = (mw * s).toInt(); val h = (mh * s).toInt()
            val top = area.t + (area.h - (h * n + gap * (n - 1))) / 2
            slots = (0 until n).map { i ->
                val t = top + i * (h + gap); Box(area.l + gap, t, area.l + gap + w, t + h)
            }
        } else {
            val mw = area.w - 2 * gap
            val s = minOf(0.22f, (area.w - gap * (n + 1f)) / (n * mw))
            val mh = ((area.h - bar - 2 * gap) / (1 + s)).toInt()
            scale = s
            main = Box(area.l + gap, area.b - gap - mh, area.r - gap, area.b - gap)
            val w = (mw * s).toInt(); val h = (mh * s).toInt()
            val left = area.l + (area.w - (w * n + gap * (n - 1))) / 2
            slots = (0 until n).map { i ->
                val l = left + i * (w + gap); Box(l, area.t + gap, l + w, area.t + gap + h)
            }
        }
    }

    companion object { const val MAX_SMALL = 4 }
}

data class TaskInfo(
    val id: Int, val pkg: String, val display: Int, val visible: Boolean, val type: String
)

object TaskParser {
    private val rootRe = Regex("""RootTask id=.*?displayId=(\d+)""")
    private val typeRe = Regex("""mActivityType=(\w+)""")
    private val taskRe = Regex("""taskId=(\d+): ([^/\s]+)""")

    /** 解析 `am stack list`；每個螢幕裡，前面的在上層。 */
    fun parse(text: String): List<TaskInfo> {
        val out = ArrayList<TaskInfo>()
        var display = 0
        var type = "undefined"
        for (line in text.lines()) {
            rootRe.find(line)?.let { display = it.groupValues[1].toInt(); type = "undefined" }
            typeRe.find(line)?.let { type = it.groupValues[1] }
            val m = taskRe.find(line) ?: continue
            out += TaskInfo(m.groupValues[1].toInt(), m.groupValues[2], display, line.contains("visible=true"), type)
        }
        return out
    }
}

/** 選 App 時的搜尋：名稱開頭符合的排最前面，再來是名稱裡有的，最後才比對套件名稱。 */
object AppSearch {
    private fun norm(s: String) = s.lowercase().filterNot { it.isWhitespace() }

    fun rank(apps: List<Pair<String, String>>, text: String): List<Int> {
        val q = norm(text)
        if (q.isEmpty()) return apps.indices.toList()
        return apps.indices.mapNotNull { i ->
            val name = norm(apps[i].first)
            val score = when {
                name.startsWith(q) -> 0
                name.contains(q) -> 1
                q.length >= 3 && apps[i].second.lowercase().contains(q) -> 2
                else -> return@mapNotNull null
            }
            i to score
        }.sortedBy { it.second }.map { it.first }
    }
}

/** 從 dumpsys media_session 讀出每個 App 的播放狀態。 */
object MediaParser {
    private val pkgRe = Regex("""\bpackage=(\S+)""")
    private val stateRe = Regex("""state=PlaybackState \{state=(\w+)""")

    fun parse(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var pkg: String? = null
        for (line in text.lines()) {
            pkgRe.find(line)?.let { pkg = it.groupValues[1] }
            val s = stateRe.find(line)?.groupValues?.get(1) ?: continue
            val p = pkg ?: continue
            // 舊系統只寫數字
            val name = when (s) { "3" -> "PLAYING"; "2" -> "PAUSED"; "6" -> "BUFFERING"; else -> s }
            if (out[p] != "PLAYING") out[p] = name
        }
        return out
    }
}
