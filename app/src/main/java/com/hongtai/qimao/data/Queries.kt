package com.hongtai.qimao.data

import androidx.core.database.sqlite.transaction
import java.time.LocalDate
import java.time.YearMonth

private const val JOINED = "visits v JOIN people p ON p.id=v.person WHERE p.removed IS NULL"
private const val ORDERED = " ORDER BY v.at DESC,v.id DESC"
private const val BETWEEN = " AND v.at>=? AND v.at<?"

/** A single snapshot for the counters and each filter's first page. Switching chips needs no I/O. */
fun Store.day(day: LocalDate, pageSize: Int = 60): DayList = readableDatabase.transaction {
    val args = listOf(day.toString(), day.plusDays(1).toString())
    val counts = select("""SELECT COUNT(*),COUNT(DISTINCT v.person),
        COUNT(DISTINCT CASE WHEN v.kind='INTENT' THEN v.person END) FROM $JOINED $BETWEEN""", args) {
        Triple(getInt(0), getInt(1), getInt(2))
    }.single()
    val all = dayPage(day, null, pageSize)
    val groups = Kind.entries.associateWith { kind ->
        // Filtering just the newest page would miss older visits of less frequent kinds.
        if (all.hasMore) dayPage(day, kind, pageSize)
        else VisitPage(all.entries.filter { it.visit.kind == kind }, false)
    }
    DayList(counts.first, counts.second, counts.third, all, groups)
}

fun Store.dayPage(day: LocalDate, kind: Kind?, size: Int, offset: Int = 0): VisitPage {
    val where = if (kind != null) " AND v.kind=?" else ""
    val args = listOfNotNull(day.toString(), day.plusDays(1).toString(), kind?.name, (size + 1).toString(), offset.toString())
    val entries = readableDatabase.select(
        "SELECT $PEOPLE,$VISITS,$PHOTO_COUNT FROM $JOINED $BETWEEN$where$ORDERED LIMIT ? OFFSET ?", args
    ) { Entry(person(), visit(6, photoCount = getInt(14))) }
    return VisitPage(entries.take(size), entries.size > size)
}

fun Store.visitDays(month: YearMonth): Set<LocalDate> = readableDatabase.select(
    "SELECT DISTINCT substr(v.at,1,10) FROM $JOINED $BETWEEN",
    listOf(month.atDay(1).toString(), month.plusMonths(1).atDay(1).toString())
) { LocalDate.parse(getString(0)) }.toSet()

/** A profile's current category is from the most recent actual visit, not the most recent data entry. */
fun Store.search(f: Filter = Filter(), limit: Int = 81): List<Entry> {
    val conditions = mutableListOf("p.removed IS NULL")
    val args = mutableListOf<String>()
    f.kind?.let { conditions += "v.kind=?"; args += it.name }
    if (f.stars) conditions += "p.star=1"
    f.tag?.let { conditions += "p.tag=?"; args += it }
    val text = f.text.trim()
    if (text.isNotEmpty()) {
        conditions += """(instr(lower(p.name),lower(?))>0 OR instr(p.phone,?)>0 OR instr(lower(p.tag),lower(?))>0
            OR EXISTS(SELECT 1 FROM visits m WHERE m.person=p.id AND instr(lower(m.model),lower(?))>0))"""
        args += listOf(text, phoneKey(text) ?: text, text, text)
    }
    if (f.start != null || f.end != null) {
        conditions += "EXISTS(SELECT 1 FROM visits d WHERE d.person=p.id AND d.at>=? AND d.at<?)"
        args += f.start?.toString().orEmpty()
        args += f.end?.plusDays(1)?.toString() ?: "9999-12-31 23:59:59"
    }
    val sql = """SELECT $PEOPLE,$VISITS,(SELECT COUNT(*) FROM visits x WHERE x.person=p.id)
        FROM people p JOIN visits v ON v.id=(SELECT id FROM visits WHERE person=p.id ORDER BY at DESC,id DESC LIMIT 1)
        WHERE ${conditions.joinToString(" AND ")} $ORDERED LIMIT ?"""
    return readableDatabase.select(sql, args + limit.toString()) { Entry(person(), visit(6), getInt(14)) }
}

