package com.lagradost.cloudstream3.utils

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson

object AppUpdater {
    private const val UPDATE_URL =
        "https://github.com/gsdt90/cloudstream/releases/latest/download/update.json"

    data class UpdateInfo(
        @JsonProperty("versionCode") val versionCode: Int = 0,
        @JsonProperty("versionName") val versionName: String = "",
        @JsonProperty("apkUrl") val apkUrl: String = "",
        @JsonProperty("notes") val notes: String = ""
    )

    suspend fun Activity.checkForUpdate(manual: Boolean = false) {
        val info = try {
            tryParseJson<UpdateInfo>(app.get(UPDATE_URL).text)
        } catch (_: Exception) {
            null
        }
        if (info == null || info.apkUrl.isBlank()) {
            if (manual) runOnUiThread {
                Toast.makeText(this, "Gagal memeriksa pembaruan", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (info.versionCode <= BuildConfig.VERSION_CODE) {
            if (manual) runOnUiThread {
                Toast.makeText(this, "Sudah versi terbaru", Toast.LENGTH_SHORT).show()
            }
            return
        }
        runOnUiThread { showUpdateDialog(info) }
    }

    private fun Activity.showUpdateDialog(info: UpdateInfo) {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle("Pembaruan tersedia: ${info.versionName}")
            .setMessage(info.notes.ifBlank { "Versi baru siap diunduh." })
            .setPositiveButton("Perbarui") { _, _ -> startDownload(info) }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun Activity.startDownload(info: UpdateInfo) {
        // Android 8+: aplikasi perlu izin "pasang aplikasi tidak dikenal"
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Izinkan pemasangan dari aplikasi ini, lalu coba lagi", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )
            )
            return
        }

        val ctx = applicationContext
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("Pembaruan ${info.versionName}")
            .setDescription("Mengunduh pembaruan aplikasi")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, "update.apk")
        val id = dm.enqueue(request)
        Toast.makeText(this, "Mengunduh pembaruan…", Toast.LENGTH_LONG).show()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != id) return
                try {
                    c.unregisterReceiver(this)
                } catch (_: Exception) {
                }
                val uri = dm.getUriForDownloadedFile(id)
                if (uri == null) {
                    Toast.makeText(c, "Unduhan gagal", Toast.LENGTH_LONG).show()
                    return
                }
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                c.startActivity(install)
            }
        }
        ContextCompat.registerReceiver(
            ctx,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
    }
}