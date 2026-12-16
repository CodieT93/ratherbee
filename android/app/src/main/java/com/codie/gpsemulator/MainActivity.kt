package com.codie.gpsemulator

import android.content.Intent
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.codie.gpsemulator.data.BookmarkStore
import com.codie.gpsemulator.databinding.ActivityMainBinding
import com.codie.gpsemulator.map.LatLngPoint
import com.codie.gpsemulator.map.MapBackend
import com.codie.gpsemulator.map.MapLibreBackend
import com.codie.gpsemulator.search.GeocoderBackend
import com.codie.gpsemulator.search.PhotonGeocoder
import com.codie.gpsemulator.service.MockLocationService
import com.codie.gpsemulator.ui.BookmarksSheet
import com.codie.gpsemulator.ui.JoystickOverlay
import com.codie.gpsemulator.ui.PermissionsSheet
import com.codie.gpsemulator.ui.RouteSheet
import com.codie.gpsemulator.updater.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val mapBackend: MapBackend = MapLibreBackend()
    private val geocoder: GeocoderBackend = PhotonGeocoder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var permissionsSheet: PermissionsSheet
    private lateinit var bookmarksSheet: BookmarksSheet
    private lateinit var routeSheet: RouteSheet
    private lateinit var joystickOverlay: JoystickOverlay
    private var pendingGpxExport: String = ""
    private val prefs by lazy { getSharedPreferences("ratherbee_prefs", MODE_PRIVATE) }

    private val importGpxLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.let { xml ->
            routeSheet.loadGpxXml(xml)
        }
    }

    private val exportGpxLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(pendingGpxExport) }
            Toast.makeText(this, "GPX exported", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        permissionsSheet = PermissionsSheet(this)
        joystickOverlay = JoystickOverlay(this)

        bookmarksSheet = BookmarksSheet(
            context = this,
            store = BookmarkStore(this),
            currentCenterProvider = { mapBackend.currentCenter() },
            onSelect = { place ->
                val pt = LatLngPoint(place.lat, place.lng)
                mapBackend.moveTo(pt)
                dropAndRememberPin(pt)
                binding.statusText.text = place.name
            }
        )

        routeSheet = RouteSheet(
            context = this,
            currentCenterProvider = { mapBackend.currentCenter() },
            onWaypointsChanged = { pts ->
                mapBackend.setRouteOverlay(pts)
            },
            onStartRoute = { points, speedMps, loop, drift ->
                val intent = Intent(this, MockLocationService::class.java).apply {
                    action = MockLocationService.ACTION_START_ROUTE
                    putExtra(MockLocationService.EXTRA_LATS, points.map { it.lat }.toDoubleArray())
                    putExtra(MockLocationService.EXTRA_LNGS, points.map { it.lng }.toDoubleArray())
                    putExtra(MockLocationService.EXTRA_SPEED_MPS, speedMps)
                    putExtra(MockLocationService.EXTRA_LOOP, loop)
                    putExtra(MockLocationService.EXTRA_DRIFT, drift)
                }
                ContextCompat.startForegroundService(this, intent)
                mapBackend.setRouteOverlay(points)
                dropAndRememberPin(points.firstOrNull())
                binding.statusText.text = "Route active (${points.size} pts)"
            },
            onRequestImportGpx = { importGpxLauncher.launch(arrayOf("*/*")) },
            onRequestExportGpx = { xml ->
                pendingGpxExport = xml
                exportGpxLauncher.launch("ratherbee-route.gpx")
            }
        )

        val startPoint = loadLastPin() ?: LatLngPoint(-31.9505, 115.8605)
        mapBackend.attach(
            container = binding.mapContainer,
            savedInstanceState = savedInstanceState,
            initialCenter = startPoint
        ) {
            if (prefs.getBoolean("has_last", false)) {
                mapBackend.setActivePin(startPoint)
            }
            binding.statusText.text = "Ready — pan map and tap Start Mock"
        }

        binding.btnStart.setOnClickListener {
            val center = mapBackend.currentCenter() ?: return@setOnClickListener
            val intent = Intent(this, MockLocationService::class.java).apply {
                action = MockLocationService.ACTION_START
                putExtra(MockLocationService.EXTRA_LAT, center.lat)
                putExtra(MockLocationService.EXTRA_LNG, center.lng)
                putExtra(MockLocationService.EXTRA_DRIFT, routeSheet.isDriftEnabled)
            }
            ContextCompat.startForegroundService(this, intent)
            dropAndRememberPin(center)
            binding.statusText.text = "Mocking: %.5f, %.5f".format(center.lat, center.lng)
        }

        binding.btnStop.setOnClickListener {
            startService(Intent(this, MockLocationService::class.java).apply {
                action = MockLocationService.ACTION_STOP
            })
            mapBackend.setActivePin(null)
            binding.statusText.text = "Stopped"
        }

        binding.btnPermissions.setOnClickListener { permissionsSheet.show() }
        binding.btnBookmarks.setOnClickListener { bookmarksSheet.show() }
        binding.btnRoute.setOnClickListener { routeSheet.show() }
        binding.btnJoystick.setOnClickListener { joystickOverlay.toggle() }

        binding.btnSearch.setOnClickListener { runSearch() }
        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else false
        }

        UpdateChecker.checkAndPrompt(this)
    }

    private fun runSearch() {
        val query = binding.searchInput.text?.toString().orEmpty()
        if (query.isBlank()) return
        scope.launch {
            val results = runCatching { geocoder.search(query) }.getOrDefault(emptyList())
            val first = results.firstOrNull()
            if (first != null) {
                mapBackend.moveTo(first.point)
                dropAndRememberPin(first.point)
                binding.statusText.text = first.label
            } else {
                Toast.makeText(this@MainActivity, "No results found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun dropAndRememberPin(point: LatLngPoint?) {
        mapBackend.setActivePin(point)
        if (point != null) {
            prefs.edit()
                .putBoolean("has_last", true)
                .putString("last_lat", point.lat.toString())
                .putString("last_lng", point.lng.toString())
                .apply()
        }
    }

    private fun loadLastPin(): LatLngPoint? {
        if (!prefs.getBoolean("has_last", false)) return null
        val lat = prefs.getString("last_lat", null)?.toDoubleOrNull() ?: return null
        val lng = prefs.getString("last_lng", null)?.toDoubleOrNull() ?: return null
        return LatLngPoint(lat, lng)
    }

    override fun onStart() { super.onStart(); mapBackend.onStart() }
    override fun onResume() {
        super.onResume()
        mapBackend.onResume()
        permissionsSheet.refresh()
    }
    override fun onPause() { mapBackend.onPause(); super.onPause() }
    override fun onStop() { mapBackend.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapBackend.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapBackend.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        scope.cancel()
        joystickOverlay.hide()
        mapBackend.onDestroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissionsSheet.refresh()
    }
}
