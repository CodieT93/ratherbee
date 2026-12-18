package com.codie.ratherbee

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.codie.ratherbee.data.BookmarkStore
import com.codie.ratherbee.databinding.ActivityMainBinding
import com.codie.ratherbee.map.LatLngPoint
import com.codie.ratherbee.map.MapBackend
import com.codie.ratherbee.map.MapLibreBackend
import com.codie.ratherbee.search.GeocoderBackend
import com.codie.ratherbee.search.PhotonGeocoder
import com.codie.ratherbee.service.MockLocationService
import com.codie.ratherbee.service.RouteStepper
import com.codie.ratherbee.ui.BookmarksSheet
import com.codie.ratherbee.ui.JoystickOverlay
import com.codie.ratherbee.ui.PermissionsSheet
import com.codie.ratherbee.ui.RouteSheet
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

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
    private var pulseAnimator: ObjectAnimator? = null
    private var bottomInsetPx: Int = 0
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
            } else {
                val lat = intent.getDoubleExtra(MockLocationService.EXTRA_LAT, 0.0)
                val lng = intent.getDoubleExtra(MockLocationService.EXTRA_LNG, 0.0)
                dropAndRememberPin(LatLngPoint(lat, lng))
            }
            renderMockState()
        }
    }

    private val importGpxLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        scope.launch {
            val xml = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val maxBytes = 5 * 1024 * 1024
                        val baos = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            total += read
                            if (total > maxBytes) error("GPX file exceeds 5 MB limit")
                            baos.write(buf, 0, read)
                        }
                        baos.toString(Charsets.UTF_8.name())
                    }
                }.getOrNull()
            }
            if (xml != null) {
                routeSheet.loadGpxXml(xml)
            } else {
                Toast.makeText(this@MainActivity, "Failed to read GPX file (max 5 MB)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val exportGpxLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(pendingGpxExport) }
                ?: error("Unable to open output stream")
        }.onSuccess {
            Snackbar.make(binding.rootCoordinator, "GPX exported", Snackbar.LENGTH_SHORT).show()
        }.onFailure {
            Snackbar.make(binding.rootCoordinator, "Failed to export GPX", Snackbar.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupInsetsAndAttribution()

        permissionsSheet = PermissionsSheet(this)
        joystickOverlay = JoystickOverlay(this) { showing ->
            updateJoystickTile(showing)
        }

        bookmarksSheet = BookmarksSheet(
            context = this,
            store = BookmarkStore(this),
            currentCenterProvider = { mapBackend.currentCenter() },
            onSelect = { place ->
                val pt = LatLngPoint(place.lat, place.lng)
                mapBackend.moveTo(pt)
                dropAndRememberPin(pt)
                renderMockState()
            },
            onRequestSearch = { focusSearchInput() },
            onRequestPasteCoords = { pasteCoordsIntoSearch() }
        )

        routeSheet = RouteSheet(
            context = this,
            currentCenterProvider = { mapBackend.currentCenter() },
            onWaypointsChanged = { pts ->
                mapBackend.setRouteOverlay(pts)
            },
            onStartRoute = { points, speedMps, loop, drift ->
                if (!ensureMockReady()) return@RouteSheet false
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
                renderMockState()
                true
            },
            onRequestImportGpx = { importGpxLauncher.launch(arrayOf("*/*")) },
            onRequestExportGpx = { xml ->
                pendingGpxExport = xml
                exportGpxLauncher.launch("ratherbee-route.gpx")
            }
        )

        val startPoint = MockLocationService.activePoint ?: loadLastPin() ?: LatLngPoint(-31.9505, 115.8605)
        mapBackend.setOnCameraIdleOrMoveListener {
            renderMockState()
        }
        mapBackend.setOnMapLoadFailedListener {
            runOnUiThread { binding.mapErrorBanner.visibility = View.VISIBLE }
        }
        binding.btnRetryMap.setOnClickListener {
            binding.mapErrorBanner.visibility = View.GONE
            mapBackend.retryLoad()
        }
        mapBackend.attach(
            container = binding.mapContainer,
            savedInstanceState = savedInstanceState,
            initialCenter = startPoint
        ) {
            binding.mapErrorBanner.visibility = View.GONE
            if (MockLocationService.isRunning && MockLocationService.activePoint != null) {
                mapBackend.setActivePin(MockLocationService.activePoint)
            } else if (prefs.getBoolean("has_last", false)) {
                mapBackend.setActivePin(startPoint)
            }
            renderMockState()
        }

        binding.btnQuickStop.setOnClickListener {
            stopService(Intent(this, MockLocationService::class.java))
            mapBackend.setActivePin(null)
            mapBackend.setRouteOverlay(emptyList())
            renderMockState()
        }

        binding.btnMockToggle.setOnClickListener {
            val running = MockLocationService.isRunning
            val movedAway = isPannedAwayFromMock()
            if (running && !movedAway) {
                stopService(Intent(this, MockLocationService::class.java))
                mapBackend.setActivePin(null)
                mapBackend.setRouteOverlay(emptyList())
                renderMockState()
            } else {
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
                renderMockState()
            }
        }

        binding.statusCard.setOnClickListener {
            val coords = binding.statusCoords.text?.toString().orEmpty()
            if (coords.isBlank()) return@setOnClickListener
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Coordinates", coords))
            Snackbar.make(binding.rootCoordinator, "Copied $coords", Snackbar.LENGTH_SHORT).show()
        }

        binding.btnPermissions.setOnClickListener { permissionsSheet.show() }
        binding.btnBookmarks.setOnClickListener { bookmarksSheet.show() }
        binding.btnRoute.setOnClickListener { routeSheet.show() }
        binding.btnJoystick.setOnClickListener {
            joystickOverlay.toggle { ensureMockReady() }
        }

        binding.btnClearSearch.setOnClickListener {
            binding.searchInput.setText("")
        }
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                binding.btnClearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        binding.searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else false
        }

        updateJoystickTile(joystickOverlay.isShowing)
        renderMockState()

        if (!prefs.getBoolean("first_run_shown", false)) {
            prefs.edit().putBoolean("first_run_shown", true).apply()
            if (!permissionsSheet.hasRequiredMockPermissions()) {
                permissionsSheet.show()
            }
        }
    }

    private fun setupInsetsAndAttribution() {
        val baseTopPad = (12 * resources.displayMetrics.density).toInt()
        val baseDockMargin = (16 * resources.displayMetrics.density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootCoordinator) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topStack.updatePadding(top = baseTopPad + sysBars.top)
            bottomInsetPx = sysBars.bottom
            binding.bottomDock.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = baseDockMargin + sysBars.bottom
            }
            insets
        }

        binding.bottomDock.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val extra = (10 * resources.displayMetrics.density).toInt()
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
            val dockBottomMargin = lp?.bottomMargin ?: (baseDockMargin + bottomInsetPx)
            mapBackend.setAttributionBottomMargin(v.height + dockBottomMargin + extra)
        }
    }

    private fun isPannedAwayFromMock(): Boolean {
        val active = MockLocationService.activePoint ?: return false
        val center = mapBackend.currentCenter() ?: return false
        return RouteStepper.haversineMeters(active.lat, active.lng, center.lat, center.lng) > 15.0
    }

    private fun renderMockState() {
        val running = MockLocationService.isRunning
        val active = MockLocationService.activePoint
        val center = mapBackend.currentCenter()
        val movedAway = running && isPannedAwayFromMock()

        // Crosshair visibility: single marker when centred & mocking
        when {
            !running -> {
                binding.crosshair.visibility = View.VISIBLE
                binding.crosshair.alpha = 1f
            }
            movedAway -> {
                binding.crosshair.visibility = View.VISIBLE
                binding.crosshair.alpha = 0.65f
            }
            else -> {
                binding.crosshair.visibility = View.INVISIBLE
            }
        }

        // Status pill
        val displayPt = if (running && !movedAway && active != null) active else (center ?: active ?: loadLastPin())
        if (displayPt != null) {
            binding.statusCoords.text = String.format(Locale.US, "%.5f, %.5f", displayPt.lat, displayPt.lng)
        }
        if (running) {
            binding.statusLabel.text = "MOCKING"
            binding.statusLabel.setTextColor(getColor(R.color.accent))
            binding.statusCard.strokeColor = getColor(R.color.accent)
            binding.statusDot.visibility = View.VISIBLE
            startPulseIfAllowed()
        } else {
            binding.statusLabel.text = "READY"
            binding.statusLabel.setTextColor(getColor(R.color.text_secondary))
            binding.statusCard.strokeColor = getColor(R.color.outline)
            binding.statusDot.visibility = View.GONE
            stopPulse()
        }
        binding.statusCard.contentDescription = "${binding.statusLabel.text} ${binding.statusCoords.text}, tap to copy coordinates"
        binding.btnQuickStop.visibility = if (running && movedAway) View.VISIBLE else View.GONE

        // Stateful primary CTA
        val b = binding.btnMockToggle
        val accent = ColorStateList.valueOf(getColor(R.color.accent))
        val onAccent = getColor(R.color.on_accent)
        when {
            !running -> {
                b.text = "Start Mock"
                b.setIconResource(R.drawable.ic_play)
                b.iconTint = ColorStateList.valueOf(onAccent)
                b.backgroundTintList = accent
                b.setTextColor(onAccent)
                b.strokeWidth = 0
            }
            movedAway -> {
                b.text = "Move Mock Here"
                b.setIconResource(R.drawable.ic_play)
                b.iconTint = ColorStateList.valueOf(onAccent)
                b.backgroundTintList = accent
                b.setTextColor(onAccent)
                b.strokeWidth = 0
            }
            else -> {
                val danger = getColor(R.color.danger)
                b.text = "Stop Mock"
                b.setIconResource(R.drawable.ic_stop)
                b.iconTint = ColorStateList.valueOf(danger)
                b.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
                b.setTextColor(danger)
                b.strokeColor = ColorStateList.valueOf(danger)
                b.strokeWidth = (1.5f * resources.displayMetrics.density).toInt()
            }
        }
    }

    private fun startPulseIfAllowed() {
        val scale = runCatching {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        if (scale == 0f) {
            binding.statusDot.alpha = 1f
            return
        }
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ObjectAnimator.ofFloat(binding.statusDot, View.ALPHA, 1f, 0.25f).apply {
            duration = 800L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        binding.statusDot.alpha = 1f
    }

    private fun updateJoystickTile(showing: Boolean) {
        binding.btnJoystick.backgroundTintList = ColorStateList.valueOf(
            getColor(if (showing) R.color.accent_tint_selected else R.color.bg_surface_2)
        )
        binding.btnJoystick.strokeColor = ColorStateList.valueOf(
            getColor(if (showing) R.color.accent else R.color.outline)
        )
    }

    private fun focusSearchInput() {
        binding.searchInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(binding.searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun pasteCoordsIntoSearch() {
        val text = runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty()
            } else {
                ""
            }
        }.getOrDefault("")

        if (text.isNotEmpty()) {
            binding.searchInput.setText(text)
            binding.searchInput.setSelection(text.length)
            if (PhotonGeocoder.parseCoordinates(text) != null) {
                runSearch()
            } else {
                focusSearchInput()
            }
        } else {
            focusSearchInput()
        }
    }

    private fun ensureMockReady(): Boolean {
        if (permissionsSheet.hasRequiredMockPermissions()) return true
        Toast.makeText(this, "Complete location & mock app setup first", Toast.LENGTH_SHORT).show()
        permissionsSheet.show()
        return false
    }

    private fun runSearch() {
        val query = binding.searchInput.text?.toString().orEmpty()
        if (query.isBlank()) return
        scope.launch {
            binding.searchProgress.visibility = View.VISIBLE
            val result = try {
                runCatching { geocoder.search(query) }
            } finally {
                binding.searchProgress.visibility = View.GONE
            }
            if (result.isFailure) {
                Toast.makeText(this@MainActivity, "Search failed — check connection", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val matches = result.getOrNull().orEmpty()
            when {
                matches.isEmpty() -> {
                    Toast.makeText(this@MainActivity, "No results found", Toast.LENGTH_SHORT).show()
                }
                matches.size == 1 -> {
                    val first = matches[0]
                    mapBackend.moveTo(first.point)
                    dropAndRememberPin(first.point)
                    renderMockState()
                }
                else -> {
                    val labels = matches.map { it.label }.toTypedArray()
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle("Select location")
                        .setItems(labels) { _, which ->
                            val picked = matches[which]
                            mapBackend.moveTo(picked.point)
                            dropAndRememberPin(picked.point)
                            renderMockState()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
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
        updateJoystickTile(joystickOverlay.isShowing)
        renderMockState()
    }

    override fun onPause() { mapBackend.onPause(); super.onPause() }
    override fun onStop() {
        stopPulse()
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
        stopPulse()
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
