package com.codie.gpsemulator.service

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
import com.codie.gpsemulator.MainActivity
import com.codie.gpsemulator.R
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.codie.gpsemulator.ACTION_START"
        const val ACTION_START_ROUTE = "com.codie.gpsemulator.ACTION_START_ROUTE"
        const val ACTION_NUDGE = "com.codie.gpsemulator.ACTION_NUDGE"
        const val ACTION_STOP = "com.codie.gpsemulator.ACTION_STOP"

        const val EXTRA_LAT = "lat"
        const val EXTRA_LNG = "lng"
        const val EXTRA_LATS = "lats"
        const val EXTRA_LNGS = "lngs"
        const val EXTRA_SPEED_MPS = "speed_mps"
        const val EXTRA_LOOP = "loop"
        const val EXTRA_DRIFT = "drift"
        const val EXTRA_DLAT = "dlat"
        const val EXTRA_DLNG = "dlng"

        private const val CHANNEL_ID = "location_mock_channel"
        private const val NOTIF_ID = 2484
    }

    private val handler = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null

    private var currentLat = 0.0
    private var currentLng = 0.0
    private var currentBearing = 0f
    private var currentSpeed = 0f

    private var routeLats = doubleArrayOf()
    private var routeLngs = doubleArrayOf()
    private var routeIdx = 0
    private var routeSpeedMps = 1.4f
    private var routeLoop = true
    private var driftEnabled = true
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            if (routeLats.size >= 2) {
                advanceAlongRoute()
            }
            pushMockLocation(currentLat, currentLng, currentSpeed, currentBearing)
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMocking()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_NUDGE -> {
                routeLats = doubleArrayOf()
                routeLngs = doubleArrayOf()
                currentSpeed = 1.4f
                currentLat += intent.getDoubleExtra(EXTRA_DLAT, 0.0)
                currentLng += intent.getDoubleExtra(EXTRA_DLNG, 0.0)
                if (!running) {
                    startForeground(NOTIF_ID, buildNotification(currentLat, currentLng))
                    startMocking()
                } else {
                    pushMockLocation(currentLat, currentLng, currentSpeed, currentBearing)
                }
                return START_STICKY
            }
            ACTION_START_ROUTE -> {
                routeLats = intent.getDoubleArrayExtra(EXTRA_LATS) ?: doubleArrayOf()
                routeLngs = intent.getDoubleArrayExtra(EXTRA_LNGS) ?: doubleArrayOf()
                routeSpeedMps = intent.getFloatExtra(EXTRA_SPEED_MPS, 1.4f)
                routeLoop = intent.getBooleanExtra(EXTRA_LOOP, true)
                driftEnabled = intent.getBooleanExtra(EXTRA_DRIFT, true)
                routeIdx = 0
                if (routeLats.isNotEmpty() && routeLngs.isNotEmpty()) {
                    currentLat = routeLats[0]
                    currentLng = routeLngs[0]
                    currentSpeed = routeSpeedMps
                }
                startForeground(NOTIF_ID, buildNotification(currentLat, currentLng))
                startMocking()
                return START_STICKY
            }
            else -> {
                routeLats = doubleArrayOf()
                routeLngs = doubleArrayOf()
                currentSpeed = 0f
                currentLat = intent?.getDoubleExtra(EXTRA_LAT, 0.0) ?: 0.0
                currentLng = intent?.getDoubleExtra(EXTRA_LNG, 0.0) ?: 0.0
                driftEnabled = intent?.getBooleanExtra(EXTRA_DRIFT, true) ?: true
                startForeground(NOTIF_ID, buildNotification(currentLat, currentLng))
                startMocking()
                return START_STICKY
            }
        }
    }

    private fun advanceAlongRoute() {
        val nextIdx = routeIdx + 1
        if (nextIdx >= routeLats.size) {
            if (routeLoop) {
                routeIdx = 0
                currentLat = routeLats[0]
                currentLng = routeLngs[0]
            } else {
                currentSpeed = 0f
                return
            }
        }
        val targetIdx = (routeIdx + 1).coerceAtMost(routeLats.lastIndex)
        val tLat = routeLats[targetIdx]
        val tLng = routeLngs[targetIdx]
        val dist = haversineMeters(currentLat, currentLng, tLat, tLng)
        currentBearing = bearingDegrees(currentLat, currentLng, tLat, tLng)

        if (dist <= routeSpeedMps) {
            currentLat = tLat
            currentLng = tLng
            routeIdx = targetIdx
            if (routeIdx >= routeLats.lastIndex && routeLoop) {
                routeIdx = 0
            }
        } else {
            val frac = routeSpeedMps / dist
            currentLat += (tLat - currentLat) * frac
            currentLng += (tLng - currentLng) * frac
        }
        currentSpeed = routeSpeedMps
    }

    private fun startMocking() {
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        ensureTestProvider(LocationManager.GPS_PROVIDER)
        running = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun stopMocking() {
        running = false
        handler.removeCallbacks(tick)
        try {
            locationManager?.removeTestProvider(LocationManager.GPS_PROVIDER)
        } catch (_: Throwable) {
        }
    }

    private fun ensureTestProvider(provider: String) {
        val lm = locationManager ?: return
        try {
            lm.removeTestProvider(provider)
        } catch (_: Throwable) {
        }
        try {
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
        } catch (_: SecurityException) {
        }
    }

    private fun pushMockLocation(lat: Double, lng: Double, speed: Float, bearing: Float) {
        val lm = locationManager ?: return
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
        } catch (_: Throwable) {
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_crosshair)
            .setContentTitle("Ratherbee Active")
            .setContentText("%.5f, %.5f".format(lat, lng))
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
