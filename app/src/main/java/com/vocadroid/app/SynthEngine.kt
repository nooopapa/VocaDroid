package com.vocadroid.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

data class OtoEntry(
    val wavFile: File,
    val alias: String,
    val offsetMs: Double,
    val consonantMs: Double,
    val cutoffMs: Double,
    val preutteranceMs: Double,
    val hasLeadingVowel: Boolean = false
)

object SynthEngine {
    @Volatile private var activePreviewTrack: android.media.AudioTrack? = null
    private const val REFERENCE_MIDI_NOTE = 60 // C4 (Do central de grabación)
    private const val MIN_PLAYABLE_MIDI = 55
    private const val MAX_PLAYABLE_MIDI = 96

    private var voicebankSamples: Map<String, OtoEntry> = emptyMap()
    private var fallbackSample: OtoEntry? = null
    private var activeTrack: AudioTrack? = null
    var onStatusChanged: ((String) -> Unit)? = null
    @Volatile var lastDebugStatus: String = "Sin voicebank en motor"
        set(value) {
            field = value
            onStatusChanged?.invoke(value)
        }

    private val hiraToRomaji = mapOf(
        "あ" to "a", "い" to "i", "う" to "u", "え" to "e", "お" to "o",
        "か" to "ka", "き" to "ki", "く" to "ku", "け" to "ke", "こ" to "ko",
        "さ" to "sa", "し" to "shi", "す" to "su", "せ" to "se", "そ" to "so",
        "た" to "ta", "ち" to "chi", "つ" to "tsu", "て" to "te", "と" to "to",
        "な" to "na", "に" to "ni", "ぬ" to "nu", "ね" to "ne", "の" to "no",
        "は" to "ha", "ひ" to "hi", "ふ" to "fu", "へ" to "he", "ほ" to "ho",
        "ま" to "ma", "み" to "mi", "む" to "mu", "め" to "me", "も" to "mo",
        "や" to "ya", "ゆ" to "yu", "よ" to "yo",
        "ら" to "ra", "り" to "ri", "る" to "ru", "れ" to "re", "ろ" to "ro",
        "わ" to "wa", "を" to "wo", "ん" to "n",
        "が" to "ga", "ぎ" to "gi", "ぐ" to "gu", "げ" to "ge", "ご" to "go",
        "ざ" to "za", "じ" to "ji", "ず" to "zu", "ぜ" to "ze", "ぞ" to "zo",
        "だ" to "da", "ぢ" to "di", "づ" to "du", "で" to "de", "ど" to "do",
        "ば" to "ba", "び" to "bi", "ぶ" to "bu", "べ" to "be", "ぼ" to "bo",
        "ぱ" to "pa", "ぴ" to "pi", "ぷ" to "pu", "ぺ" to "pe", "ぽ" to "po",
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
        "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho",
        "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
        "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo",
        "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
        "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
        "ふぁ" to "fa", "ふぃ" to "fi", "ふぇ" to "fe", "ふぉ" to "fo",
        "てぃ" to "ti", "とぅ" to "tu", "でぃ" to "di", "どぅ" to "du",
        "うぃ" to "wi", "うぇ" to "we", "うぉ" to "wo"
    )

    private fun normKey(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFC).trim()

    fun getAvailableRomajiPhonemes(): List<String> {
        val candidateOrder = listOf(
            "a", "i", "u", "e", "o", "n",
            "ka", "ki", "ku", "ke", "ko",
            "sa", "shi", "su", "se", "so",
            "ta", "chi", "tsu", "te", "to",
            "na", "ni", "nu", "ne", "no",
            "ha", "hi", "fu", "he", "ho",
            "ma", "mi", "mu", "me", "mo",
            "ya", "yu", "yo",
            "ra", "ri", "ru", "re", "ro",
            "wa", "wo",
            "ga", "gi", "gu", "ge", "go",
            "za", "ji", "zu", "ze", "zo",
            "da", "de", "do",
            "ba", "bi", "bu", "be", "bo",
            "pa", "pi", "pu", "pe", "po",
            "kya", "kyu", "kyo",
            "sha", "shu", "sho",
            "cha", "chu", "cho",
            "nya", "nyu", "nyo",
            "hya", "hyu", "hyo",
            "mya", "myu", "myo",
            "rya", "ryu", "ryo",
            "gya", "gyu", "gyo",
            "ja", "ju", "jo",
            "bya", "byu", "byo",
            "pya", "pyu", "pyo",
            "fa", "fi", "fe", "fo",
            "ti", "tu", "di", "du", "wi", "we"
        )
        val detected = candidateOrder.filter { hasPhoneme(it) }
        return if (detected.isNotEmpty()) detected else candidateOrder.take(46)
    }

    private fun hasPhoneme(romaji: String): Boolean {
        val hira = hiraToRomaji.entries.firstOrNull { it.value == romaji }?.key
        return voicebankSamples.containsKey(romaji) ||
            voicebankSamples.containsKey("- $romaji") ||
            (hira != null && (voicebankSamples.containsKey(hira) || voicebankSamples.containsKey("- $hira")))
    }

