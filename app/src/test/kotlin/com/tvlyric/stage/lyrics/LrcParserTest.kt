package com.tvlyric.stage.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {
    @Test
    fun parseSyncedLrcWithMultipleTimestamps() {
        val lrc = """
            [ti:测试歌]
            [ar:歌手A]
            [00:05.00]第一句歌词
            [00:10.50][00:25.00]副歌重复句
            [00:15.250]第三句歌词
        """.trimIndent()

        val parsed = LrcParser.parse(lrc)
        assertEquals("测试歌", parsed.title)
        assertEquals("歌手A", parsed.artist)
        assertEquals(4, parsed.lines.size)

        assertEquals(5_000L, parsed.lines[0].startMs)
        assertEquals(5_500L, parsed.lines[0].durationMs)
        assertEquals("第一句歌词", parsed.lines[0].fullText)

        assertEquals(10_500L, parsed.lines[1].startMs)
        assertEquals("副歌重复句", parsed.lines[1].fullText)

        assertEquals(15_250L, parsed.lines[2].startMs)
        assertEquals("第三句歌词", parsed.lines[2].fullText)

        assertEquals(25_000L, parsed.lines[3].startMs)
        assertEquals("副歌重复句", parsed.lines[3].fullText)
    }
}
