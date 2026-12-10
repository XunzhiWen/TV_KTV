package com.tvlyric.stage.media

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothMetadataTest {
    @Test
    fun normalizeBluetoothLyricsFormat() {
        val (title, artist, album) = normalizeBtMetadata(
            rawTitle = "这是一句蓝牙歌词",
            rawArtist = "歌手A-示例歌曲 (Live)",
            rawAlbum = "测试专辑 Vol.1"
        )
        assertEquals("示例歌曲 (Live)", title)
        assertEquals("歌手A", artist)
        assertEquals("测试专辑 Vol.1", album)
    }

    @Test
    fun normalizeStandardBluetoothMetadata() {
        val (title, artist, album) = normalizeBtMetadata(
            rawTitle = "演示曲目",
            rawArtist = "演示歌手",
            rawAlbum = "演示专辑"
        )
        assertEquals("演示曲目", title)
        assertEquals("演示歌手", artist)
        assertEquals("演示专辑", album)
    }

    @Test
    fun toBtNowPlayingExtrapolatesWhenPlaying() {
        val np = toBtNowPlaying(
            rawTitle = "当前歌词行",
            rawArtist = "歌手B-午后微风",
            rawAlbum = "第二张专辑",
            stateCode = PlaybackState.STATE_PLAYING,
            positionMs = 12_000L,
            lastUpdateMs = 100_000L,
            speed = 1.0f,
            nowElapsedMs = 102_500L
        )
        assertNotNull(np)
        np!!
        assertEquals("bluetooth", np.packageName)
        assertEquals("午后微风", np.title)
        assertEquals("歌手B", np.artist)
        assertTrue(np.playing)
        assertEquals(14_500L, np.positionAtSampleMs)
    }

    @Test
    fun toBtNowPlayingDoesNotExtrapolateWhenPausedAndNullOnBlank() {
        val paused = toBtNowPlaying(
            rawTitle = "夜曲示例",
            rawArtist = "歌手C",
            rawAlbum = "十一月示例",
            stateCode = PlaybackState.STATE_PAUSED,
            positionMs = 30_000L,
            lastUpdateMs = 100_000L,
            speed = 1.0f,
            nowElapsedMs = 105_000L
        )
        assertNotNull(paused)
        assertFalse(paused!!.playing)
        assertEquals(30_000L, paused.positionAtSampleMs)

        val empty = toBtNowPlaying(
            rawTitle = "",
            rawArtist = "",
            rawAlbum = "",
            stateCode = PlaybackState.STATE_NONE,
            positionMs = 0L,
            lastUpdateMs = 0L,
            speed = 0f,
            nowElapsedMs = 105_000L
        )
        assertNull(empty)
    }
}
