package com.hongtai.qimao.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongtai.qimao.LedgerModel
import com.hongtai.qimao.R
import com.hongtai.qimao.ThemeChoice
import com.hongtai.qimao.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal val LocalLedger = staticCompositionLocalOf<LedgerModel> { error("Ledger not attached") }
internal val Gold = Color(0xFFF5D397)
internal val Navy = Brush.linearGradient(listOf(Color(0xFF1A4976), Color(0xFF09203D)))
internal val corners = RoundedCornerShape(18.dp)
private val dayColors = lightColorScheme(
    primary = Color(0xFF174A7C), onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E9FF), onPrimaryContainer = Color(0xFF0B335C),
    secondary = Color(0xFF4B6178), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEAFF), onSecondaryContainer = Color(0xFF113A67),
    tertiary = Color(0xFF835803), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE8B8), onTertiaryContainer = Color(0xFF563700),
    surface = Color(0xFFF4F7FB), onSurface = Color(0xFF112439),
    background = Color(0xFFF4F7FB), onBackground = Color(0xFF112439),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEEF3FA),
    surfaceContainer = Color(0xFFEBF1F9), surfaceContainerHigh = Color(0xFFE5ECF6),
    surfaceContainerHighest = Color(0xFFDFE8F3), onSurfaceVariant = Color(0xFF4E6177),
    outlineVariant = Color(0xFFD6DFEB), outline = Color(0xFF718198)
)
private val nightColors = darkColorScheme(
    primary = Color(0xFFACD2FF), onPrimary = Color(0xFF0A3359),
    primaryContainer = Color(0xFF1B446C), onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFFB4CADE), onSecondary = Color(0xFF0F314D),
    secondaryContainer = Color(0xFF294563), onSecondaryContainer = Color(0xFFD6E9FF),
    tertiary = Gold, onTertiary = Color(0xFF422B00),
    tertiaryContainer = Color(0xFF553F18), onTertiaryContainer = Gold,
    background = Color(0xFF0C1625), onBackground = Color(0xFFE7EDF7),
    surface = Color(0xFF0C1625), onSurface = Color(0xFFE7EDF7),
    surfaceContainerLowest = Color(0xFF142236), surfaceContainerLow = Color(0xFF17273D),
    surfaceContainer = Color(0xFF1C2D43), surfaceContainerHigh = Color(0xFF22354F),
    surfaceContainerHighest = Color(0xFF2B415B), onSurfaceVariant = Color(0xFFB2C2D6),
    outlineVariant = Color(0xFF344962), outline = Color(0xFF8B9AB4)
)

@Composable fun HongtaiTheme(choice: ThemeChoice, content: @Composable (Boolean) -> Unit) {
    val dark = when (choice) {
        ThemeChoice.AUTO -> isSystemInDarkTheme()
        ThemeChoice.DAY -> false
        ThemeChoice.NIGHT -> true
    }
    MaterialTheme(colorScheme = if (dark) nightColors else dayColors) { content(dark) }
}

@Composable internal fun Logo(large: Boolean = false) {
    Box(Modifier.size(if (large) 84.dp else 38.dp).clip(RoundedCornerShape(if (large) 22.dp else 11.dp))
        .background(Navy), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_ht), null, Modifier.requiredSize(if (large) 102.dp else 48.dp), tint = Color.Unspecified)
    }
}

