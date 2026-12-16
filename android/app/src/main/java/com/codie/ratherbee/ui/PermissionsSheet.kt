package com.codie.ratherbee.ui

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.LayoutInflater
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.codie.ratherbee.R
import com.codie.ratherbee.databinding.SheetPermissionsBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

class PermissionsSheet(private val context: Context) {

    private val dialog = BottomSheetDialog(context)
    private val binding = SheetPermissionsBinding.inflate(LayoutInflater.from(context))

    init {
        dialog.setContentView(binding.root)

        binding.stepDevOpts.setOnClickListener {
            if (!openSettingsSafe(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) {
                openSettingsSafe(Settings.ACTION_DEVICE_INFO_SETTINGS)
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
                    ActivityCompat.requestPermissions(
                        context,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        98
                    )
                }
            } else {
                openNotificationSettings()
            }
        }
        binding.btnPrivacy.setOnClickListener {
            runCatching {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://codiet93.github.io/ratherbee-privacy/")
                    )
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

        markStep(binding.stepDevOpts, "1. Enable Developer Options", devEnabled)
        markStep(binding.stepMockApp, "2. Select Ratherbee as Mock App", mockEnabled)
        markStep(binding.stepLocation, "3. Allow Location Permission", locGranted)
        markStep(binding.stepBattery, "4. Battery Optimization (Unrestricted)", batteryIgnoring)
        markStep(binding.stepNotifications, "5. Allow Notifications", notifGranted)
    }

    private fun markStep(btn: MaterialButton, label: String, done: Boolean) {
        btn.text = if (done) "✓ $label" else label
        val color = ContextCompat.getColor(
            context,
            if (done) R.color.emerald_light else R.color.text_primary
        )
        btn.setTextColor(color)
    }

    private fun isMockLocationEnabled(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            @Suppress("DEPRECATION")
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_MOCK_LOCATION,
                Process.myUid(),
                context.packageName
            )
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
