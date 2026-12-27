package app.profilebrowser.data

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Формат: "PBX1" | salt(16) | iv(12) | AES-256-GCM(ciphertext+tag). Ключ — PBKDF2-HMAC-SHA256 (210 000 итераций). */
object Backup {
    private val MAGIC = "PBX1".toByteArray()
    private const val ITER = 210_000

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(PBEKeySpec(password, salt, ITER, 256)).encoded, "AES")
    }

    fun encrypt(payload: BackupPayload, password: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes); val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        val ct = c.doFinal(AppJson.encodeToString(BackupPayload.serializer(), payload).toByteArray())
        return MAGIC + salt + iv + ct
    }

    /** null — неверный пароль или повреждённый файл. */
    fun decrypt(data: ByteArray, password: CharArray): BackupPayload? = try {
        require(data.size > 4 + 16 + 12 + 16 && data.copyOfRange(0, 4).contentEquals(MAGIC))
        val salt = data.copyOfRange(4, 20); val iv = data.copyOfRange(20, 32)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        AppJson.decodeFromString(BackupPayload.serializer(), String(c.doFinal(data, 32, data.size - 32)))
    } catch (e: Exception) { null }
}
