package com.codie.gpsemulator.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.Space
import android.widget.Toast
import com.codie.gpsemulator.service.MockLocationService

class JoystickOverlay(private val context: Context) {

    private val appCtx = context.applicationContext
    private val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private val stepDeg = 0.00015 // ~16 meters per tap

    val isShowing: Boolean
        get() = rootView != null

    fun toggle() {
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
        show()
    }

    private fun dp(v: Int): Int = (v * appCtx.resources.displayMetrics.density).toInt()

    private fun show() {
        val cell = dp(46)
        val pad = dp(8)
        val boxSize = cell * 3 + pad * 2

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

        grid.addView(Space(appCtx), cellParams(0, 0))
        grid.addView(padBtn("N", "#FACC15") { nudge(stepDeg, 0.0) }, cellParams(0, 1))
        grid.addView(padBtn("×", "#EF4444") { hide() }, cellParams(0, 2))
        grid.addView(padBtn("W", "#FACC15") { nudge(0.0, -stepDeg) }, cellParams(1, 0))
        grid.addView(Space(appCtx), cellParams(1, 1))
        grid.addView(padBtn("E", "#FACC15") { nudge(0.0, stepDeg) }, cellParams(1, 2))
        grid.addView(Space(appCtx), cellParams(2, 0))
        grid.addView(padBtn("S", "#FACC15") { nudge(-stepDeg, 0.0) }, cellParams(2, 1))
        grid.addView(Space(appCtx), cellParams(2, 2))

        val params = WindowManager.LayoutParams(
            boxSize,
            boxSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(12)
        }

        wm.addView(grid, params)
        rootView = grid
    }

    fun hide() {
        rootView?.let { runCatching { wm.removeView(it) } }
        rootView = null
    }

    private fun nudge(dLat: Double, dLng: Double) {
        val intent = Intent(appCtx, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_NUDGE
            putExtra(MockLocationService.EXTRA_DLAT, dLat)
            putExtra(MockLocationService.EXTRA_DLNG, dLng)
        }
        appCtx.startService(intent)
    }
}
