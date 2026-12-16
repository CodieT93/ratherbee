package com.codie.ratherbee

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.codie.ratherbee.data.BookmarkStore
import com.codie.ratherbee.databinding.ActivityMainBinding
import com.codie.ratherbee.map.LatLngPoint
import com.codie.ratherbee.map.MapBackend
import com.codie.ratherbee.map.MapLibreBackend
import com.codie.ratherbee.search.GeocoderBackend
import com.codie.ratherbee.search.PhotonGeocoder
import com.codie.ratherbee.service.MockLocationService
import com.codie.ratherbee.ui.BookmarksSheet
import com.codie.ratherbee.ui.JoystickOverlay
import com.codie.ratherbee.ui.PermissionsSheet
import com.codie.ratherbee.ui.RouteSheet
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

    private val serviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != MockLocationService.ACTION_STATE_CHANGED) return
            val running = intent.getBooleanExtra(MockLocationService.EXTRA_RUNNING, false)
            val error = intent.getStringExtra(MockLocationService.EXTRA_ERROR)
            if (error != null) {
                Toast.makeText(this@MainActivity, error, Toast.LENGTH_LONG).show()
                if (error.contains("Mock Location", ignoreCase = true) || error.contains("permission", ignoreCase = true)) {
                    permissionsSheet.show()
                }
            }
            if (!running) {
                mapBackend.setActivePin(null)
                binding.statusText.text = error ?: "Stopped"
            } else {
                val lat = intent.getDoubleExtra(MockLocationService.EXTRA_LAT, 0.0)
                val lng = intent.getDoubleExtra(MockLocationService.EXTRA_LNG, 0.0)
                val pt = LatLngPoint(lat, lng)
                dropAndRememberPin(pt)
                binding.statusText.text = "Mocking: %.5f, %.5f".format(lat, lng)
            }
        }
    }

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
                if (!ensureMockReady()) return@RouteSheet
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

        val startPoint = MockLocationService.activePoint ?: loadLastPin() ?: LatLngPoint(-31.9505, 115.8605)
        mapBackend.attach(
            container = binding.mapContainer,
            savedInstanceState = savedInstanceState,
            initialCenter = startPoint
        ) {
            syncServiceStateToUi(startPoint)
        }

        binding.btnStart.setOnClickListener {
            if (!ensureMockReady()) return@setOnClickListener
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
            stopService(Intent(this, MockLocationService::class.java))
            mapBackend.setActivePin(null)
            mapBackend.setRouteOverlay(emptyList())
            binding.statusText.text = "Stopped"
        }

        binding.btnPermissions.setOnClickListener { permissionsSheet.show() }
        binding.btnBookmarks.setOnClickListener { bookmarksSheet.show() }
        binding.btnRoute.setOnClickListener { routeSheet.show() }
        binding.btnJoystick.setOnClickListener {
            joystickOverlay.toggle { ensureMockReady() }
        }

        binding.btnSearch.setOnClickListener { runSearch() }
        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else false
        }
    }

    private fun ensureMockReady(): Boolean {
        if (permissionsSheet.hasRequiredMockPermissions()) return true
        Toast.makeText(this, "Complete location & mock app setup first", Toast.LENGTH_SHORT).show()
        permissionsSheet.show()
        return false
    }

    private fun syncServiceStateToUi(fallbackPoint: LatLngPoint? = null) {
        val active = MockLocationService.activePoint
        if (MockLocationService.isRunning && active != null) {
            mapBackend.setActivePin(active)
            binding.statusText.text = "Mocking: %.5f, %.5f".format(active.lat, active.lng)
        } else if (fallbackPoint != null && prefs.getBoolean("has_last", false)) {
            mapBackend.setActivePin(fallbackPoint)
            binding.statusText.text = "Ready — pan map and tap Start Mock"
        } else {
            mapBackend.setActivePin(null)
            binding.statusText.text = "Ready — pan map and tap Start Mock"
        }
    }

    private fun runSearch() {
        val query = binding.searchInput.text?.toString().orEmpty()
        if (query.isBlank()) return
        scope.launch {
            val result = runCatching { geocoder.search(query) }
            if (result.isFailure) {
                Toast.makeText(this@MainActivity, "Search failed — check connection", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val first = result.getOrNull()?.firstOrNull()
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

    override fun onStart() {
        super.onStart()
        mapBackend.onStart()
        ContextCompat.registerReceiver(
            this,
            serviceStateReceiver,
            IntentFilter(MockLocationService.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onResume() {
        super.onResume()
        mapBackend.onResume()
        permissionsSheet.refresh()
        syncServiceStateToUi()
    }

    override fun onPause() { mapBackend.onPause(); super.onPause() }
    override fun onStop() {
        runCatching { unregisterReceiver(serviceStateReceiver) }
        mapBackend.onStop()
        super.onStop()
    }
    override fun onLowMemory() { super.onLowMemory(); mapBackend.onLowMemory() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapBackend.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        scope.cancel()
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
