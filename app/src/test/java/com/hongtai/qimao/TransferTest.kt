package com.hongtai.qimao

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hongtai.qimao.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TransferTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val sample = Draft("样例甲", "00000001", Kind.NORMAL, LocalDate.now(), model = "样车<&>", note = "=1+2")

    @Test fun encryptedRoundTripAndDamagedInput() {
        Store(context, null).use { store ->
            val owner = store.save(sample)
            store.save(sample.copy(kind = Kind.INTENT), owner)
            store.finish(owner, null, "接通", "备注", System.currentTimeMillis() + 60000)
            store.choice(Book.TAG, "样例标签", true)
            store.save(sample.copy(phone = "00000002")).also { store.archive(it, true) }
            val snapshot = store.detail(owner)
            val password = (1..20).map { ('a'..'z').random() }.toCharArray()
            val data = ByteArrayOutputStream().also { store.backup(it, password) }.toByteArray()
            assertFalse(data.toString(Charsets.UTF_8).contains(sample.name))
            store.updatePerson(owner, "新姓名", sample.phone, "")
            val damaged = data.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
            assertThrows(InputError::class.java) { store.restore(damaged.inputStream(), password) }
            assertThrows(InputError::class.java) { store.restore(data.inputStream(), CharArray(9) { '0' }) }
            assertEquals("新姓名", store.person(owner).name)
            store.restore(data.inputStream(), password)
            assertEquals(snapshot, store.detail(owner))
            assertEquals(1, store.trash().size)
            assertEquals(listOf("样例标签"), store.choices(Book.TAG))
        }
    }

    @Test fun workbookIsWellFormedAndContainsOnlyActiveRecordsAsText() {
        Store(context, null).use { store ->
            store.save(sample)
            store.save(sample.copy(name = "回收站样例", phone = "00000002")).also { store.archive(it, true) }
            val bytes = ByteArrayOutputStream().also { store.exportExcel(it) }.toByteArray()
            val files = mutableMapOf<String,String>()
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val content = zip.readBytes()
                    DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(content.inputStream())
                    files[entry.name] = content.toString(Charsets.UTF_8)
                }
            }
            assertEquals(6, files.size)
            val sheet = files.getValue("xl/worksheets/sheet1.xml")
            assertTrue(sheet.contains(sample.phone))
            assertTrue(sheet.contains("&lt;&amp;&gt;"))
            assertTrue(sheet.contains("=1+2"))
            assertFalse(sheet.contains("<f>"))
            assertFalse(sheet.contains("回收站样例"))
        }
    }
}
