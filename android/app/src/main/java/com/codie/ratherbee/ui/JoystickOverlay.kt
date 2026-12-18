package com.codie.ratherbee.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.codie.ratherbee.R
import com.codie.ratherbee.service.MockLocationService
import kotlin.math.cos
import kotlin.math.hypot

class JoystickOverlay(
    private val context: Context,
    private val onVisibilityChanged: (Boolean) -> Unit = {}
) {

    private val appCtx = context.applicationContext
    private val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var selectedSpeedMps = 1.4f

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
        val params = WindowManager.LayoutParams(
            dp(184),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(12)
            y = 0
        }

        val root = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE171717"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#2A2A2A"))
            }
        }

        // Top drag grip bar + close button
        val header = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val grip = View(appCtx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(4)).apply {
                marginStart = dp(4)
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#525252"))
                cornerRadius = dp(2).toFloat()
            }
        }

        val title = TextView(appCtx).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
            text = "JOYSTICK"
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#A1A1AA"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        val closeBtn = ImageButton(appCtx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setBackgroundColor(Color.TRANSPARENT)
            setImageResource(R.drawable.ic_close)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setColorFilter(Color.parseColor("#A1A1AA"))
            contentDescription = "Close joystick"
            setOnClickListener { hide() }
        }

        header.addView(grip)
        header.addView(title)
        header.addView(closeBtn)

        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        header.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX - (event.rawX - touchStartX).toInt()
                    params.y = startY + (event.rawY - touchStartY).toInt()
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                else -> false
            }
        }

        val stick = AnalogStickView(appCtx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(140), dp(140)).apply {
                topMargin = dp(2)
            }
        }

        // Speed selector row (Walk / Bike / Drive)
        val speedRow = LinearLayout(appCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }

        val speedOptions = listOf("Walk" to 1.4f, "Bike" to 5.0f, "Drive" to 13.9f)
        val speedButtons = mutableListOf<TextView>()

        fun refreshSpeedButtons() {
            speedOptions.forEachIndexed { idx, (_, speed) ->
                val active = speed == selectedSpeedMps
                val tv = speedButtons[idx]
                tv.setTextColor(Color.parseColor(if (active) "#111111" else "#A1A1AA"))
                tv.background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (active) "#FACC15" else "#262626"))
                    cornerRadius = dp(10).toFloat()
                }
            }
        }

        speedOptions.forEachIndexed { idx, (label, speed) ->
            val btn = TextView(appCtx).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    if (idx > 0) marginStart = dp(4)
                }
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setOnClickListener {
                    selectedSpeedMps = speed
                    refreshSpeedButtons()
                }
            }
            speedButtons.add(btn)
            speedRow.addView(btn)
        }
        refreshSpeedButtons()

        root.addView(header)
        root.addView(stick)
        root.addView(speedRow)

        runCatching {
            wm.addView(root, params)
            activeView = root
            onVisibilityChanged(true)
        }
    }

    fun hide() {
        activeView?.let { runCatching { wm.removeView(it) } }
        activeView = null
        onVisibilityChanged(false)
    }

    private var warnedNotMocking = false

    private fun nudgeVector(normX: Float, normY: Float) {
        val prefs = appCtx.getSharedPreferences("ratherbee_prefs", Context.MODE_PRIVATE)
        if (!MockLocationService.isRunning && !prefs.getBoolean("has_last", false)) {
            if (!warnedNotMocking) {
                warnedNotMocking = true
                Toast.makeText(appCtx, "Tap Start Mock on the map first", Toast.LENGTH_SHORT).show()
            }
            return
        }
        // Tick interval is 250ms => 0.25s of travel at selectedSpeedMps
        val meters = selectedSpeedMps * 0.25
        val degPerMeter = 1.0 / 111111.0
        val lat = MockLocationService.activePoint?.lat
            ?: prefs.getString("last_lat", null)?.toDoubleOrNull()
            ?: 0.0
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.2)

        // Screen Y down is South (-dLat); screen X right is East (+dLng)
        val dLat = (-normY * meters) * degPerMeter
        val dLng = (normX * meters) * (degPerMeter / cosLat)

        val intent = Intent(appCtx, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_NUDGE
            putExtra(MockLocationService.EXTRA_DLAT, dLat)
            putExtra(MockLocationService.EXTRA_DLNG, dLng)
        }
        runCatching {
            ContextCompat.startForegroundService(appCtx, intent)
        }.onFailure {
            Toast.makeText(appCtx, "Unable to start mock service — check permissions", Toast.LENGTH_SHORT).show()
            hide()
        }
    }

    private inner class AnalogStickView(ctx: Context) : View(ctx) {
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#262626")
            style = Paint.Style.FILL
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3A3A3A")
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FACC15")
            style = Paint.Style.FILL
        }
        private val knobStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#171717")
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#A1A1AA")
            textSize = dp(10).toFloat()
            textAlign = Paint.Align.CENTER
        }

        init {
            contentDescription = "Mock location joystick"
            androidx.core.view.ViewCompat.addAccessibilityAction(this, "Move North") { _, _ ->
                warnedNotMocking = false
                nudgeVector(0f, -1f)
                true
            }
            androidx.core.view.ViewCompat.addAccessibilityAction(this, "Move South") { _, _ ->
                warnedNotMocking = false
                nudgeVector(0f, 1f)
                true
            }
            androidx.core.view.ViewCompat.addAccessibilityAction(this, "Move East") { _, _ ->
                warnedNotMocking = false
                nudgeVector(1f, 0f)
                true
            }
            androidx.core.view.ViewCompat.addAccessibilityAction(this, "Move West") { _, _ ->
                warnedNotMocking = false
                nudgeVector(-1f, 0f)
                true
            }
        }

        private var knobX = 0f
        private var knobY = 0f
        private var holding = false
        private val tickHandler = Handler(Looper.getMainLooper())
        private val tickRunnable = object : Runnable {
            override fun run() {
                if (!holding) return
                val maxR = (width.coerceAtMost(height) / 2f) - dp(24)
                if (maxR > 0f) {
                    val nx = knobX / maxR
                    val ny = knobY / maxR
                    if (hypot(nx.toDouble(), ny.toDouble()) > 0.15) {
                        nudgeVector(nx, ny)
                    }
                }
                tickHandler.postDelayed(this, 250L)
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val baseR = (width.coerceAtMost(height) / 2f) - dp(4)
            canvas.drawCircle(cx, cy, baseR, basePaint)
            canvas.drawCircle(cx, cy, baseR, ringPaint)

            val pad = dp(14).toFloat()
            canvas.drawText("N", cx, cy - baseR + pad, labelPaint)
            canvas.drawText("S", cx, cy + baseR - dp(6), labelPaint)
            canvas.drawText("W", cx - baseR + dp(10), cy + dp(4), labelPaint)
            canvas.drawText("E", cx + baseR - dp(10), cy + dp(4), labelPaint)

            val knobR = dp(22).toFloat()
            canvas.drawCircle(cx + knobX, cy + knobY, knobR, knobPaint)
            canvas.drawCircle(cx + knobX, cy + knobY, knobR, knobStrokePaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val cx = width / 2f
            val cy = height / 2f
            val maxR = (width.coerceAtMost(height) / 2f) - dp(24)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        warnedNotMocking = false
                    }
                    val dx = event.x - cx
                    val dy = event.y - cy
                    val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    if (dist > maxR && dist > 0f) {
                        knobX = dx * (maxR / dist)
                        knobY = dy * (maxR / dist)
                    } else {
                        knobX = dx
                        knobY = dy
                    }
                    if (!holding) {
                        holding = true
                        tickHandler.removeCallbacks(tickRunnable)
                        tickHandler.post(tickRunnable)
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    holding = false
                    tickHandler.removeCallbacks(tickRunnable)
                    knobX = 0f
                    knobY = 0f
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDetachedFromWindow() {
            holding = false
            tickHandler.removeCallbacks(tickRunnable)
            super.onDetachedFromWindow()
        }
    }
}
