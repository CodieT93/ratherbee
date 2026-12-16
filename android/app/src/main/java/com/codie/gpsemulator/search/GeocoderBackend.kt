package com.codie.gpsemulator.search

import com.codie.gpsemulator.map.LatLngPoint

data class SearchResult(val label: String, val point: LatLngPoint)

interface GeocoderBackend {
    suspend fun search(query: String): List<SearchResult>
}
