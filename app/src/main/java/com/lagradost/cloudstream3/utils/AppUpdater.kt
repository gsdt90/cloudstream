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
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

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
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Izinkan pemasangan dari aplikasi ini, lalu coba lagi", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }

        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("Pembaruan ${info.versionName}")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "update.apk")
        showProgress(dm, dm.enqueue(request))
    }

    private fun Activity.showProgress(dm: DownloadManager, id: Long) {
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }
        val label = TextView(this).apply { text = "Menunggu unduhan…" }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(bar)
            addView(label)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Mengunduh pembaruan")
            .setView(layout)
            .setCancelable(false)
            .setNegativeButton("Batal") { _, _ -> dm.remove(id) }
            .setPositiveButton("Sembunyikan", null)
            .show()

        fun close() {
            if (!isFinishing && !isDestroyed) dialog.dismiss()
        }

        val handler = Handler(Looper.getMainLooper())
        handler.post(object : Runnable {
            override fun run() {
                dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                    if (!c.moveToFirst()) return close() // dibatalkan
                    fun num(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
                    val status = num(DownloadManager.COLUMN_STATUS).toInt()
                    val done = num(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val total = num(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)

                    when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            close()
                            install(dm, id)
                        }
                        DownloadManager.STATUS_FAILED -> {
                            close()
                            Toast.makeText(applicationContext, "Unduhan gagal", Toast.LENGTH_LONG).show()
                        }
                        else -> {
                            if (total > 0) {
                                val percent = (done * 100 / total).toInt()
                                bar.isIndeterminate = false
                                bar.progress = percent
                                label.text = "$percent% (${done / 1048576} / ${total / 1048576} MB)"
                            }
                            handler.postDelayed(this, 500)
                        }
                    }
                }
            }
        })
    }

    private fun Activity.install(dm: DownloadManager, id: Long) {
        val uri = dm.getUriForDownloadedFile(id) ?: return
        startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}
