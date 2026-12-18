package com.codie.ratherbee.updater

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.codie.ratherbee.BuildConfig
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

object UpdateChecker {
    private const val MAX_FEED_BYTES = 64 * 1024
    private const val MAX_APK_BYTES = 100L * 1024L * 1024L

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
                val feedUri = URI(BuildConfig.UPDATE_FEED_URL)
                conn = (URL(BuildConfig.UPDATE_FEED_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2500
                    readTimeout = 2500
                    useCaches = false
                    instanceFollowRedirects = false
                }
                if (conn.responseCode != 200) {
                    activity.runOnUiThread { onProceed() }
                    return@Thread
                }
                val json = JSONObject(readTextBounded(conn.inputStream, MAX_FEED_BYTES))
                val remoteCode = json.optInt("versionCode", 0)
                val remoteName = json.optString("versionName", "")
                val apkUrl = json.optString("url", "")
                val expectedSha256 = json.optString("sha256", "").trim().lowercase()
                if (remoteCode <= localCode || !isAllowedHttpsUrl(apkUrl, feedUri.host)) {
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
                            downloadAndInstall(activity, apkUrl, expectedSha256, onStatus, onProceed)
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

    fun checkManually(activity: Activity) {
        Toast.makeText(activity, "Checking for updates...", Toast.LENGTH_SHORT).show()
        Thread {
            var conn: HttpURLConnection? = null
            try {
                @Suppress("DEPRECATION")
                val localCode = activity.packageManager.getPackageInfo(activity.packageName, 0).versionCode
                val feedUri = URI(BuildConfig.UPDATE_FEED_URL)
                conn = (URL(BuildConfig.UPDATE_FEED_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    useCaches = false
                    instanceFollowRedirects = false
                }
                if (conn.responseCode != 200) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "Update check failed (HTTP ${conn.responseCode})", Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }
                val json = JSONObject(readTextBounded(conn.inputStream, MAX_FEED_BYTES))
                val remoteCode = json.optInt("versionCode", 0)
                val remoteName = json.optString("versionName", "")
                val apkUrl = json.optString("url", "")
                val expectedSha256 = json.optString("sha256", "").trim().lowercase()
                if (remoteCode <= localCode || !isAllowedHttpsUrl(apkUrl, feedUri.host)) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "You're on the latest version (v${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(activity)
                        .setTitle("Update available (v$remoteName)")
                        .setMessage("Download and install now?")
                        .setPositiveButton("Update") { _, _ ->
                            downloadAndInstall(activity, apkUrl, expectedSha256, {}, {})
                        }
                        .setNegativeButton("Later", null)
                        .show()
                }
            } catch (_: Throwable) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "Update check failed — check connection", Toast.LENGTH_SHORT).show()
                }
            } finally {
                conn?.disconnect()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun downloadAndInstall(
        activity: Activity,
        apkUrl: String,
        expectedSha256: String,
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
            val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val out = File(updatesDir, "update.apk")
            try {
                val allowedHost = URI(BuildConfig.UPDATE_FEED_URL).host
                if (!isAllowedHttpsUrl(apkUrl, allowedHost)) error("Invalid update URL")
                conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 30000
                    instanceFollowRedirects = false
                }
                if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    out.outputStream().use { copyBounded(input, it, MAX_APK_BYTES) }
                }
                if (expectedSha256.isNotEmpty() && sha256File(out) != expectedSha256) {
                    error("Checksum mismatch")
                }
                if (!verifyArchiveMatchesInstalledApp(activity, out)) {
                    error("Signature or package mismatch")
                }
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", out)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.runOnUiThread {
                    activity.startActivity(install)
                    onProceed()
                }
            } catch (_: Throwable) {
                runCatching { out.delete() }
                activity.runOnUiThread {
                    Toast.makeText(activity, "Update failed. Please try again later.", Toast.LENGTH_LONG).show()
                    onProceed()
                }
            } finally {
                conn?.disconnect()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun isAllowedHttpsUrl(raw: String, allowedHost: String?): Boolean {
        if (raw.isBlank() || allowedHost.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(raw)
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals(allowedHost, ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun readTextBounded(input: InputStream, maxBytes: Int): String {
        val baos = ByteArrayOutputStream()
        copyBounded(input, baos, maxBytes.toLong())
        return baos.toString(Charsets.UTF_8.name())
    }

    private fun copyBounded(input: InputStream, output: OutputStream, maxBytes: Long) {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("Response exceeded limit")
            output.write(buf, 0, read)
        }
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun verifyArchiveMatchesInstalledApp(activity: Activity, apkFile: File): Boolean {
        val pm = activity.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
        if (archiveInfo.packageName != activity.packageName) return false
        val installedInfo = pm.getPackageInfo(activity.packageName, flags)
        val archiveSigs = signingCertDigests(archiveInfo)
        val installedSigs = signingCertDigests(installedInfo)
        return archiveSigs.isNotEmpty() && archiveSigs == installedSigs
    }

    @Suppress("DEPRECATION")
    private fun signingCertDigests(info: PackageInfo): Set<String> {
        val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        if (sigs.isNullOrEmpty()) return emptySet()
        return sigs.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
