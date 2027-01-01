package com.hongtai.qimao

import com.hongtai.qimao.data.InputError
import com.hongtai.qimao.data.readBackup
import com.hongtai.qimao.data.writeBackup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.RandomAccessFile
import java.util.UUID

class BackupStreamTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun wrongPasswordDoesNotYieldAnyData() {
        val output = ByteArrayOutputStream()
        writeBackup(output, UUID.randomUUID().toString().toCharArray()) { it.writeUTF("虚构样例") }
        assertThrows(InputError::class.java) {
            readBackup(output.toByteArray().inputStream(), UUID.randomUUID().toString().toCharArray()) { input, _ ->
                input.readUTF()
                fail("Invalid password accepted")
            }
        }
    }

    @Test fun supportsMoreThanSixteenMiBAndRejectsAnIncompleteLastSegment() {
        val file = folder.newFile()
        val pass = UUID.randomUUID().toString().toCharArray()
        val block = ByteArray(64 * 1024) { (it % 251).toByte() }
        file.outputStream().use { output ->
            writeBackup(output, pass) { stream -> repeat(270) { stream.write(block) } }
        }
        assertTrue(file.length() > 16 * 1024 * 1024)
        fun verify() {
            file.inputStream().use { input ->
                readBackup(input, pass) { stream, photos ->
                    assertTrue(photos)
                    val buffer = ByteArray(block.size)
                    repeat(270) {
                        stream.readFully(buffer)
                        assertArrayEquals(block, buffer)
                    }
                    assertEquals(-1, stream.read())
                }
            }
        }
        verify()
        RandomAccessFile(file, "rw").use { it.setLength(it.length() - 1) }
        assertThrows(InputError::class.java) { verify() }
    }
}
