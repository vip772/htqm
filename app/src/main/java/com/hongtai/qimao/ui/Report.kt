package com.hongtai.qimao.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hongtai.qimao.data.*
import java.time.YearMonth
import java.util.Locale

@Composable internal fun ReportScreen() {
    val vm = LocalLedger.current
    val context = LocalContext.current
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    var anchor by rememberSaveable { mutableStateOf(vm.today) }
    val unit = period
    val start = unit.start(anchor)
    val next = unit.move(start, 1)
    val date = when (unit) {
        Period.DAY -> start.toString()
        Period.WEEK -> "$start 至 ${next.minusDays(1)}"
        Period.MONTH -> "${start.year}年${start.monthValue}月"
        Period.YEAR -> "${start.year}年"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(formPadding), verticalArrangement = spacing) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (item in Period.entries) FilterChip(unit == item, { period = item }, { Text(item.title) })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { anchor = vm.today }) { Text(if (unit == Period.DAY) "今天" else "本${unit.title}") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { anchor = unit.move(start, -1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一时段") }
            TextButton(modifier = Modifier.weight(1f), onClick = { pickDay(context, anchor) { anchor = it } }) { Text(date) }
            IconButton(onClick = { anchor = next }, enabled = next <= vm.today) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一时段") }
        }
        Load(unit, start, read = { report(unit, start) }) { report ->
            Row(Modifier.fillMaxWidth().clip(corners).background(Navy).padding(horizontal = 8.dp, vertical = 18.dp)) {
                Metric(report.unique, "进店人数", Modifier.weight(1f))
                Metric(report.visits, "进店次数", Modifier.weight(1f))
                Metric(report.repeat, "复访人数", Modifier.weight(1f), true)
            }
            Panel {
                Heading("客户构成")
                for (kind in Kind.entries) {
                    val number = report.byKind[kind] ?: 0
                    Bar(kind.title, number, report.unique, "$number 人  ${percent(number, report.unique)}")
                }
                HorizontalDivider()
                val sales = report.byKind[Kind.DEAL] ?: 0
                Text("成交占比  ${percent(sales, report.unique)}      待跟进  ${report.pending} 人", fontWeight = FontWeight.Bold)
                Hint("按时段内最后一次进店的手选类型统计，成交占比为已成交人数 ÷ 进店人数。待跟进按计划时间统计。")
            }
            Panel {
                Heading("进店趋势 · ${when (unit) { Period.DAY -> "每小时"; Period.YEAR -> "每月"; else -> "每天" }}")
                if (report.trend.isEmpty()) Hint("此时段暂无进店记录") else {
                    val maximum = report.trend.values.maxOrNull() ?: 1
                    val times = when (unit) {
                        Period.DAY -> (0..23).associate { h ->
                            val hour = h.toString().padStart(2, '0')
                            "$hour:00" to (report.trend[hour] ?: 0)
                        }
                        Period.YEAR -> (1..12).associate { m ->
                            "${m}月" to (report.trend[YearMonth.of(start.year, m).toString()] ?: 0)
                        }
                        else -> generateSequence(start) { it.plusDays(1) }.takeWhile { it < next }.associate { d ->
                            d.toString().takeLast(5) to (report.trend[d.toString()] ?: 0)
                        }
                    }
                    for ((label, n) in times) Bar(label, n, maximum, "$n 次")
                }
            }
            Panel {
                Heading("热门车型 · 按进店次数")
                if (report.topModels.isEmpty()) Hint("此时段暂无车型数据")
                val maximum = report.topModels.values.maxOrNull() ?: 1
                for ((model, n) in report.topModels) Bar(model, n, maximum, "$n 次")
            }
        }
    }
}

private fun percent(count: Int, total: Int) = if (total == 0) "—" else
    String.format(Locale.CHINA, "%.1f%%", count * 100.0 / total)

@Composable private fun Bar(label: String, value: Int, total: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.widthIn(min = 56.dp, max = 92.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(progress = { value.toFloat() / total.coerceAtLeast(1) },
            modifier = Modifier.weight(1f).height(7.dp), trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        Hint(text)
    }
}
