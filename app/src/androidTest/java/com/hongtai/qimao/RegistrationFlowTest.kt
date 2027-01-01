package com.hongtai.qimao

import android.view.WindowManager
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

    private var phase = "start"
    private val phone = "0000" + (System.currentTimeMillis() % 10_000_000).toString().padStart(7, '0')
    private val store get() = (ui.activity.application as HongtaiApp).db

    private fun await(target: String, condition: () -> Boolean) {
        try {
            ui.waitUntil(timeoutMillis = 12_000, condition = condition)
        } catch (timeout: ComposeTimeoutException) {
            // Limit the diagnostic to control identifiers and the synthetic fixture count.
            val markers = listOf("add-visit", "phone", "name", "link-existing", "submit", "yesterday")
                .filter { ui.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
            val visits = store.findPhone(phone)?.let { store.detail(it.id).visits.size } ?: 0
            throw AssertionError("phase=$phase; waiting=$target; controls=$markers; saved=$visits", timeout)
        }
    }

    private fun tag(label: String): SemanticsNodeInteraction {
        await(label) { ui.onAllNodesWithTag(label).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNodeWithTag(label)
    }

    private fun see(label: String) {
        await("screen text") { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    // The editable name also matches hasText(name). The list-only action cannot appear until
    // the asynchronous transaction has succeeded and the form has been popped.
    private fun awaitDailyList(name: String) {
        tag("add-visit").assertExists()
        ui.onNodeWithTag("submit").assertDoesNotExist()
        see(name)
    }

    @Test fun dayFiltersKeepHeaderAndChipsMountedAndShowOnlyMatchingVisits() {
        phase = "daily filters"
        val sample = Draft("虚构筛选样例", "0001" + phone.takeLast(7), Kind.INTENT, LocalDate.now().minusDays(2))
        val owner = store.save(sample)
        val intent = store.detail(owner).visits.single().id
        store.save(sample.copy(kind = Kind.NORMAL), owner)
        val normal = store.detail(owner).visits.first().id
        repeat(2) { tag("yesterday").performClick() }
        tag("client-$normal").assertExists()
        val header = tag("yesterday").fetchSemanticsNode().id
        fun chip(label: String) = ui.onNode(hasText(label) and isSelectable())
        val filters = chip("全部").fetchSemanticsNode().id
        fun pick(label: String) {
            chip(label).performScrollTo().performClick().assertIsSelected()
            // A transient full-screen loader would dispose these nodes even if the query is fast.
            assertEquals(header, ui.onNodeWithTag("yesterday").fetchSemanticsNode().id)
            assertEquals(filters, chip("全部").fetchSemanticsNode().id)
        }
        repeat(2) {
            pick(Kind.INTENT.title)
            ui.onNodeWithTag("client-$intent").assertExists()
            ui.onNodeWithTag("client-$normal").assertDoesNotExist()
            pick(Kind.NORMAL.title)
            ui.onNodeWithTag("client-$normal").assertExists()
            ui.onNodeWithTag("client-$intent").assertDoesNotExist()
            pick(Kind.DEAL.title)
            pick(Kind.LOST.title)
            ui.onNodeWithText("当天没有这类进店记录").assertExists()
            pick("全部")
            ui.onNodeWithTag("client-$normal").assertExists()
        }
    }

    @Test fun newVisitConfirmationIsCenteredAndNeverMovesTheDayPanel() {
        phase = "save confirmation"
        tag("add-visit").performClick()
        tag("phone").performTextInput("0002" + phone.takeLast(7))
        tag("name").performTextInput("虚构提示样例")
        tag("kind-NORMAL").performScrollTo().performClick()
        val save = tag("submit").performScrollTo()
        val text = "进店记录已保存"
        ui.mainClock.autoAdvance = false
        try {
            save.performClick()
            await("daily list and transient confirmation") {
                ui.mainClock.advanceTimeByFrame()
                ui.onAllNodesWithTag("yesterday").fetchSemanticsNodes().isNotEmpty() &&
                    ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
            val center = ui.onRoot().fetchSemanticsNode().boundsInRoot.center
            val notice = ui.onNodeWithText(text).assertIsDisplayed().assertHasNoClickAction()
                .fetchSemanticsNode().boundsInRoot.center
            assertEquals(center.x, notice.x, 1f)
            assertEquals(center.y, notice.y, 1f)
            val before = ui.onNodeWithTag("yesterday").fetchSemanticsNode().boundsInRoot
            ui.mainClock.advanceTimeBy(2_200L)
            ui.onNodeWithText(text).assertDoesNotExist()
            assertEquals(before, ui.onNodeWithTag("yesterday").fetchSemanticsNode().boundsInRoot)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun mainWindowAllowsScreenCapture() {
        tag("yesterday").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(0, ui.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    @Test fun manuallyClassifyThenLinkASecondVisitOnAnotherDay() {
        val today = LocalDate.now()
        val name = "虚构登记样例"
        check(store.findPhone(phone) == null) { "Use a fresh debug emulator" }
        phase = "first form"
        tag("add-visit").performClick()
        tag("phone").performTextInput(phone)
        tag("name").performTextInput(name)
        tag("model").performScrollTo().performTextInput("样车甲")
        tag("phone").assertTextContains(phone)
        tag("name").assertTextContains(name)
        tag("model").assertTextContains("样车甲")
        phase = "type required"
        tag("kind-INTENT").assertIsNotSelected()
        tag("kind-NORMAL").assertIsNotSelected()
        tag("submit").performScrollTo().performClick()
        see("请手动选择客户类型")
        assertNull(store.findPhone(phone))
        phase = "first save"
        tag("kind-NORMAL").performScrollTo().performClick().assertIsSelected()
        tag("submit").performScrollTo().performClick()
        awaitDailyList(name)
        val id = requireNotNull(store.findPhone(phone)).id
        assertEquals(Kind.NORMAL, store.detail(id).visits.single().kind)
        phase = "switch day"
        tag("yesterday").performClick()
        see("回到今天")
        phase = "duplicate lookup"
        tag("add-visit").performClick()
        tag("phone").assertExists()
        ui.onNodeWithText("进店记录已保存").assertDoesNotExist()
        tag("phone").performTextInput(phone)
        tag("link-existing").performScrollTo().performClick()
        phase = "second save"
        tag("kind-INTENT").performScrollTo().performClick().assertIsSelected()
        tag("submit").performScrollTo().performClick()
        awaitDailyList(name)
        val history = store.detail(id).visits
        assertEquals(2, history.size)
        assertEquals(listOf(today, today.minusDays(1)), history.map { it.at.toLocalDate() })
        assertEquals(listOf(Kind.NORMAL, Kind.INTENT), history.map { it.kind })
        assertEquals("", history.last().model)
        assertEquals(1, store.search(Filter(text = phone)).size)
        phase = "open saved detail"
        tag("client-${history.last().id}").performClick()
        see("客户详情")
        await("timeline") { ui.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("所选进店记录"))
        see("所选进店记录")
    }
}
