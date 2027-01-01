package com.hongtai.qimao

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hongtai.qimao.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Tab(val title: String) { VISITS("进店"), PEOPLE("客户"), TASKS("跟进"), REPORT("统计"), SETTINGS("设置") }
enum class ThemeChoice(val title: String) { AUTO("跟随系统"), DAY("浅色"), NIGHT("深色") }
enum class Document(val title: String) { BACKUP("加密备份"), RESTORE("恢复备份"), EXCEL("导出 Excel") }

sealed interface Page {
    data class Register(val date: LocalDate, val person: Long? = null, val visit: Long? = null) : Page
    data class Profile(val id: Long, val focus: Long? = null) : Page
    data class Edit(val id: Long) : Page
    data class Follow(val person: Long, val plan: Boolean, val task: Long? = null) : Page
    data class Catalog(val book: Book) : Page
    data object Trash : Page
}

class LedgerModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HongtaiApp
    private val settings = app.prefs
    val db = app.db
    class Notice(val text: String, val page: Page?, val tab: Tab, val centered: Boolean = false)
    var notice by mutableStateOf<Notice?>(null)
        private set
    var theme by mutableStateOf(ThemeChoice.entries.firstOrNull { it.name == settings.getString("theme", null) } ?: ThemeChoice.AUTO)
        private set
    var mask by mutableStateOf(settings.getBoolean("mask", false))
        private set
    var remind by mutableStateOf(settings.getBoolean("remind", false))
        private set
    val lockEnabled get() = app.appLock.enabled
    val locked get() = app.appLock.locked
    private val defaultLockHint = "使用系统指纹、人脸或锁屏密码解锁"
    var lockHint by mutableStateOf(defaultLockHint)
    private var pendingAuth: AppLockSession.Request? = null
    var document: Document? = null
    var picked by mutableStateOf<Pair<Document, Uri>?>(null)
    var now by mutableLongStateOf(System.currentTimeMillis())
        private set
    var today by mutableStateOf(now.localTime().toLocalDate())
        private set
    var day by mutableStateOf(today)
    var dayFilter by mutableStateOf<Kind?>(null)
    var tab by mutableStateOf(Tab.VISITS)
    var group by mutableStateOf(TaskGroup.OPEN)
    internal val photos = PhotoEditor(app, viewModelScope, ::message)
    val busy: Boolean get() = writing || photos.busy
    private var writing by mutableStateOf(false)
    var version by mutableIntStateOf(0)
        private set
    private val routes = mutableStateListOf<Page>()
    val page: Page? get() = routes.lastOrNull()

    fun open(page: Page) { if (!busy && this.page != page) routes.add(page) }
    fun back() {
        if (busy || routes.isEmpty()) return
        if (routes.removeAt(routes.lastIndex) is Page.Register) photos.discard()
    }
    override fun onCleared() {
        photos.discard()
        super.onCleared()
    }
    fun message(text: String) { notice = Notice(text, page, tab) }
    fun consume(value: Notice) { if (notice === value) notice = null }
    fun refresh() { version++ }
    fun tick() {
        now = System.currentTimeMillis()
        val current = now.localTime().toLocalDate()
        if (today != current) {
            if (day == today) day = current
            today = current
        }
    }

    fun openTasks() {
        if (page != null || busy) { message("有待跟进事项，请在跟进页查看"); return }
        tab = Tab.TASKS
        group = TaskGroup.OPEN
    }

    fun appearance(value: ThemeChoice) {
        theme = value
        settings.edit { putString("theme", value.name) }
    }
    fun privacy(value: Boolean) {
        mask = value
        settings.edit { putBoolean("mask", value) }
    }
    fun reminders(value: Boolean) {
        remind = value
        settings.edit { putBoolean("remind", value) }
        app.reconcileReminders()
    }

    fun beginAuthentication(enable: Boolean?): Boolean {
        // The system callback has no request ID. Keep its original target until it completes.
        if (pendingAuth != null) return false
        pendingAuth = app.appLock.request(enable)
        return true
    }
    fun authenticationError(reason: String) {
        pendingAuth = null
        if (locked) lockHint = reason else message("验证已取消")
    }
    fun authenticated() {
        val request = pendingAuth ?: return
        pendingAuth = null
        app.checkDeviceLock()
        app.appLock.authenticated(request)
        lockHint = defaultLockHint
    }

    /** Only one write can be submitted at a time. Never log exception messages containing SQL arguments. */
    fun change(
        success: String, centeredSuccess: Boolean = false, after: () -> Unit = {}, work: Store.() -> Unit
    ) {
        if (busy || locked) return
        writing = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { db.work() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (bad: InputError) {
                message(bad.message ?: "请核对填写内容")
                return@launch
            } catch (_: Exception) {
                message("操作未完成，请检查文件、权限或剩余空间")
                return@launch
            } finally {
                writing = false
            }
            tick()
            refresh()
            after()
            if (success.isNotEmpty()) notice = Notice(success, page, tab, centeredSuccess)
            app.reconcileReminders()
        }
    }

    fun transfer(doc: Document, uri: Uri, password: CharArray) {
        picked = null
        val resolver = app.contentResolver
        val success = when (doc) {
            Document.BACKUP -> "加密备份已保存"
            Document.RESTORE -> "备份已恢复"
            Document.EXCEL -> "Excel 已导出，请妥善保管"
        }
        change(success, after = {
            if (doc == Document.RESTORE) {
                photos.discard()
                routes.clear()
                tab = Tab.VISITS
                dayFilter = null
                day = today
            }
        }) {
            try {
                when (doc) {
                    Document.RESTORE -> checkNotNull(resolver.openInputStream(uri)).use { restore(it, password) }
                    Document.BACKUP -> checkNotNull(resolver.openOutputStream(uri, "wt")).use { backup(it, password) }
                    Document.EXCEL -> checkNotNull(resolver.openOutputStream(uri, "wt")).use { exportExcel(it) }
                }
            } finally {
                password.fill(0.toChar())
            }
        }
    }
}
