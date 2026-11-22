package com.vocadroid.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import net.sf.sevenzipjbinding.ExtractAskMode
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IArchiveExtractCallback
import net.sf.sevenzipjbinding.ISequentialOutStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset

data class VoicebankInfo(
    val name: String,
    val banner: Bitmap?,
    val folder: File,
    val wavFiles: List<File>
)

object VoicebankManager {
    fun importArchive(context: Context, archiveUri: Uri): Pair<VoicebankInfo?, String> {
        val targetDir = File(context.filesDir, "active_voicebank")
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        val tempFile = File(context.cacheDir, "temp_voicebank_import")
        try {
            context.contentResolver.openInputStream(archiveUri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: return Pair(null, "No se pudo abrir el archivo")

            var extractedCount = 0
            RandomAccessFile(tempFile, "r").use { raf ->
                SevenZip.openInArchive(null, RandomAccessFileInStream(raf)).use { inArchive ->
                    val count = inArchive.numberOfItems
                    val indices = (0 until count).toList().toIntArray()

                    inArchive.extract(indices, false, object : IArchiveExtractCallback {
                        private var currentOutStream: FileOutputStream? = null

                        override fun getStream(index: Int, extractAskMode: ExtractAskMode): ISequentialOutStream? {
                            currentOutStream?.close()
                            currentOutStream = null
                            if (extractAskMode != ExtractAskMode.EXTRACT) return null

                            val isFolder = (inArchive.getProperty(index, PropID.IS_FOLDER) as? Boolean) ?: false
                            val rawPath = (inArchive.getProperty(index, PropID.PATH) as? String) ?: "item_$index"
                            val cleanPath = rawPath.replace("\\", "/")
                            val outFile = File(targetDir, cleanPath)

                            if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath)) return null
                            if (isFolder) {
                                outFile.mkdirs()
                                return null
                            }

                            outFile.parentFile?.mkdirs()
                            val fos = FileOutputStream(outFile)
                            currentOutStream = fos
                            extractedCount++

                            return ISequentialOutStream { data ->
                                fos.write(data)
                                data.size
                            }
                        }

                        override fun prepareOperation(extractAskMode: ExtractAskMode) {}
                        override fun setOperationResult(extractOperationResult: ExtractOperationResult) {
                            currentOutStream?.close()
                            currentOutStream = null
                        }
                        override fun setTotal(total: Long) {}
                        override fun setCompleted(complete: Long) {}
                    })
                }
            }
            tempFile.delete()

            if (extractedCount == 0) {
                return Pair(null, "El archivo estaba vacío")
            }

            val info = loadCurrentVoicebank(context)
            return if (info != null) {
                Pair(info, "OK (${info.wavFiles.size} muestras)")
            } else {
                Pair(null, "No se encontraron datos válidos")
            }
        } catch (e: Exception) {
            tempFile.delete()
            return Pair(null, "Error: ${e.message ?: "formato no soportado"}")
        }
    }

    fun loadCurrentVoicebank(context: Context): VoicebankInfo? {
        val targetDir = File(context.filesDir, "active_voicebank")
        if (!targetDir.exists()) return null

        val charFile = targetDir.walkTopDown().firstOrNull {
            it.isFile && it.name.equals("character.txt", ignoreCase = true)
        }
        val rootFolder = charFile?.parentFile ?: targetDir

        var vbName = rootFolder.name.takeIf { it != "active_voicebank" && it.isNotBlank() } ?: ""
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

        // Busca todos los archivos .wav del voicebank
        val wavs = targetDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("wav", ignoreCase = true) }
            .toList()

        // Si no había character.txt, deduce el nombre de la carpeta padre de los WAV o del archivo
        if (vbName.isBlank()) {
            vbName = wavs.firstOrNull()?.parentFile?.name?.takeIf { it != "active_voicebank" }
                ?: "VOICEBANK CARGADO"
        }

        // Busca retrato por character.txt o cualquier imagen dentro del archivo
        val imgFile = (imageRelPath?.let { File(rootFolder, it) }?.takeIf { it.exists() })
            ?: targetDir.walkTopDown().firstOrNull {
                it.isFile && it.extension.lowercase() in listOf("bmp", "png", "jpg", "jpeg")
            }

        val bitmap = imgFile?.let { BitmapFactory.decodeFile(it.absolutePath) }
        return VoicebankInfo(
            name = "VOICEBANK // ${vbName.uppercase()}",
            banner = bitmap,
            folder = rootFolder,
            wavFiles = wavs
        )
    }
}
