package com.hongtai.qimao

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongtai.qimao.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.SecureRandom
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
class PhotoStoreTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val sample = Draft("虚构图例", "00000321", Kind.NORMAL, LocalDate.now().minusDays(3))

    private fun picture(color: Int, large: Boolean = false): VisitPhoto.Added {
        val edge = if (large) 640 else 60
        val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        if (large) {
            val random = java.util.Random(1234)
            val pixels = IntArray(edge * edge) { random.nextInt() or -0x1000000 }
            bitmap.setPixels(pixels, 0, edge, 0, 0, edge, edge)
        }
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out))
        bitmap.recycle()
        return readBackupPhoto(out.toByteArray())
    }

    @Test fun editsAreScopedAndBothDeletionPathsCascade() {
        Store(context, null).use { store ->
            val a = picture(android.graphics.Color.RED)
            val b = picture(android.graphics.Color.BLUE)
            val owner = store.save(sample, photos = listOf(a, b))
            val workbook = ByteArrayOutputStream().also { store.exportExcel(it) }
            ZipInputStream(workbook.toByteArray().inputStream()).use { zip ->
                while (true) {
                    val item = zip.nextEntry ?: break
                    assertFalse(item.name.startsWith("xl/media/"))
                }
            }
            val first = store.detail(owner).visits.single()
            assertEquals(2, first.photoCount)
            assertEquals(first, store.day(sample.day).page(null).entries.single().visit)
            store.save(sample.copy(day = sample.day.minusDays(1)), owner, photos = listOf(a))
            val second = store.detail(owner).visits.last()
            assertThrows(InputError::class.java) {
                store.save(sample.copy(note = "不应写入"), owner, first.id, second.photos())
            }
            assertEquals(first, store.visit(first.id, owner))
            // Removing slot zero compacts the old second image; a new image appends.
            store.save(sample, owner, first.id, listOf(first.photos().last(), a))
            store.save(sample.copy(note = "只改文字"), owner, first.id)
            val retained = store.visit(first.id, owner).photos()
            assertArrayEquals(b.jpeg, store.photoBytes(retained[0], true))
            assertArrayEquals(a.jpeg, store.photoBytes(retained[1], true))
            assertArrayEquals(a.thumb, store.photoBytes(second.photos().single(), false))
            store.save(sample, owner, first.id, emptyList())
            assertEquals(0, store.visit(first.id, owner).photoCount)
            store.save(sample, owner, first.id, List(9) { b })
            assertThrows(InputError::class.java) { store.save(sample, owner, photos = List(10) { a }) }
            assertEquals(2, store.detail(owner).visits.size)
            assertEquals(9, store.visit(first.id, owner).photoCount)
            store.removeVisit(owner, first.id)
            fun count() = store.readableDatabase.number("SELECT COUNT(*) FROM visit_photos")
            assertEquals(1L, count())
            store.archive(owner, true)
            assertEquals(1L, count())
            store.archive(owner, false)
            assertArrayEquals(a.jpeg, store.photoBytes(store.detail(owner).visits.single().photos().single(), true))
            store.archive(owner, true)
            store.purge(owner)
            assertEquals(0L, count())
        }
    }

    @Test fun migrationFromSchemaOnePreservesExistingRecords() {
        val name = "test-${UUID.randomUUID()}.db"
        try {
            val owner = Store(context, name).use { store ->
                val id = store.save(sample.copy(note = "原备注"))
                // Schema 1 is exactly the four original tables, before visit_photos.
                store.writableDatabase.execSQL("DROP TABLE visit_photos")
                store.writableDatabase.version = 1
                id
            }
            Store(context, name).use { store ->
                val prior = store.detail(owner).visits.single()
                assertEquals(2, store.readableDatabase.version)
                assertEquals("原备注", prior.note)
                assertEquals(0, prior.photoCount)
                store.save(sample, owner, prior.id, listOf(picture(android.graphics.Color.GREEN)))
                val updated = store.visit(prior.id, owner)
                assertEquals(prior.created, updated.created)
                assertEquals(1, updated.photoCount)
            }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun authenticatedBackupRestoresActiveAndArchivedPicturesOrRollsBackEverything() {
        Store(context, null).use { store ->
            val a = picture(android.graphics.Color.CYAN, large = true)
            val b = picture(android.graphics.Color.YELLOW)
            val owner = store.save(sample, photos = listOf(b))
            val id = store.detail(owner).visits.single().id
            val archived = store.save(sample.copy(phone = "00000322"), photos = listOf(a))
            store.archive(archived, true)
            val pass = UUID.randomUUID().toString().toCharArray()
            val bytes = ByteArrayOutputStream().also { store.backup(it, pass) }.toByteArray()
            assertTrue(bytes.size > 65536)
            store.purge(archived)
            store.save(sample.copy(note = "恢复前"), owner, id, listOf(a, b))
            val before = store.detail(owner)
            val incomplete = bytes.copyOf(bytes.size - 8)
            assertThrows(InputError::class.java) { store.restore(incomplete.inputStream(), pass) }
            assertEquals(before, store.detail(owner))
            assertTrue(store.trash().isEmpty())
            assertArrayEquals(a.jpeg, store.photoBytes(before.visits.single().photos()[0], true))
            store.restore(bytes.inputStream(), pass)
            assertArrayEquals(b.jpeg, store.photoBytes(store.visit(id, owner).photos().single(), true))
            assertEquals(archived, store.trash().single().id)
            store.archive(archived, false)
            val photo = store.detail(archived).visits.single().photos().single()
            assertArrayEquals(a.jpeg, store.photoBytes(photo, true))
            assertTrue(store.photoBytes(photo, false).size in 1..MAX_THUMB_BYTES)
        }
    }

    @Test fun restoresFourTableVersionOneBackupAndClearsReplacedPhotos() {
        // Reproduce the 1.0.1 writer with entirely synthetic rows and an ephemeral password.
        val body = ByteArrayOutputStream()
        DataOutputStream(body).use { out ->
            fun row(vararg fields: String?) {
                out.writeInt(1)
                for (field in fields) {
                    out.writeBoolean(field != null)
                    if (field != null) out.writeUTF(field)
                }
            }
            row("1", "旧版样例", "00000555", "0", "", null)
            row("3", "1", "2026-01-01 09:10:00", "1700000000000", "NORMAL", "", "", "原有备注")
            out.writeInt(0)
            out.writeInt(0)
        }
        val header = "HTQM01".toByteArray()
        val pass = UUID.randomUUID().toString().toCharArray()
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pass, salt, 600_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(header)
        val file = header + salt + iv + cipher.doFinal(body.toByteArray())
        Store(context, null).use { store ->
            store.save(sample, photos = listOf(picture(android.graphics.Color.MAGENTA)))
            store.restore(file.inputStream(), pass)
            assertEquals("旧版样例", store.person(1).name)
            assertEquals("原有备注", store.visit(3, 1).note)
            assertEquals(0, store.visit(3, 1).photoCount)
            assertEquals(0L, store.readableDatabase.number("SELECT COUNT(*) FROM visit_photos"))
        }
    }
}
