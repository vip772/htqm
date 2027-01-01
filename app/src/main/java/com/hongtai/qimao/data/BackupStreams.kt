package com.hongtai.qimao.data

import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val legacy = "HTQM01".toByteArray(Charsets.US_ASCII)
private val current = "HTQM02".toByteArray(Charsets.US_ASCII)
private const val SALT_SIZE = 16
private const val SEGMENT = 64 * 1024
private const val LEGACY_LIMIT = 16 * 1024 * 1024
private const val BAD_BACKUP = "密码错误或备份已损坏，未更改数据"

private fun derive(passphrase: CharArray, salt: ByteArray): ByteArray {
    checkInput(passphrase.size in 8..128, "密码应为 8～128 位")
    val spec = PBEKeySpec(passphrase, salt, 600_000, 256)
    return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
    finally { spec.clearPassword() }
}

// Tink manages segment authentication, ordering and the authenticated last segment.
private fun streaming(passphrase: CharArray, salt: ByteArray): StreamingAead {
    val key = derive(passphrase, salt)
    return try { AesGcmHkdfStreaming(key, "HmacSha256", 32, SEGMENT, 0) }
    finally { key.fill(0) }
}

internal fun writeBackup(output: OutputStream, passphrase: CharArray, write: (DataOutputStream) -> Unit) {
    val salt = ByteArray(SALT_SIZE).also(SecureRandom()::nextBytes)
    val aead = streaming(passphrase, salt)
    output.write(current)
    output.write(salt)
    DataOutputStream(aead.newEncryptingStream(output, current).buffered()).use(write)
}

private fun legacyPlain(input: DataInputStream, passphrase: CharArray, salt: ByteArray): ByteArray {
    val iv = ByteArray(12).also(input::readFully)
    val bytes = ByteArrayOutputStream()
    val block = ByteArray(8192)
    while (true) {
        val n = input.read(block)
        if (n < 0) break
        require(n > 0 && bytes.size() + n <= LEGACY_LIMIT + 16)
        bytes.write(block, 0, n)
    }
    val raw = derive(passphrase, salt)
    val key = try { SecretKeySpec(raw, "AES") } finally { raw.fill(0) }
    return Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        updateAAD(legacy)
        doFinal(bytes.toByteArray())
    }
}

/** The consumer must read through authenticated EOF before committing its database transaction. */
internal fun readBackup(source: InputStream, passphrase: CharArray, read: (DataInputStream, Boolean) -> Unit) {
    try {
        val input = DataInputStream(source)
        val header = ByteArray(current.size).also(input::readFully)
        val salt = ByteArray(SALT_SIZE).also(input::readFully)
        when {
            header.contentEquals(current) -> {
                val plain = streaming(passphrase, salt).newDecryptingStream(input, current)
                DataInputStream(plain.buffered()).use { read(it, true) }
            }
            header.contentEquals(legacy) -> {
                val bytes = legacyPlain(input, passphrase, salt)
                try { read(DataInputStream(ByteArrayInputStream(bytes)), false) }
                finally { bytes.fill(0) }
            }
            else -> throw InputError("不是支持的宏泰汽贸备份")
        }
    } catch (e: InputError) {
        throw e
    } catch (_: GeneralSecurityException) {
        throw InputError(BAD_BACKUP)
    } catch (_: IOException) {
        throw InputError(BAD_BACKUP)
    } catch (_: IllegalArgumentException) {
        throw InputError(BAD_BACKUP)
    }
}
