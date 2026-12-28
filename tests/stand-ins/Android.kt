// Just enough of Android's own saved settings for the tests to run on a computer.
package android.content
interface SharedPreferences {
    val all: Map<String, *>
    fun contains(k: String): Boolean
    fun getString(k: String, d: String?): String?
    fun getBoolean(k: String, d: Boolean): Boolean
    fun getInt(k: String, d: Int): Int
    fun getFloat(k: String, d: Float): Float
    fun getStringSet(k: String, d: Set<String>?): Set<String>?
    fun edit(): Editor
    interface Editor { fun putString(k: String, v: String?): Editor; fun putBoolean(k: String, v: Boolean): Editor; fun putInt(k: String, v: Int): Editor
        fun putFloat(k: String, v: Float): Editor; fun putStringSet(k: String, v: Set<String>?): Editor; fun remove(k: String): Editor; fun clear(): Editor; fun apply(); fun commit(): Boolean }
}
class Prefs(val m: HashMap<String, Any?> = HashMap()) : SharedPreferences {
    override val all get() = HashMap(m)
    override fun contains(k: String) = k in m
    override fun getString(k: String, d: String?) = m[k] as String? ?: d
    override fun getBoolean(k: String, d: Boolean) = m[k] as Boolean? ?: d
    override fun getInt(k: String, d: Int) = m[k] as Int? ?: d
    override fun getFloat(k: String, d: Float) = m[k] as Float? ?: d
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: Set<String>?) = m[k] as Set<String>? ?: d
    override fun edit() = object : SharedPreferences.Editor { val ops = ArrayList<() -> Unit>()
        private fun p(k: String, v: Any?): SharedPreferences.Editor { ops += { if (v == null) m.remove(k) else m[k] = v }; return this }
        override fun putString(k: String, v: String?) = p(k, v); override fun putBoolean(k: String, v: Boolean) = p(k, v); override fun putInt(k: String, v: Int) = p(k, v)
        override fun putFloat(k: String, v: Float) = p(k, v); override fun putStringSet(k: String, v: Set<String>?) = p(k, v); override fun remove(k: String) = p(k, null)
        override fun clear(): SharedPreferences.Editor { ops += { m.clear() }; return this }
        override fun apply() { ops.forEach { it() } }; override fun commit(): Boolean { apply(); return true } }
}
class Context { val files = HashMap<String, Prefs>(); fun getSharedPreferences(n: String, mode: Int): SharedPreferences = files.getOrPut(n) { Prefs() }; companion object { const val MODE_PRIVATE = 0 } }
