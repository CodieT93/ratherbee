package com.codie.ratherbee.search

import com.codie.ratherbee.map.LatLngPoint

data class SearchResult(val label: String, val point: LatLngPoint)

interface GeocoderBackend {
    suspend fun search(query: String): List<SearchResult>
}
