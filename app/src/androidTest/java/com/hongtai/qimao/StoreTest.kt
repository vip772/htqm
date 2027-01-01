package com.hongtai.qimao

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hongtai.qimao.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class StoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val now = LocalDateTime.of(2026, 3, 2, 12, 30)
    private val today = now.toLocalDate()
    private val stamp = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val clock = Clock.fixed(Instant.ofEpochMilli(stamp), ZoneId.systemDefault())
    private val sample = Draft("测试甲", "10000000001", Kind.NORMAL, today, model = "样车A")
    private lateinit var store: Store

    @Before fun setup() { store = Store(context, null, clock) }
    @After fun close() = store.close()

    @Test fun differentDatesAndSameSecondKeepAllVisits() {
        val id = store.save(sample)
        val repeat = sample.copy(phone = "+86 100-0000-0001", kind = Kind.INTENT, model = "")
        assertThrows(InputError::class.java) { store.save(repeat) }
        assertThrows(InputError::class.java) { store.save(repeat.copy(name = "测试乙"), id) }
        assertEquals(id, store.save(repeat, id))
        store.save(sample.copy(day = today.minusDays(1), model = "曾经的车型"), id)
        assertEquals(1, store.search().size)
        val d = store.detail(id)
        assertEquals(3, d.visits.size)
        assertEquals(listOf(Kind.INTENT,Kind.NORMAL,Kind.NORMAL), d.visits.map { it.kind })
        assertEquals(stamp, d.visits.last().created)
        assertEquals(today.minusDays(1), d.visits.last().at.toLocalDate())
        assertEquals(1, store.day(today).unique)
        assertEquals(2, store.day(today).total)
        assertEquals(1, store.day(today).page(Kind.NORMAL).entries.size)
        assertEquals(1, store.day(today.minusDays(1)).total)
        assertEquals(2, store.visitDays(YearMonth.from(today)).size)
        assertEquals(id, store.search(Filter(text = "曾经", kind = Kind.INTENT)).single().person.id)
        assertTrue(store.search(Filter(text = "%")).isEmpty())
        assertTrue(store.search(Filter(start = today.plusDays(1))).isEmpty())
        assertEquals(Kind.INTENT, store.search().single().visit.kind)
        val report = store.report(Period.MONTH, today)
        assertEquals(1, report.unique)
        assertEquals(3, report.visits)
        assertEquals(1, report.repeat)
        assertEquals(mapOf(Kind.INTENT to 1), report.byKind)
        assertEquals(2, report.trend.size)
    }

    @Test fun dayFiltersCoverOlderVisitsAndPageIndependently() {
        val owner = store.save(sample.copy(kind = Kind.INTENT))
        repeat(3) { store.save(sample, owner) }
        val visits = store.detail(owner).visits
        val day = store.day(today, pageSize = 2)
        assertEquals(4, day.total)
        assertEquals(1, day.unique)
        assertEquals(1, day.interested)
        assertTrue(day.page(null).hasMore)
        assertTrue(day.page(Kind.NORMAL).hasMore)
        assertEquals(listOf(visits.last()), day.page(Kind.INTENT).entries.map { it.visit })
        assertFalse(day.page(Kind.INTENT).hasMore)
        assertTrue(day.page(Kind.DEAL).entries.isEmpty())
        for (kind in listOf(null, Kind.NORMAL)) {
            val first = day.page(kind)
            val next = store.dayPage(today, kind, size = 2, offset = first.entries.size)
            assertFalse(next.hasMore)
            assertEquals(visits.filter { kind == null || it.kind == kind }, (first.entries + next.entries).map { it.visit })
        }
    }

    @Test fun invalidSaveAndInvalidNextPlanRollback() {
        assertThrows(InputError::class.java) { store.save(sample.copy(followAt = stamp)) }
        assertNull(store.findPhone(sample.phone))
        assertThrows(InputError::class.java) { store.save(sample.copy(kind = null)) }
        val id = store.save(sample.copy(followAt = stamp + 60000))
        val task = store.tasks(TaskGroup.TODAY, stamp).single().task
        assertThrows(InputError::class.java) { store.finish(id, task.id, "已成交", "", stamp - 1) }
        assertTrue(store.tasks(TaskGroup.DONE, stamp).isEmpty())
        assertEquals(1, store.tasks(TaskGroup.LATE, stamp + 61000).size)
        store.finish(id, task.id, "已成交", "样例", today.plusDays(1).millis())
        assertEquals(1, store.tasks(TaskGroup.TOMORROW, stamp).size)
        assertEquals(1, store.tasks(TaskGroup.WEEK, stamp).size)
        assertEquals(1, store.tasks(TaskGroup.DONE, stamp).size)
        assertEquals(Kind.NORMAL, store.search().single().visit.kind)
        assertThrows(InputError::class.java) { store.finish(id, task.id, "重复保存", "", null) }
    }

    @Test fun editAndDeleteAreScopedAndArchiveIsReversible() {
        val a = store.save(sample.copy(followAt = stamp + 10000))
        val b = store.save(sample.copy(name = "测试乙", phone = "10000000002"))
        val first = store.detail(a).visits.single()
        assertThrows(InputError::class.java) { store.updatePerson(b, "测试乙", sample.phone, "") }
        assertThrows(InputError::class.java) { store.removeVisit(a, first.id) }
        assertThrows(InputError::class.java) { store.purge(a) }
        store.save(sample.copy(note = "更正"), a, first.id)
        assertEquals(first.copy(note = "更正"), store.detail(a).visits.single())
        store.star(a, true)
        assertEquals(a, store.search(Filter(stars = true)).single().person.id)
        store.archive(a, true)
        assertEquals(1, store.day(today).total)
        assertTrue(store.tasks(TaskGroup.OPEN, stamp).isEmpty())
        assertThrows(InputError::class.java) { store.save(sample, a) }
        store.archive(a, false)
        assertEquals(1, store.tasks(TaskGroup.OPEN, stamp).size)
        store.archive(a, true)
        store.purge(a)
        assertTrue(store.trash().isEmpty())
        assertNull(store.findPhone(sample.phone))
        assertEquals(b, store.search().single().person.id)
    }
}
