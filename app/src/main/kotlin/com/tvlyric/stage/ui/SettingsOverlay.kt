package com.tvlyric.stage.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsOverlay(
    linkMode: LinkMode,
    audioForwardEnabled: Boolean,
    lyricOffsetMs: Long,
    lyricScale: Float,
    onToggleMode: () -> Unit,
    onRequestBtDiscoverable: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onToggleAudio: () -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onAdjustScale: (Int) -> Unit,
    onResetScale: () -> Unit,
    onReconnect: () -> Unit,
    onOpenPairing: () -> Unit,
    onManualConnect: (String, Int) -> Unit,
    onClose: () -> Unit,
    onExitApp: () -> Unit
) {
    var manualHost by remember { mutableStateOf("192.168.1.") }
    var manualPort by remember { mutableStateOf("") }
    var showManualInput by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBA05070D)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(580.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF141C2E))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "KTV 歌词屏设置",
                color = Color(0xFF3BF5D6),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "遥控器快捷键：OK 暂停/继续 · 左/右 切歌 · 上/下 歌词提前/延后 · 频道+/− 调字号",
                color = Color(0x99FFFFFF),
                fontSize = 14.sp
            )

            Spacer(modifier = Modifier.height(2.dp))

            TvFocusButton(
                text = if (linkMode == LinkMode.BLUETOOTH) {
                    "连接方式：蓝牙（推荐，免无线调试）"
                } else {
                    "连接方式：无线调试（备用）"
                },
                textColor = Color(0xFF3BF5D6),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .focusRequester(firstFocus),
                onClick = onToggleMode
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvFocusButton(
                    text = "歌词 -0.1s",
                    modifier = Modifier.weight(1f).height(44.dp),
                    onClick = { onAdjustOffset(-100L) }
                )
                TvFocusButton(
                    text = "偏移 ${String.format("%+.1fs", lyricOffsetMs / 1000f)} (重置)",
                    textColor = Color(0xFF3BF5D6),
                    modifier = Modifier.weight(1.3f).height(44.dp),
                    onClick = onResetOffset
                )
                TvFocusButton(
                    text = "歌词 +0.1s",
                    modifier = Modifier.weight(1f).height(44.dp),
                    onClick = { onAdjustOffset(100L) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvFocusButton(
                    text = "字号 −",
                    modifier = Modifier.weight(1f).height(44.dp),
                    onClick = { onAdjustScale(-1) }
                )
                TvFocusButton(
                    text = KtvViewModel.scaleLabel(lyricScale),
                    textColor = Color(0xFF3BF5D6),
                    modifier = Modifier.weight(1.3f).height(44.dp),
                    onClick = onResetScale
                )
                TvFocusButton(
                    text = "字号 +",
                    modifier = Modifier.weight(1f).height(44.dp),
                    onClick = { onAdjustScale(1) }
                )
            }

            if (linkMode == LinkMode.BLUETOOTH) {
                TvFocusButton(
                    text = "让电视可被发现（配对新手机）",
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    onClick = onRequestBtDiscoverable
                )
                TvFocusButton(
                    text = "通知读取权限设置（读不到歌名时点这里）",
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    onClick = onOpenNotificationSettings
                )
            } else {
                TvFocusButton(
                    text = if (audioForwardEnabled) "音频转发：已开启（电视出声，手机静音）" else "音频转发：已关闭（手机自行出声）",
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    onClick = onToggleAudio
                )
                TvFocusButton(
                    text = "重新连接手机",
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    onClick = onReconnect
                )
                TvFocusButton(
                    text = "重新配对手机（输入 6 位配对码）",
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    onClick = onOpenPairing
                )
                TvFocusButton(
                    text = if (showManualInput) "收起手动连接 IP:端口" else "手动输入手机连接 IP:端口",
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    onClick = { showManualInput = !showManualInput }
                )

                if (showManualInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualHost,
                            onValueChange = { manualHost = it },
                            label = { Text("IP") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = { manualPort = it.filter(Char::isDigit) },
                            label = { Text("端口") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(0.9f)
                        )
                        TvPrimaryButton(
                            text = "连接",
                            enabled = manualHost.isNotBlank() && (manualPort.toIntOrNull() ?: 0) > 0,
                            modifier = Modifier.height(48.dp),
                            onClick = { onManualConnect(manualHost, manualPort.toInt()) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvPrimaryButton(
                    text = "返回歌词屏",
                    enabled = true,
                    modifier = Modifier.weight(1f).height(44.dp),
                    onClick = onClose
                )
                TvFocusButton(
                    text = "退出应用",
                    textColor = Color(0xFFF87171),
                    modifier = Modifier.weight(0.7f).height(44.dp),
                    onClick = onExitApp
                )
            }
        }
    }
}
