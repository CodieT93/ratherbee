package com.codie.ratherbee.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.codie.ratherbee.MainActivity
import com.codie.ratherbee.R
import com.codie.ratherbee.data.AppLog
import com.codie.ratherbee.map.LatLngPoint
import kotlin.random.Random

class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.codie.ratherbee.ACTION_START"
        const val ACTION_START_ROUTE = "com.codie.ratherbee.ACTION_START_ROUTE"
        const val ACTION_NUDGE = "com.codie.ratherbee.ACTION_NUDGE"
        const val ACTION_STOP = "com.codie.ratherbee.ACTION_STOP"
        const val ACTION_STATE_CHANGED = "com.codie.ratherbee.ACTION_STATE_CHANGED"

        const val EXTRA_LAT = "lat"
        const val EXTRA_LNG = "lng"
        const val EXTRA_LATS = "lats"
        const val EXTRA_LNGS = "lngs"
        const val EXTRA_SPEED_MPS = "speed_mps"
        const val EXTRA_LOOP = "loop"
        const val EXTRA_DRIFT = "drift"
        const val EXTRA_DLAT = "dlat"
        const val EXTRA_DLNG = "dlng"

        const val EXTRA_RUNNING = "running"
        const val EXTRA_ERROR = "error"

        private const val CHANNEL_ID = "location_mock_channel"
        private const val NOTIF_ID = 2484

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var activePoint: LatLngPoint? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null

    private var currentLat = 0.0
    private var currentLng = 0.0
    private var currentBearing = 0f
    private var currentSpeed = 0f

    private var routeStepper: RouteStepper? = null
    private var driftEnabled = true
    private var running = false
    private var tickCount = 0

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            routeStepper?.let { stepper ->
                val pt = stepper.step()
                currentLat = pt.lat
                currentLng = pt.lng
                currentBearing = stepper.bearing
                currentSpeed = stepper.speed
            }
            pushMockLocation(currentLat, currentLng, currentSpeed, currentBearing)
            tickCount++
            if (routeStepper != null && tickCount % 3 == 0) {
                updateNotification()
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopMocking()
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP -> {
                stopMocking()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_NUDGE -> {
                routeStepper = null
                if (!running) {
                    val fallback = loadSavedPin()
                    if (fallback == null) {
                        broadcastState(running = false, error = "Tap Start Mock on the map first")
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    currentLat = fallback.lat
                    currentLng = fallback.lng
                }
                currentSpeed = 1.4f
                currentLat = (currentLat + intent.getDoubleExtra(EXTRA_DLAT, 0.0)).coerceIn(-90.0, 90.0)
                currentLng = wrapLng(currentLng + intent.getDoubleExtra(EXTRA_DLNG, 0.0))
                if (!running) {
                    startForeground(NOTIF_ID, buildNotification(currentLat, currentLng))
                    if (!startMocking()) return START_NOT_STICKY
                } else {
                    pushMockLocation(currentLat, currentLng, currentSpeed, currentBearing)
                    updateNotification()
                    broadcastState(running = true)
                }
                return START_STICKY
            }
            ACTION_START_ROUTE -> {
                val lats = intent.getDoubleArrayExtra(EXTRA_LATS) ?: doubleArrayOf()
                val lngs = intent.getDoubleArrayExtra(EXTRA_LNGS) ?: doubleArrayOf()
                val points = lats.indices.takeWhile { it < lngs.size }.map { LatLngPoint(lats[it], lngs[it]) }
                if (points.size < 2) {
                    broadcastState(running = false, error = "Route requires at least 2 waypoints")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val rawSpeed = intent.getFloatExtra(EXTRA_SPEED_MPS, 1.4f)
                val speed = if (rawSpeed.isFinite() && rawSpeed > 0f) rawSpeed else 1.4f
                val loop = intent.getBooleanExtra(EXTRA_LOOP, true)
                driftEnabled = intent.getBooleanExtra(EXTRA_DRIFT, true)
                routeStepper = RouteStepper(points, speed, loop)
                currentLat = points[0].lat.coerceIn(-90.0, 90.0)
                currentLng = wrapLng(points[0].lng)
                currentSpeed = speed
                tickCount = 0
                startForeground(NOTIF_ID, buildNotification(currentLat, currentLng))
                if (!startMocking()) return START_NOT_STICKY
                return START_REDELIVER_INTENT
            }
            ACTION_START -> {
                routeStepper = null
                currentSpeed = 0f
                val rawLat = intent.getDoubleExtra(EXTRA_LAT, 0.0)
                val rawLng = intent.getDoubleExtra(EXTRA_LNG, 0.0)
                if (!rawLat.isFinite() || !rawLng.isFinite()) {
                    broadcastState(running = false, error = "Invalid coordinates")
                    stopSelf()
                    return START_NOT_STICKY
                }
                currentLat = rawLat.coerceIn(-90.0, 90.0)
                currentLng = wrapLng(rawLng)
                driftEnabled = intent.getBooleanExtra(EXTRA_DRIFT, true)
                tickCount = 0
                startForeground(NOTIF_ID, buildNotification(currentLat, currentLng))
                if (!startMocking()) return START_NOT_STICKY
                return START_REDELIVER_INTENT
            }
            else -> {
                stopMocking()
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun startMocking(): Boolean {
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!ensureTestProvider(LocationManager.GPS_PROVIDER)) {
            AppLog.log("SVC", "ensureTestProvider failed (mock app not enabled)")
            stopMocking(error = "Select Ratherbee as Mock Location App in Developer Options")
            stopSelf()
            return false
        }
        AppLog.log("SVC", "Mocking started (route=%s)".format(routeStepper != null))
        running = true
        isRunning = true
        activePoint = LatLngPoint(currentLat, currentLng)
        handler.removeCallbacks(tick)
        handler.post(tick)
        broadcastState(running = true)
        return true
    }

    private fun stopMocking(error: String? = null) {
        running = false
        isRunning = false
        activePoint = null
        handler.removeCallbacks(tick)
        try {
            locationManager?.removeTestProvider(LocationManager.GPS_PROVIDER)
        } catch (_: Throwable) {
        }
        broadcastState(running = false, error = error)
    }

    @android.annotation.SuppressLint("WrongConstant")
    private fun ensureTestProvider(provider: String): Boolean {
        val lm = locationManager ?: return false
        try {
            lm.removeTestProvider(provider)
        } catch (_: Throwable) {
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                lm.addTestProvider(
                    provider,
                    false, false, false, false, true, true, true,
                    ProviderProperties.POWER_USAGE_LOW,
                    ProviderProperties.ACCURACY_FINE
                )
            } else {
                @Suppress("DEPRECATION")
                lm.addTestProvider(
                    provider,
                    false, false, false, false, true, true, true,
                    android.location.Criteria.POWER_LOW,
                    android.location.Criteria.ACCURACY_FINE
                )
            }
            lm.setTestProviderEnabled(provider, true)
            true
        } catch (_: SecurityException) {
            false
        } catch (e: IllegalArgumentException) {
            AppLog.log("SVC", "ensureTestProvider IllegalArgumentException: ${e.message}")
            false
        }
    }

    private fun pushMockLocation(lat: Double, lng: Double, speed: Float, bearing: Float) {
        val lm = locationManager ?: return
        activePoint = LatLngPoint(lat, lng)
        val jitterLat = if (driftEnabled) Random.nextDouble(-0.000012, 0.000012) else 0.0
        val jitterLng = if (driftEnabled) Random.nextDouble(-0.000012, 0.000012) else 0.0
        try {
            val loc = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = lat + jitterLat
                longitude = lng + jitterLng
                altitude = if (driftEnabled) 15.0 + Random.nextDouble(-1.5, 1.5) else 15.0
                accuracy = if (driftEnabled) Random.nextDouble(2.5, 5.5).toFloat() else 3.0f
                this.speed = speed
                this.bearing = bearing
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            }
            lm.setTestProviderLocation(LocationManager.GPS_PROVIDER, loc)
        } catch (_: SecurityException) {
            AppLog.log("SVC", "SecurityException pushing mock location (revoked)")
            stopMocking(error = "Mock location permission was revoked")
            stopSelf()
        } catch (t: Throwable) {
            AppLog.log("SVC", "setTestProviderLocation error: ${t.message}")
        }
    }

    private fun loadSavedPin(): LatLngPoint? {
        val prefs = getSharedPreferences("ratherbee_prefs", MODE_PRIVATE)
        if (!prefs.getBoolean("has_last", false)) return null
        val lat = prefs.getString("last_lat", null)?.toDoubleOrNull() ?: return null
        val lng = prefs.getString("last_lng", null)?.toDoubleOrNull() ?: return null
        return LatLngPoint(lat, lng)
    }

    private fun wrapLng(lng: Double): Double {
        if (!lng.isFinite()) return 0.0
        val mod = ((lng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return if (mod == -180.0 && lng > 0) 180.0 else mod
    }

    private fun broadcastState(running: Boolean, error: String? = null) {
        val intent = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_RUNNING, running)
            putExtra(EXTRA_LAT, currentLat)
            putExtra(EXTRA_LNG, currentLng)
            if (error != null) putExtra(EXTRA_ERROR, error)
        }
        sendBroadcast(intent)
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(currentLat, currentLng))
    }

    private fun buildNotification(lat: Double, lng: Double): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Ratherbee", NotificationManager.IMPORTANCE_LOW)
            )
        }

        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, MockLocationService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val statusLine = if (routeStepper?.finished == true) {
            "Route finished — %.5f, %.5f".format(lat, lng)
        } else {
            "%.5f, %.5f".format(lat, lng)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_crosshair)
            .setContentTitle("Ratherbee Active")
            .setContentText(statusLine)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopMocking()
        super.onDestroy()
    }
}
