package com.example.data

import com.example.sync.SyncFramedChannel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedBackupExportStats(
    val mediaFilesPacked: Int,
    val totalEncryptedBytes: Long
)

data class EncryptedBackupRestorePayload(
    val ledgerSnapshotJson: String,
    val restoredMediaFiles: List<File>
)

/**
 * Zero-permission, end-to-end encrypted full backup container (`.luma.bak`):
 * - Packages the canonical JSON ledger/journal snapshot + optional isolated media vault files
 *   (photos, live photos, videos, voice memos) into an in-memory/streamed ZIP bundle.
 * - Derives a 256-bit AES key from the user's passphrase via PBKDF2WithHmacSHA256 (120,000 iterations)
 *   with a fresh 16-byte cryptographic salt and authenticates the entire bundle with AES-256-GCM.
 * - Any wrong password or tampered byte fails GCM authentication deterministically before touching local data.
 */
object EncryptedFullBackupEngine {

    private val MAGIC = "LUMA_EBAK_V1".toByteArray(Charsets.US_ASCII) // 12 bytes
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 120_000
    private const val ENTRY_SNAPSHOT = "ledger_snapshot.json"
    private const val MEDIA_PREFIX = "media/"

    fun isEncryptedBackupHeader(prefix: ByteArray): Boolean {
        if (prefix.size < MAGIC.size) return false
        for (i in MAGIC.indices) {
            if (prefix[i] != MAGIC[i]) return false
        }
        return true
    }

    fun writeEncryptedBackup(
        ledgerSnapshotJson: String,
        mediaFiles: List<Pair<String, File>>,
        passphrase: String,
        output: OutputStream
    ): EncryptedBackupExportStats {
        require(passphrase.length >= 4) { "备份密码至少需要 4 位字符" }

        val zipBytesOut = ByteArrayOutputStream(64 * 1024)
        var packedMediaCount = 0
        val seenNames = HashSet<String>()

        ZipOutputStream(zipBytesOut).use { zos ->
            // 1. Canonical JSON ledger + journal metadata snapshot
            zos.putNextEntry(ZipEntry(ENTRY_SNAPSHOT))
            zos.write(ledgerSnapshotJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 2. Binary isolated vault media files (sanitized flat names under media/)
            val buf = ByteArray(64 * 1024)
            for ((rawName, file) in mediaFiles) {
                val safeName = SyncFramedChannel.sanitizeMediaFileName(rawName)
                if (safeName.isBlank() || !seenNames.add(safeName)) continue
                if (!file.exists() || !file.isFile || file.length() <= 0L) continue
                zos.putNextEntry(ZipEntry("$MEDIA_PREFIX$safeName"))
                FileInputStream(file).use { fis ->
                    while (true) {
                        val read = fis.read(buf)
                        if (read <= 0) break
                        zos.write(buf, 0, read)
                    }
                }
                zos.closeEntry()
                packedMediaCount++
            }
        }

        val plainZipBytes = zipBytesOut.toByteArray()
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val key = deriveAes256Key(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(MAGIC)
        val ciphertext = cipher.doFinal(plainZipBytes)

        output.write(MAGIC)
        output.write(salt)
        output.write(iv)
        output.write(ciphertext)
        output.flush()

        val totalSize = (MAGIC.size + salt.size + iv.size + ciphertext.size).toLong()
        return EncryptedBackupExportStats(
            mediaFilesPacked = packedMediaCount,
            totalEncryptedBytes = totalSize
        )
    }

    fun readEncryptedBackup(
        input: InputStream,
        passphrase: String,
        mediaExtractDir: File
    ): EncryptedBackupRestorePayload {
        require(passphrase.isNotEmpty()) { "请输入备份解密密码" }
        val raw = input.readBytes()
        val minHeaderSize = MAGIC.size + SALT_BYTES + IV_BYTES + 16
        if (raw.size < minHeaderSize || !isEncryptedBackupHeader(raw)) {
            throw IllegalArgumentException("文件不是有效的文文拾光加密备份包 (.luma.bak)")
        }

        var offset = MAGIC.size
        val salt = raw.copyOfRange(offset, offset + SALT_BYTES)
        offset += SALT_BYTES
        val iv = raw.copyOfRange(offset, offset + IV_BYTES)
        offset += IV_BYTES
        val ciphertext = raw.copyOfRange(offset, raw.size)

        val key = deriveAes256Key(passphrase, salt)
        val plainZipBytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(MAGIC)
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw SecurityException("解密失败：备份密码错误或文件已被损坏", e)
        }

        if (!mediaExtractDir.exists()) mediaExtractDir.mkdirs()
        var snapshotJson: String? = null
        val restoredFiles = ArrayList<File>()
        val buf = ByteArray(64 * 1024)

        ZipInputStream(ByteArrayInputStream(plainZipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                when {
                    entry.name == ENTRY_SNAPSHOT -> {
                        val sb = ByteArrayOutputStream()
                        while (true) {
                            val r = zis.read(buf)
                            if (r <= 0) break
                            sb.write(buf, 0, r)
                        }
                        snapshotJson = sb.toString(Charsets.UTF_8.name())
                    }
                    entry.name.startsWith(MEDIA_PREFIX) -> {
                        val rawMediaName = entry.name.removePrefix(MEDIA_PREFIX)
                        val safeName = SyncFramedChannel.sanitizeMediaFileName(rawMediaName)
                        if (safeName.isNotBlank()) {
                            val outFile = File(mediaExtractDir, safeName)
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val r = zis.read(buf)
                                    if (r <= 0) break
                                    fos.write(buf, 0, r)
                                }
                            }
                            restoredFiles.add(outFile)
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        val finalJson = snapshotJson?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("加密备份包缺少账本数据快照")
        return EncryptedBackupRestorePayload(
            ledgerSnapshotJson = finalJson,
            restoredMediaFiles = restoredFiles
        )
    }

    private fun deriveAes256Key(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        return try {
            val encoded = factory.generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
