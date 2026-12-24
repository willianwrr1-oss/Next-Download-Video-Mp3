package com.willian.nextdownload.data

import org.json.JSONArray
import org.json.JSONObject

data class Entry(val title: String, val uri: String, val mime: String, val info: String, val time: Long)

object History {
    fun all(): List<Entry> = runCatching {
        val a = JSONArray(Prefs.history)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Entry(o.getString("title"), o.getString("uri"), o.getString("mime"), o.optString("info"), o.optLong("time"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(entry: Entry) = save(listOf(entry) + all().take(199))

    @Synchronized
    fun remove(entry: Entry) = save(all() - entry)

    private fun save(list: List<Entry>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("title", it.title).put("uri", it.uri).put("mime", it.mime)
                .put("info", it.info).put("time", it.time))
        }
        Prefs.history = a.toString()
    }
}
