package com.hongtai.qimao

import com.hongtai.qimao.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RulesTest {
    private val now = LocalDateTime.of(2026, 3, 2, 12, 30)
    private val draft = Draft("测试甲", "10000000001", null, now.toLocalDate())

    @Test fun kindIsRequiredEvenWithAModel() {
        for (model in listOf("", "测试样车")) {
            assertThrows(InputError::class.java) { draft.copy(model = model).validate(now) }
            for (kind in Kind.entries) draft.copy(kind = kind, model = model).validate(now)
        }
    }

    @Test fun phoneNormalizationDoesNotSilentlyStripInvalidInput() {
        assertEquals(draft.phone, phoneKey("+86 100-0000-0001"))
        assertEquals(draft.phone, phoneKey("0086 10000000001"))
        assertEquals("01000000000", phoneKey("(010) 0000-0000"))
        listOf("123", "ABC10000000001", "*10000000001#", "++10000000001", "10000000001;1").forEach { assertNull(phoneKey(it)) }
        assertFalse(draft.phone.maskPhone(true).contains("000000"))
        assertEquals(draft.phone, draft.phone.maskPhone(false))
    }

    @Test fun disallowFutureVisits() {
        val d = draft.copy(kind = Kind.NORMAL)
        assertThrows(InputError::class.java) { d.copy(day = d.day.plusDays(1)).validate(now) }
        assertThrows(InputError::class.java) { d.copy(time = now.plusMinutes(1).toLocalTime()).validate(now) }
        d.copy(day = d.day.minusDays(1)).validate(now)
    }

    @Test fun calendarBoundaries() {
        assertEquals(LocalDate.of(2025,12,29), Period.WEEK.start(LocalDate.of(2026,1,1)))
        assertEquals(LocalDate.of(2024,2,29), Period.MONTH.move(LocalDate.of(2024,1,31),1))
        assertEquals(LocalDate.of(2026,1,1), Period.YEAR.start(now.toLocalDate()))
    }
}
