package com.tvlyric.stage.media

import kotlin.math.max
import kotlin.math.roundToLong

data class NowPlaying(
    val packageName: String,
    val title: String,
    val artist: String,
    val album: String,
    val playing: Boolean,
    val positionAtSampleMs: Long,
    val sampleLocalElapsedMs: Long
) {
    fun currentPositionMs(nowLocalElapsedMs: Long, lyricOffsetMs: Long): Long {
        val elapsedSinceSample = if (playing) max(0L, nowLocalElapsedMs - sampleLocalElapsedMs) else 0L
        return max(0L, positionAtSampleMs + elapsedSinceSample - lyricOffsetMs)
    }
}

private data class SessionBlock(
    var packageName: String = "",
    var stateCode: Int = 0,
    var positionMs: Long = 0L,
    var speed: Double = 1.0,
    var updatedMs: Long = 0L,
    var description: String? = null
)

private val PKG_REGEX = Regex("""^\s*package=([A-Za-z0-9_.]+)""")
private val STATE_CODE_REGEX = Regex("""state=(?:[A-Za-z_]+\()?(\d+)\)?""")
private val POSITION_REGEX = Regex("""position=(-?\d+)""")
private val SPEED_REGEX = Regex("""speed=([0-9.]+)""")
private val UPDATED_REGEX = Regex("""updated=(\d+)""")
private val DESC_REGEX = Regex("""description=(.+)$""")

fun parseMediaSession(rawText: String, sampleLocalElapsedMs: Long): NowPlaying? {
    val clean = rawText.removePrefix("\uFEFF")
    val parts = clean.split("__UPTIME__", limit = 2)
    val dumpsysPart = parts[0]
    val phoneNowMs = if (parts.size > 1) {
        parts[1].trim()
            .split(Regex("""\s+"""))
            .firstOrNull()
            ?.toDoubleOrNull()
            ?.times(1000.0)
            ?.roundToLong() ?: 0L
    } else {
        0L
    }

    val sessions = mutableListOf<SessionBlock>()
    var current: SessionBlock? = null

    for (rawLine in dumpsysPart.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("Audio playback (") || trimmed.startsWith("Media session config:")) {
            break
        }
        val pkgMatch = PKG_REGEX.find(rawLine)
        if (pkgMatch != null) {
            current?.let { sessions += it }
            current = SessionBlock(packageName = pkgMatch.groupValues[1])
            continue
        }
        val block = current ?: continue
        if (trimmed.startsWith("state=PlaybackState")) {
            block.stateCode = STATE_CODE_REGEX.find(trimmed)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            block.positionMs = POSITION_REGEX.find(trimmed)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            block.speed = SPEED_REGEX.find(trimmed)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
            block.updatedMs = UPDATED_REGEX.find(trimmed)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        } else if (trimmed.startsWith("state=null")) {
            block.stateCode = 0
        } else if (trimmed.startsWith("metadata:")) {
            val desc = DESC_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()
            block.description = desc
        }
    }
    current?.let { sessions += it }

    val chosen = sessions.firstOrNull {
        it.packageName.startsWith("com.kugou") && hasValidDescription(it.description)
    } ?: sessions.firstOrNull {
        it.stateCode == 3 && hasValidDescription(it.description)
    } ?: return null

    val (title, artist, album) = splitDescription(chosen.description ?: return null)
    if (title.isBlank()) return null

    val playing = chosen.stateCode == 3
    val posAtSample = if (playing && phoneNowMs > 0L && chosen.updatedMs > 0L) {
        val delta = max(0L, phoneNowMs - chosen.updatedMs)
        max(0L, chosen.positionMs + (delta * chosen.speed).roundToLong())
    } else {
        max(0L, chosen.positionMs)
    }

    return NowPlaying(
        packageName = chosen.packageName,
        title = title,
        artist = artist,
        album = album,
        playing = playing,
        positionAtSampleMs = posAtSample,
        sampleLocalElapsedMs = sampleLocalElapsedMs
    )
}

private fun hasValidDescription(desc: String?): Boolean {
    if (desc.isNullOrBlank()) return false
    if (desc == "null" || desc == "null, null, null") return false
    return true
}

internal fun splitDescription(desc: String): Triple<String, String, String> {
    val lastIdx = desc.lastIndexOf(", ")
    if (lastIdx < 0) {
        return Triple(cleanField(desc), "", "")
    }
    val prevIdx = desc.lastIndexOf(", ", lastIdx - 1)
    if (prevIdx < 0) {
        val t = cleanField(desc.substring(0, lastIdx))
        val a = cleanField(desc.substring(lastIdx + 2))
        return Triple(t, a, "")
    }
    val t = cleanField(desc.substring(0, prevIdx))
    val a = cleanField(desc.substring(prevIdx + 2, lastIdx))
    val al = cleanField(desc.substring(lastIdx + 2))
    return Triple(t, a, al)
}

private fun cleanField(s: String): String {
    val trimmed = s.trim()
    return if (trimmed == "null") "" else trimmed
}
