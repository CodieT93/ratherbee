package com.codie.ratherbee.ui

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.codie.ratherbee.BuildConfig
import com.codie.ratherbee.R
import com.codie.ratherbee.data.AppLog
import com.codie.ratherbee.databinding.SheetPermissionsBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView

class PermissionsSheet(private val context: Context) {

    private val dialog = BottomSheetDialog(context)
    private val binding = SheetPermissionsBinding.inflate(LayoutInflater.from(context))

    init {
        dialog.setContentView(binding.root)

        binding.stepDevOpts.setOnClickListener {
            if (!openSettingsSafe(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle("Enable Developer Options")
                    .setMessage("In Device Info, tap \"Build number\" 7 times to unlock Developer Options, then return to Ratherbee.")
                    .setPositiveButton("Open Device Info") { _, _ ->
                        openSettingsSafe(Settings.ACTION_DEVICE_INFO_SETTINGS)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        binding.stepMockApp.setOnClickListener {
            if (!openSettingsSafe(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) {
                openSettingsSafe(Settings.ACTION_SETTINGS)
            }
        }
        binding.stepLocation.setOnClickListener {
            if (context is android.app.Activity) {
                ActivityCompat.requestPermissions(
                    context,
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
                    99
                )
            }
        }
        binding.stepBattery.setOnClickListener {
            val appDetails = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
            if (!openSettingsSafe(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) {
                runCatching { context.startActivity(appDetails) }
            }
        }
        binding.stepNotifications.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 && context is android.app.Activity) {
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    val prefs = context.getSharedPreferences("ratherbee_prefs", Context.MODE_PRIVATE)
                    val askedBefore = prefs.getBoolean("asked_post_notif", false)
                    val shouldShow = ActivityCompat.shouldShowRequestPermissionRationale(
                        context, Manifest.permission.POST_NOTIFICATIONS
                    )
                    if (askedBefore && !shouldShow) {
                        openNotificationSettings()
                    } else {
                        prefs.edit().putBoolean("asked_post_notif", true).apply()
                        ActivityCompat.requestPermissions(
                            context,
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                            98
                        )
                    }
                }
            } else {
                openNotificationSettings()
            }
        }

        binding.btnSetupDone.setOnClickListener { dialog.dismiss() }
        if (BuildConfig.ENABLE_SELF_UPDATE) {
            binding.btnCheckUpdates.visibility = android.view.View.VISIBLE
            binding.btnCheckUpdates.setOnClickListener {
                if (context is android.app.Activity) {
                    com.codie.ratherbee.updater.UpdateChecker.checkManually(context)
                }
            }
        }
        binding.btnShareLog.setOnClickListener { shareDiagnosticLog() }
        binding.footerFortbubble.setOnClickListener {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://fortbubble.com.au/"))
                )
            }
        }
        binding.footerVersion.text = "v${BuildConfig.VERSION_NAME}"
        binding.footerPrivacy.paintFlags = binding.footerPrivacy.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        binding.footerPrivacy.setOnClickListener {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://codiet93.github.io/ratherbee-privacy/"))
                )
            }
        }
    }

    fun hasRequiredMockPermissions(): Boolean {
        val locGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return locGranted && isMockLocationEnabled()
    }

    private fun shareDiagnosticLog() {
        val status = "dev_or_mock=${isMockLocationEnabled()}, progress=${binding.progressLabel.text}"
        val report = AppLog.buildReport(context, status)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Ratherbee v${BuildConfig.VERSION_NAME} Diagnostic Report")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share diagnostic log"))
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }
    }

    fun show() {
        refresh()
        dialog.show()
    }

    fun refresh() {
        if (!dialog.isShowing && binding.root.parent == null) return
        val mockEnabled = isMockLocationEnabled()
        val devSettingOn = runCatching {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
                0
            ) == 1
        }.getOrDefault(false)
        val devEnabled = mockEnabled || devSettingOn

        val locGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val batteryIgnoring = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
        val notifGranted = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

        val statuses = listOf(devEnabled, mockEnabled, locGranted, batteryIgnoring, notifGranted)
        val doneCount = statuses.count { it }
        binding.progressLabel.text = "$doneCount of 5 done"
        binding.progressBar.setProgressCompat(doneCount, true)

        val nextRequiredIdx = listOf(devEnabled, mockEnabled, locGranted).indexOfFirst { !it }

        bindStep(
            card = binding.stepDevOpts,
            badge = binding.badgeDevOpts,
            chip = binding.chipDevOpts,
            number = 1,
            done = devEnabled,
            isNext = nextRequiredIdx == 0,
            required = true
        )
        bindStep(
            card = binding.stepMockApp,
            badge = binding.badgeMockApp,
            chip = binding.chipMockApp,
            number = 2,
            done = mockEnabled,
            isNext = nextRequiredIdx == 1,
            required = true
        )
        bindStep(
            card = binding.stepLocation,
            badge = binding.badgeLocation,
            chip = binding.chipLocation,
            number = 3,
            done = locGranted,
            isNext = nextRequiredIdx == 2,
            required = true
        )
        bindStep(
            card = binding.stepBattery,
            badge = binding.badgeBattery,
            chip = binding.chipBattery,
            number = 4,
            done = batteryIgnoring,
            isNext = false,
            required = false
        )
        bindStep(
            card = binding.stepNotifications,
            badge = binding.badgeNotifications,
            chip = binding.chipNotifications,
            number = 5,
            done = notifGranted,
            isNext = false,
            required = false
        )
    }

    private fun bindStep(
        card: MaterialCardView,
        badge: TextView,
        chip: TextView,
        number: Int,
        done: Boolean,
        isNext: Boolean,
        required: Boolean
    ) {
        when {
            done -> {
                card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface_2))
                card.strokeColor = ContextCompat.getColor(context, R.color.outline)
                badge.setBackgroundResource(R.drawable.bg_step_circle_done)
                badge.text = "✓"
                badge.setTextColor(ContextCompat.getColor(context, R.color.success))
                chip.text = "Done"
                chip.setTextColor(ContextCompat.getColor(context, R.color.success))
            }
            isNext -> {
                card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.accent_tint))
                card.strokeColor = ContextCompat.getColor(context, R.color.accent)
                badge.setBackgroundResource(R.drawable.bg_step_circle_next)
                badge.text = number.toString()
                badge.setTextColor(ContextCompat.getColor(context, R.color.on_accent))
                chip.text = "Fix"
                chip.setTextColor(ContextCompat.getColor(context, R.color.accent))
            }
            else -> {
                card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface_2))
                card.strokeColor = ContextCompat.getColor(context, R.color.outline)
                badge.setBackgroundResource(R.drawable.bg_step_circle_todo)
                badge.text = number.toString()
                badge.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                chip.text = if (required) "Fix" else "Optional"
                chip.setTextColor(ContextCompat.getColor(context, if (required) R.color.accent else R.color.text_secondary))
            }
        }
    }

    private fun isMockLocationEnabled(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }

    private fun openSettingsSafe(action: String): Boolean {
        return runCatching {
            val intent = Intent(action)
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }
}
