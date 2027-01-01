package com.hongtai.qimao

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongtai.qimao.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference

/** Disposable emulator only. Substitute an image producer at the external activity boundary. */
@RunWith(AndroidJUnit4::class)
class PhotoFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as HongtaiApp

    private fun tag(name: String): SemanticsNodeInteraction {
        ui.waitUntil(15_000) { ui.onAllNodesWithTag(name).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNodeWithTag(name)
    }

    private fun openForm(): LedgerModel {
        val activity = ui.activity
        val vm = ui.runOnIdle { ViewModelProvider(activity)[LedgerModel::class.java] }
        ui.runOnIdle { vm.open(Page.Register(LocalDate.now().minusDays(7))) }
        tag("add-photo").assertExists()
        return vm
    }

    private fun request(vm: LedgerModel, camera: Boolean): Intent {
        val selected = AtomicReference<Intent>()
        ui.runOnIdle { vm.photos.choose(vm.photos.edited.orEmpty(), camera, selected::set) }
        ui.waitUntil(10_000) { selected.get() != null }
        return selected.get()
    }

    private fun writePicture(uri: Uri, color: Int) {
        val image = createBitmap(150, 90)
        image.eraseColor(color)
        checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use {
            assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 90, it))
        }
        image.recycle()
    }

    @Test fun cameraCancelAndRotatedCaptureAcrossRecreation() {
        val vm = openForm()
        tag("add-photo").performScrollTo().performClick()
        tag("camera").assertIsDisplayed()
        tag("gallery").assertIsDisplayed()
        ui.onNodeWithText("取消").performClick()
        val cancelled = request(vm, true)
        val folder = File(app.cacheDir, "visit-camera")
        val empty = File(folder, checkNotNull(cancelled.clipData!!.getItemAt(0).uri?.lastPathSegment))
        ui.runOnIdle { vm.photos.result(Activity.RESULT_CANCELED, null) }
        ui.waitUntil(5_000) { !empty.exists() }
        assertNull(vm.photos.edited)

        val capture = request(vm, true)
        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, capture.action)
        assertTrue(capture.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        val uri = checkNotNull(capture.clipData!!.getItemAt(0).uri)
        assertEquals("${app.packageName}.visitphotos", uri.authority)
        writePicture(uri, Color.RED)
        val source = File(folder, checkNotNull(uri.lastPathSegment))
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        ui.activityRule.scenario.recreate()
        ui.runOnIdle { vm.photos.result(Activity.RESULT_OK, null) }
        tag("photo-0").assertExists()
        ui.waitUntil(5_000) { !source.exists() }
        val phone = "0002" + (System.currentTimeMillis() % 10_000_000).toString().padStart(7, '0')
        tag("phone").performScrollTo().performTextInput(phone)
        tag("name").performScrollTo().performTextInput("虚构拍照样例")
        tag("kind-NORMAL").performScrollTo().performClick()
        tag("submit").performScrollTo().performClick()
        tag("add-visit").assertExists()
        val visit = app.db.detail(requireNotNull(app.db.findPhone(phone)).id).visits.single()
        assertEquals("", visit.note)
        assertNull(vm.photos.edited)
        tag("visit-photos-${visit.id}").assertExists()
        val jpeg = app.db.photoBytes(visit.photos().single(), true)
        val photo = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(90, photo.width)
        assertEquals(150, photo.height)
        photo.recycle()
    }

    @Test fun multipleSelectionIsCopiedPreviewedAndDiscardedWithoutSaving() {
        val vm = openForm()
        val context = app
        val files = runBlocking { List(2) { context.newCapture() } }
        try {
            val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.visitphotos", it) }
            writePicture(uris[0], Color.GREEN)
            writePicture(uris[1], Color.BLUE)
            request(vm, false)
            val data = Intent().apply {
                clipData = ClipData.newRawUri("sample", uris[0]).apply { addItem(ClipData.Item(uris[1])) }
            }
            ui.runOnIdle { vm.photos.result(Activity.RESULT_OK, data) }
            tag("photo-1").assertExists()
            files.forEach { assertTrue(it.delete()) }
            tag("photo-0").performScrollTo().performClick()
            tag("photo-viewer").assertIsDisplayed()
            ui.onNodeWithText("1 / 2").assertExists()
            tag("photo-viewer").performTouchInput { swipeLeft() }
            ui.waitUntil(5_000) { ui.onAllNodesWithText("2 / 2").fetchSemanticsNodes().isNotEmpty() }
            tag("close-photo").performClick()
            tag("remove-photo-0").performScrollTo().performClick()
            ui.onNodeWithText("1/9").assertExists()
            ui.onNodeWithContentDescription("返回").performClick()
            ui.onNodeWithText("放弃编辑").performClick()
            tag("add-visit").assertExists()
            assertNull(vm.photos.edited)
        } finally { files.forEach { it.delete() } }
    }
}
