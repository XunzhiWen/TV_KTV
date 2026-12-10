package com.tvlyric.stage.lyrics

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.Inflater

object Krc {
    private val EN_KEY = byteArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
        0x51, 0x36, 0x31, 0x2d, 0xce.toByte(), 0xd2.toByte(), 0x6e, 0x69
    )

    private val HEADER_REGEX = Regex("""^\[([a-zA-Z0-9_]+):(.*)]$""")
    private val LINE_REGEX = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val WORD_REGEX = Regex("""<(\d+),(\d+),(\d+)>([^<]*)""")

    fun decrypt(base64Content: String): String {
        val cleaned = base64Content.trim().replace("\n", "").replace("\r", "")
        val raw = Base64.getDecoder().decode(cleaned)
        require(raw.size > 4 && raw[0] == 'k'.code.toByte() && raw[1] == 'r'.code.toByte() &&
            raw[2] == 'c'.code.toByte() && raw[3] == '1'.code.toByte()) {
            "Invalid KRC magic header"
        }

        val xored = ByteArray(raw.size - 4)
        for (i in xored.indices) {
            xored[i] = (raw[i + 4].toInt() xor EN_KEY[i % EN_KEY.size].toInt()).toByte()
        }

        val inflater = Inflater()
        inflater.setInput(xored)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        try {
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput()) break
                    if (inflater.needsDictionary()) break
                }
                out.write(buf, 0, count)
            }
        } finally {
            inflater.end()
        }
        return out.toString(StandardCharsets.UTF_8.name()).removePrefix("\uFEFF")
    }

    fun parse(krcText: String): Lyrics {
        val text = krcText.removePrefix("\uFEFF")
        var title = ""
        var artist = ""
        var album = ""
        var offsetMs = 0L
        var translations: List<List<String>>? = null
        val rawLines = mutableListOf<LyricLine>()

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val lineMatch = LINE_REGEX.matchEntire(line)
            if (lineMatch != null) {
                val startMs = lineMatch.groupValues[1].toLongOrNull() ?: 0L
                val durMs = lineMatch.groupValues[2].toLongOrNull() ?: 0L
                val body = lineMatch.groupValues[3]
                val words = mutableListOf<LyricWord>()
                for (w in WORD_REGEX.findAll(body)) {
                    val wOff = w.groupValues[1].toLongOrNull() ?: 0L
                    val wDur = w.groupValues[2].toLongOrNull() ?: 0L
                    val wText = w.groupValues[4]
                    if (wText.isNotEmpty()) {
                        words += LyricWord(
                            startMs = startMs + wOff,
                            durationMs = maxOf(1L, wDur),
                            text = wText
                        )
                    }
                }
                if (words.isEmpty()) {
                    val plain = body.replace(Regex("""<[^>]+>"""), "")
                    if (plain.isNotBlank()) {
                        words += LyricWord(startMs, maxOf(1L, durMs), plain)
                    }
                }
                if (words.isNotEmpty()) {
                    rawLines += LyricLine(startMs = startMs, durationMs = durMs, words = words)
                }
                continue
            }

            val headerMatch = HEADER_REGEX.matchEntire(line)
            if (headerMatch != null) {
                val key = headerMatch.groupValues[1].lowercase()
                val value = headerMatch.groupValues[2].trim()
                when (key) {
                    "ti" -> title = value
                    "ar" -> artist = value
                    "al" -> album = value
                    "offset" -> offsetMs = value.toLongOrNull() ?: 0L
                    "language" -> translations = parseLanguageTranslations(value)
                }
            }
        }

        // Apply KRC internal [offset:] and attach translation lines if present
        val lines = rawLines.mapIndexed { idx, l ->
            val shiftedStart = maxOf(0L, l.startMs + offsetMs)
            val shiftedWords = l.words.map { w ->
                w.copy(startMs = maxOf(0L, w.startMs + offsetMs))
            }
            val trans = translations?.getOrNull(idx)?.joinToString("")?.takeIf { it.isNotBlank() }
            l.copy(startMs = shiftedStart, words = shiftedWords, translation = trans)
        }

        return Lyrics(
            title = title,
            artist = artist,
            album = album,
            lines = lines,
            source = "KRC"
        )
    }

    private fun parseLanguageTranslations(b64Value: String): List<List<String>>? {
        return runCatching {
            val jsonStr = String(Base64.getDecoder().decode(b64Value), StandardCharsets.UTF_8)
            val root = JSONObject(jsonStr)
            val arr = root.optJSONArray("content") ?: return null
            // Prefer type == 1 (Chinese translation) over type == 0 (romanization)
            var chosen: org.json.JSONArray? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optInt("type", -1) == 1) {
                    chosen = item.optJSONArray("lyricContent")
                    break
                }
                if (chosen == null) {
                    chosen = item.optJSONArray("lyricContent")
                }
            }
            val lc = chosen ?: return null
            List(lc.length()) { rowIdx ->
                val row = lc.optJSONArray(rowIdx)
                if (row == null) emptyList()
                else List(row.length()) { colIdx -> row.optString(colIdx, "") }
            }
        }.getOrNull()
    }
}