fun Store.detail(id: Long): Detail = readableDatabase.transaction {
    val args = listOf(id.toString())
    Detail(person(id),
        select("SELECT $VISITS,$PHOTO_COUNT FROM visits v WHERE v.person=?$ORDERED", args) { visit(photoCount = getInt(8)) },
        select("SELECT $TASKS FROM tasks t WHERE t.person=? ORDER BY coalesce(t.done,t.due) DESC,t.id DESC", args) { task() }
    )
}

fun Store.trash() = readableDatabase.select("SELECT $PEOPLE FROM people p WHERE removed IS NOT NULL ORDER BY removed DESC") { person() }

fun Store.tasks(group: TaskGroup, now: Long, limit: Int = 81): List<TaskEntry> {
    val today = now.localTime().toLocalDate()
    val tomorrow = today.plusDays(1)
    val (from, to) = when (group) {
        TaskGroup.TODAY -> today.millis() to tomorrow.millis()
        TaskGroup.TOMORROW -> tomorrow.millis() to tomorrow.plusDays(1).millis()
        TaskGroup.LATE -> 0L to now
        TaskGroup.WEEK -> tomorrow.millis() to tomorrow.plusDays(7).millis()
        else -> 0L to Long.MAX_VALUE
    }
    val done = group == TaskGroup.DONE
    val order = if (done) "t.done DESC" else "t.due ASC"
    val clause = if (done) "t.done IS NOT NULL" else "t.done IS NULL AND t.due>=? AND t.due<?"
    val args = if (done) emptyList() else listOf(from.toString(), to.toString())
    return readableDatabase.select("SELECT $PEOPLE,$TASKS FROM $ACTIVE_TASKS AND $clause ORDER BY $order,t.id DESC LIMIT ?",
        args + limit.toString()) { TaskEntry(person(), task(6)) }
}

fun Store.report(period: Period, anchor: LocalDate): Report = readableDatabase.transaction {
    val from = period.start(anchor)
    val until = period.move(from, 1)
    val args = listOf("$from", "$until")
    val bucket = when (period) {
        Period.YEAR -> "substr(v.at,1,7)"
        Period.DAY -> "substr(v.at,12,2)"
        else -> "substr(v.at,1,10)"
    }
    val trend = select("SELECT $bucket,COUNT(*) FROM $JOINED $BETWEEN GROUP BY 1 ORDER BY 1", args) {
        getString(0) to getInt(1)
    }.toMap()
    val models = select("""SELECT v.model,COUNT(*) FROM $JOINED $BETWEEN AND v.model<>''
        GROUP BY v.model ORDER BY 2 DESC,1 LIMIT 5""", args) { getString(0) to getInt(1) }.toMap()
    // One row per person in the interval. No reliance on window functions on Android 8.
    val categories = select("""SELECT v.kind,COUNT(*) FROM visits v WHERE v.id IN (
        SELECT (SELECT m.id FROM visits m WHERE m.person=p.id AND m.at>=? AND m.at<?
            ORDER BY m.at DESC,m.id DESC LIMIT 1) FROM people p WHERE p.removed IS NULL
    ) GROUP BY v.kind""", args) { Kind.valueOf(getString(0)) to getInt(1) }.toMap()
    val repeat = number("""SELECT COUNT(DISTINCT v.person) FROM $JOINED $BETWEEN AND EXISTS(
        SELECT 1 FROM visits x WHERE x.person=v.person AND (x.at<v.at OR (x.at=v.at AND x.id<v.id)))""",
        "$from", "$until").toInt()
    val pending = number("SELECT COUNT(DISTINCT t.person) FROM $ACTIVE_TASKS AND t.done IS NULL AND t.due>=? AND t.due<?",
        from.millis().toString(), until.millis().toString()).toInt()
    Report(categories.values.sum(), trend.values.sum(), repeat, pending, categories, trend, models)
}
