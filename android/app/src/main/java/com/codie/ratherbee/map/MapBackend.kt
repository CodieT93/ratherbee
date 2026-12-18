package com.codie.ratherbee.map

import android.os.Bundle
import android.view.ViewGroup

data class LatLngPoint(val lat: Double, val lng: Double)

interface MapBackend {
    fun attach(container: ViewGroup, savedInstanceState: Bundle?, initialCenter: LatLngPoint, onReady: () -> Unit)
    fun moveTo(point: LatLngPoint, zoom: Double = 15.0)
    fun currentCenter(): LatLngPoint?
    fun setActivePin(point: LatLngPoint?)
    fun setRouteOverlay(points: List<LatLngPoint>)
    fun setAttributionBottomMargin(bottomPx: Int)
    fun setOnCameraIdleOrMoveListener(listener: () -> Unit)
    fun setOnMapLoadFailedListener(listener: () -> Unit) {}
    fun retryLoad() {}
    fun onStart()
    fun onResume()
    fun onPause()
    fun onStop()
    fun onLowMemory()
    fun onSaveInstanceState(outState: Bundle)
    fun onDestroy()
}
