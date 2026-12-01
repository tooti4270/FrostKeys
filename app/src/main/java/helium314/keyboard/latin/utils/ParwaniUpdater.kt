/*
 * Parwani: in-app updater.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package helium314.keyboard.latin.utils

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import helium314.keyboard.latin.R
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks the same version.json the old PersianKeyboard app used, so existing
 * users migrate to Parwani and future updates keep flowing from one place:
 * https://github.com/tooti4270/PersianKeyboard/releases/download/test-build/
 */
object ParwaniUpdater {
    private const val VERSION_URL =
        "https://github.com/tooti4270/PersianKeyboard/releases/download/test-build/version.json"
    private const val APK_URL =
        "https://github.com/tooti4270/PersianKeyboard/releases/download/test-build/PersianKeyboard.apk"

    @Volatile
    private var running = false

    @Volatile
    private var downloading = false

    fun check(activity: Activity, manual: Boolean) {
        if (running) return
        running = true
        Thread {
            var remoteCode = 0
            var remoteName = ""
            var remoteNotes = ""
            var ok = false
            try {
                val connection = URL(VERSION_URL).openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                remoteCode = json.getInt("versionCode")
                remoteName = json.optString("versionName", "")
                remoteNotes = json.optString("notes", "")
                ok = true
            } catch (e: Exception) {
                ok = false
            }
            activity.runOnUiThread {
                running = false
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                // ParWani Type: in release builds an available update is
                // mandatory; only the side-by-side debug build keeps the
                // optional "Later" dialog.
                val forced = !activity.packageName.endsWith(".debug")
                when {
                    ok && remoteCode > currentVersionCode(activity) && forced ->
                        showForcedUpdateDialog(activity, remoteName, remoteNotes)
                    ok && remoteCode > currentVersionCode(activity) ->
                        showUpdateDialog(activity, remoteName, remoteNotes)
                    ok && manual ->
                        Toast.makeText(activity, R.string.update_uptodate, Toast.LENGTH_SHORT).show()
                    !ok && manual ->
                        Toast.makeText(activity, R.string.update_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun currentVersionCode(activity: Activity): Int = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionCode
    } catch (e: Exception) {
        0
    }

    private fun showUpdateDialog(activity: Activity, remoteName: String, notes: String) {
        val message = buildString {
            append(activity.getString(R.string.update_available, remoteName))
            if (notes.isNotBlank()) {
                append("\n\n")
                append(activity.getString(R.string.update_whats_new))
                append("\n")
                append(notes)
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.update_title)
            .setMessage(message)
            .setPositiveButton(R.string.update_download) { dialog, _ ->
                dialog.dismiss()
                downloadAndInstall(activity)
            }
            .setNegativeButton(R.string.update_later) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun showForcedUpdateDialog(activity: Activity, remoteName: String, notes: String) {
        val message = buildString {
            append(activity.getString(R.string.update_available, remoteName))
            append("\n\n")
            append(activity.getString(R.string.update_forced_note))
            if (notes.isNotBlank()) {
                append("\n\n")
                append(activity.getString(R.string.update_whats_new))
                append("\n")
                append(notes)
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.update_title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.update_download) { dialog, _ ->
                dialog.dismiss()
                downloadAndInstall(activity, remoteName, notes, forced = true)
            }
            .show()
    }

    private fun downloadAndInstall(
        activity: Activity,
        remoteName: String = "",
        notes: String = "",
        forced: Boolean = false
    ) {
        if (downloading) return
        downloading = true
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            downloading = false
            try {
                activity.startActivity(
                    Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.packageName)
                    )
                )
            } catch (e: Exception) {
                // ignore, the toast below explains what to do
            }
            Toast.makeText(activity, R.string.update_permission_needed, Toast.LENGTH_LONG).show()
            if (forced) showForcedUpdateDialog(activity, remoteName, notes)
            return
        }
        val progress = AlertDialog.Builder(activity)
            .setMessage(R.string.update_downloading)
            .setCancelable(false)
            .create()
        progress.show()
        Thread {
            var downloaded: File? = null
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "update.apk")
                val connection = URL(APK_URL).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 60000
                if (connection.responseCode != HttpURLConnection.HTTP_OK)
                    throw java.io.IOException("HTTP " + connection.responseCode)
                connection.inputStream.use { input ->
                    FileOutputStream(out).use { input.copyTo(it) }
                }
                downloaded = out
            } catch (e: Exception) {
                downloaded = null
            }
            val file = downloaded
            activity.runOnUiThread {
                downloading = false
                try {
                    progress.dismiss()
                } catch (e: Exception) {
                    // the activity may be gone; dismissing a dead window can throw
                }
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (file == null) {
                    Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_SHORT).show()
                    if (forced) showForcedUpdateDialog(activity, remoteName, notes)
                    return@runOnUiThread
                }
                try {
                    val uri = FileProvider.getUriForFile(
                        activity, activity.packageName + ".fileprovider", file
                    )
                    activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                } catch (e: Exception) {
                    Toast.makeText(activity, R.string.update_install_failed, Toast.LENGTH_SHORT).show()
                    if (forced) showForcedUpdateDialog(activity, remoteName, notes)
                }
            }
        }.start()
    }
}
