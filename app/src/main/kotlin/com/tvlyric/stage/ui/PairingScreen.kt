package com.tvlyric.stage.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvlyric.stage.adb.DiscoveredPairing

@Composable
fun PairingScreen(
    discovered: DiscoveredPairing?,
    busy: Boolean,
    errorText: String?,
    canCancel: Boolean,
    onPair: (host: String, port: Int, code: String) -> Unit,
    onConnectManual: (host: String, port: Int) -> Unit,
    onCancel: () -> Unit
) {
    var host by remember { mutableStateOf(discovered?.host ?: "192.168.1.") }
    var portStr by remember { mutableStateOf(discovered?.port?.toString() ?: "") }
    var code by remember { mutableStateOf("") }
    var manualConnMode by remember { mutableStateOf(false) }

    val firstDigitFocus = remember { FocusRequester() }

    LaunchedEffect(discovered) {
        if (discovered != null && !manualConnMode) {
            host = discovered.host
            portStr = discovered.port.toString()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { firstDigitFocus.requestFocus() }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F1A))
            .padding(horizontal = 36.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left guide
        Column(
            modifier = Modifier
                .weight(0.47f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "连接手机音乐",
                color = Color(0xFF3BF5D6),
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "首次使用需要配对一次手机，之后只要手机开启「无线调试」，电视会自动连接。",
                color = Color(0xCCFFFFFF),
                fontSize = 16.sp,
                lineHeight = 23.sp
            )
            Spacer(modifier = Modifier.height(18.dp))

            val steps = listOf(
                "1. 手机和电视连同一个 Wi-Fi，手机进「设置 → 开发者选项 → 无线调试」并打开开关。",
                "2. 点「使用配对码配对设备」（保持弹窗不关闭，关闭后配对码会失效）。",
                "3. 右侧会自动识别配对端口；若未出现，可手动填写弹窗里的 IP 和端口。",
                "4. 用遥控器在右侧数字键盘输入 6 位配对码，点「开始配对」。"
            )
            steps.forEach { step ->
                Text(
                    text = step,
                    color = Color(0xFFE2E8F0),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (discovered != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF132A2E))
                        .border(1.dp, Color(0xFF3BF5D6), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "已发现配对设备：${discovered.host}:${discovered.port}",
                        color = Color(0xFF3BF5D6),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Text(
                    text = "正在局域网搜寻配对服务（_adb-tls-pairing）...",
                    color = Color(0xFFFBBF24),
                    fontSize = 15.sp
                )
            }

            if (!errorText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = errorText,
                    color = Color(0xFFF87171),
                    fontSize = 15.sp
                )
            }
        }

        // Right keypad & inputs
        Column(
            modifier = Modifier
                .weight(0.53f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF131A2B))
                .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("手机 IP") },
                    singleLine = true,
                    colors = textFieldColors(),
                    modifier = Modifier.weight(1.3f)
                )
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { portStr = it.filter(Char::isDigit) },
                    label = { Text(if (manualConnMode) "连接端口" else "配对端口") },
                    singleLine = true,
                    colors = textFieldColors(),
                    modifier = Modifier.weight(0.9f)
                )
            }

            if (!manualConnMode) {
                // 6-digit display
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0A0F1C))
                        .border(1.dp, Color(0x443BF5D6), RoundedCornerShape(12.dp))
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val formatted = code.padEnd(6, '·').chunked(1).joinToString("   ")
                    Text(
                        text = formatted,
                        color = if (code.length == 6) Color(0xFF3BF5D6) else Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 3x4 keypad for TV remote
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("清空", "0", "退格")
                )
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    rows.forEachIndexed { rIdx, keys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            keys.forEachIndexed { cIdx, label ->
                                val mod = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .let {
                                        if (rIdx == 0 && cIdx == 0) it.focusRequester(firstDigitFocus) else it
                                    }
                                TvFocusButton(
                                    text = label,
                                    modifier = mod,
                                    onClick = {
                                        when (label) {
                                            "清空" -> code = ""
                                            "退格" -> if (code.isNotEmpty()) code = code.dropLast(1)
                                            else -> if (code.length < 6) code += label
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val port = portStr.toIntOrNull() ?: 0
                if (!manualConnMode) {
                    TvPrimaryButton(
                        text = if (busy) "配对中..." else "开始配对",
                        enabled = !busy && host.isNotBlank() && port > 0 && code.length == 6,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        onClick = { onPair(host, port, code) }
                    )
                } else {
                    TvPrimaryButton(
                        text = "直接连接",
                        enabled = host.isNotBlank() && port > 0,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        onClick = { onConnectManual(host, port) }
                    )
                }

                TvFocusButton(
                    text = if (manualConnMode) "回配对模式" else "直连端口",
                    modifier = Modifier
                        .weight(0.75f)
                        .height(44.dp),
                    onClick = { manualConnMode = !manualConnMode }
                )

                if (canCancel) {
                    TvFocusButton(
                        text = "返回",
                        modifier = Modifier
                            .weight(0.55f)
                            .height(44.dp),
                        onClick = onCancel
                    )
                }
            }
        }
    }
}

@Composable
internal fun TvFocusButton(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = Color.White,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) Color(0xFF3BF5D6) else Color(0x33FFFFFF)
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (focused) Color(0xFF263859) else Color(0xFF1B243A),
            contentColor = textColor
        )
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun TvPrimaryButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Button(
        enabled = enabled,
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
        border = if (focused) BorderStroke(2.5.dp, Color.White) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) Color(0xFF5CFCE2) else Color(0xFF25D3B8),
            contentColor = Color(0xFF061318),
            disabledContainerColor = Color(0xFF1D4947),
            disabledContentColor = Color(0x88FFFFFF)
        )
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = Color(0xFF3BF5D6),
    unfocusedBorderColor = Color(0x44FFFFFF),
    focusedLabelColor = Color(0xFF3BF5D6),
    unfocusedLabelColor = Color(0x99FFFFFF)
)