    fun setVoicebank(info: VoicebankInfo) {
        val map = mutableMapOf<String, OtoEntry>()
        val originalNameToFile = mutableMapOf<String, File>()

        val mapFile = File(info.folder, "sample_map.txt")
        if (mapFile.exists()) {
            mapFile.readLines(Charsets.UTF_8).forEach { line ->
                val parts = line.split("|")
                if (parts.size >= 2) {
                    val f = File(info.folder, parts[0].trim())
                    if (f.exists() && f.length() > 1000) {
                        val origRel = normKey(parts[1].replace("\\", "/"))
                        val origBase = normKey(parts.last().replace("\\", "/").substringAfterLast("/"))
                        originalNameToFile[origRel] = f
                        if (!originalNameToFile.containsKey(origBase) || origRel.startsWith("wav/")) {
                            originalNameToFile[origBase] = f
                        }
                    }
                }
            }
        }

        info.folder.listFiles()?.filter { it.name.startsWith("oto_") && it.name.endsWith(".ini") }?.forEach { oto ->
            val bytes = oto.readBytes()
            val text = try {
                String(bytes, Charset.forName("Shift_JIS"))
            } catch (_: Exception) {
                String(bytes, Charsets.UTF_8)
            }
            text.lines().forEach { line ->
                if ("=" in line && "," in line) {
                    val rawFileName = normKey(line.substringBefore("="))
                    val cleanFileName = normKey(rawFileName.replace("\\", "/").substringAfterLast("/"))
                    val params = line.substringAfter("=").split(",")
                    if (params.size >= 4) {
                        val alias = normKey(params[0]).ifEmpty {
                            cleanFileName.substringBeforeLast(".").removePrefix("_")
                        }.lowercase()
                        val offset = params[1].trim().toDoubleOrNull() ?: 0.0
                        val consonant = params[2].trim().toDoubleOrNull() ?: 120.0
                        val cutoff = params[3].trim().toDoubleOrNull() ?: 0.0
                        val preutterance = params.getOrNull(4)?.trim()?.toDoubleOrNull() ?: (consonant * 0.65)

                        val targetWav = originalNameToFile[rawFileName]
                            ?: originalNameToFile[cleanFileName]
                            ?: File(info.folder, cleanFileName)

                        if (targetWav.exists() && targetWav.length() > 1000 && !alias.endsWith(" -") && alias != "r") {
                            val isStandalone = alias.startsWith("- ") || !alias.contains(" ")
                            val entry = OtoEntry(
                                wavFile = targetWav,
                                alias = alias,
                                offsetMs = offset,
                                consonantMs = consonant,
                                cutoffMs = cutoff,
                                preutteranceMs = preutterance,
                                hasLeadingVowel = !isStandalone
                            )

                            if (isStandalone || !map.containsKey(alias)) {
                                map[alias] = entry
                            }

                            val rawBaseSyl = alias.substringAfterLast(" ").removePrefix("-").trim()
                            val baseSyl = rawBaseSyl
                                .substringBefore("_")
                                .replace(Regex("[A-Ga-g][#b]?[1-7]$"), "")
                                .replace(Regex("[↑↓*+]+$"), "")
                                .trim()
                            if (baseSyl.isNotEmpty() && baseSyl != "-" && baseSyl != "r") {
                                fun shouldPut(k: String): Boolean {
                                    val prev = map[k] ?: return true
                                    val currIsR = rawFileName.contains("R") || alias.contains("r")
                                    if (currIsR) return false
                                    if (isStandalone && prev.hasLeadingVowel) return true
                                    if (!isStandalone && !prev.hasLeadingVowel) return false
                                    return false
                                }
                                if (shouldPut(baseSyl)) map[baseSyl] = entry
                                hiraToRomaji[baseSyl]?.let { rom ->
                                    if (shouldPut(rom)) map[rom] = entry
                                }
                            }
                        }
                    }
                }
            }
        }

        voicebankSamples = map
        fallbackSample = map["- ra"] ?: map["ra"] ?: map["- a"] ?: map["a"] ?: map.values.firstOrNull()
        lastDebugStatus = "WAV:${info.wavFiles.size} OTO:${map.size} FON:${getAvailableRomajiPhonemes().size}"
        try {
            val diag = StringBuilder()
            diag.appendLine("\n=== SYNTH LOAD DIAG ===")
            diag.appendLine("wavFiles=${info.wavFiles.size} | originalNameToFile=${originalNameToFile.size} | map=${map.size}")
            diag.appendLine("Fonemas detectados (${getAvailableRomajiPhonemes().size}):${getAvailableRomajiPhonemes()}")
            diag.appendLine("Muestra claves en map: ${map.keys.take(25)}")
            File("/sdcard/Download/vocadroid_diag.txt").appendText(diag.toString(), Charsets.UTF_8)
        } catch (_: Exception) {}
    }

