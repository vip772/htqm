package com.hongtai.qimao

import android.app.Application
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.edit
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

    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    internal val appLock: AppLockSession by lazy {
        val enabled = prefs.getBoolean("lock", false)
        if (enabled) watchKeyguard()
        AppLockSession(enabled) { active ->
            if (active) watchKeyguard() else unregisterReceiver(screenEvents)
            prefs.edit { putBoolean("lock", active) }
        }
    }

    // Application scope also covers a stopped Activity, the external camera and the file picker.
    internal val screenEvents: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON -> checkDeviceLock()
                // Delivery can be deferred until the app returns, after the keyguard has gone.
                Intent.ACTION_USER_PRESENT -> appLock.observeKeyguard(showing = false, dismissed = true)
            }
        }
    }

    private fun watchKeyguard() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        // All three actions are protected broadcasts. System UI can send USER_PRESENT under
        // its own UID, so the receiver must accept that sender as well as the system server.
        ContextCompat.registerReceiver(this, screenEvents, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    internal fun checkDeviceLock() {
        // Screen off can precede the system lock delay. Check the actual keyguard each time.
        val guard = keyguard
        appLock.observeKeyguard(guard?.isDeviceLocked == true || guard?.isKeyguardLocked == true)
    }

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
