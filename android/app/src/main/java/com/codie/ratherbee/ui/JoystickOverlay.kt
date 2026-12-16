package com.codie.ratherbee.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.Space
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.codie.ratherbee.service.MockLocationService
import kotlin.math.abs
import kotlin.math.cos

class JoystickOverlay(private val context: Context) {

    private val appCtx = context.applicationContext
    private val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val stepDeg = 0.00015 // ~16 meters per tap

    companion object {
        @SuppressLint("StaticFieldLeak")
        private var activeView: View? = null
    }

    val isShowing: Boolean
        get() = activeView != null

    fun toggle(canMock: () -> Boolean = { true }) {
        if (isShowing) {
            hide()
            return
        }
        if (!Settings.canDrawOverlays(appCtx)) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${appCtx.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            Toast.makeText(context, "Allow 'Display over other apps' for Joystick", Toast.LENGTH_LONG).show()
            return
        }
        if (!canMock()) return
        show()
    }

    private fun dp(v: Int): Int = (v * appCtx.resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        val cell = dp(46)
        val pad = dp(8)
        val boxSize = cell * 3 + pad * 2

        val params = WindowManager.LayoutParams(
            boxSize,
            boxSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(12)
            y = 0
        }

        val grid = GridLayout(appCtx).apply {
            rowCount = 3
            columnCount = 3
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6171717"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#FACC15"))
            }
        }

        // Allow dragging the overlay by its background / center handle
        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        grid.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    // Gravity is END | CENTER_VERTICAL, so moving right decreases x
                    params.x = startX - (event.rawX - touchStartX).toInt()
                    params.y = startY + (event.rawY - touchStartY).toInt()
                    runCatching { wm.updateViewLayout(grid, params) }
                    true
                }
                else -> false
            }
        }

        fun cellParams(r: Int, c: Int) = GridLayout.LayoutParams(
            GridLayout.spec(r),
            GridLayout.spec(c)
        ).apply {
            width = cell
            height = cell
        }

        fun padBtn(label: String, fg: String = "#F4F4F4", onClick: () -> Unit): Button = Button(appCtx).apply {
            text = label
            textSize = 14f
            setPadding(0, 0, 0, 0)
            setTextColor(Color.parseColor(fg))
            setBackgroundColor(Color.parseColor("#262626"))
            setOnClickListener { onClick() }
        }

        fun lngStep(): Double {
            val lat = MockLocationService.activePoint?.lat ?: 0.0
            val scale = cos(Math.toRadians(lat)).coerceAtLeast(0.2)
            return stepDeg / scale
        }

        grid.addView(Space(appCtx), cellParams(0, 0))
        grid.addView(padBtn("N", "#FACC15") { nudge(stepDeg, 0.0) }, cellParams(0, 1))
        grid.addView(padBtn("×", "#EF4444") { hide() }, cellParams(0, 2))
        grid.addView(padBtn("W", "#FACC15") { nudge(0.0, -lngStep()) }, cellParams(1, 0))
        grid.addView(Space(appCtx), cellParams(1, 1))
        grid.addView(padBtn("E", "#FACC15") { nudge(0.0, lngStep()) }, cellParams(1, 2))
        grid.addView(Space(appCtx), cellParams(2, 0))
        grid.addView(padBtn("S", "#FACC15") { nudge(-stepDeg, 0.0) }, cellParams(2, 1))
        grid.addView(Space(appCtx), cellParams(2, 2))

        try {
            wm.addView(grid, params)
            activeView = grid
        } catch (_: Exception) {
            // Overlay permission revoked between the check and the add
            Toast.makeText(appCtx, "Couldn't show the joystick. Re-allow 'Display over other apps'.", Toast.LENGTH_LONG).show()
        }
    }

    fun hide() {
        activeView?.let { runCatching { wm.removeView(it) } }
        activeView = null
    }

    private fun nudge(dLat: Double, dLng: Double) {
        val prefs = appCtx.getSharedPreferences("ratherbee_prefs", Context.MODE_PRIVATE)
        if (!MockLocationService.isRunning && !prefs.getBoolean("has_last", false)) {
            Toast.makeText(appCtx, "Tap Start Mock on the map first", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(appCtx, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_NUDGE
            putExtra(MockLocationService.EXTRA_DLAT, dLat)
            putExtra(MockLocationService.EXTRA_DLNG, dLng)
        }
        try {
            ContextCompat.startForegroundService(appCtx, intent)
        } catch (_: Exception) {
            // Android 12+ can refuse background starts when the service isn't already running
            Toast.makeText(appCtx, "Mock service couldn't start. Open Ratherbee and tap Start Mock first.", Toast.LENGTH_LONG).show()
        }
    }
}