    fun playNoteTone(
        midiNote: Int,
        durationSec: Double,
        lyric: String = "ra",
        vibratoEnabled: Boolean = false,
        vibratoDepthCents: Float = 45f,
        vibratoRateHz: Float = 5.5f,
        vibratoStartRatio: Float = 0.25f,
        prevMidiNote: Int = -1,
        prevLyric: String = "",
        hasNextConnected: Boolean = false,
        portamentoMs: Float = 0f,
        legatoOverlapMs: Float = 0f,
        isPreview: Boolean = false
    ) {
        val normalized = normKey(lyric).lowercase().replaceFirst("^l".toRegex(), "r")
        val hiraTarget = hiraToRomaji.entries.firstOrNull { it.value == normalized }?.key
        val prevVowel = normKey(prevLyric).lowercase().lastOrNull { it in "aiueon" }?.toString()
        val vcvCandidates = if (prevVowel != null && legatoOverlapMs > 0f) {
            listOfNotNull(voicebankSamples["$prevVowel $normalized"], hiraTarget?.let { voicebankSamples["$prevVowel $it"] })
        } else emptyList()
        val candidates = vcvCandidates + listOfNotNull(
            voicebankSamples["- $normalized"],
            voicebankSamples[normalized],
            hiraTarget?.let { voicebankSamples["- $it"] },
            hiraTarget?.let { voicebankSamples[it] }
        )
        val entry = if (vcvCandidates.isNotEmpty()) vcvCandidates.first() else (candidates.firstOrNull { !it.hasLeadingVowel } ?: candidates.firstOrNull())
        if (entry == null || !entry.wavFile.exists()) {
            lastDebugStatus = "FALTA '$normalized' (WAVs=${voicebankSamples.values.map { it.wavFile.name }.distinct().size})"
            return
        }
        playStaticPcm(entry, midiNote, durationSec, vibratoEnabled, vibratoDepthCents, vibratoRateHz, vibratoStartRatio, prevMidiNote, hasNextConnected, portamentoMs, legatoOverlapMs, isPreview)
    }

