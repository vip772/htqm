package com.hongtai.qimao.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.hongtai.qimao.BuildConfig
import com.hongtai.qimao.Document
import com.hongtai.qimao.Page
import com.hongtai.qimao.Reminders
import com.hongtai.qimao.ThemeChoice
import com.hongtai.qimao.data.*

@Composable private fun SettingLink(title: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = action), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable private fun SettingSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable internal fun SettingsScreen(onLock: (Boolean) -> Unit, onDocument: (Document) -> Unit) {
    val vm = LocalLedger.current
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = Reminders.allowed(context)
        onPauseOrDispose {}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && Reminders.allowed(context)
        vm.reminders(allowed)
        if (!allowed) vm.message("未获得通知权限，仍可在跟进页查看待办")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(formPadding), verticalArrangement = spacing) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Logo()
                Column { Heading("宏泰汽贸"); Hint("本机离线版  ${BuildConfig.VERSION_NAME}") }
            }
            Hint("客户资料仅保存在本机。卸载或清除数据前，请先做好加密备份。")
        }
        Panel {
            Heading("显示与隐私")
            Chips { for (t in ThemeChoice.entries) FilterChip(t == vm.theme, { vm.appearance(t) }, { Text(t.title) }) }
            SettingSwitch("隐藏电话中间号码", vm.mask, vm::privacy)
            SettingSwitch("应用锁", vm.lockEnabled, onLock)
            Hint("应用锁使用手机系统锁屏密码或生物识别。切至后台后再次打开需验证。")
        }
        Panel {
            Heading("跟进提醒")
            SettingSwitch("系统通知", vm.remind) { enable ->
                when {
                    !enable -> vm.reminders(false)
                    allowed -> vm.reminders(true)
                    Build.VERSION.SDK_INT >= 33 -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else -> vm.message("请先在系统设置中允许通知")
                }
            }
            if (!allowed) SettingLink(if (vm.remind) "通知被系统关闭，前往设置" else "查看系统通知权限") {
                try {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                } catch (_: android.content.ActivityNotFoundException) { vm.message("请在手机设置中手动开启通知") }
            }
            Hint("提醒不显示客户资料。系统省电策略可能使通知延后。")
        }
        Panel {
            Heading("登记选项")
            for (book in Book.entries) SettingLink(book.title) { vm.open(Page.Catalog(book)) }
        }
        Panel {
            Heading("本机数据")
            SettingLink("加密备份") { onDocument(Document.BACKUP) }
            SettingLink("恢复备份") { onDocument(Document.RESTORE) }
            SettingLink("导出 Excel") { export = true }
            SettingLink("回收站") { vm.open(Page.Trash) }
            Hint("请在系统选择器中选本地存储。加密备份含进店图片和回收站内容；Excel 不含图片和回收站，不能用于恢复。")
        }
    }
    if (export) Confirm("导出未加密的 Excel？",
        "将导出全部在用档案的完整电话、进店和跟进信息，不受号码隐藏设置影响。请勿上传或分享给无关人员。",
        "选择本地位置", { export = false }) { onDocument(Document.EXCEL) }
}

@Composable internal fun TransferDialog(doc: Document, uri: Uri) {
    val vm = LocalLedger.current
    val restore = doc == Document.RESTORE
    val excel = doc == Document.EXCEL
    var first by remember(uri) { mutableStateOf("") }
    var second by remember(uri) { mutableStateOf("") }
    var checked by remember(uri) { mutableStateOf(false) }
    val valid = excel || first.length in 8..128 && (if (restore) checked else first == second)
    AlertDialog(onDismissRequest = { vm.picked = null }, title = { Text(doc.title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
            Text(when (doc) {
                Document.BACKUP -> "请设置独立的强密码并妥善保管，丢失后无法恢复。备份含客户、进店及其图片、跟进、回收站和常用选项。图片较多时请预留足够空间。"
                Document.RESTORE -> "恢复将替换本机所有档案、进店及图片、跟进、回收站和常用选项。旧版备份不含图片，恢复后现有图片会被移除。请先备份。"
                Document.EXCEL -> "将把两张未加密的工作表写入选中的本地文件。"
            })
            if (!excel) {
                SecretField("备份密码（8～128 位）", first) { first = it }
                if (restore) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, { checked = it })
                        Text("我确认用备份替换当前数据")
                    }
                } else {
                    SecretField("再次输入密码", second) { second = it }
                    if (second.isNotEmpty() && first != second) Text("两次密码不一致", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }, dismissButton = { TextButton(onClick = { vm.picked = null }) { Text("取消") } },
        confirmButton = { Button(enabled = valid && !vm.busy, onClick = { vm.transfer(doc, uri, first.toCharArray()) }) {
            Text(if (restore) "替换并恢复" else "确认写入")
        } })
}

@Composable private fun SecretField(title: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 128) onValue(it) }, Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(), label = { Text(title) })
}

@Composable internal fun CatalogScreen(book: Book) {
    val vm = LocalLedger.current
    var value by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = spacing) {
        Field(book.title, value, if (book == Book.TAG) 40 else 100) { value = it }
        SaveButton("添加", value.isNotBlank()) {
            val text = value
            vm.change("已添加", after = { value = "" }) { choice(book, text, true) }
        }
        Hint("移除常用选项不会改动已保存的客户或进店信息。")
        Load(book, read = { choices(book) }) { options ->
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(options, key = { it }) { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item, Modifier.weight(1f))
                        TextButton(onClick = { vm.change("选项已移除") { choice(book, item, false) } }) { Text("移除") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable internal fun TrashScreen() {
    val vm = LocalLedger.current
    var deleting by remember { mutableStateOf<Person?>(null) }
    Load(read = { trash() }) { people ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = formPadding, verticalArrangement = spacing) {
            if (people.isEmpty()) item { Empty("回收站是空的") }
            items(people, key = { it.id }) { p ->
                Panel {
                    Name(p)
                    Text(p.phone.maskPhone(vm.mask))
                    Hint("移入时间  ${p.removed?.localTime()?.format(stampFormat)}")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        FilledTonalButton(onClick = { vm.change("已恢复客户和历史记录") { archive(p.id, false) } }) { Text("恢复") }
                        TextButton(onClick = { deleting = p }) { Text("永久删除", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    deleting?.let { p ->
        Confirm("永久删除 ${p.name}？", "档案、进店记录、图片和跟进事项都将永久删除。本机操作无法撤销，已导出的文件不受影响。",
            "永久删除", { deleting = null }, true) { vm.change("已永久删除") { purge(p.id) } }
    }
}
