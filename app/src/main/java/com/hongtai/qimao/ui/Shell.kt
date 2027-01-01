@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.hongtai.qimao.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hongtai.qimao.Document
import com.hongtai.qimao.LedgerModel
import com.hongtai.qimao.Page
import com.hongtai.qimao.Tab
import kotlinx.coroutines.delay

private val LocalDirty = staticCompositionLocalOf<MutableState<Boolean>> { error("No edit state") }

@Composable internal fun Editing(changed: Boolean) {
    val state = LocalDirty.current
    SideEffect { state.value = changed }
}

@Composable fun LockScreen(hint: String, unlock: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(large = true)
            Text("宏泰汽贸", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Hint(hint)
            Button(onClick = unlock) { Icon(Icons.Default.Lock, null); Spacer(Modifier.width(6.dp)); Text("验证身份") }
        }
    }
}

private fun title(page: Page?, tab: Tab) = when (page) {
    null -> when (tab) {
        Tab.VISITS -> "宏泰汽贸"
        Tab.PEOPLE -> "客户档案"
        Tab.TASKS -> "客户跟进"
        Tab.REPORT -> "经营统计"
        Tab.SETTINGS -> "设置"
    }
    is Page.Register -> when { page.visit != null -> "编辑进店记录"; page.person != null -> "再次进店"; else -> "登记进店" }
    is Page.Profile -> "客户详情"
    is Page.Edit -> "编辑客户档案"
    is Page.Follow -> if (page.plan) "安排跟进" else "记录跟进"
    is Page.Catalog -> page.book.title
    Page.Trash -> "回收站"
}

@Composable private fun Tabs(vm: LedgerModel) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = 0.dp) {
        Tab.entries.forEach { tab ->
            NavigationBarItem(selected = vm.tab == tab, onClick = { if (!vm.busy) vm.tab = tab },
                modifier = Modifier.testTag("tab-${tab.name}"), label = { Text(tab.title) }, icon = {
                    when (tab) {
                        Tab.VISITS -> Icon(Icons.Default.DateRange, null)
                        Tab.PEOPLE -> Icon(Icons.Default.Person, null)
                        Tab.TASKS -> Icon(Icons.Default.Notifications, null)
                        Tab.SETTINGS -> Icon(Icons.Default.Settings, null)
                        Tab.REPORT -> {
                            val color = LocalContentColor.current
                            Canvas(Modifier.size(24.dp)) {
                                val u = size.width / 24
                                for (i in 0..2) {
                                    val h = (7 + 5 * i) * u
                                    drawRoundRect(color, Offset((3 + i * 7) * u, 21 * u - h),
                                        Size(4 * u, h), CornerRadius(u))
                                }
                            }
                        }
                    }
                })
        }
    }
}

@Composable fun Ledger(
    vm: LedgerModel, onLock: (Boolean) -> Unit, onDocument: (Document) -> Unit, onPhoto: (Intent) -> Unit
) {
    val host = remember(vm.page, vm.tab) { SnackbarHostState() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LedgerScaffold(vm, host, onLock, onDocument, onPhoto)
        Notices(vm, host)
    }
}

@Composable private fun Notices(vm: LedgerModel, host: SnackbarHostState) {
    val notice = vm.notice ?: return
    val current = notice.page == vm.page && notice.tab == vm.tab
    LaunchedEffect(notice, host) {
        if (current) {
            if (notice.centered) delay(2_000L) else host.showSnackbar(notice.text)
        }
        vm.consume(notice)
    }
    if (current && notice.centered) {
        DisposableEffect(notice) { onDispose { vm.consume(notice) } }
        // Text has no pointer handler, so gestures still reach the screen underneath.
        Text(notice.text, Modifier.padding(horizontal = 24.dp)
            .background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.medium)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.inverseOnSurface, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable private fun LedgerScaffold(
    vm: LedgerModel, host: SnackbarHostState, onLock: (Boolean) -> Unit,
    onDocument: (Document) -> Unit, onPhoto: (Intent) -> Unit
) {
    val page = vm.page
    val roots = rememberSaveableStateHolder()
    val dirty = remember(page) { mutableStateOf(false) }
    var warn by remember(page) { mutableStateOf(false) }
    val goBack = {
        if (!vm.busy) {
            if (dirty.value) warn = true else if (page != null) vm.back() else vm.tab = Tab.VISITS
        }
    }
    BackHandler(enabled = page != null || vm.tab != Tab.VISITS || vm.busy, onBack = goBack)
    CompositionLocalProvider(LocalLedger provides vm, LocalDirty provides dirty) {
        Scaffold(modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                Column {
                    Box {
                        TopAppBar(title = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (page == null && vm.tab == Tab.VISITS) Logo()
                                Text(title(page, vm.tab), fontWeight = FontWeight.Bold)
                            }
                        }, navigationIcon = {
                            if (page != null) IconButton(onClick = goBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                        }, actions = {
                            if (page == null && vm.tab == Tab.VISITS) {
                                IconButton(onClick = { vm.tab = Tab.PEOPLE }) { Icon(Icons.Default.Search, "查找客户") }
                            }
                        })
                        if (vm.busy) LinearProgressIndicator(Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                    }
                    // Reserve space: a bottom overlay can intercept the next form's Save action.
                    key(host) { SnackbarHost(host, Modifier.fillMaxWidth()) }
                }
            }, bottomBar = { if (page == null) Tabs(vm) },
            floatingActionButton = {
                if (page == null && (vm.tab == Tab.VISITS || vm.tab == Tab.PEOPLE)) {
                    ExtendedFloatingActionButton(onClick = {
                        vm.open(Page.Register(if (vm.tab == Tab.VISITS) vm.day else vm.today))
                    }, modifier = Modifier.testTag("add-visit"), containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary, icon = { Icon(Icons.Default.Add, null) },
                        text = { Text("登记进店") })
                }
            }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                key(page) {
                    when (page) {
                        null -> roots.SaveableStateProvider(vm.tab.name) {
                            when (vm.tab) {
                                Tab.VISITS -> DailyScreen()
                                Tab.PEOPLE -> PeopleScreen()
                                Tab.TASKS -> TasksScreen()
                                Tab.REPORT -> ReportScreen()
                                Tab.SETTINGS -> SettingsScreen(onLock, onDocument)
                            }
                        }
                        is Page.Register -> RegisterScreen(page, onPhoto)
                        is Page.Profile -> ProfileScreen(page)
                        is Page.Edit -> EditScreen(page.id)
                        is Page.Follow -> FollowScreen(page)
                        is Page.Catalog -> CatalogScreen(page.book)
                        Page.Trash -> TrashScreen()
                    }
                }
            }
        }
        if (warn) Confirm("放弃本次编辑？", "还没有保存，返回后本次填写的内容将丢失。", "放弃编辑", { warn = false }, true, vm::back)
        vm.picked?.let { (doc, uri) -> TransferDialog(doc, uri) }
    }
}
