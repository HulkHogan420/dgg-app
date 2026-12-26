package local.dgg.app

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Your chat settings as the site keeps them: a list of [name, value] pairs. The site only takes the
 * whole list, so a change is put into a fresh copy and everything else goes back as it came.
 */
object SiteCopy {
    /** Null unless it is such a list, so an error page can never pass for empty settings. */
    fun read(text: String?): JSONArray? {
        val list = try {
            JSONArray(text ?: return null)
        } catch (e: JSONException) {
            return null
        }
        for (i in 0 until list.length()) {
            val pair = list.optJSONArray(i) ?: return null
            if (pair.length() != 2 || pair.opt(0) !is String) return null
        }
        return list
    }

    /** For an account that never saved any. The number is the site's version of the list. */
    fun empty() = JSONArray(listOf(JSONArray(listOf("schemaversion", 2))))

    // The ways a setting can change. [item] is what it is about, such as a name in a list.
    fun set(name: String, value: Boolean) = change("set", name).put("value", value)
    fun add(name: String, item: String) = change("add", name).put("item", item)
    fun remove(name: String, item: String) = change("remove", name).put("item", item)

    /** For lists that hold something about each name, such as the colour of a tag. */
    fun put(name: String, item: String, value: String) = change("put", name).put("item", item).put("value", value)
    fun drop(name: String, item: String) = change("drop", name).put("item", item)

    private fun change(how: String, name: String) = JSONObject().put("how", how).put("name", name)

    /** Adds [new] to the waiting changes. An older one about the same thing no longer matters. */
    fun plus(waiting: List<JSONObject>, new: JSONObject) = waiting.filterNot {
        it.getString("name") == new.getString("name") && same(new.getString("name"), it.optString("item"), new.optString("item"))
    } + new

    /** Emotes can differ only in capitals. Names and words can't. */
    private fun same(name: String, a: String, b: String) = a.equals(b, ignoreCase = name != "favoriteemotes")

    /** A new list with the [changes] made. [list] stays as it is. */
    fun with(list: JSONArray, changes: List<JSONObject>): JSONArray {
        val names = ArrayList<String>()
        val values = HashMap<String, Any?>()
        for (i in 0 until list.length()) {
            val pair = list.getJSONArray(i)
            val name = pair.getString(0)
            if (name !in values) names += name
            values[name] = pair.get(1)
        }
        for (change in changes) {
            val name = change.getString("name")
            val item = change.optString("item")
            if (name !in values) names += name
            val old = values[name] as? JSONArray ?: JSONArray()
            val parts = (0 until old.length()).map(old::get)
            fun key(part: Any?) = (part as? JSONArray)?.optString(0).orEmpty()
            values[name] = when (change.getString("how")) {
                "set" -> change.get("value")
                "add" -> if (parts.any { it is String && same(name, it, item) }) old else JSONArray(parts + item)
                "remove" -> JSONArray(parts.filterNot { it is String && same(name, it, item) })
                "put" -> {
                    val pair = JSONArray(listOf(item, change.getString("value")))
                    val at = parts.indexOfFirst { same(name, key(it), item) }
                    JSONArray(if (at < 0) parts + pair else parts.mapIndexed { i, part -> if (i == at) pair else part })
                }
                else -> JSONArray(parts.filterNot { same(name, key(it), item) })
            }
        }
        return JSONArray(names.map { JSONArray(listOf(it, values[it])) })
    }
}
