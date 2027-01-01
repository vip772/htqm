package com.hongtai.qimao.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hongtai.qimao.Page
import com.hongtai.qimao.Tab
import com.hongtai.qimao.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class Defaults(val person: Person?, val edit: Visit?, val models: List<String>, val tags: List<String>)

@Composable internal fun RegisterScreen(page: Page.Register, onPhoto: (Intent) -> Unit) {
    Load(page, read = {
        val owner = page.person?.let { person(it) }
        val prior = page.visit?.let { visit(it, requireNotNull(owner).id) }
        Defaults(owner, prior, choices(Book.MODEL), choices(Book.TAG))
    }) { defaults -> RegisterForm(page, defaults, onPhoto) }
}

@Composable private fun Suggestions(options: List<String>, current: String, select: (String) -> Unit) {
    if (options.isEmpty()) return
    Chips {
        for (item in options) FilterChip(selected = current == item, onClick = { select(if (item == current) "" else item) },
            label = { Text(item) })
    }
}

@Composable private fun ManualKind(selected: Kind?, select: (Kind) -> Unit) {
    Column {
        Heading("客户类型 *")
        for (pair in Kind.entries.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (kind in pair) FilterChip(
                    selected = selected == kind, onClick = { select(kind) },
                    modifier = Modifier.weight(1f).testTag("kind-${kind.name}"),
                    label = { Text(kind.title, fontWeight = FontWeight.Medium) },
                    leadingIcon = if (selected == kind) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null
                )
            }
        }
    }
}

