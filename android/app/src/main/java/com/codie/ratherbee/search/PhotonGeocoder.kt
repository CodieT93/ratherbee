package com.codie.ratherbee.search

import com.codie.ratherbee.map.LatLngPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Free, zero-API-key geocoder using Photon (OpenStreetMap), with direct lat,lng support.
 */
class PhotonGeocoder : GeocoderBackend {
    override suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        // Direct "lat, lng" coordinate input
        val parts = trimmed.split(",").map { it.trim() }
        if (parts.size == 2) {
            val lat = parts[0].toDoubleOrNull()
            val lng = parts[1].toDoubleOrNull()
            if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
                return@withContext listOf(SearchResult("$lat, $lng", LatLngPoint(lat, lng)))
            }
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val conn = (URL("https://photon.komoot.io/api/?q=$encoded&limit=5").openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("User-Agent", "Ratherbee/1.0")
        }
        try {
            if (conn.responseCode != 200) return@withContext emptyList()

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val features = JSONObject(body).optJSONArray("features") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until features.length()) {
                    val feat = features.getJSONObject(i)
                    val coords = feat.getJSONObject("geometry").getJSONArray("coordinates")
                    val lng = coords.getDouble(0)
                    val lat = coords.getDouble(1)
                    val props = feat.optJSONObject("properties")
                    val name = listOfNotNull(
                        props?.optString("name")?.takeIf { it.isNotBlank() },
                        props?.optString("city")?.takeIf { it.isNotBlank() },
                        props?.optString("country")?.takeIf { it.isNotBlank() }
                    ).distinct().joinToString(", ").ifBlank { "$lat, $lng" }
                    add(SearchResult(name, LatLngPoint(lat, lng)))
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
