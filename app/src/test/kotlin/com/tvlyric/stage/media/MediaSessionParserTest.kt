package com.tvlyric.stage.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSessionParserTest {
    @Test
    fun parsePlayingSessionWithUptimeExtrapolationAndNoise() {
        val raw = "\uFEFF" + """
            MEDIA SESSION SERVICE (dumpsys media_session)
            Error: java.lang.SecurityException: Shell does not have permission to access user 11
              User Records:
              Sessions Stack - have 2 sessions:
                PlayerService com.kugou.android/PlayerService/102 (userId=0)
                  ownerPid=1234, ownerUid=10490, userId=0
                  package=com.kugou.android
                  active=true
                  state=PlaybackState {state=PLAYING(3), position=0, buffered position=0, speed=1.0, updated=56352182, actions=950}
                  metadata: size=9, description=示例歌曲 (Live), 示例歌手, 示例专辑
                cast_rcn com.google.android.gms/cast_rcn/106 (userId=0)
                  package=com.google.android.gms
                  state=PlaybackState {state=NONE(0), position=0, speed=1.0, updated=56307738}
                  metadata: size=0, description=null, null, null
              __UPTIME__
              56425.37 316636.13
        """.trimIndent()

        val np = parseMediaSession(raw, sampleLocalElapsedMs = 10_000L)
        assertNotNull(np)
        np!!
        assertEquals("com.kugou.android", np.packageName)
        assertEquals("示例歌曲 (Live)", np.title)
        assertEquals("示例歌手", np.artist)
        assertEquals("示例专辑", np.album)
        assertTrue(np.playing)
        // 56425370 - 56352182 = 73188ms
        assertEquals(73_188L, np.positionAtSampleMs)
        assertEquals(73_188L + 1_000L - 200L, np.currentPositionMs(11_000L, 200L))
    }

    @Test
    fun parsePausedSessionDoesNotExtrapolate() {
        val raw = """
            Sessions Stack - have 1 sessions:
              MusicService com.example.music/MusicService/1 (userId=0)
                package=com.kugou.android
                state=PlaybackState {state=PAUSED(2), position=23400, buffered position=0, speed=1.0, updated=56460758}
                metadata: size=9, description=晚风示例, 歌手甲, 精选集
            __UPTIME__
            56461.28 316808.19
        """.trimIndent()

        val np = parseMediaSession(raw, sampleLocalElapsedMs = 20_000L)
        assertNotNull(np)
        np!!
        assertFalse(np.playing)
        assertEquals(23_400L, np.positionAtSampleMs)
        assertEquals(23_200L, np.currentPositionMs(25_000L, 200L))
    }

    @Test
    fun splitDescriptionHandlesCommasInTitle() {
        val (title, artist, album) = splitDescription("Hello, World, Some Artist, Best Hits")
        assertEquals("Hello, World", title)
        assertEquals("Some Artist", artist)
        assertEquals("Best Hits", album)
    }
}
