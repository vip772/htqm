package com.hongtai.qimao

import android.app.Application
import com.hongtai.qimao.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HongtaiApp : Application() {
    val db by lazy { Store(this) }
    val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