    private fun playStaticPcm(
        entry: OtoEntry,
        midiNote: Int,
        durationSec: Double,
        vibratoEnabled: Boolean = false,
        vibratoDepthCents: Float = 45f,
        vibratoRateHz: Float = 5.5f,
        vibratoStartRatio: Float = 0.25f,
        prevMidiNote: Int = -1,
        hasNextConnected: Boolean = false,
        portamentoMs: Float = 0f,
        legatoOverlapMs: Float = 0f,
        isPreview: Boolean = false
    ) {
        Thread {
            try {
                val bytes = entry.wavFile.readBytes()
                if (bytes.size <= 100) return@Thread

                var channels = 2
                var baseSampleRate = 44100
                var dataOffset = 44
                var dataSize = bytes.size - 44

                var pos = 12
                while (pos + 8 <= bytes.size) {
                    val id0 = bytes[pos]; val id1 = bytes[pos + 1]; val id2 = bytes[pos + 2]; val id3 = bytes[pos + 3]
                    val chunkSz = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    if (id0 == 'f'.code.toByte() && id1 == 'm'.code.toByte() && id2 == 't'.code.toByte() && id3 == ' '.code.toByte()) {
                        if (pos + 24 <= bytes.size) {
                            val fmt = ByteBuffer.wrap(bytes, pos + 8, 16).slice().order(ByteOrder.LITTLE_ENDIAN)
                            channels = fmt.getShort(2).toInt().coerceIn(1, 2)
                            baseSampleRate = fmt.getInt(4).coerceIn(8000, 96000)
                        }
                    } else if (id0 == 'd'.code.toByte() && id1 == 'a'.code.toByte() && id2 == 't'.code.toByte() && id3 == 'a'.code.toByte()) {
                        dataOffset = pos + 8
                        dataSize = if (chunkSz > 0) minOf(chunkSz, bytes.size - dataOffset) else (bytes.size - dataOffset)
                        break
                    }
                    if (chunkSz <= 0) break
                    pos += 8 + chunkSz + (chunkSz and 1)
                }

                if (dataOffset % 2 != 0) dataOffset += 1

                val blockAlign = 2 * channels
                val totalFrames = (dataSize / blockAlign).coerceAtLeast(1)

                val pcmFull = ByteBuffer.wrap(bytes, dataOffset, totalFrames * blockAlign).slice()
                    .order(ByteOrder.LITTLE_ENDIAN)

                fun readMonoFrame(frameIdx: Int): Int {
                    if (frameIdx < 0 || frameIdx >= totalFrames) return 0
                    val bIdx = frameIdx * blockAlign
                    if (bIdx + 1 >= pcmFull.limit()) return 0
                    val l = pcmFull.getShort(bIdx).toInt()
                    return if (channels >= 2 && bIdx + 3 < pcmFull.limit()) {
                        val r = pcmFull.getShort(bIdx + 2).toInt()
                        (l + r) / 2
                    } else l
                }

                val totalWavMs = (totalFrames.toDouble() / baseSampleRate) * 1000.0

                val effectiveOffsetMs = if (entry.hasLeadingVowel) {
                    entry.offsetMs + (entry.preutteranceMs - 44.0).coerceAtLeast(entry.preutteranceMs * 0.62)
                } else {
                    entry.offsetMs + (entry.preutteranceMs * 0.10)
                }.coerceIn(0.0, (totalWavMs - 80.0).coerceAtLeast(0.0))

                val otoEndMs = when {
                    entry.cutoffMs > 0.0 -> (totalWavMs - entry.cutoffMs)
                    entry.cutoffMs < 0.0 -> (entry.offsetMs - entry.cutoffMs)
                    else -> effectiveOffsetMs + 260.0
                }.coerceIn((effectiveOffsetMs + 110.0).coerceAtMost(totalWavMs), totalWavMs)

                val startFrame = ((effectiveOffsetMs / 1000.0) * baseSampleRate).toInt()
                    .coerceIn(0, (totalFrames - 1024).coerceAtLeast(0))
                val endFrame = ((otoEndMs / 1000.0) * baseSampleRate).toInt()
                    .coerceIn((startFrame + 1024).coerceAtMost(totalFrames), totalFrames)

                val consonantEndMs = (entry.offsetMs + maxOf(entry.consonantMs, entry.preutteranceMs + 35.0))
                    .coerceIn(effectiveOffsetMs + 40.0, (otoEndMs - 30.0).coerceAtLeast(effectiveOffsetMs + 40.0))
                val loopStart = ((consonantEndMs / 1000.0) * baseSampleRate).toInt()
                    .coerceIn(startFrame, (endFrame - 512).coerceAtLeast(startFrame))
                val loopLen = (endFrame - loopStart).coerceAtLeast(1)

                val targetFrames = (baseSampleRate * durationSec.coerceIn(0.18, 2.5)).toInt().coerceAtLeast(2048)
                val clampedMidi = midiNote.coerceIn(MIN_PLAYABLE_MIDI, MAX_PLAYABLE_MIDI)

                val vibStartFrame = (targetFrames * vibratoStartRatio.coerceIn(0f, 0.9f)).toInt()
                val vibFadeFrames = (baseSampleRate * 0.08).toInt().coerceAtLeast(1)

                // 1. Localizar núcleo vocal activo
                val minLag = (baseSampleRate / 400.0).toInt().coerceAtLeast(38)
                val maxLag = (baseSampleRate / 135.0).toInt().coerceAtLeast(minLag + 20)
                val totalAvail = (endFrame - startFrame).coerceAtLeast(1)

                val consonantSkip = minOf(maxOf((baseSampleRate * 0.055).toInt(), loopStart - startFrame), (totalAvail * 0.45).toInt())
                val vowelSearchStart = (startFrame + consonantSkip).coerceIn(startFrame, endFrame - 1)

                val blockSize = (baseSampleRate * 0.015).toInt().coerceAtLeast(128)
                var peakVowelRms = 1.0
                var loudestVowelStart = vowelSearchStart
                var scanPos = vowelSearchStart
                while (scanPos + blockSize <= endFrame) {
                    var sumSq = 0.0
                    var k = 0
                    while (k < blockSize) {
                        val s = readMonoFrame(scanPos + k).toDouble()
                        sumSq += s * s
                        k += 2
                    }
                    val rms = kotlin.math.sqrt(sumSq / (blockSize / 2.0))
                    if (rms > peakVowelRms) {
                        peakVowelRms = rms
                        loudestVowelStart = scanPos
                    }
                    scanPos += blockSize / 2
                }
                var activeEndFrame = endFrame
                val energyFloor = peakVowelRms * 0.14
                var tailPos = endFrame - blockSize
                while (tailPos > vowelSearchStart + blockSize) {
                    var sumSq = 0.0
                    var k = 0
                    while (k < blockSize) {
                        val s = readMonoFrame(tailPos + k).toDouble()
                        sumSq += s * s
                        k += 2
                    }
                    val rms = kotlin.math.sqrt(sumSq / (blockSize / 2.0))
                    if (rms >= energyFloor) {
                        activeEndFrame = (tailPos + blockSize).coerceAtMost(endFrame)
                        break
                    }
                    tailPos -= blockSize / 2
                }

                val minSustainFrames = (baseSampleRate * 0.10).toInt()
                val safeLoopStart = if (activeEndFrame - loopStart < minSustainFrames) {
                    loudestVowelStart.coerceIn(vowelSearchStart, (activeEndFrame - minSustainFrames).coerceAtLeast(vowelSearchStart))
                } else {
                    loopStart.coerceIn(vowelSearchStart, (activeEndFrame - minSustainFrames).coerceAtLeast(vowelSearchStart))
                }

                // 2. Medir frecuencia fundamental F0
                val sustainSpan = (activeEndFrame - safeLoopStart).coerceAtLeast(1)
                val analysisStart = (safeLoopStart + (sustainSpan * 0.22).toInt())
                    .coerceIn(vowelSearchStart, (activeEndFrame - maxLag * 2 - 4).coerceAtLeast(vowelSearchStart))
                val corrWin = minOf(maxLag * 2, (activeEndFrame - analysisStart - maxLag - 2).coerceAtLeast(0))

                var detectedPeriodDouble = baseSampleRate / 246.94
                if (corrWin > 64) {
                    val corrValues = DoubleArray(maxLag + 1)
                    var globalBest = -1.0
                    var globalBestLag = detectedPeriodDouble.toInt()
                    for (lag in minLag..maxLag) {
                        var num = 0.0
                        var den0 = 0.0
                        var den1 = 0.0
                        var k = 0
                        while (k < corrWin) {
                            val a = readMonoFrame(analysisStart + k).toDouble()
                            val b = readMonoFrame(analysisStart + k + lag).toDouble()
                            num += a * b
                            den0 += a * a
                            den1 += b * b
                            k += 2
                        }
                        val denom = kotlin.math.sqrt(den0 * den1)
                        val r = if (denom > 1e-6) num / denom else 0.0
                        corrValues[lag] = r
                        if (r > globalBest) {
                            globalBest = r
                            globalBestLag = lag
                        }
                    }
                    var chosenLag = globalBestLag
                    if (globalBest > 0.35) {
                        val threshold = globalBest * 0.68
                        for (lag in (minLag + 1) until maxLag) {
                            val r = corrValues[lag]
                            if (r >= threshold && r >= corrValues[lag - 1] && r >= corrValues[lag + 1]) {
                                chosenLag = lag
                                break
                            }
                        }
                        val halfLag = chosenLag / 2
                        if (halfLag in (minLag + 1) until maxLag) {
                            var bestHalf = halfLag
                            for (off in -3..3) {
                                val cand = (halfLag + off).coerceIn(minLag, maxLag)
                                if (corrValues[cand] > corrValues[bestHalf]) bestHalf = cand
                            }
                            if (corrValues[bestHalf] >= globalBest * 0.65) chosenLag = bestHalf
                        }
                        val cPrev = corrValues[(chosenLag - 1).coerceAtLeast(minLag)]
                        val cCurr = corrValues[chosenLag]
                        val cNext = corrValues[(chosenLag + 1).coerceAtMost(maxLag)]
                        val denomQuad = 2.0 * (2.0 * cCurr - cPrev - cNext)
                        val delta = if (abs(denomQuad) > 1e-6) ((cNext - cPrev) / denomQuad).coerceIn(-0.5, 0.5) else 0.0
                        detectedPeriodDouble = (chosenLag + delta).coerceAtLeast(minLag.toDouble())
                    }
                }
                val detectedPeriod = kotlin.math.round(detectedPeriodDouble).toInt().coerceAtLeast(40)
                val sampleDetectedFreq = baseSampleRate.toDouble() / detectedPeriodDouble
                val targetFreq = 440.0 * 2.0.pow((clampedMidi - 69) / 12.0)
                val basePitchRatio = (targetFreq / sampleDetectedFreq).coerceIn(0.25, 6.0)

                fun readSampleLinear(pos: Double): Double {
                    val clamped = pos.coerceIn(startFrame.toDouble(), (activeEndFrame - 1).toDouble())
                    val i0 = clamped.toInt()
                    val i1 = (i0 + 1).coerceAtMost(activeEndFrame - 1)
                    val frac = clamped - i0
                    val s0 = readMonoFrame(i0).toDouble()
                    val s1 = readMonoFrame(i1).toDouble()
                    return s0 + (s1 - s0) * frac
                }

                // 3. Ubicar inicio de vocal estable (despues de transicion palatal 'y' en byo/gyo/kyu) y extraer marcas
                val availableVowelSpan = (activeEndFrame - safeLoopStart).coerceAtLeast(0)
                val minSteadyNeed = detectedPeriod * 12
                val desiredGlideSkip = minOf((baseSampleRate * 0.055).toInt(), (availableVowelSpan * 0.35).toInt())
                val steadyLoopStart = if (availableVowelSpan > minSteadyNeed + desiredGlideSkip) {
                    safeLoopStart + desiredGlideSkip
                } else {
                    safeLoopStart
                }

                val pitchMarks = ArrayList<Int>()
                val maxMarkLimit = (activeEndFrame - detectedPeriod - 2).coerceAtLeast(steadyLoopStart + 1)
                var firstPeak = steadyLoopStart.coerceAtMost(maxMarkLimit)
                var bestPeakVal = -1e18
                val peakScanEnd = (steadyLoopStart + detectedPeriod).coerceAtMost(maxMarkLimit)
                for (idx in steadyLoopStart..peakScanEnd) {
                    val v = readMonoFrame(idx).toDouble()
                    if (v > bestPeakVal) { bestPeakVal = v; firstPeak = idx }
                }
                pitchMarks.add(firstPeak)
                val matchRadius = (detectedPeriod * 0.15).toInt().coerceIn(4, 30)
                while (pitchMarks.size < 16) {
                    val prevMark = pitchMarks.last()
                    val expectedNext = prevMark + detectedPeriod
                    if (expectedNext > maxMarkLimit) break
                    var bestOffset = 0
                    var bestScore = -1e18
                    for (off in -matchRadius..matchRadius) {
                        val cand = expectedNext + off
                        if (cand <= prevMark + (detectedPeriod * 0.75).toInt() || cand > maxMarkLimit) continue
                        var dot = 0.0
                        var k = 0
                        while (k < detectedPeriod) {
                            val a = readMonoFrame((prevMark + k).coerceAtMost(activeEndFrame - 1)).toDouble()
                            val b = readMonoFrame((cand + k).coerceAtMost(activeEndFrame - 1)).toDouble()
                            dot += a * b
                            k += 2
                        }
                        if (dot > bestScore) { bestScore = dot; bestOffset = off }
                    }
                    val nextMark = (expectedNext + bestOffset).coerceIn(prevMark + 1, maxMarkLimit)
                    if (nextMark <= prevMark) break
                    pitchMarks.add(nextMark)
                }

                // Normalizar ganancia RMS de cada grano para evitar tremolo ciclico en el bucle
                val markGains = DoubleArray(pitchMarks.size) { 1.0 }
                if (pitchMarks.size >= 3) {
                    val markRms = DoubleArray(pitchMarks.size)
                    for (mIdx in pitchMarks.indices) {
                        val mPos = pitchMarks[mIdx]
                        var sq = 0.0
                        var cnt = 0
                        var k = 0
                        while (k < detectedPeriod && mPos + k < activeEndFrame) {
                            val s = readMonoFrame(mPos + k).toDouble()
                            sq += s * s
                            cnt++
                            k += 2
                        }
                        markRms[mIdx] = if (cnt > 0) kotlin.math.sqrt(sq / cnt) else 1.0
                    }
                    val sortedRms = markRms.sorted()
                    val medianRms = sortedRms[sortedRms.size / 2].coerceAtLeast(1.0)
                    for (mIdx in pitchMarks.indices) {
                        markGains[mIdx] = (medianRms / markRms[mIdx].coerceAtLeast(1.0)).coerceIn(0.72, 1.38)
                    }
                }

                // 4. Saltar vocal previa en VCV ('o zo', 'o byo', 'o cho', 'u gu') buscando valle de consonante
                var effectiveStart = startFrame
                val deadSilence = peakVowelRms * 0.03
                while (effectiveStart + 32 < safeLoopStart) {
                    if (abs(readMonoFrame(effectiveStart).toDouble()) >= deadSilence) break
                    effectiveStart += 8
                }
                if (entry.hasLeadingVowel && safeLoopStart - effectiveStart > (baseSampleRate * 0.055).toInt()) {
                    val searchWin = (baseSampleRate * 0.010).toInt().coerceAtLeast(48)
                    val dipFrom = (safeLoopStart - (baseSampleRate * 0.095).toInt()).coerceAtLeast(effectiveStart)
                    val dipTo = (safeLoopStart - (baseSampleRate * 0.028).toInt()).coerceAtLeast(dipFrom + 1)
                    var minDipRms = Double.MAX_VALUE
                    var bestDipPos = (safeLoopStart - (baseSampleRate * 0.052).toInt()).coerceAtLeast(effectiveStart)
                    var p = dipFrom
                    while (p + searchWin <= dipTo) {
                        var sq = 0.0
                        var k = 0
                        while (k < searchWin) {
                            val s = readMonoFrame(p + k).toDouble()
                            sq += s * s
                            k += 2
                        }
                        val r = kotlin.math.sqrt(sq / (searchWin / 2.0))
                        if (r < minDipRms) { minDipRms = r; bestDipPos = p }
                        p += searchWin / 2
                    }
                    effectiveStart = bestDipPos
                }

                var bestZeroPos = effectiveStart
                var minZeroAbs = abs(readMonoFrame(effectiveStart).toInt())
                val zSearchEnd = (effectiveStart + 48).coerceAtMost(safeLoopStart)
                for (zIdx in effectiveStart until zSearchEnd) {
                    val a = abs(readMonoFrame(zIdx).toInt())
                    if (a < minZeroAbs) { minZeroAbs = a; bestZeroPos = zIdx }
                }
                effectiveStart = bestZeroPos
                val maxPreUtterance = (baseSampleRate * 0.085).toInt()
                if (safeLoopStart - effectiveStart > maxPreUtterance) {
                    effectiveStart = (safeLoopStart - maxPreUtterance).coerceAtLeast(startFrame)
                }
                val consonantFrames = (steadyLoopStart - effectiveStart).coerceIn(0, (targetFrames * 0.48).toInt())
                val crossfadeFrames = minOf(detectedPeriod * 2, consonantFrames / 2).coerceAtLeast(1)
                val accum = DoubleArray(targetFrames)
                val weightAccum = DoubleArray(targetFrames)
                for (i in 0 until consonantFrames) {
                    val w = if (i > consonantFrames - crossfadeFrames) (consonantFrames - i).toDouble() / crossfadeFrames else 1.0
                    accum[i] += readMonoFrame(effectiveStart + i) * w
                    weightAccum[i] += w
                }
                val numMarks = pitchMarks.size
                val loopSpan = (numMarks - 1).coerceAtLeast(1)
                val loopXfadeMarks = minOf(2.5, loopSpan * 0.25).coerceAtLeast(1.0)
                var outPos = (consonantFrames - crossfadeFrames).coerceAtLeast(0).toDouble()
                var markCursor = 0.0
                var cycleCount = 0

                while (outPos < targetFrames + detectedPeriod * 2) {
                    val outCenter = outPos.toInt()
                    val vibMult = if (vibratoEnabled && outCenter >= vibStartFrame) {
                        val fade = ((outCenter - vibStartFrame).toDouble() / vibFadeFrames).coerceIn(0.0, 1.0)
                        val tSec = (outCenter - vibStartFrame).toDouble() / baseSampleRate
                        2.0.pow((vibratoDepthCents * fade * sin(2.0 * Math.PI * vibratoRateHz * tSec)) / 1200.0)
                    } else 1.0

                    val organicDrift = 1.0 + 0.0014 * sin(cycleCount * 1.71) + 0.0008 * sin(cycleCount * 2.93)
                    val portaFrames = ((portamentoMs / 1000.0) * baseSampleRate).toInt()
                    val portaMult = if (prevMidiNote > 0 && portaFrames > 1 && outCenter < portaFrames) {
                        val t = (outCenter.toDouble() / portaFrames).coerceIn(0.0, 1.0)
                        2.0.pow(((prevMidiNote - clampedMidi) * (1.0 - 0.5 * (1.0 - kotlin.math.cos(Math.PI * t)))) / 12.0)
                    } else 1.0
                    val pitchStep = basePitchRatio * vibMult * portaMult * organicDrift
                    val synHop = (detectedPeriodDouble / pitchStep).coerceAtLeast(20.0)
                    val winHalfDouble = (detectedPeriodDouble * 1.02).coerceIn(36.0, 520.0)
                    val winHalfInt = kotlin.math.ceil(winHalfDouble).toInt()
                    val vocalEntryGain = if (outCenter < consonantFrames) {
                        ((outCenter - (consonantFrames - crossfadeFrames)).toDouble() / crossfadeFrames).coerceIn(0.0, 1.0)
                    } else 1.0

                    val startOut = (outCenter - winHalfInt).coerceAtLeast(0)
                    val endOut = (outCenter + winHalfInt).coerceAtMost(targetFrames - 1)
                    val pingPongSpan = (loopSpan * 2.0).coerceAtLeast(1.0)
                    val rawCycle = markCursor % pingPongSpan
                    val posInLoop = if (rawCycle <= loopSpan) rawCycle else (pingPongSpan - rawCycle)
                    val idxLow = posInLoop.toInt().coerceIn(0, numMarks - 1)
                    val idxHigh = (idxLow + 1).coerceAtMost(numMarks - 1)
                    val fracMark = (posInLoop - idxLow).coerceIn(0.0, 1.0)
                    val gainLow = (1.0 - fracMark) * markGains[idxLow] * vocalEntryGain
                    val gainHigh = fracMark * markGains[idxHigh] * vocalEntryGain
                    val markLow = pitchMarks[idxLow].toDouble()
                    val markHigh = pitchMarks[idxHigh].toDouble()

                    if (numMarks > 1 && idxLow != idxHigh) {
                        for (outIdx in startOut..endOut) {
                            val rel = outIdx - outPos
                            if (abs(rel) >= winHalfDouble) continue
                            val hw = 0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * ((rel / winHalfDouble + 1.0) * 0.5)))
                            accum[outIdx] += (readSampleLinear(markLow + rel) * gainLow + readSampleLinear(markHigh + rel) * gainHigh) * hw
                            weightAccum[outIdx] += hw * vocalEntryGain
                        }
                    } else {
                        val centerMark = markLow
                        val centerGain = markGains[idxLow] * vocalEntryGain
                        for (outIdx in startOut..endOut) {
                            val rel = outIdx - outPos
                            if (abs(rel) >= winHalfDouble) continue
                            val hw = 0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * ((rel / winHalfDouble + 1.0) * 0.5))) * vocalEntryGain
                            accum[outIdx] += readSampleLinear(centerMark + rel) * centerGain * hw
                            weightAccum[outIdx] += hw
                        }
                    }
                    outPos += synHop
                    markCursor += 1.0
                    cycleCount++
                }

                // 5. Realce de consonantes suaves (z, g, ch) + calidez anti-metálica (~3.8 kHz)
                val colaGain = (1.0 / basePitchRatio).coerceIn(0.45, 1.35)
                val rawFloat = DoubleArray(targetFrames) { i ->
                    if (i < consonantFrames) {
                        if (weightAccum[i] > 1e-4) accum[i] / weightAccum[i] else 0.0
                    } else {
                        accum[i] * colaGain
                    }
                }
                var attackSq = 0.0; var attackCount = 0; var vowelSq = 0.0; var vowelCount = 0
                for (i in 0 until targetFrames) {
                    val v = rawFloat[i]
                    if (i < consonantFrames) { attackSq += v * v; attackCount++ } else { vowelSq += v * v; vowelCount++ }
                }
                val vowelRmsRaw = if (vowelCount > 0) kotlin.math.sqrt(vowelSq / vowelCount).coerceAtLeast(1.0) else 1000.0
                val attackRmsRaw = if (attackCount > 0) kotlin.math.sqrt(attackSq / attackCount).coerceAtLeast(1.0) else vowelRmsRaw
                val targetAttackRatio = if (attackRmsRaw < vowelRmsRaw * 0.45) 0.72 else 1.08
                val maxAttackGain = ((vowelRmsRaw * targetAttackRatio) / attackRmsRaw).coerceIn(0.55, 1.55)

                val normFloat = DoubleArray(targetFrames)
                val alphaCons = (2.0 * Math.PI * 9800.0 / (baseSampleRate + 2.0 * Math.PI * 9800.0)).coerceIn(0.35, 0.92)
                val alphaVowel = (2.0 * Math.PI * 3850.0 / (baseSampleRate + 2.0 * Math.PI * 3100.0)).coerceIn(0.15, 0.70)
                var lp1 = rawFloat[0] * maxAttackGain; var lp2 = lp1; var sumSq = 0.0; var countActive = 0
                for (i in 0 until targetFrames) {
                    val attScale = if (i < consonantFrames) maxAttackGain + (1.0 - maxAttackGain) * (i.toDouble() / consonantFrames.coerceAtLeast(1)) else 1.0
                    val alpha = if (i < consonantFrames) alphaCons else alphaVowel
                    lp1 += alpha * (rawFloat[i] * attScale - lp1)
                    lp2 += alpha * (lp1 - lp2)
                    normFloat[i] = lp2
                    if (i >= consonantFrames / 2) { sumSq += lp2 * lp2; countActive++ }
                }

                val rms = if (countActive > 0) kotlin.math.sqrt(sumSq / countActive).coerceAtLeast(1.0) else 1000.0
                val bodyGain = (6800.0 / rms).coerceIn(1.8, 18.0)
                val minClickFrames = (baseSampleRate * 0.005).toInt().coerceAtLeast(1)
                val effectiveOverlapMs = if (prevMidiNote > 0 || hasNextConnected) maxOf(legatoOverlapMs, 28f) else legatoOverlapMs
                val overlapFrames = ((effectiveOverlapMs / 1000.0) * baseSampleRate).toInt()
                val fadeIn = if (prevMidiNote > 0 && overlapFrames > 0) overlapFrames.coerceIn(minClickFrames, (targetFrames * 0.35).toInt().coerceAtLeast(minClickFrames)) else (baseSampleRate * 0.006).toInt().coerceAtLeast(minClickFrames)
                val fadeOut = if (hasNextConnected && overlapFrames > 0) overlapFrames.coerceIn(minClickFrames, (targetFrames * 0.35).toInt().coerceAtLeast(minClickFrames)) else minOf((baseSampleRate * 0.022).toInt(), (targetFrames * 0.14).toInt()).coerceAtLeast(minClickFrames)
                val outSamples = ShortArray(targetFrames) { idx ->
                    val env = when {
                        idx < fadeIn -> kotlin.math.sin((Math.PI * 0.5) * (idx.toDouble() / fadeIn))
                        idx > targetFrames - fadeOut -> kotlin.math.sin((Math.PI * 0.5) * ((targetFrames - idx).toDouble() / fadeOut))
                        else -> 1.0
                    }
                    val boosted = normFloat[idx] * bodyGain * env
                    val absVal = abs(boosted)
                    val clean = if (absVal <= 25000.0) boosted else {
                        val shaped = 25000.0 + 7500.0 * kotlin.math.tanh((absVal - 25000.0) / 7500.0)
                        if (boosted >= 0.0) shaped else -shaped
                    }
                    clean.toInt().coerceIn(-32767, 32767).toShort()
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(baseSampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(outSamples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                val written = track.write(outSamples, 0, outSamples.size)
                if (written <= 0) {
                    track.release()
                    return@Thread
                }

                val prevTrack = activeTrack
                if (prevTrack != null) {
                    if (prevMidiNote > 0 && !isPreview) {
                        Thread {
                            try { Thread.sleep(95L); prevTrack.stop(); prevTrack.release() } catch (_: Exception) {}
                        }.start()
                    } else {
                        try { prevTrack.stop(); prevTrack.release() } catch (_: Exception) {}
                    }
                }
                activeTrack = track

                if (isPreview) {
                    try { activePreviewTrack?.stop(); activePreviewTrack?.release() } catch (_: Exception) {}
                    activePreviewTrack = track
                }
                track.play()
                val semitoneShift = clampedMidi - REFERENCE_MIDI_NOTE
                val shiftLabel = if (semitoneShift >= 0) "+$semitoneShift" else "$semitoneShift"
                lastDebugStatus = "VOZ '${entry.alias}' (${shiftLabel}st)"
            } catch (e: Exception) {
                lastDebugStatus = "ERR: ${e.message}"
            }
        }.start()
    }

    fun playReferenceTone(midiNote: Int, durationSec: Double) {
        return
    }
}
