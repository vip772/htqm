package com.hongtai.qimao

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Disposable debug emulator only. Never change the device PIN, biometrics or system lock. */
@RunWith(AndroidJUnit4::class)
class InteractionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun versionIsAReadOnlyRowDirectlyBelowTrash() {
        ui.onNodeWithTag("tab-SETTINGS").performClick()
        ui.onNodeWithText("宏泰汽贸").assertIsDisplayed()
        ui.onNodeWithText("本机离线版", substring = true).assertDoesNotExist()
        ui.onNodeWithText("客户资料仅保存在本机", substring = true).assertDoesNotExist()
        ui.onNodeWithText("手机锁屏后，再次进入应用时需要验证。").assertExists()
        val value = ui.onNodeWithText(BuildConfig.VERSION_NAME).performScrollTo().assertIsDisplayed()
            .assertHasNoClickAction().fetchSemanticsNode().boundsInRoot
        val label = ui.onNodeWithText("版本号").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val trash = ui.onNodeWithText("回收站").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(trash.bottom < label.top && label.right < value.left)
        assertEquals(label.center.y, value.center.y, 1f)
    }

    @Test fun backgroundAndRecreationKeepAccessButDismissingThePhoneLockRevokesIt() {
        val activity = ui.activity
        val app = activity.application as HongtaiApp
        val vm = ui.runOnIdle { ViewModelProvider(activity)[LedgerModel::class.java] }
        check(BuildConfig.DEBUG && !vm.lockEnabled) { "Use an empty debug emulator" }
        val scenario = ui.activityRule.scenario
        try {
            // Substitute success only at the BiometricPrompt callback boundary.
            ui.runOnIdle {
                assertTrue(vm.beginAuthentication(true))
                assertFalse(vm.beginAuthentication(false))
                vm.authenticated()
                assertTrue(vm.lockEnabled && !vm.locked)
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            ui.runOnUiThread {
                // A screen power event alone need not mean the device has actually locked.
                app.screenEvents.onReceive(app, Intent(Intent.ACTION_SCREEN_OFF))
                app.screenEvents.onReceive(app, Intent(Intent.ACTION_SCREEN_ON))
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            ui.onNodeWithTag("add-visit").assertIsDisplayed()
            scenario.recreate()
            ui.onNodeWithTag("add-visit").assertIsDisplayed()

            scenario.moveToState(Lifecycle.State.CREATED)
            ui.runOnUiThread { app.screenEvents.onReceive(app, Intent(Intent.ACTION_USER_PRESENT)) }
            scenario.moveToState(Lifecycle.State.RESUMED)
            ui.onNodeWithText("验证身份").assertIsDisplayed()
            ui.onNodeWithTag("add-visit").assertDoesNotExist()
            ui.runOnIdle {
                vm.beginAuthentication(null)
                vm.authenticationError("已取消")
                vm.authenticated() // No pending request: ignore a late callback.
                assertTrue(vm.locked)
                vm.beginAuthentication(null)
                vm.authenticated()
            }
            ui.onNodeWithTag("add-visit").assertIsDisplayed()
        } finally {
            ui.runOnUiThread {
                if (vm.lockEnabled) {
                    vm.beginAuthentication(false)
                    vm.authenticated()
                }
            }
        }
    }
}