@Composable private fun RegisterForm(page: Page.Register, defaults: Defaults, onPhoto: (Intent) -> Unit) {
    val vm = LocalLedger.current
    val context = LocalContext.current
    val prior = defaults.edit
    val focus = LocalFocusManager.current
    var missingKind by rememberSaveable { mutableStateOf(false) }
    var phone by rememberSaveable { mutableStateOf(defaults.person?.phone.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(defaults.person?.name.orEmpty()) }
    var accepted by rememberSaveable { mutableStateOf<Long?>(null) }
    var kind by rememberSaveable { mutableStateOf(prior?.kind) }
    var model by rememberSaveable { mutableStateOf(prior?.model.orEmpty()) }
    var budget by rememberSaveable { mutableStateOf(prior?.budget.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(prior?.note.orEmpty()) }
    var tag by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(prior?.at?.toLocalDate() ?: page.date) }
    var time by rememberSaveable { mutableStateOf(prior?.at?.toLocalTime()) }
    var due by rememberSaveable { mutableStateOf<Long?>(null) }
    var changed by rememberSaveable { mutableStateOf(false) }
    val original = remember(prior) { prior?.photos().orEmpty() }
    val photoEdits = vm.photos.edited
    val pictures = photoEdits ?: original
    Editing(changed || pictures != original)
    val key = phoneKey(phone)
    var match by remember(key) { mutableStateOf<Person?>(null) }
    LaunchedEffect(key, vm.version) {
        if (key != null && defaults.person == null) {
            delay(160)
            try {
                match = withContext(Dispatchers.IO) { vm.db.findPhone(key) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                vm.message("档案查询失败，保存时将再次核对")
            }
        }
    }
    val found = match
    val owner = defaults.person ?: found?.takeIf { it.removed == null && it.id == accepted }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(formPadding), verticalArrangement = spacing) {
        Panel {
            Heading("客户信息")
            if (defaults.person == null) {
                Field("电话 *", phone, 40, "phone", phone = true) { phone = it; changed = true; accepted = null }
            }
            when {
                owner != null -> {
                    Name(owner)
                    Hint(owner.phone.maskPhone(vm.mask) + if (owner.tag.isEmpty()) "" else "  ·  ${owner.tag}")
                    if (prior == null) Hint("使用已有档案，保留以往进店记录。")
                }
                found != null && found.removed != null -> Text("该号码在回收站中，请先到“设置 → 回收站”恢复客户。",
                    color = MaterialTheme.colorScheme.error)
                found != null -> {
                    Text("这个电话已登记在 ${found.name} 名下。")
                    FilledTonalButton(onClick = { accepted = found.id; changed = true }, modifier = Modifier.testTag("link-existing")) {
                        Text("使用此档案再次登记")
                    }
                }
                else -> {
                    Field("姓名 *", name, 60, "name") { name = it; changed = true }
                    if (defaults.tags.isNotEmpty()) {
                        Hint("客户标签（可选）")
                        Suggestions(defaults.tags, tag) { tag = it; changed = true }
                    }
                }
            }
        }
        Panel {
            ManualKind(kind) { kind = it; missingKind = false; changed = true }
            Field("意向车型", model, 100, "model") { model = it; changed = true }
            Suggestions(defaults.models, model) { model = it; changed = true }
            Field("购车预算（如 12～15 万）", budget, 40) { budget = it; changed = true }
            Field("进店备注", note, 2000, multiline = true) { note = it; changed = true }
            EditVisitPhotos(pictures, onPhoto)
        }
        Panel {
            Heading("进店日期与时间")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickDay(context, date) { date = it; changed = true } }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(6.dp)) { Text(date.toString()) }
                OutlinedButton(onClick = {
                    pickTime(context, time ?: vm.now.localTime().toLocalTime()) { time = it; changed = true }
                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                    Text(time?.format(clockFormat) ?: "自动取时")
                }
            }
            if (prior == null) {
                Hint(if (time == null) "进店时刻默认取保存时的时分秒。登记时间由系统记录。" else "登记时间由系统记录，不受进店时间影响。")
                if (time != null) TextButton(onClick = { time = null }) { Text("恢复自动取时") }
                DueField(due) { due = it; changed = true }
                if (due != null && !vm.remind) Hint("已安排的事项可在跟进页查看，系统通知请在设置中开启。")
            } else Hint("原登记时间  ${prior.created.localTime().format(stampFormat)}")
        }
        if (missingKind) {
            Text("请手动选择客户类型", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
        }
        SaveButton(if (prior != null) "保存修改" else "保存进店记录") {
            focus.clearFocus()
            if (kind == null) {
                missingKind = true
            } else if (found != null && owner == null) {
                vm.message(if (found.removed == null) "请先确认已有档案" else "请先从回收站恢复客户")
            } else {
                val draft = Draft(owner?.name ?: name, phone, kind, date, time, model, budget, note, due, tag)
                vm.change(
                    if (prior == null) "进店记录已保存" else "进店记录已更新",
                    centeredSuccess = prior == null,
                    after = {
                        vm.back()
                        if (vm.page == null) {
                            vm.day = draft.day
                            vm.dayFilter = null
                            vm.tab = Tab.VISITS
                        }
                    }
                ) { save(draft, owner?.id, prior?.id, photoEdits) }
            }
        }
    }
}

@Composable internal fun EditScreen(id: Long) {
    val vm = LocalLedger.current
    Load(id, read = { person(id) to choices(Book.TAG) }) { (person, choices) ->
        var name by rememberSaveable { mutableStateOf(person.name) }
        var phone by rememberSaveable { mutableStateOf(person.phone) }
        var tag by rememberSaveable { mutableStateOf(person.tag) }
        var confirm by remember { mutableStateOf(false) }
        Editing(name != person.name || phone != person.phone || tag != person.tag)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(formPadding), verticalArrangement = spacing) {
            Panel {
                Field("姓名 *", name, 60) { name = it }
                Field("电话 *", phone, 40, phone = true) { phone = it }
                Field("客户标签", tag, 40) { tag = it }
                Suggestions(choices, tag) { tag = it }
                Hint("姓名与电话属于客户档案，修改后所有日期都会显示新信息。")
            }
            SaveButton("更新档案") { confirm = true }
        }
        if (confirm) Confirm("更新客户档案？", "请确认这是同一位客户。不会合并其他号码的记录。", "确认更新", { confirm = false }) {
            val edit = Triple(name, phone, tag)
            vm.change("档案已更新", after = vm::back) { updatePerson(id, edit.first, edit.second, edit.third) }
        }
    }
}
