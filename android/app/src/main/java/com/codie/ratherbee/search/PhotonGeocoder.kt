package com.codie.ratherbee.search

import com.codie.ratherbee.map.LatLngPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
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
        parseCoordinates(trimmed)?.let { pt ->
            return@withContext listOf(SearchResult("${pt.lat}, ${pt.lng}", pt))
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val conn = (URL("https://photon.komoot.io/api/?q=$encoded&limit=5").openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("User-Agent", "Ratherbee/1.0")
        }
        try {
            if (conn.responseCode != 200) {
                throw java.io.IOException("Geocoder HTTP ${conn.responseCode}")
            }

            val body = readTextBounded(conn.inputStream, MAX_RESPONSE_BYTES)
            val features = JSONObject(body).optJSONArray("features") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until features.length()) {
                    val feat = features.getJSONObject(i)
                    val coords = feat.getJSONObject("geometry").getJSONArray("coordinates")
                    val lng = coords.getDouble(0)
                    val lat = coords.getDouble(1)
                    if (!lat.isFinite() || !lng.isFinite() || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                        continue
                    }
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

    private fun readTextBounded(input: InputStream, maxBytes: Int): String {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("Geocoder response exceeded $maxBytes bytes")
            baos.write(buf, 0, read)
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 512 * 1024

        fun parseCoordinates(input: String): LatLngPoint? {
            val parts = input.trim().split(",").map { it.trim() }
            if (parts.size != 2) return null
            val lat = parts[0].toDoubleOrNull() ?: return null
            val lng = parts[1].toDoubleOrNull() ?: return null
            if (!lat.isFinite() || !lng.isFinite()) return null
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
            return LatLngPoint(lat, lng)
        }
    }
}
