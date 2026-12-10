package com.tvlyric.stage.lyrics

object LrcParser {
    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val META_REGEX = Regex("""^\[(ti|ar|al|offset):(.*)]$""", RegexOption.IGNORE_CASE)

    fun parse(lrcText: String): Lyrics {
        val text = lrcText.removePrefix("\uFEFF")
        var title = ""
        var artist = ""
        var album = ""
        var offsetMs = 0L

        val timedEntries = mutableListOf<Pair<Long, String>>()

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val timestamps = TIMESTAMP_REGEX.findAll(line).toList()
            if (timestamps.isEmpty()) {
                val meta = META_REGEX.matchEntire(line)
                if (meta != null) {
                    when (meta.groupValues[1].lowercase()) {
                        "ti" -> title = meta.groupValues[2].trim()
                        "ar" -> artist = meta.groupValues[2].trim()
                        "al" -> album = meta.groupValues[2].trim()
                        "offset" -> offsetMs = meta.groupValues[2].trim().toLongOrNull() ?: 0L
                    }
                }
                continue
            }

            val content = line.replace(TIMESTAMP_REGEX, "").trim()
            if (content.isEmpty()) continue
            for (m in timestamps) {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = m.groupValues[3]
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100L
                    2 -> fracRaw.toLong() * 10L
                    else -> fracRaw.take(3).toLong()
                }
                val ts = maxOf(0L, min * 60_000L + sec * 1_000L + fracMs + offsetMs)
                timedEntries += ts to content
            }
        }

        val sorted = timedEntries.sortedBy { it.first }
        val lines = sorted.mapIndexed { idx, (startMs, content) ->
            val nextStart = sorted.getOrNull(idx + 1)?.first ?: (startMs + 4_000L)
            val durMs = maxOf(500L, nextStart - startMs)
            LyricLine(
                startMs = startMs,
                durationMs = durMs,
                words = listOf(LyricWord(startMs = startMs, durationMs = durMs, text = content))
            )
        }

        return Lyrics(
            title = title,
            artist = artist,
            album = album,
            lines = lines,
            source = "LRCLIB"
        )
    }
}
