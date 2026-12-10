package com.tvlyric.stage.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.Deflater

class KrcTest {
    private val testKey = byteArrayOf(
        0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
        0x51, 0x36, 0x31, 0x2d, 0xce.toByte(), 0xd2.toByte(), 0x6e, 0x69
    )

    private fun encodeKrcForTest(plain: String): String {
        val input = plain.toByteArray(StandardCharsets.UTF_8)
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val deflated = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            deflated.write(buf, 0, n)
        }
        deflater.end()

        val compressed = deflated.toByteArray()
        val out = ByteArray(4 + compressed.size)
        out[0] = 'k'.code.toByte()
        out[1] = 'r'.code.toByte()
        out[2] = 'c'.code.toByte()
        out[3] = '1'.code.toByte()
        for (i in compressed.indices) {
            out[4 + i] = (compressed[i].toInt() xor testKey[i % testKey.size].toInt()).toByte()
        }
        return Base64.getEncoder().encodeToString(out)
    }

    @Test
    fun decryptAndParseSyntheticKrcWithTranslation() {
        val langJson = """{"content":[{"type":1,"lyricContent":[["First line translation"],["Second line translation"]]}]}"""
        val langB64 = Base64.getEncoder().encodeToString(langJson.toByteArray(StandardCharsets.UTF_8))

        val plain = "\uFEFF" + """
            [ti:测试歌曲]
            [ar:示例歌手]
            [al:示例专辑]
            [offset:100]
            [language:$langB64]
            [1000,1500]<0,300,0>演<300,400,0>示<700,400,0>歌<1100,400,0>词
            [3000,1200]<0,500,0>第<500,700,0>二句
        """.trimIndent()

        val b64 = encodeKrcForTest(plain)
        val decoded = Krc.decrypt(b64)
        val lyrics = Krc.parse(decoded)

        assertEquals("测试歌曲", lyrics.title)
        assertEquals("示例歌手", lyrics.artist)
        assertEquals("示例专辑", lyrics.album)
        assertEquals("KRC", lyrics.source)
        assertEquals(2, lyrics.lines.size)

        val first = lyrics.lines[0]
        assertEquals(1100L, first.startMs) // 1000 + offset 100
        assertEquals("演示歌词", first.fullText)
        assertEquals(4, first.words.size)
        assertEquals("演", first.words[0].text)
        assertEquals(1100L, first.words[0].startMs)
        assertEquals("示", first.words[1].text)
        assertEquals(1400L, first.words[1].startMs)
        assertEquals("First line translation", first.translation)

        val second = lyrics.lines[1]
        assertEquals(3100L, second.startMs)
        assertEquals("第二句", second.fullText)
        assertEquals("Second line translation", second.translation)
    }
}
