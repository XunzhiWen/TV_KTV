package com.tvlyric.stage.lyrics

data class LyricWord(
    val startMs: Long,
    val durationMs: Long,
    val text: String
)

data class LyricLine(
    val startMs: Long,
    val durationMs: Long,
    val words: List<LyricWord>,
    val translation: String? = null
) {
    val fullText: String
        get() = words.joinToString("") { it.text }
}

data class Lyrics(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val lines: List<LyricLine> = emptyList(),
    val source: String = ""
) {
    companion object {
        val EMPTY = Lyrics()
    }
}

data class SongInfo(
    val title: String,
    val artist: String,
    val albumName: String,
    val coverUrl: String?,
    val hash: String?,
    val durationMs: Long
)
