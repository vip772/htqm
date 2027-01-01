package com.hongtai.qimao.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters.previousOrSame
import java.util.Locale

// Persist stable identifiers, never the enum ordinal or a translated label.
enum class Kind(val title: String) {
    INTENT("意向客户"), NORMAL("普通客户"), DEAL("已成交"), LOST("已流失")
}

enum class Book(val title: String) { MODEL("常用车型"), TAG("客户标签") }
enum class TaskGroup(val title: String) {
    TODAY("今天"), LATE("逾期"), TOMORROW("明天"), WEEK("未来七天"), OPEN("全部待办"), DONE("已完成")
}

enum class Period(val title: String) {
    DAY("日"), WEEK("周"), MONTH("月"), YEAR("年");

    fun start(day: LocalDate): LocalDate = when (this) {
        DAY -> day
        WEEK -> day.with(previousOrSame(DayOfWeek.MONDAY))
        MONTH -> day.withDayOfMonth(1)
        YEAR -> day.withDayOfYear(1)
    }

    fun move(day: LocalDate, offset: Long): LocalDate = when (this) {
        DAY -> day.plusDays(offset)
        WEEK -> day.plusWeeks(offset)
        MONTH -> day.plusMonths(offset)
        YEAR -> day.plusYears(offset)
    }
}

class InputError(message: String) : IllegalArgumentException(message)
internal fun checkInput(valid: Boolean, message: String) {
    if (!valid) throw InputError(message)
}

private val phoneLayout = Regex("[+0-9()（） \\u00a0-]+")
private val canonicalPhone = Regex("[+]?[0-9]{7,15}")
private val mainlandMobile = Regex("(?:[+]86|0086)(1[0-9]{10})")

/** A single customer key. Retain area-code zeroes and non-mainland country codes. */
fun phoneKey(text: String): String? {
    val input = text.trim()
    if (input.length > 40 || !phoneLayout.matches(input)) return null
    val compact = input.filter { it in '0'..'9' || it == '+' }
    val key = mainlandMobile.matchEntire(compact)?.groupValues?.get(1) ?: compact
    return key.takeIf(canonicalPhone::matches)
}

fun String.maskPhone(mask: Boolean): String = if (!mask) this else take(3) + "••••" + takeLast(if (length >= 10) 4 else 2)
val stampFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", Locale.ROOT)
val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
fun Long.localTime(zone: ZoneId = ZoneId.systemDefault()): LocalDateTime = Instant.ofEpochMilli(this).atZone(zone).toLocalDateTime()
fun LocalDate.millis(zone: ZoneId = ZoneId.systemDefault()) = atStartOfDay(zone).toInstant().toEpochMilli()

// Local wall time keeps the visit on its original business date. Creation times are absolute instants.
data class Person(val id: Long, val name: String, val phone: String, val star: Boolean,
                  val tag: String, val removed: Long?)
data class Visit(val id: Long, val person: Long, val at: LocalDateTime, val created: Long,
                 val kind: Kind, val model: String, val budget: String, val note: String,
                 val photoCount: Int = 0)
data class Entry(val person: Person, val visit: Visit, val visits: Int = 1)
data class Task(val id: Long, val person: Long, val due: Long, val done: Long?,
                val result: String, val note: String)
data class TaskEntry(val person: Person, val task: Task)
data class Detail(val person: Person, val visits: List<Visit>, val tasks: List<Task>)

data class Draft(
    val name: String,
    val phone: String,
    val kind: Kind?,
    val day: LocalDate,
    val time: LocalTime? = null,
    val model: String = "",
    val budget: String = "",
    val note: String = "",
    val followAt: Long? = null,
    val tag: String = ""
) {
    fun validate(now: LocalDateTime) {
        checkInput(name.isNotBlank() && name.length <= 60, "请填写客户姓名（最多 60 字）")
        checkInput(phoneKey(phone) != null, "请输入有效电话，含区号共 7～15 位数字")
        checkInput(kind != null, "请手动选择客户类型")
        checkInput(!day.atTime(time ?: now.toLocalTime()).isAfter(now), "进店时间不能晚于现在")
        checkInput(model.length <= 100 && budget.length <= 40 && note.length <= 2000 && tag.length <= 40, "填写内容过长")
    }
}

data class Filter(val text: String = "", val kind: Kind? = null, val stars: Boolean = false,
                  val start: LocalDate? = null, val end: LocalDate? = null, val tag: String? = null)
data class VisitPage(val entries: List<Entry>, val hasMore: Boolean)

data class DayList(
    val total: Int, val unique: Int, val interested: Int,
    private val all: VisitPage, private val groups: Map<Kind, VisitPage>
) {
    fun page(kind: Kind?): VisitPage = if (kind == null) all else groups.getValue(kind)
}
data class Report(
    val unique: Int, val visits: Int, val repeat: Int, val pending: Int,
    val byKind: Map<Kind, Int>, val trend: Map<String, Int>, val topModels: Map<String, Int>
)
