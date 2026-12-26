package org.json
// Stand-in with the behaviour of Android's own.
class JSONException(m: String) : Exception(m)
private fun wrap(o: Any?): Any = when (o) { null -> JSONObject.NULL; is Collection<*> -> JSONArray(o); else -> o }
private fun q(s: String) = buildString { append('"'); for (c in s) when { c == '"' || c == '\\' || c == '/' -> append('\\').append(c); c == '\n' -> append("\\n"); c < ' ' -> append("\\u%04x".format(c.code)); else -> append(c) }; append('"') }
private fun out(o: Any?): String = when (o) { is String -> q(o); else -> o.toString() }
class JSONArray() {
    private val v = ArrayList<Any?>()
    constructor(c: Collection<*>?) : this() { c?.forEach { v.add(wrap(it)) } }
    constructor(t: String) : this() { val r = P(t).top(); if (r !is JSONArray) throw JSONException("no array"); v.addAll(r.v) }
    fun length() = v.size
    fun get(i: Int): Any = v.getOrNull(i) ?: throw JSONException("none")
    fun opt(i: Int): Any? = v.getOrNull(i)
    fun getJSONArray(i: Int) = get(i) as? JSONArray ?: throw JSONException("type")
    fun optJSONArray(i: Int) = opt(i) as? JSONArray
    fun optJSONObject(i: Int) = opt(i) as? JSONObject
    fun getString(i: Int) = get(i).toString()
    fun optString(i: Int) = opt(i)?.toString() ?: ""
    fun put(o: Any?): JSONArray { v.add(o); return this }
    override fun toString() = v.joinToString(",", "[", "]") { out(it) }
}
class JSONObject() {
    private val m = LinkedHashMap<String, Any>()
    constructor(t: String) : this() { val r = P(t).top() as? JSONObject ?: throw JSONException("no object"); m.putAll(r.m) }
    fun put(k: String, o: Any?): JSONObject { if (o == null) m.remove(k) else m[k] = o; return this }
    fun get(k: String): Any = m[k] ?: throw JSONException("no $k")
    fun getString(k: String) = get(k).toString()
    fun optString(k: String) = m[k]?.toString() ?: ""
    override fun toString() = m.entries.joinToString(",", "{", "}") { q(it.key) + ":" + out(it.value) }
    companion object { @JvmField val NULL: Any = object { override fun toString() = "null" } }
}
class P(private val t: String) {
    private var i = 0
    private fun ws() { while (i < t.length && t[i].isWhitespace()) i++ }
    private fun bad(): Nothing = throw JSONException("bad at $i")
    fun top(): Any = one()
    private fun one(): Any {
        ws(); if (i >= t.length) bad()
        when (val c = t[i]) {
            '[' -> { i++; val a = JSONArray(); ws(); if (t.getOrNull(i) == ']') { i++; return a }
                while (true) { a.put(one()); ws(); when (t.getOrNull(i++)) { ',' -> {}; ']' -> return a; else -> bad() } } }
            '{' -> { i++; val o = JSONObject(); ws(); if (t.getOrNull(i) == '}') { i++; return o }
                while (true) { ws(); val k = str(); ws(); if (t.getOrNull(i++) != ':') bad(); o.put(k, one()); ws(); when (t.getOrNull(i++)) { ',' -> {}; '}' -> return o; else -> bad() } } }
            '"' -> return str()
            else -> { val s = i; while (i < t.length && t[i] !in ",]} \n") i++; val w = t.substring(s, i)
                return when (w) { "null" -> JSONObject.NULL; "true" -> true; "false" -> false; else -> w.toIntOrNull() ?: w.toDoubleOrNull() ?: if (c == '<') bad() else w } }
        }
    }
    private fun str(): String { if (t.getOrNull(i) != '"') bad(); i++; val b = StringBuilder()
        while (true) { val c = t.getOrNull(i++) ?: bad(); when (c) { '"' -> return b.toString()
            '\\' -> when (val e = t[i++]) { 'n' -> b.append('\n'); 'u' -> { b.append(t.substring(i, i + 4).toInt(16).toChar()); i += 4 }; else -> b.append(e) }; else -> b.append(c) } } }
}
