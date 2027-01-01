package com.hongtai.qimao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongtai.qimao.Page
import com.hongtai.qimao.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val listPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 104.dp)
internal val formPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp)
internal val spacing = Arrangement.spacedBy(12.dp)
internal const val PAGE_SIZE = 60
private val dayTitle = DateTimeFormatter.ofPattern("yyyy年M月d日  E", Locale.CHINA)

@Composable private fun Calendar(selected: LocalDate, dismiss: () -> Unit, choose: (LocalDate) -> Unit) {
    val vm = LocalLedger.current
    var month by remember { mutableStateOf(YearMonth.from(selected)) }
    val context = LocalContext.current
    AlertDialog(onDismissRequest = dismiss, title = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月") }
            TextButton(onClick = {
                pickDay(context, minOf(vm.today, month.atDay(1))) { month = YearMonth.from(it); choose(it) }
            }, modifier = Modifier.weight(1f)) { Heading("${month.year}年${month.monthValue}月") }
            IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.from(vm.today)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月")
            }
        }
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                for (s in "一二三四五六日") Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Hint(s.toString()) }
            }
            Load(month, read = { visitDays(month) }) { dates ->
                val offset = month.atDay(1).dayOfWeek.value - 1
                repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
                    Row {
                        repeat(7) { col ->
                            val day = week * 7 + col - offset + 1
                            val date = if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
                            val active = date == selected
                            val available = date != null && date <= vm.today
                            val marked = date != null && date in dates
                            val fg = when {
                                active -> MaterialTheme.colorScheme.onPrimary
                                !available -> MaterialTheme.colorScheme.outlineVariant
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            Box(Modifier.weight(1f).height(40.dp).clip(CircleShape)
                                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .clickable(enabled = available) { date?.let(choose) }
                                .semantics { if (date != null) contentDescription = "$date" + if (marked) " 有进店记录" else "" },
                                contentAlignment = Alignment.Center) {
                                if (date != null) Text(day.toString(), color = fg)
                                if (marked) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(5.dp)
                                    .background(if (active) Gold else MaterialTheme.colorScheme.tertiary, CircleShape))
                            }
                        }
                    }
                }
            }
            Hint("圆点表示当天有进店记录")
        }
    }, confirmButton = { TextButton(onClick = { choose(vm.today) }) { Text("今天") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}

@Composable internal fun Metric(value: Int, label: String, modifier: Modifier = Modifier, highlight: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), color = if (highlight) Gold else Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Color(0xFFD5E5F7), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable private fun DayPanel(list: DayList) {
    val vm = LocalLedger.current
    var calendar by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Navy).padding(12.dp, 8.dp, 12.dp, 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.day = vm.day.minusDays(1) }, modifier = Modifier.testTag("yesterday")) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "前一天", tint = Color.White)
            }
            TextButton(modifier = Modifier.weight(1f), onClick = { calendar = true }) {
                Icon(Icons.Default.DateRange, null, Modifier.size(18.dp), tint = Gold)
                Spacer(Modifier.width(6.dp))
                Text(vm.day.format(dayTitle), color = Color.White, fontWeight = FontWeight.Bold)
            }
            IconButton(enabled = vm.day < vm.today, onClick = { vm.day = vm.day.plusDays(1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "后一天", tint = Color.White.copy(alpha = if (vm.day < vm.today) 1f else .3f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Metric(list.unique, "进店人数", Modifier.weight(1f))
            Metric(list.total, "进店次数", Modifier.weight(1f))
            Metric(list.interested, "意向人数", Modifier.weight(1f), true)
        }
    }
    if (calendar) Calendar(vm.day, { calendar = false }) { calendar = false; vm.day = it }
}

@Composable private fun ClientCard(entry: Entry, history: Boolean) {
    val vm = LocalLedger.current
    val (person, visit, count) = entry
    Card(onClick = { vm.open(Page.Profile(person.id, if (history) visit.id else null)) },
        shape = corners, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth().testTag("client-${visit.id}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Name(person, Modifier.weight(1f))
                KindPill(visit.kind)
                Hint(if (history) visit.at.format(clockFormat) else "${count}次进店")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(person.phone.maskPhone(vm.mask), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Text(visit.model.ifEmpty { "车型未填" } + if (person.tag.isNotEmpty()) "  ·  ${person.tag}" else "",
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!history) Hint("最近进店  ${visit.at.format(stampFormat)}")
                }
                CallButton(person)
            }
            if (history) VisitThumbnails(visit, compact = true)
        }
    }
}

