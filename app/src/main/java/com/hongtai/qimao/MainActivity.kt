package com.hongtai.qimao

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hongtai.qimao.ui.HongtaiTheme
import com.hongtai.qimao.ui.Ledger
import com.hongtai.qimao.ui.LockScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val model by viewModels<LedgerModel>()
    private lateinit var prompt: BiometricPrompt
    private val files = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val doc = model.document
        model.document = null
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && doc != null && uri?.scheme == "content") model.picked = doc to uri
    }

    // Always registered, including while the lock screen replaces the registration UI.
    private val photos = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        model.photos.result(result.resultCode, result.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prompt = BiometricPrompt(this, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = model.authenticated()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                model.authTarget = null
                if (model.locked) model.lockHint = errString.toString() else model.message("验证已取消")
            }
        })
        if (savedInstanceState == null && intent.action == Reminders.OPEN) model.openTasks()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    model.tick()
                    delay(60_000L - System.currentTimeMillis() % 60_000L)
                }
            }
        }
        setContent {
            HongtaiTheme(model.theme) { dark ->
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                val holder = rememberSaveableStateHolder()
                if (model.locked) {
                    LockScreen(model.lockHint) { authenticate(null) }
                } else {
                    holder.SaveableStateProvider("ledger") {
                        Ledger(model, onLock = { authenticate(it) }, onDocument = ::chooseFile, onPhoto = { photos.launch(it) })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as HongtaiApp).reconcileReminders()
    }

    override fun onStop() {
        if (model.lockEnabled && !isChangingConfigurations) model.locked = true
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Reminders.OPEN) model.openTasks()
    }

    private fun authenticate(enable: Boolean?) {
        val methods = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(methods) != BiometricManager.BIOMETRIC_SUCCESS) {
            val reason = "请先在手机系统设置中启用锁屏密码或生物识别"
            if (model.locked) model.lockHint = reason else model.message(reason)
            return
        }
        model.authTarget = enable
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("宏泰汽贸").setSubtitle(when (enable) { true -> "开启应用锁"; false -> "关闭应用锁"; null -> "验证身份以查看客户" })
            .setAllowedAuthenticators(methods).build())
    }

    private fun chooseFile(doc: Document) {
        if (model.busy || model.document != null) return
        val reading = doc == Document.RESTORE
        val intent = Intent(if (reading) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            type = when (doc) {
                Document.BACKUP -> "application/octet-stream"
                Document.RESTORE -> "*/*"
                Document.EXCEL -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            }
            if (!reading) {
                val ext = if (doc == Document.EXCEL) "xlsx" else "htqm"
                putExtra(Intent.EXTRA_TITLE, "宏泰汽贸-${model.today}.$ext")
            }
        }
        model.document = doc
        try { files.launch(intent) } catch (_: android.content.ActivityNotFoundException) {
            model.document = null
            model.message("没有可用的本地文件选择器")
        }
    }
}
