package com.hongtai.qimao

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.hongtai.qimao.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.io.File

class HongtaiApp : Application() {
    val db by lazy { Store(this) }
    val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var cleanCaptures: Job

    override fun onCreate() {
        super.onCreate()
        // A process killed in the external camera may have left an uncommitted capture.
        cleanCaptures = work.launch {
            File(cacheDir, "visit-camera").listFiles()?.forEach { it.delete() }
        }
    }

    internal suspend fun newCapture(): File {
        cleanCaptures.join()
        val folder = File(cacheDir, "visit-camera")
        check(folder.isDirectory || folder.mkdirs())
        return File.createTempFile("capture-", ".jpg", folder)
    }

    internal fun discardCapture(file: File, uri: Uri?) {
        work.launch {
            try {
                if (uri != null) revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: SecurityException) {
                // The external activity may have already relinquished the temporary grant.
            } finally {
                file.delete()
            }
        }
    }

    fun reconcileReminders(onFinish: () -> Unit = {}) {
        work.launch {
            try {
                Reminders.sync(this@HongtaiApp)
            } catch (_: Exception) {
                // Notification availability must not affect a saved visit. Retry at next foreground.
            } finally {
                onFinish()
            }
        }
    }
}