@Composable internal fun More(onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth()) { Text("加载更多") }
}

@Composable internal fun DailyScreen() {
    val vm = LocalLedger.current
    val date = vm.day
    val kind = vm.dayFilter
    val state = rememberLazyListState()
    LaunchedEffect(date) { state.scrollToItem(0) }
    Load(date, read = { day(date, PAGE_SIZE) }) { list ->
        // A filter change replaces just the rows, never the list, counters or scrolling chips.
        var requested by rememberSaveable(date, kind) { mutableIntStateOf(PAGE_SIZE) }
        var page by remember(date, kind, vm.version, list) { mutableStateOf(list.page(kind)) }
        val current = page
        val offset = current.entries.size
        val additional = requested - offset
        val loading = current.hasMore && additional > 0
        if (loading) {
            LaunchedEffect(date, kind, vm.version, list, additional) {
                try {
                    val next = withContext(Dispatchers.IO) { vm.db.dayPage(date, kind, additional, offset) }
                    page = VisitPage(current.entries + next.entries, next.hasMore)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    requested = offset
                    vm.message("无法加载更多进店记录，请重试")
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = listPadding, verticalArrangement = spacing) {
            item(key = "summary") { DayPanel(list) }
            item(key = "day-filter") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Heading(if (date == vm.today) "今日进店" else "当日进店")
                        Spacer(Modifier.weight(1f))
                        if (date != vm.today) TextButton(onClick = { vm.day = vm.today }) { Text("回到今天") }
                    }
                    KindFilter(kind) { vm.dayFilter = it }
                }
            }
            if (current.entries.isEmpty()) item {
                if (kind != null) Empty("当天没有这类进店记录", "可切换到“全部”查看")
                else Empty("当天还没有进店记录", "点击右下角登记进店")
            }
            items(current.entries, key = { it.visit.id }) { ClientCard(it, true) }
            if (current.hasMore) item {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else More { requested = offset + PAGE_SIZE }
            }
        }
    }
}

@Composable internal fun PeopleScreen() {
    val vm = LocalLedger.current
    val context = LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }
    var query by remember { mutableStateOf(search) }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    var stars by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var from by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var until by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(search) { if (search.isNotBlank()) delay(220); query = search }
    val filter = Filter(query, kind, stars, from, until, tag)
    var count by rememberSaveable(filter) { mutableIntStateOf(PAGE_SIZE) }
    val limit = count
    val state = rememberLazyListState()
    LaunchedEffect(filter) { state.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            OutlinedTextField(search, { search = it.take(100) },
                modifier = Modifier.fillMaxWidth().testTag("search"), singleLine = true,
                placeholder = { Text("姓名、电话、车型或标签") }, shape = corners,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Default.Clear, "清除搜索") } })
            KindFilter(kind) { kind = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(stars, { stars = !stars }, { Text("星标") },
                    leadingIcon = { Icon(Icons.Default.Star, null, Modifier.size(18.dp)) })
                Spacer(Modifier.weight(1f))
                if (from != null || until != null || tag != null) TextButton(onClick = { from = null; until = null; tag = null }) { Text("重置筛选") }
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "日期 / 标签") }
            }
            if (expanded) {
                Chips {
                    OutlinedButton(onClick = { pickDay(context, from ?: vm.today) {
                        if (it > (until ?: vm.today)) vm.message("开始日期不能晚于结束日期") else from = it
                    } }) { Text(from?.toString() ?: "进店起日") }
                    OutlinedButton(onClick = { pickDay(context, until ?: vm.today) {
                        if (from != null && it < from!!) vm.message("结束日期不能早于开始日期") else until = it
                    } }) { Text(until?.toString() ?: "进店止日") }
                }
                Load(read = { choices(Book.TAG) }) { tags ->
                    if (tags.isNotEmpty()) Chips {
                        for (item in tags) FilterChip(tag == item, { tag = if (tag == item) null else item }, { Text(item) })
                    }
                }
            }
        }
        Load(filter, limit, read = { this.search(filter, limit + 1) }) { entries ->
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = listPadding, verticalArrangement = spacing) {
                if (entries.isEmpty()) item { Empty("没有符合条件的客户", "可修改筛选条件或登记进店") }
                items(entries.take(limit), key = { it.person.id }) { ClientCard(it, false) }
                if (entries.size > limit) item { More { count += PAGE_SIZE } }
            }
        }
    }
}
