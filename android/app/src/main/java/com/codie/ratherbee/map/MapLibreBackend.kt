package com.codie.ratherbee.map

import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Free, zero-API-key monochrome map backend powered by MapLibre + Carto Dark Matter.
 */
class MapLibreBackend : MapBackend {
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var pendingPin: LatLngPoint? = null
    private var pendingRoute: List<LatLngPoint> = emptyList()
    private var pendingAttributionBottomPx: Int = 0
    private var cameraListener: (() -> Unit)? = null
    private var mapLoadFailedListener: (() -> Unit)? = null
    private var pendingInitialCenter: LatLngPoint? = null
    private var pendingOnReady: (() -> Unit)? = null

    companion object {
        private const val SRC_ROUTE_LINE = "ratherbee-route-line-src"
        private const val LYR_ROUTE_LINE = "ratherbee-route-line-lyr"
        private const val SRC_ROUTE_PTS = "ratherbee-route-pts-src"
        private const val LYR_ROUTE_PTS = "ratherbee-route-pts-lyr"
        private const val SRC_ACTIVE_PIN = "ratherbee-active-pin-src"
        private const val LYR_ACTIVE_HALO = "ratherbee-active-halo-lyr"
        private const val LYR_ACTIVE_PIN = "ratherbee-active-pin-lyr"
        private const val STYLE_URL = "https://basemaps.cartocdn.com/gl/dark-matter-gl-style/style.json"
    }

    override fun setOnMapLoadFailedListener(listener: () -> Unit) {
        mapLoadFailedListener = listener
    }

    override fun retryLoad() {
        val libreMap = map ?: return
        val center = pendingInitialCenter ?: return
        val ready = pendingOnReady ?: return
        loadStyle(libreMap, center, ready)
    }

    override fun attach(
        container: ViewGroup,
        savedInstanceState: Bundle?,
        initialCenter: LatLngPoint,
        onReady: () -> Unit
    ) {
        MapLibre.getInstance(container.context)
        pendingInitialCenter = initialCenter
        pendingOnReady = onReady
        val density = container.resources.displayMetrics.density
        if (pendingAttributionBottomPx == 0) {
            pendingAttributionBottomPx = (196 * density).toInt()
        }
        val view = MapView(container.context).apply {
            onCreate(savedInstanceState)
        }
        view.addOnDidFailLoadingMapListener {
            mapLoadFailedListener?.invoke()
        }
        container.addView(
            view,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        mapView = view
        view.getMapAsync { libreMap ->
            map = libreMap
            libreMap.addOnCameraMoveListener { cameraListener?.invoke() }
            libreMap.addOnCameraIdleListener { cameraListener?.invoke() }
            applyAttributionMargin(libreMap, density)
            loadStyle(libreMap, initialCenter, onReady)
        }
    }

    private fun loadStyle(libreMap: MapLibreMap, initialCenter: LatLngPoint, onReady: () -> Unit) {
        val density = mapView?.resources?.displayMetrics?.density ?: 2f
        libreMap.setStyle(STYLE_URL) { loadedStyle ->
            style = loadedStyle
            initOverlayLayers(loadedStyle)
            libreMap.cameraPosition = CameraPosition.Builder()
                .target(LatLng(initialCenter.lat, initialCenter.lng))
                .zoom(13.0)
                .build()
            applyAttributionMargin(libreMap, density)
            applyPin(pendingPin)
            applyRoute(pendingRoute)
            onReady()
        }
    }

    private fun applyAttributionMargin(libreMap: MapLibreMap, density: Float) {
        val left = (14 * density).toInt()
        libreMap.uiSettings.apply {
            setAttributionMargins(left, 0, 0, pendingAttributionBottomPx)
            setLogoMargins(left, 0, 0, pendingAttributionBottomPx)
        }
    }

    override fun setAttributionBottomMargin(bottomPx: Int) {
        pendingAttributionBottomPx = bottomPx
        val libreMap = map ?: return
        val density = mapView?.resources?.displayMetrics?.density ?: return
        applyAttributionMargin(libreMap, density)
    }

    override fun setOnCameraIdleOrMoveListener(listener: () -> Unit) {
        cameraListener = listener
    }

    private fun initOverlayLayers(s: Style) {
        s.addSource(GeoJsonSource(SRC_ROUTE_LINE))
        s.addLayer(
            LineLayer(LYR_ROUTE_LINE, SRC_ROUTE_LINE).withProperties(
                PropertyFactory.lineColor(Color.parseColor("#FACC15")),
                PropertyFactory.lineWidth(3.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )

        s.addSource(GeoJsonSource(SRC_ROUTE_PTS))
        s.addLayer(
            CircleLayer(LYR_ROUTE_PTS, SRC_ROUTE_PTS).withProperties(
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleColor(Color.parseColor("#F4F4F4")),
                PropertyFactory.circleStrokeColor(Color.parseColor("#171717")),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )

        s.addSource(GeoJsonSource(SRC_ACTIVE_PIN))
        s.addLayer(
            CircleLayer(LYR_ACTIVE_HALO, SRC_ACTIVE_PIN).withProperties(
                PropertyFactory.circleRadius(20f),
                PropertyFactory.circleColor(Color.parseColor("#FACC15")),
                PropertyFactory.circleOpacity(0.24f)
            )
        )
        s.addLayer(
            CircleLayer(LYR_ACTIVE_PIN, SRC_ACTIVE_PIN).withProperties(
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleColor(Color.parseColor("#FACC15")),
                PropertyFactory.circleStrokeColor(Color.parseColor("#171717")),
                PropertyFactory.circleStrokeWidth(3f)
            )
        )
    }

    override fun moveTo(point: LatLngPoint, zoom: Double) {
        map?.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lng), zoom)
        )
    }

    override fun currentCenter(): LatLngPoint? {
        val target = map?.cameraPosition?.target ?: return null
        return LatLngPoint(target.latitude, target.longitude)
    }

    override fun setActivePin(point: LatLngPoint?) {
        pendingPin = point
        applyPin(point)
    }

    override fun setRouteOverlay(points: List<LatLngPoint>) {
        pendingRoute = points
        applyRoute(points)
    }

    private fun applyPin(point: LatLngPoint?) {
        val s = style ?: return
        val src = s.getSourceAs<GeoJsonSource>(SRC_ACTIVE_PIN) ?: return
        if (point == null) {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        } else {
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(point.lng, point.lat)))
        }
    }

    private fun applyRoute(points: List<LatLngPoint>) {
        val s = style ?: return
        val lineSrc = s.getSourceAs<GeoJsonSource>(SRC_ROUTE_LINE) ?: return
        val ptsSrc = s.getSourceAs<GeoJsonSource>(SRC_ROUTE_PTS) ?: return
        if (points.isEmpty()) {
            lineSrc.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            ptsSrc.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            return
        }
        val geoPts = points.map { Point.fromLngLat(it.lng, it.lat) }
        ptsSrc.setGeoJson(FeatureCollection.fromFeatures(geoPts.map { Feature.fromGeometry(it) }))
        if (geoPts.size >= 2) {
            lineSrc.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(geoPts)))
        } else {
            lineSrc.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }

    override fun onStart() { mapView?.onStart() }
    override fun onResume() { mapView?.onResume() }
    override fun onPause() { mapView?.onPause() }
    override fun onStop() { mapView?.onStop() }
    override fun onLowMemory() { mapView?.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) { mapView?.onSaveInstanceState(outState) }
    override fun onDestroy() { mapView?.onDestroy() }
}
