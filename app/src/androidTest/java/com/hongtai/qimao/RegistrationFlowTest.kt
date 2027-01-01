package com.hongtai.qimao

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongtai.qimao.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Run only in a disposable debug environment. Never clear an existing user database. */
@RunWith(AndroidJUnit4::class)
class RegistrationFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun tag(label: String): SemanticsNodeInteraction {
        ui.waitUntil(12_000) { ui.onAllNodesWithTag(label).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNodeWithTag(label)
    }

    private fun see(label: String) {
        ui.waitUntil(12_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    // The editable name also matches hasText(name). The list-only action cannot appear until
    // the asynchronous transaction has succeeded and the form has been popped.
    private fun awaitDailyList(name: String) {
        tag("add-visit").assertExists()
        ui.onNodeWithTag("submit").assertDoesNotExist()
        see(name)
    }

    @Test fun manuallyClassifyThenLinkASecondVisitOnAnotherDay() {
        val store = (ui.activity.application as HongtaiApp).db
        val today = LocalDate.now()
        val phone = "0000" + (System.nanoTime() % 10_000_000).toString().takeLast(7).padStart(7, '0')
        val name = "虚构登记样例"
        check(store.findPhone(phone) == null) { "Use a fresh debug emulator" }
        tag("add-visit").performClick()
        tag("phone").performTextInput(phone)
        tag("name").performTextInput(name)
        tag("model").performScrollTo().performTextInput("样车甲")
        tag("kind-INTENT").assertIsNotSelected()
        tag("kind-NORMAL").assertIsNotSelected()
        tag("submit").performScrollTo().performClick()
        see("请手动选择客户类型")
        assertNull(store.findPhone(phone))
        tag("kind-NORMAL").performScrollTo().performClick().assertIsSelected()
        tag("submit").performScrollTo().performClick()
        awaitDailyList(name)
        val id = requireNotNull(store.findPhone(phone)).id
        assertEquals(Kind.NORMAL, store.detail(id).visits.single().kind)
        tag("yesterday").performClick()
        see("回到今天")
        tag("add-visit").performClick()
        tag("phone").performTextInput(phone)
        tag("link-existing").performScrollTo().performClick()
        tag("kind-INTENT").performScrollTo().performClick().assertIsSelected()
        tag("submit").performScrollTo().performClick()
        awaitDailyList(name)
        val history = store.detail(id).visits
        assertEquals(2, history.size)
        assertEquals(listOf(today, today.minusDays(1)), history.map { it.at.toLocalDate() })
        assertEquals(listOf(Kind.NORMAL, Kind.INTENT), history.map { it.kind })
        assertEquals("", history.last().model)
        assertEquals(1, store.search(Filter(text = phone)).size)
        tag("client-${history.last().id}").performClick()
        see("客户详情")
        ui.waitUntil(12_000) { ui.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("所选进店记录"))
        see("所选进店记录")
    }
}
