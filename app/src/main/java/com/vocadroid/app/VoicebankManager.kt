package com.vocadroid.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.github.junrar.Archive
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

data class VoicebankInfo(
    val name: String,
    val banner: Bitmap?,
    val folder: File
)

object VoicebankManager {
    fun importArchive(context: Context, archiveUri: Uri): VoicebankInfo? {
        val targetDir = File(context.filesDir, "active_voicebank")
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        val tempFile = File(context.cacheDir, "temp_voicebank_import")
        context.contentResolver.openInputStream(archiveUri)?.use { input ->
            FileOutputStream(tempFile).use { output -> input.copyTo(output) }
        } ?: return null

        val isRar = isRarSignature(tempFile)
        val extracted = if (isRar) {
            extractRar(tempFile, targetDir)
        } else {
            extractZip(tempFile, targetDir)
        }
        tempFile.delete()

        if (!extracted) return null
        return loadCurrentVoicebank(context)
    }

    private fun isRarSignature(file: File): Boolean {
        if (file.length() < 4) return false
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        // Firma mágica "Rar!" (0x52 0x61 0x72 0x21)
        return header[0] == 0x52.toByte() &&
               header[1] == 0x61.toByte() &&
               header[2] == 0x72.toByte() &&
               header[3] == 0x21.toByte()
    }

    private fun extractZip(zipFile: File, targetDir: File): Boolean {
        return try {
            var count = 0
            ZipInputStream(zipFile.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(targetDir, entry.name)
                    if (outFile.canonicalPath.startsWith(targetDir.canonicalPath)) {
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                            count++
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            count > 0
        } catch (_: Exception) {
            false
        }
    }

    private fun extractRar(rarFile: File, targetDir: File): Boolean {
        return try {
            var count = 0
            Archive(rarFile).use { archive ->
                var fh = archive.nextFileHeader()
                while (fh != null) {
                    val cleanName = (fh.fileNameW.ifBlank { fh.fileNameString }).replace("\\", "/")
                    val outFile = File(targetDir, cleanName)
                    if (outFile.canonicalPath.startsWith(targetDir.canonicalPath)) {
                        if (fh.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos -> archive.extractFile(fh, fos) }
                            count++
                        }
                    }
                    fh = archive.nextFileHeader()
                }
            }
            count > 0
        } catch (_: Exception) {
            false
        }
    }

    fun loadCurrentVoicebank(context: Context): VoicebankInfo? {
        val targetDir = File(context.filesDir, "active_voicebank")
        if (!targetDir.exists()) return null

        val charFile = targetDir.walkTopDown().firstOrNull {
            it.isFile && it.name.equals("character.txt", ignoreCase = true)
        }
        val rootFolder = charFile?.parentFile ?: targetDir

        var vbName = rootFolder.name.ifBlank { "VOICEBANK" }
        var imageRelPath: String? = null

        if (charFile != null) {
            val rawBytes = charFile.readBytes()
            val text = try {
                String(rawBytes, Charset.forName("Shift_JIS"))
            } catch (_: Exception) {
                String(rawBytes, Charsets.UTF_8)
            }

            text.lines().forEach { line ->
                val clean = line.trim()
                when {
                    clean.startsWith("name=", ignoreCase = true) ->
                        vbName = clean.substringAfter("=").trim()
                    clean.startsWith("image=", ignoreCase = true) ->
                        imageRelPath = clean.substringAfter("=").trim().replace("\\", "/")
                }
            }
        }

        val imgFile = (imageRelPath?.let { File(rootFolder, it) }?.takeIf { it.exists() })
            ?: rootFolder.walkTopDown().firstOrNull {
                it.isFile && it.extension.lowercase() in listOf("bmp", "png", "jpg", "jpeg")
            }

        val bitmap = imgFile?.let { BitmapFactory.decodeFile(it.absolutePath) }
        return VoicebankInfo(
            name = "VOICEBANK // ${vbName.uppercase()}",
            banner = bitmap,
            folder = rootFolder
        )
    }
}
