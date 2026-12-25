package tw.local.workbench

import android.content.Context

/** 設定與測試紀錄。 */
class Store(c: Context) {
    private val p = c.applicationContext.getSharedPreferences("workbench", Context.MODE_PRIVATE)

    var smallCount: Int
        get() = p.getInt("small", 3)
        set(v) = p.edit().putInt("small", v).apply()

    /** 重開 App 再排（清掉該 App 原本的視窗） */
    var restartApps: Boolean
        get() = p.getBoolean("restart", false)
        set(v) = p.edit().putBoolean("restart", v).apply()

    fun app(i: Int): String? = p.getString("app$i", null)
    fun setApp(i: Int, pkg: String) = p.edit().putString("app$i", pkg).apply()

    /** 目前選好的 App：第 0 個是主視窗 */
    fun chosen(): List<String> = (0..smallCount).mapNotNull { app(it) }

    fun hasBackup() = p.contains("bak_enable_freeform_support")
    fun backup(key: String, v: String) = p.edit().putString("bak_$key", v).commit()
    fun backup(key: String): String? = p.getString("bak_$key", null)
    fun clearBackup(key: String) = p.edit().remove("bak_$key").commit()
}

object Log {
    private val sb = StringBuilder()
    @Volatile var onChange: (() -> Unit)? = null

    fun add(s: String) {
        synchronized(sb) { sb.append(s).append('\n') }
        onChange?.invoke()
    }
    fun clear() { synchronized(sb) { sb.setLength(0) }; onChange?.invoke() }
    fun text(): String = synchronized(sb) { sb.toString() }
}