@Composable internal fun Panel(
    modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth().clip(corners).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun Empty(title: String, detail: String = "") {
    Column(Modifier.fillMaxWidth().padding(20.dp, 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        Heading(title)
        if (detail.isNotEmpty()) Hint(detail)
    }
}

@Composable internal fun KindPill(kind: Kind) {
    val (bg, fg) = when (kind) {
        Kind.NORMAL -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        Kind.INTENT -> Color(0xFFFFE5C2) to Color(0xFF853D00)
        Kind.DEAL -> Color(0xFFD0F4E0) to Color(0xFF06603A)
        Kind.LOST -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Text(kind.title, Modifier.clip(CircleShape).background(bg).padding(10.dp, 4.dp), color = fg,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
}

@Composable internal fun Name(person: Person, modifier: Modifier = Modifier) {
    Text((if (person.star) "★ " else "") + person.name, modifier, style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable internal fun CallButton(person: Person) {
    val context = LocalContext.current
    val model = LocalLedger.current
    FilledTonalIconButton(onClick = {
        val dial = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", person.phone, null))
        try { context.startActivity(dial) } catch (_: ActivityNotFoundException) { model.message("未找到拨号应用") }
    }) { Icon(Icons.Default.Call, "打开拨号界面") }
}

@Composable internal fun Chips(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable internal fun KindFilter(current: Kind?, select: (Kind?) -> Unit) {
    Chips {
        FilterChip(current == null, { select(null) }, { Text("全部") })
        for (kind in Kind.entries) FilterChip(current == kind, { select(kind) }, { Text(kind.title) })
    }
}

@Composable internal fun Field(
    label: String, value: String, limit: Int, test: String = label, phone: Boolean = false,
    multiline: Boolean = false, onValue: (String) -> Unit
) {
    OutlinedTextField(value, { if (it.length <= limit) onValue(it) }, Modifier.fillMaxWidth().testTag(test),
        label = { Text(label) }, singleLine = !multiline, minLines = if (multiline) 3 else 1,
        maxLines = if (multiline) 6 else 1, shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (phone) KeyboardType.Phone else KeyboardType.Text))
}

@Composable internal fun SaveButton(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("submit"),
        enabled = enabled && !LocalLedger.current.busy) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable internal fun Confirm(
    title: String, body: String, yes: String, dismiss: () -> Unit, danger: Boolean = false, confirm: () -> Unit
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(body) },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = { dismiss(); confirm() }) {
            Text(yes, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        } })
}

/** Drop results of cancelled screens. A null load never masquerades as an empty customer list. */
@Composable internal fun <T : Any> Load(
    vararg keys: Any?, read: Store.() -> T, show: @Composable (T) -> Unit
) {
    val model = LocalLedger.current
    val request = keys.toList()
    var value by remember(request) { mutableStateOf<T?>(null) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    LaunchedEffect(model.version, request) {
        error = null
        try {
            value = withContext(Dispatchers.IO) { model.db.read() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            error = (e as? InputError)?.message ?: "无法读取本机数据"
        }
    }
    val loaded = value
    when {
        error != null -> Panel { Text(error.orEmpty()); TextButton(onClick = model::refresh) { Text("重试") } }
        loaded != null -> show(loaded)
        else -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

internal fun pickDay(context: Context, value: LocalDate, past: Boolean = true, picked: (LocalDate) -> Unit) {
    DatePickerDialog(context, { _, y, m, d -> picked(LocalDate.of(y, m + 1, d)) },
        value.year, value.monthValue - 1, value.dayOfMonth).apply {
        if (past) datePicker.maxDate = System.currentTimeMillis() else datePicker.minDate = System.currentTimeMillis()
    }.show()
}

internal fun pickTime(context: Context, value: LocalTime, picked: (LocalTime) -> Unit) {
    TimePickerDialog(context, { _, h, m -> picked(LocalTime.of(h, m)) }, value.hour, value.minute, true).show()
}

@Composable internal fun DueField(value: Long?, optional: Boolean = true, changed: (Long?) -> Unit) {
    val context = LocalContext.current
    val vm = LocalLedger.current
    val date = value?.localTime() ?: vm.now.localTime().plusHours(1)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(modifier = Modifier.weight(1f), onClick = {
            pickDay(context, maxOf(date.toLocalDate(), vm.today), false) { day ->
                pickTime(context, date.toLocalTime()) { time ->
                    val at = day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    if (at <= System.currentTimeMillis()) vm.message("请选择未来时间") else changed(at)
                }
            }
        }) {
            Icon(Icons.Default.Notifications, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (value == null) "安排跟进时间" + (if (optional) "（可选）" else "")
                else "${date.toLocalDate()}  ${date.format(clockFormat)}")
        }
        if (optional && value != null) IconButton(onClick = { changed(null) }) { Icon(Icons.Default.Close, "清除跟进时间") }
    }
}
