package com.hongtai.qimao.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hongtai.qimao.Page
import com.hongtai.qimao.data.*
import java.time.LocalDateTime

private data class ActivityLine(val at: LocalDateTime, val visit: Visit? = null, val task: Task? = null)

@Composable internal fun ProfileScreen(page: Page.Profile) {
    val vm = LocalLedger.current
    var archive by remember { mutableStateOf(false) }
    Load(page.id, read = { detail(page.id) }) { detail ->
        val p = detail.person
        val visits = detail.visits
        val recent = visits.first()
        val focus = visits.firstOrNull { it.id == page.focus }
        val upcoming = remember(detail) { detail.tasks.filter { it.done == null }.sortedBy { it.due } }
        val timeline = remember(detail, focus) {
            val times = visits.filter { it.id != focus?.id }.map { ActivityLine(it.at, visit = it) }
            val finished = detail.tasks.mapNotNull { t -> t.done?.let { ActivityLine(it.localTime(), task = t) } }
            (times + finished).sortedByDescending { it.at }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = formPadding, verticalArrangement = spacing) {
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Name(p, Modifier.weight(1f))
                        KindPill(recent.kind)
                        IconToggleButton(checked = p.star, onCheckedChange = { vm.change("") { star(p.id, it) } }) {
                            Icon(Icons.Default.Star, if (p.star) "取消星标" else "设为星标",
                                tint = if (p.star) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.phone.maskPhone(vm.mask), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary)
                        CallButton(p)
                    }
                    if (p.tag.isNotBlank()) Hint("标签  ${p.tag}")
                    Text("累计进店 ${visits.size} 次    ·    完成跟进 ${detail.tasks.size - upcoming.size} 次", fontWeight = FontWeight.Medium)
                    Hint("首次进店  ${visits.last().at.format(stampFormat)}")
                    Hint("最近进店  ${recent.at.format(stampFormat)}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.open(Page.Register(vm.today, p.id)) }, Modifier.weight(1f)) { Text("再次进店") }
                        FilledTonalButton(onClick = { vm.open(Page.Edit(p.id)) }, Modifier.weight(1f)) { Text("编辑档案") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.open(Page.Follow(p.id, true)) }, Modifier.weight(1f)) { Text("安排跟进") }
                        OutlinedButton(onClick = { vm.open(Page.Follow(p.id, false)) }, Modifier.weight(1f)) { Text("记录跟进") }
                    }
                }
            }
            if (focus != null) item(key = "focus-${focus.id}") { VisitLine(focus, visits.size > 1, true) }
            if (upcoming.isNotEmpty()) item { Heading("待跟进") }
            items(upcoming, key = { "pending-${it.id}" }) { TaskCard(p, it, false) }
            if (timeline.isNotEmpty()) item { Heading(if (focus != null) "其他动态" else "进店与跟进记录") }
            items(timeline, key = { if (it.visit != null) "v${it.visit.id}" else "t${it.task?.id}" }) { line ->
                line.visit?.let { VisitLine(it, visits.size > 1, false) }
                line.task?.let { TaskCard(p, it, false) }
            }
            item {
                TextButton(onClick = { archive = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("移至回收站", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (archive) Confirm("将客户移至回收站？", "进店和跟进记录将一同隐藏，提醒暂停。可从设置中恢复。",
            "移至回收站", { archive = false }, true) {
            vm.change("客户已移至回收站", after = vm::back) { this.archive(p.id, true) }
        }
    }
}

@Composable private fun VisitLine(visit: Visit, removable: Boolean, focus: Boolean) {
    val vm = LocalLedger.current
    var delete by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth(), shape = corners,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, if (focus) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading(if (focus) "所选进店记录" else "进店")
                Spacer(Modifier.weight(1f))
                KindPill(visit.kind)
            }
            Text(visit.at.format(stampFormat), fontWeight = FontWeight.Bold)
            Text("车型  ${visit.model.ifEmpty { "未填写" }}")
            if (visit.budget.isNotBlank()) Text("预算  ${visit.budget}")
            if (visit.note.isNotBlank()) Text(visit.note)
            VisitThumbnails(visit)
            Hint("登记时间  ${visit.created.localTime().format(stampFormat)}")
            Row {
                TextButton(onClick = { vm.open(Page.Register(visit.at.toLocalDate(), visit.person, visit.id)) }) { Text("编辑记录") }
                if (removable) TextButton(onClick = { delete = true }) { Text("删除此次", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (delete) Confirm("删除这一次进店记录？", "本次备注和图片会一并删除，不影响其他进店和跟进。此操作无法撤销。",
        "删除此次", { delete = false }, true) { vm.change("记录已删除") { removeVisit(visit.person, visit.id) } }
}

@Composable internal fun TasksScreen() {
    val vm = LocalLedger.current
    val group = vm.group
    val now = vm.now
    var count by rememberSaveable(group) { mutableIntStateOf(PAGE_SIZE) }
    val limit = count
    val state = rememberLazyListState()
    LaunchedEffect(group) { state.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            Chips {
                val sections = listOf(TaskGroup.OPEN, TaskGroup.TODAY, TaskGroup.LATE, TaskGroup.TOMORROW, TaskGroup.WEEK, TaskGroup.DONE)
                for (item in sections) FilterChip(group == item, { vm.group = item }, { Text(item.title) })
            }
        }
        val bucket = if (group == TaskGroup.LATE) now / 60000L else vm.today.toEpochDay()
        Load(group, limit, bucket, read = { tasks(group, now, limit + 1) }) { list ->
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = formPadding, verticalArrangement = spacing) {
                if (list.isEmpty()) item { Empty("此分组暂无跟进记录", "可在客户详情中安排或记录跟进") }
                items(list.take(limit), key = { it.task.id }) { TaskCard(it.person, it.task, true) }
                if (list.size > limit) item { More { count += PAGE_SIZE } }
            }
        }
    }
}

@Composable private fun TaskCard(p: Person, task: Task, title: Boolean) {
    val vm = LocalLedger.current
    var cancel by remember { mutableStateOf(false) }
    Panel {
        if (title) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Name(p); Hint(p.phone.maskPhone(vm.mask)) }
                TextButton(onClick = { vm.open(Page.Profile(p.id)) }) { Text("详情") }
                CallButton(p)
            }
        }
        if (task.done == null) {
            val late = task.due < vm.now
            Text((if (late) "已逾期  " else "待跟进  ") + task.due.localTime().format(stampFormat),
                color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
        } else {
            Heading("跟进 · ${task.result}")
            Hint(task.done.localTime().format(stampFormat))
        }
        if (task.note.isNotEmpty()) Text(task.note)
        if (task.done == null) Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { vm.open(Page.Follow(p.id, false, task.id)) }) { Text("填写结果") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { cancel = true }) { Text("取消待办") }
        }
    }
    if (cancel) Confirm("取消这条跟进计划？", "此待办及提醒将删除，不影响历史跟进。", "取消待办", { cancel = false }, true) {
        vm.change("待办已取消") { this.cancel(p.id, task.id) }
    }
}

