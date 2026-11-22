package com.vocadroid.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
    fun importZip(context: Context, zipUri: Uri): VoicebankInfo? {
        val targetDir = File(context.filesDir, "active_voicebank")
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        context.contentResolver.openInputStream(zipUri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(targetDir, entry.name)
                    if (outFile.canonicalPath.startsWith(targetDir.canonicalPath)) {
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: return null

        return loadCurrentVoicebank(context)
    }

    fun loadCurrentVoicebank(context: Context): VoicebankInfo? {
        val targetDir = File(context.filesDir, "active_voicebank")
        if (!targetDir.exists()) return null

        // Busca character.txt incluso si el ZIP traía una subcarpeta raíz
        val charFile = targetDir.walkTopDown().firstOrNull {
            it.isFile && it.name.equals("character.txt", ignoreCase = true)
        }
        val rootFolder = charFile?.parentFile ?: targetDir

        var vbName = rootFolder.name.ifBlank { "VOICEBANK" }
        var imageRelPath: String? = null

        if (charFile != null) {
            val rawBytes = charFile.readBytes()
            // Soporta UTF-8 y Shift-JIS (muy común en voicebanks UTAU japoneses)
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

        // Busca la imagen declarada en character.txt o cualquier .bmp/.png/.jpg del paquete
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
