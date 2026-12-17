package com.codie.ratherbee.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedPlace(val id: String, val name: String, val lat: Double, val lng: Double)

class BookmarkStore(context: Context) {
    private val prefs = context.getSharedPreferences("ratherbee_bookmarks", Context.MODE_PRIVATE)

    fun list(): List<SavedPlace> {
        val raw = prefs.getString("items", "[]") ?: "[]"
        val arr = JSONArray(raw)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    SavedPlace(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        lat = obj.getDouble("lat"),
                        lng = obj.getDouble("lng")
                    )
                )
            }
        }
    }

    fun add(name: String, lat: Double, lng: Double) {
        val current = list().toMutableList()
        current.add(0, SavedPlace(System.currentTimeMillis().toString(), name, lat, lng))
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
