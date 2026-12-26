package com.yuanbao.gameboost

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Session(
    val pkg: String,
    val label: String,
    val start: Long,
    val end: Long,
    val peakTemp: Float,
    val avgCpuMhz: Int
) {
    val durationMs get() = end - start
}

object SessionStore {
    private const val PREF = "sessions"
    private const val KEY = "list"

    fun save(context: Context, s: Session) {
        val arr = loadRaw(context)
        arr.put(JSONObject().apply {
            put("pkg", s.pkg); put("label", s.label)
            put("start", s.start); put("end", s.end)
            put("peakTemp", s.peakTemp.toDouble()); put("avgCpu", s.avgCpuMhz)
        })
        while (arr.length() > 300) arr.remove(0)
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    fun all(context: Context): List<Session> {
        val arr = loadRaw(context)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Session(
                o.optString("pkg"), o.optString("label"),
                o.optLong("start"), o.optLong("end"),
                o.optDouble("peakTemp", 0.0).toFloat(), o.optInt("avgCpu")
            )
        }.reversed()
    }

    private fun loadRaw(context: Context): JSONArray {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
    }
}
