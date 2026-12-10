package com.tvlyric.stage.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tvlyric.stage.adb.LinkState
import com.tvlyric.stage.audio.AudioState
import com.tvlyric.stage.lyrics.LyricLine
import com.tvlyric.stage.lyrics.Lyrics
import com.tvlyric.stage.lyrics.SongInfo
import com.tvlyric.stage.media.NowPlaying
import kotlin.math.min
import kotlin.math.roundToInt

private val AccentCyan = Color(0xFF3BF5D6)
private val BgDark = Color(0xFF0A0D16)

@Composable
fun PlayerScreen(
    linkMode: LinkMode,
    btConnected: Boolean,
    linkState: LinkState,
    audioState: AudioState,
    nowPlaying: NowPlaying?,
    songInfo: SongInfo?,
    lyrics: Lyrics,
    lyricsLoading: Boolean,
    lyricOffsetMs: Long,
    lyricScale: Float,
    toast: ToastNotice?,
    onOpenSettings: () -> Unit
) {
    var localNowMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(nowPlaying?.playing) {
        while (true) {
            withFrameMillis {
                localNowMs = SystemClock.elapsedRealtime()
            }
        }
    }

    val currentPosMs = nowPlaying?.currentPositionMs(localNowMs, lyricOffsetMs) ?: 0L
    val coverUrl = songInfo?.coverUrl

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
    ) {
        // Blurred backdrop
        if (!coverUrl.isNullOrBlank()) {
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(56.dp)
            } else {
                Modifier.alpha(0.25f)
            }
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurMod)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Color(0xD9070910),
                        0.45f to Color(0xCC0A0E18),
                        1f to Color(0xE0080B12)
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 36.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left ~35% : Album art + song metadata + status
            LeftInfoPanel(
                modifier = Modifier
                    .weight(0.36f)
                    .fillMaxHeight(),
                nowPlaying = nowPlaying,
                songInfo = songInfo,
                currentPosMs = currentPosMs,
                linkMode = linkMode,
                btConnected = btConnected,
                linkState = linkState,
                audioState = audioState,
                lyricOffsetMs = lyricOffsetMs
            )

            Spacer(modifier = Modifier.width(44.dp))

            // Right ~64% : Karaoke lyrics
            RightLyricsStage(
                modifier = Modifier
                    .weight(0.64f)
                    .fillMaxHeight()
                    .padding(top = 14.dp),
                nowPlaying = nowPlaying,
                lyrics = lyrics,
                lyricsLoading = lyricsLoading,
                currentPosMs = currentPosMs,
                lyricScale = lyricScale,
                linkMode = linkMode,
                btConnected = btConnected,
                linkState = linkState
            )
        }

        // Top-right transient toast + remote hint
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 24.dp, end = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(
                visible = toast != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                toast?.let {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xCC1E293B))
                            .border(1.dp, AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = it.text,
                            color = AccentCyan,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Text(
                text = "按返回/菜单键打开设置",
                color = Color(0x66FFFFFF),
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun LeftInfoPanel(
    modifier: Modifier,
    nowPlaying: NowPlaying?,
    songInfo: SongInfo?,
    currentPosMs: Long,
    linkMode: LinkMode,
    btConnected: Boolean,
    linkState: LinkState,
    audioState: AudioState,
    lyricOffsetMs: Long
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        Column(modifier = Modifier.fillMaxWidth()) {
            // Album Art
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF1A2234))
                    .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center
            ) {
                val cover = songInfo?.coverUrl
                if (!cover.isNullOrBlank()) {
                    AsyncImage(
                        model = cover,
                        contentDescription = songInfo.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "♫",
                        color = Color(0x55FFFFFF),
                        fontSize = 84.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = nowPlaying?.title?.ifBlank { "等待手机播放音乐..." } ?: "等待手机播放音乐...",
                color = Color.White,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 36.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            val artist = nowPlaying?.artist.orEmpty()
            if (artist.isNotBlank()) {
                Text(
                    text = artist,
                    color = Color(0xCCFFFFFF),
                    fontSize = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val album = songInfo?.albumName?.ifBlank { nowPlaying?.album.orEmpty() }
                ?: nowPlaying?.album.orEmpty()
            if (album.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "专辑：$album",
                    color = Color(0x88FFFFFF),
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val durationMs = songInfo?.durationMs ?: 0L
            if (nowPlaying != null) {
                Spacer(modifier = Modifier.height(16.dp))
                val progress = if (durationMs > 0L) {
                    (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = AccentCyan,
                    trackColor = Color(0x33FFFFFF)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(0.92f),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val stateTag = if (nowPlaying.playing) "播放中" else "已暂停"
                    Text(
                        text = "${formatTime(currentPosMs)}  ·  $stateTag",
                        color = Color(0x99FFFFFF),
                        fontSize = 14.sp
                    )
                    if (durationMs > 0L) {
                        Text(
                            text = formatTime(durationMs),
                            color = Color(0x77FFFFFF),
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }

        // Bottom connection + audio status bar
        StatusPill(
            linkMode = linkMode,
            btConnected = btConnected,
            linkState = linkState,
            audioState = audioState,
            lyricOffsetMs = lyricOffsetMs
        )
    }
}

@Composable
private fun StatusPill(
    linkMode: LinkMode,
    btConnected: Boolean,
    linkState: LinkState,
    audioState: AudioState,
    lyricOffsetMs: Long
) {
    val offsetStr = "偏移 ${String.format("%+.1fs", lyricOffsetMs / 1000f)}"
    val (dotColor, statusText) = if (linkMode == LinkMode.BLUETOOTH) {
        if (btConnected) {
            AccentCyan to "蓝牙：已连接手机  ·  $offsetStr"
        } else {
            Color(0xFFFBBF24) to "蓝牙：等待手机连接本电视  ·  $offsetStr"
        }
    } else {
        val (dot, linkLabel) = when (linkState) {
            is LinkState.Connected -> AccentCyan to "已连手机 ${linkState.host}"
            is LinkState.Searching -> Color(0xFFFBBF24) to "搜索手机中..."
            is LinkState.NeedsPairing -> Color(0xFFF87171) to "需要配对"
            is LinkState.Error -> Color(0xFFF87171) to linkState.message
            is LinkState.Disconnected -> Color(0xFF94A3B8) to "未连接"
        }
        val audioLabel = when (audioState) {
            is AudioState.Streaming -> "音频转发中"
            is AudioState.Pushing -> "准备音频组件"
            is AudioState.Starting -> "启动音频中"
            is AudioState.Stopped -> "音频已关"
            is AudioState.Error -> audioState.message
            is AudioState.Idle -> "音频待命"
        }
        dot to "$linkLabel  ·  $audioLabel  ·  $offsetStr"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x55111827))
            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = statusText,
            color = Color(0xBBFFFFFF),
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RightLyricsStage(
    modifier: Modifier,
    nowPlaying: NowPlaying?,
    lyrics: Lyrics,
    lyricsLoading: Boolean,
    currentPosMs: Long,
    lyricScale: Float,
    linkMode: LinkMode,
    btConnected: Boolean,
    linkState: LinkState
) {
    val scale = lyricScale.coerceIn(0.8f, 1.8f)
    val maxNextLines = (3f / scale).roundToInt().coerceIn(1, 3)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        when {
            nowPlaying == null -> {
                val hint = if (linkMode == LinkMode.BLUETOOTH) {
                    if (btConnected) {
                        "蓝牙已连接，请在手机音乐软件播放歌曲"
                    } else {
                        "请用手机蓝牙连接本电视，并在手机音乐软件播放歌曲"
                    }
                } else {
                    if (linkState is LinkState.Connected) {
                        "已连接手机，请在手机音乐软件中播放歌曲"
                    } else {
                        "正在等待连接手机..."
                    }
                }
                Text(
                    text = hint,
                    color = Color(0xAAFFFFFF),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            lyricsLoading && lyrics.lines.isEmpty() -> {
                Text(
                    text = "正在加载逐字歌词...",
                    color = Color(0x88FFFFFF),
                    fontSize = 28.sp
                )
            }
            lyrics.lines.isEmpty() -> {
                Column {
                    Text(
                        text = "暂无歌词",
                        color = Color(0xAAFFFFFF),
                        fontSize = (42 * scale).sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "可继续随原唱演唱，声音正通过电视转发",
                        color = Color(0x66FFFFFF),
                        fontSize = 20.sp
                    )
                }
            }
            else -> {
                val activeIndex = findActiveLineIndex(lyrics.lines, currentPosMs)
                AnimatedContent(
                    targetState = activeIndex,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "lyricLine"
                ) { idx ->
                    val prevLine = if (idx > 0) lyrics.lines[idx - 1] else null
                    val currentLine = lyrics.lines.getOrNull(idx)
                    val upcoming = (1..maxNextLines).map { offset -> lyrics.lines.getOrNull(idx + offset) }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Previous 1 line
                        Box(modifier = Modifier.height((44 * scale).dp), contentAlignment = Alignment.CenterStart) {
                            if (prevLine != null) {
                                Text(
                                    text = prevLine.fullText,
                                    color = Color(0x66FFFFFF),
                                    fontSize = (24 * scale).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height((18 * scale).dp))

                        // Active karaoke line
                        if (currentLine != null) {
                            KaraokeLine(
                                line = currentLine,
                                currentPosMs = currentPosMs,
                                scale = scale
                            )
                            if (!currentLine.translation.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height((10 * scale).dp))
                                Text(
                                    text = currentLine.translation,
                                    color = Color(0xB39AE6FF),
                                    fontSize = (23 * scale).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height((24 * scale).dp))

                        // Next lines
                        upcoming.forEachIndexed { i, line ->
                            if (line != null) {
                                Text(
                                    text = line.fullText,
                                    color = Color.White.copy(alpha = (0.48f - i * 0.11f).coerceAtLeast(0.2f)),
                                    fontSize = (26 * scale).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(vertical = (7 * scale).dp)
                                )
                            } else {
                                Spacer(modifier = Modifier.height((44 * scale).dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KaraokeLine(
    line: LyricLine,
    currentPosMs: Long,
    scale: Float
) {
    val activeFontSize = (52 * scale).sp
    val activeLineHeight = (64 * scale).sp

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (word in line.words) {
            val end = word.startMs + word.durationMs
            val fraction = when {
                currentPosMs <= word.startMs -> 0f
                currentPosMs >= end -> 1f
                else -> (currentPosMs - word.startMs).toFloat() / word.durationMs.toFloat()
            }.coerceIn(0f, 1f)

            val style = when {
                fraction <= 0f -> TextStyle(
                    color = Color(0x66FFFFFF),
                    fontSize = activeFontSize,
                    fontWeight = FontWeight.Bold,
                    lineHeight = activeLineHeight
                )
                fraction >= 1f -> TextStyle(
                    color = AccentCyan,
                    fontSize = activeFontSize,
                    fontWeight = FontWeight.Bold,
                    lineHeight = activeLineHeight
                )
                else -> {
                    val stop = fraction.coerceIn(0.001f, 0.998f)
                    TextStyle(
                        brush = Brush.horizontalGradient(
                            0f to AccentCyan,
                            stop to AccentCyan,
                            min(1f, stop + 0.001f) to Color(0x66FFFFFF),
                            1f to Color(0x66FFFFFF)
                        ),
                        fontSize = activeFontSize,
                        fontWeight = FontWeight.Bold,
                        lineHeight = activeLineHeight
                    )
                }
            }
            Text(text = word.text, style = style)
        }
    }
}

internal fun findActiveLineIndex(lines: List<LyricLine>, posMs: Long): Int {
    if (lines.isEmpty()) return 0
    var active = 0
    for (i in lines.indices) {
        if (posMs >= lines[i].startMs) {
            active = i
        } else {
            break
        }
    }
    return active
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}
