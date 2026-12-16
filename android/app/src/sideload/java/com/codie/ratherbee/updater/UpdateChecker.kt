package com.codie.ratherbee.updater

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.codie.ratherbee.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    fun checkBeforeLaunch(
        activity: Activity,
        onStatus: (String) -> Unit,
        onProceed: () -> Unit
    ) {
        Thread {
            var conn: HttpURLConnection? = null
            try {
                @Suppress("DEPRECATION")
                val localCode = activity.packageManager.getPackageInfo(activity.packageName, 0).versionCode
                conn = (URL(BuildConfig.UPDATE_FEED_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2500
                    readTimeout = 2500
                    useCaches = false
                }
                if (conn.responseCode != 200) {
                    activity.runOnUiThread { onProceed() }
                    return@Thread
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val remoteCode = json.optInt("versionCode", 0)
                val remoteName = json.optString("versionName", "")
                val apkUrl = json.optString("url", "")
                if (remoteCode <= localCode || apkUrl.isEmpty()) {
                    activity.runOnUiThread { onProceed() }
                    return@Thread
                }

                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    onStatus("Update available (v$remoteName)")
                    AlertDialog.Builder(activity)
                        .setTitle("Update available (v$remoteName)")
                        .setMessage("Download and install now?")
                        .setPositiveButton("Update") { _, _ ->
                            downloadAndInstall(activity, apkUrl, onStatus, onProceed)
                        }
                        .setNegativeButton("Later") { _, _ -> onProceed() }
                        .setOnCancelListener { onProceed() }
                        .show()
                }
            } catch (_: Throwable) {
                activity.runOnUiThread { onProceed() }
            } finally {
                conn?.disconnect()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun downloadAndInstall(
        activity: Activity,
        apkUrl: String,
        onStatus: (String) -> Unit,
        onProceed: () -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            runCatching {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")
                    )
                )
                Toast.makeText(activity, "Allow installs, then reopen to update", Toast.LENGTH_LONG).show()
                onProceed()
                return
            }
        }
        onStatus("Downloading update...")
        Thread {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 30000
                }
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                val out = File(activity.cacheDir, "update.apk")
                conn.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", out)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.runOnUiThread {
                    activity.startActivity(install)
                    onProceed()
                }
            } catch (t: Throwable) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "Update failed: ${t.message}", Toast.LENGTH_LONG).show()
                    onProceed()
                }
            } finally {
                conn?.disconnect()
            }
        }.apply { isDaemon = true }.start()
    }
}
