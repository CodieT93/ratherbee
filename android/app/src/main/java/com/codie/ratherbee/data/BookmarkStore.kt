package com.codie.ratherbee.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedPlace(val id: String, val name: String, val lat: Double, val lng: Double)

class BookmarkStore(context: Context) {
    private val prefs = context.getSharedPreferences("ratherbee_bookmarks", Context.MODE_PRIVATE)

    fun list(): List<SavedPlace> {
        val raw = prefs.getString("items", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    runCatching {
                        val obj = arr.getJSONObject(i)
                        val lat = obj.getDouble("lat")
                        val lng = obj.getDouble("lng")
                        if (lat.isFinite() && lng.isFinite()) {
                            add(
                                SavedPlace(
                                    id = obj.getString("id"),
                                    name = obj.getString("name"),
                                    lat = lat,
                                    lng = lng
                                )
                            )
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun add(name: String, lat: Double, lng: Double) {
        val safeName = name.replace('\n', ' ').trim().take(100)
        val current = list().toMutableList()
        current.add(0, SavedPlace(System.currentTimeMillis().toString(), safeName, lat, lng))
        save(current)
    }

    fun restore(place: SavedPlace, index: Int = 0) {
        val current = list().toMutableList()
        if (current.none { it.id == place.id }) {
            current.add(index.coerceIn(0, current.size), place)
            save(current)
        }
    }

    fun delete(id: String) {
        save(list().filterNot { it.id == id })
    }

    private fun save(items: List<SavedPlace>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("lat", item.lat)
                    .put("lng", item.lng)
            )
        }
        prefs.edit().putString("items", arr.toString()).apply()
    }
}
