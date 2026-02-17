package com.docnest.app

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max

object BackupManager {

    private const val BACKUP_DIR = "backups"

    // ✅ Update only these folder names if your app stores files elsewhere
    private const val VAULT_DIR = "vault"
    private const val DOCS_DIR = "documents"
    private const val IMAGES_DIR = "images"

    data class BackupFile(
        val file: File,
        val sizeBytes: Long,
        val timestampMs: Long
    )

    fun estimateBackupBytes(ctx: Context): Long {
        val targets = listOf(
            File(ctx.filesDir, VAULT_DIR),
            File(ctx.filesDir, DOCS_DIR),
            File(ctx.filesDir, IMAGES_DIR)
        )
        var total = 0L
        for (t in targets) total += dirSize(t)
        return max(0L, total)
    }

    fun countBackupDocs(ctx: Context): Int {
        val targets = listOf(
            File(ctx.filesDir, VAULT_DIR),
            File(ctx.filesDir, DOCS_DIR),
            File(ctx.filesDir, IMAGES_DIR)
        )
        var count = 0
        fun walk(f: File) {
            if (!f.exists()) return
            if (f.isFile) { count++; return }
            f.listFiles()?.forEach { walk(it) }
        }
        targets.forEach { walk(it) }
        return count
    }

    fun createEncryptedBackup(ctx: Context): BackupFile {
        val backupDir = ctx.getExternalFilesDir(BACKUP_DIR)
            ?: throw IllegalStateException("Storage not available")
        if (!backupDir.exists()) backupDir.mkdirs()

        val ts = System.currentTimeMillis()
        val name = "DocNest_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(ts))}.svb"
        val outFile = File(backupDir, name)

        val tempZip = File.createTempFile("dn_backup_", ".zip", ctx.cacheDir)

        try {
            zipSelectedFolders(ctx, tempZip)

            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val encryptedFile = EncryptedFile.Builder(
                ctx,
                outFile,
                masterKey,
                EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
            ).build()

            encryptedFile.openFileOutput().use { encOut ->
                FileInputStream(tempZip).use { zipIn ->
                    zipIn.copyTo(encOut)
                }
            }

            return BackupFile(outFile, outFile.length(), ts)

        } finally {
            try { tempZip.delete() } catch (_: Throwable) {}
        }
    }

    private fun zipSelectedFolders(ctx: Context, zipFile: File) {
        val targets = listOf(
            File(ctx.filesDir, VAULT_DIR),
            File(ctx.filesDir, DOCS_DIR),
            File(ctx.filesDir, IMAGES_DIR)
        )

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            for (dir in targets) {
                if (dir.exists()) zipDirRecursive(zos, dir, dir.name + "/")
            }
        }
    }

    private fun zipDirRecursive(zos: ZipOutputStream, file: File, basePath: String) {
        if (file.isDirectory) {
            val children = file.listFiles() ?: return
            for (c in children) {
                val nextBase = basePath + c.name + if (c.isDirectory) "/" else ""
                zipDirRecursive(zos, c, nextBase)
            }
        } else {
            val entry = ZipEntry(basePath.removeSuffix("/"))
            zos.putNextEntry(entry)
            FileInputStream(file).use { it.copyTo(zos) }
            zos.closeEntry()
        }
    }

    private fun dirSize(f: File): Long {
        if (!f.exists()) return 0L
        if (f.isFile) return f.length()
        val children = f.listFiles() ?: return 0L
        var sum = 0L
        for (c in children) sum += dirSize(c)
        return sum
    }
}
