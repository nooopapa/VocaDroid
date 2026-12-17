package com.vocadroid.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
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
    private val bannerCache = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    fun clearBannerCache() { bannerCache.clear() }
    private const val PREFS_NAME = "vocadroid_vb_prefs"
    private const val KEY_ACTIVE_FOLDER = "active_vb_folder"
    private val PITCH_FOLDER_REGEX = Regex("^[A-Ga-g][#b♯♭]?[1-7]([_-].*)?$")

    fun decodeSmartText(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        if (!utf8.contains('\uFFFD')) return utf8
        return try {
            String(bytes, Charset.forName("Shift_JIS"))
        } catch (_: Exception) {
            utf8
        }
    }

    private fun getRootDir(context: Context): File {
        val root = File(context.filesDir, "voicebanks")
        if (!root.exists()) root.mkdirs()
        val legacy = File(context.filesDir, "active_voicebank")
        if (legacy.exists() && legacy.isDirectory) {
            val migrated = File(root, "vb_migrated")
            if (!migrated.exists()) {
                legacy.renameTo(migrated)
                setActiveFolderName(context, migrated.name)
            } else {
                legacy.deleteRecursively()
            }
        }
        return root
    }

    private fun setActiveFolderName(context: Context, folderName: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_ACTIVE_FOLDER, folderName).apply()
    }

    private fun getActiveFolderName(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_FOLDER, null)
    }

    private fun fixMojibake(raw: String): String {
        if (raw.any { it.code > 0x3000 }) return raw
        val sjis = Charset.forName("Shift_JIS")
        val cp437 = Charset.forName("CP437")
        val iso8859 = Charset.forName("ISO-8859-1")
        return try {
            val fromLatin1 = String(raw.toByteArray(iso8859), sjis)
            if (fromLatin1.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF }) {
                fromLatin1
            } else {
                String(raw.toByteArray(cp437), sjis)
            }
        } catch (_: Exception) {
            raw
        }
    }

    private fun parseCharacterName(charFile: File?): String {
        if (charFile == null || !charFile.exists()) return ""
        val text = decodeSmartText(charFile.readBytes())
        for (line in text.lines()) {
            val clean = line.trim()
            if (clean.startsWith("name=", ignoreCase = true)) {
                return clean.substringAfter("=").trim()
            }
        }
        return ""
    }

    private fun organizeStagingIntoVoicebanks(
        context: Context,
        stagingDir: File,
        fallbackRootName: String
    ): Pair<VoicebankInfo?, String> {
        val rootDir = getRootDir(context)
        val allWavs = stagingDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("wav", ignoreCase = true) && it.length() > 1000 }
            .toList()

        if (allWavs.isEmpty()) return Pair(null, "No se encontraron archivos WAV válidos")

        var effectiveRoot = stagingDir
        while (true) {
            val children = effectiveRoot.listFiles() ?: break
            val hasDirectFiles = children.any { it.isFile }
            val subDirs = children.filter { it.isDirectory && !it.name.startsWith("__") }
            if (!hasDirectFiles && subDirs.size == 1) {
                effectiveRoot = subDirs[0]
            } else {
                break
            }
        }

        val rootCharFile = effectiveRoot.listFiles()?.firstOrNull { it.isFile && it.name.equals("character.txt", true) }
            ?: stagingDir.walkTopDown().firstOrNull { it.isFile && it.name.equals("character.txt", true) }
        val baseCharName = parseCharacterName(rootCharFile).ifBlank {
            effectiveRoot.name.takeIf { it != stagingDir.name && it.isNotBlank() } ?: fallbackRootName.ifBlank { "VOICEBANK" }
        }

        val rootBannerFile = effectiveRoot.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in listOf("bmp", "png", "jpg", "jpeg", "webp") }
            ?.minByOrNull { it.name }
            ?: stagingDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in listOf("bmp", "png", "jpg", "jpeg", "webp") }
                .minByOrNull { it.name }

        // Agrupar por expresión; si las subcarpetas son notas musicales (A3, C4, G4), unificarlas en un solo banco
        val groupedByBank = linkedMapOf<File, MutableList<File>>()
        for (wav in allWavs) {
            val parent = wav.parentFile ?: effectiveRoot
            val bankKey = if (parent != effectiveRoot && PITCH_FOLDER_REGEX.matches(parent.name.trim())) {
                parent.parentFile ?: effectiveRoot
            } else {
                parent
            }
            groupedByBank.getOrPut(bankKey) { mutableListOf() }.add(wav)
        }

        val createdInfos = mutableListOf<VoicebankInfo>()
        val stamp = System.currentTimeMillis()

        groupedByBank.entries.sortedBy { it.key.name.lowercase() }.forEachIndexed { idx, (bankSrcDir, bankWavs) ->
            if (bankWavs.isEmpty()) return@forEachIndexed
            val targetDir = File(rootDir, "vb_${stamp}_$idx")
            targetDir.mkdirs()

            val subLabel = if (bankSrcDir != effectiveRoot && bankSrcDir != stagingDir) bankSrcDir.name.trim() else ""
            val localCharName = parseCharacterName(
                bankSrcDir.listFiles()?.firstOrNull { it.isFile && it.name.equals("character.txt", true) }
            )

            val finalDisplayName = when {
                localCharName.isNotBlank() && subLabel.isNotBlank() && !localCharName.equals(subLabel, true) ->
                    "$localCharName · $subLabel"
                localCharName.isNotBlank() -> localCharName
                subLabel.isNotBlank() && !baseCharName.equals(subLabel, true) -> "$baseCharName · $subLabel"
                else -> baseCharName
            }
            File(targetDir, "character.txt").writeText("name=$finalDisplayName\n", Charsets.UTF_8)

            val localBanner = bankSrcDir.listFiles()
                ?.firstOrNull { it.isFile && it.extension.lowercase() in listOf("bmp", "png", "jpg", "jpeg", "webp") }
                ?: rootBannerFile
            if (localBanner != null && localBanner.exists()) {
                val ext = localBanner.extension.ifBlank { "png" }
                localBanner.copyTo(File(targetDir, "banner_0.$ext"), overwrite = true)
            }

            var otoIdx = 0
            val localOtos = bankSrcDir.walkTopDown()
                .filter { it.isFile && it.name.lowercase().startsWith("oto") && it.name.lowercase().endsWith(".ini") }
                .toList()
            val parentOtos = if (localOtos.isEmpty()) {
                effectiveRoot.listFiles()
                    ?.filter { it.isFile && it.name.lowercase().startsWith("oto") && it.name.lowercase().endsWith(".ini") }
                    ?: emptyList()
            } else emptyList()

            (localOtos + parentOtos).forEach { otoFile ->
                otoFile.copyTo(File(targetDir, "oto_${otoIdx++}.ini"), overwrite = true)
            }

            val indexLines = mutableListOf<String>()
            bankWavs.sortedBy { it.name }.forEachIndexed { wIdx, wav ->
                val destWav = File(targetDir, "sample_$wIdx.wav")
                wav.copyTo(destWav, overwrite = true)
                val relFromRoot = wav.relativeTo(effectiveRoot).path.replace("\\", "/")
                indexLines.add("${destWav.name}|$relFromRoot|${wav.name}")
            }
            File(targetDir, "sample_map.txt").writeText(indexLines.joinToString("\n"), Charsets.UTF_8)

            loadVoicebankFromDir(targetDir)?.let { createdInfos.add(it) }
        }

        if (createdInfos.isEmpty()) return Pair(null, "No se pudo construir ningún bloque de voz")

        val preferred = createdInfos.firstOrNull {
            val n = it.name.lowercase()
            n.endsWith("· wav") || n.endsWith("· normal") || n.endsWith("· core")
        } ?: createdInfos.first()

        setActiveFolderName(context, preferred.folder.name)
        val summary = if (createdInfos.size > 1) {
            "${createdInfos.size} bloques creados (${createdInfos.sumOf { it.wavFiles.size }} WAV)"
        } else {
            "OK (${preferred.wavFiles.size} WAV)"
        }
        return Pair(preferred, summary)
    }

    fun importFolderTree(context: Context, treeUri: Uri): Pair<VoicebankInfo?, String> {
        val stagingDir = File(context.cacheDir, "staging_folder_${System.currentTimeMillis()}")
        stagingDir.mkdirs()
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val fallbackName = rootDocId.substringAfterLast("/").substringAfterLast(":").trim()

            fun walkDocumentTree(parentDocId: String, localDir: File) {
                localDir.mkdirs()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idCol)
                        val name = cursor.getString(nameCol) ?: continue
                        val mime = cursor.getString(mimeCol) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walkDocumentTree(docId, File(localDir, name))
                        } else {
                            val lower = name.lowercase()
                            val isRelevant = lower.endsWith(".wav") ||
                                (lower.startsWith("oto") && lower.endsWith(".ini")) ||
                                lower == "character.txt" ||
                                lower.endsWith(".bmp") || lower.endsWith(".png") ||
                                lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")
                            if (isRelevant) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                context.contentResolver.openInputStream(docUri)?.use { input ->
                                    FileOutputStream(File(localDir, name)).use { output -> input.copyTo(output) }
                                }
                            }
                        }
                    }
                }
            }

            walkDocumentTree(rootDocId, File(stagingDir, fallbackName.ifBlank { "Voicebank" }))
            return organizeStagingIntoVoicebanks(context, stagingDir, fallbackName)
        } catch (e: Exception) {
            return Pair(null, "Error leyendo carpeta: ${e.message ?: "fallo"}")
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    fun importArchive(context: Context, archiveUri: Uri): Pair<VoicebankInfo?, String> {
        val stagingDir = File(context.cacheDir, "staging_arch_${System.currentTimeMillis()}")
        stagingDir.mkdirs()
        val tempFile = File(context.cacheDir, "temp_voicebank_import")
        try {
            context.contentResolver.openInputStream(archiveUri)?.use { input ->
                FileOutputStream(tempFile).use { output -> input.copyTo(output) }
            } ?: return Pair(null, "No se pudo abrir el archivo")

            val sjis = Charset.forName("Shift_JIS")
            val header = ByteArray(4)
            val isZip = tempFile.inputStream().use { it.read(header) == 4 } &&
                header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                header[2] == 0x03.toByte() && header[3] == 0x04.toByte()

            fun resolveSafeDest(rawPath: String): File {
                val fixed = fixMojibake(rawPath).replace("\\", "/").trimStart('/')
                val dest = File(stagingDir, fixed)
                dest.parentFile?.mkdirs()
                return dest
            }

            if (isZip) {
                java.util.zip.ZipInputStream(tempFile.inputStream().buffered(), sjis).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            FileOutputStream(resolveSafeDest(entry.name)).use { output -> zis.copyTo(output) }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } else {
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
                                if (isFolder) return null
                                val rawPath = (inArchive.getProperty(index, PropID.PATH) as? String) ?: "item_$index"
                                val fos = FileOutputStream(resolveSafeDest(rawPath))
                                currentOutStream = fos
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
            }

            return organizeStagingIntoVoicebanks(context, stagingDir, "VOICEBANK")
        } catch (e: Exception) {
            return Pair(null, "Error: ${e.message ?: "fallo al extraer"}")
        } finally {
            tempFile.delete()
            stagingDir.deleteRecursively()
        }
    }

    fun loadVoicebankFromDir(targetDir: File): VoicebankInfo? {
        if (!targetDir.exists() || !targetDir.isDirectory) return null
        val vbName = parseCharacterName(File(targetDir, "character.txt")).ifBlank { targetDir.name.uppercase() }
        val wavs = targetDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("wav", true) && it.length() > 1000 }
            ?.sortedBy { it.name } ?: emptyList()
        val img = targetDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in listOf("bmp", "png", "jpg", "jpeg", "webp") }
            ?.minByOrNull { it.name }
        val bmp = img?.let { f ->
            val key = "${f.absolutePath}:${f.length()}:${f.lastModified()}"
            bannerCache[key]?.takeIf { !it.isRecycled } ?: run {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, opts)
                var sample = 1
                while ((opts.outWidth / sample) > 420 || (opts.outHeight / sample) > 220) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample.coerceAtLeast(1)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeFile(f.absolutePath, decodeOpts)?.let { raw ->
                    val scaled = Bitmap.createScaledBitmap(raw, 360, 120, true)
                    if (scaled !== raw) raw.recycle()
                    bannerCache[key] = scaled
                    scaled
                }
            }
        }
        return VoicebankInfo("VOICEBANK // ${vbName.uppercase()}", bmp, targetDir, wavs)
    }

    fun listSavedVoicebanks(context: Context): List<VoicebankInfo> =
        (getRootDir(context).listFiles()?.filter { it.isDirectory }?.sortedBy { it.name } ?: emptyList())
            .mapNotNull { loadVoicebankFromDir(it)?.takeIf { vb -> vb.wavFiles.isNotEmpty() } }

    fun switchVoicebank(context: Context, folder: File): VoicebankInfo? {
        val info = loadVoicebankFromDir(folder) ?: return null
        setActiveFolderName(context, folder.name)
        return info
    }

    fun loadCurrentVoicebank(context: Context): VoicebankInfo? {
        val activeName = getActiveFolderName(context)
        if (activeName != null) loadVoicebankFromDir(File(getRootDir(context), activeName))?.let { return it }
        val first = listSavedVoicebanks(context).firstOrNull()
        if (first != null) setActiveFolderName(context, first.folder.name)
        return first
    }
}