@Composable internal fun FollowScreen(page: Page.Follow) {
    val vm = LocalLedger.current
    Load(page, read = {
        val owner = person(page.person)
        val task = page.task?.let { id -> detail(page.person).tasks.firstOrNull { it.id == id && it.done == null }
            ?: throw InputError("该跟进已处理") }
        owner to task
    }) { (p, task) ->
        var due by rememberSaveable { mutableStateOf<Long?>(null) }
        var result by rememberSaveable { mutableStateOf("") }
        var note by rememberSaveable { mutableStateOf(task?.note.orEmpty()) }
        Editing(result.isNotBlank() || due != null || note != task?.note.orEmpty())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(formPadding), verticalArrangement = spacing) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Name(p); Hint(p.phone.maskPhone(vm.mask)) }
                    CallButton(p)
                }
                if (!page.plan) {
                    if (task != null) Hint("计划时间  ${task.due.localTime().format(stampFormat)}")
                    Field("跟进结果 *", result, 60) { result = it }
                    Chips {
                        for (item in listOf("已接通","未接听","暂时考虑","准备到店","已成交","暂无购车意向")) {
                            FilterChip(result == item, { result = item }, { Text(item) })
                        }
                    }
                    Hint("跟进结果不会改变客户类型。要修改分类，请编辑对应的进店记录。")
                }
                Field("备注", note, 2000, multiline = true) { note = it }
                DueField(due, optional = !page.plan) { due = it }
                if (due != null && !vm.remind) Hint("系统提醒尚未开启，可在设置中开启。")
            }
            SaveButton(if (page.plan) "保存跟进计划" else "保存跟进结果") {
                val at = due
                val outcome = result
                val memo = note
                vm.change("跟进已保存", after = vm::back) {
                    if (page.plan) plan(p.id, at ?: throw InputError("请选择跟进时间"), memo)
                    else finish(p.id, task?.id, outcome, memo, at)
                }
            }
        }
    }
}
