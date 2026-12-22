package com.spotlock.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SpotStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("spotlock", Context.MODE_PRIVATE)

    fun load(): List<Spot> {
        val raw = prefs.getString(KEY_SPOTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Spot(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    lat = o.optDouble("lat"),
                    lon = o.optDouble("lon"),
                    address = o.optString("address")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(spots: List<Spot>) {
        val arr = JSONArray()
        spots.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("lat", s.lat)
                    .put("lon", s.lon)
                    .put("address", s.address)
            )
        }
        prefs.edit().putString(KEY_SPOTS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_SPOTS = "spots_json"
    }
}
