package com.tvlyric.stage

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tvlyric.stage.adb.LinkState
import com.tvlyric.stage.ui.KtvViewModel
import com.tvlyric.stage.ui.LinkMode
import com.tvlyric.stage.ui.PairingScreen
import com.tvlyric.stage.ui.PlayerScreen
import com.tvlyric.stage.ui.SettingsOverlay

class MainActivity : ComponentActivity() {
    private val vm: KtvViewModel by viewModels()

    private val btPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            launchBtDiscoverable()
        } else {
            vm.showNotice("需要蓝牙权限才能开启可被发现")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveFullscreen()
        handleModeIntent(intent)

        setContent {
            val linkMode by vm.mode.collectAsState()
            val btConnected by vm.btConnected.collectAsState()
            val linkState by vm.linkState.collectAsState()
            val audioState by vm.audioState.collectAsState()
            val nowPlaying by vm.nowPlaying.collectAsState()
            val songInfo by vm.songInfo.collectAsState()
            val lyrics by vm.lyrics.collectAsState()
            val lyricsLoading by vm.lyricsLoading.collectAsState()
            val lyricOffsetMs by vm.lyricOffsetMs.collectAsState()
            val lyricScale by vm.lyricScale.collectAsState()
            val audioEnabled by vm.audioForwardEnabled.collectAsState()
            val forcePairing by vm.forcePairingScreen.collectAsState()
            val showSettings by vm.showSettings.collectAsState()
            val discovered by vm.discoveredPairing.collectAsState()
            val pairingBusy by vm.pairingBusy.collectAsState()
            val pairingError by vm.pairingError.collectAsState()
            val toast by vm.toast.collectAsState()

            val showPairing = linkMode == LinkMode.ADB &&
                (forcePairing || linkState is LinkState.NeedsPairing)

            Box(modifier = Modifier.fillMaxSize()) {
                if (showPairing) {
                    PairingScreen(
                        discovered = discovered,
                        busy = pairingBusy,
                        errorText = pairingError,
                        canCancel = linkState !is LinkState.NeedsPairing,
                        onPair = { host, port, code -> vm.submitPairing(host, port, code) },
                        onConnectManual = { host, port -> vm.connectManual(host, port) },
                        onCancel = { vm.closePairingScreen() }
                    )
                } else {
                    PlayerScreen(
                        linkMode = linkMode,
                        btConnected = btConnected,
                        linkState = linkState,
                        audioState = audioState,
                        nowPlaying = nowPlaying,
                        songInfo = songInfo,
                        lyrics = lyrics,
                        lyricsLoading = lyricsLoading,
                        lyricOffsetMs = lyricOffsetMs,
                        lyricScale = lyricScale,
                        toast = toast,
                        onOpenSettings = { vm.toggleSettings(true) }
                    )
                }

                if (showSettings) {
                    SettingsOverlay(
                        linkMode = linkMode,
                        audioForwardEnabled = audioEnabled,
                        lyricOffsetMs = lyricOffsetMs,
                        lyricScale = lyricScale,
                        onToggleMode = { vm.toggleMode() },
                        onRequestBtDiscoverable = { requestBtDiscoverable() },
                        onOpenNotificationSettings = { openNotificationListenerSettings() },
                        onToggleAudio = { vm.toggleAudioForward() },
                        onAdjustOffset = { delta -> vm.adjustOffset(delta) },
                        onResetOffset = { vm.resetOffset() },
                        onAdjustScale = { step -> vm.adjustLyricScale(step) },
                        onResetScale = { vm.resetLyricScale() },
                        onReconnect = {
                            vm.toggleSettings(false)
                            vm.phoneLink.triggerReconnect()
                        },
                        onOpenPairing = { vm.openPairingScreen() },
                        onManualConnect = { h, p -> vm.connectManual(h, p) },
                        onClose = { vm.toggleSettings(false) },
                        onExitApp = { finish() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleModeIntent(intent)
    }

    private fun handleModeIntent(intent: Intent?) {
        if (intent?.getStringExtra(BluetoothHandoffActivity.EXTRA_MODE) ==
            BluetoothHandoffActivity.MODE_BLUETOOTH
        ) {
            vm.setMode(LinkMode.BLUETOOTH, showNotice = false)
        }
    }

    private fun requestBtDiscoverable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val needed = arrayOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
            val missing = needed.any {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing) {
                btPermLauncher.launch(needed)
                return
            }
        }
        launchBtDiscoverable()
    }

    private fun launchBtDiscoverable() {
        runCatching {
            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
            }
            startActivity(intent)
            vm.showNotice("电视蓝牙已开放被发现 5 分钟")
        }.onFailure {
            vm.showNotice("无法启动蓝牙发现：${it.message}")
        }
    }

    private fun openNotificationListenerSettings() {
        runCatching {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }.onFailure {
            vm.showNotice("此电视隐藏了通知权限页，请参考 README 执行一行 ADB 授权")
        }
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        vm.onBackground()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val showPairing = vm.mode.value == LinkMode.ADB &&
            (vm.forcePairingScreen.value || vm.linkState.value is LinkState.NeedsPairing)
        val showSettings = vm.showSettings.value

        if (keyCode == KeyEvent.KEYCODE_MENU) {
            vm.toggleSettings()
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return when {
                showSettings -> {
                    vm.toggleSettings(false)
                    true
                }
                vm.forcePairingScreen.value -> {
                    vm.closePairingScreen()
                    true
                }
                !showPairing -> {
                    vm.toggleSettings(true)
                    true
                }
                else -> super.onKeyDown(keyCode, event)
            }
        }

        // Let PairingScreen and SettingsOverlay handle normal D-pad navigation
        if (showPairing || showSettings) {
            return super.onKeyDown(keyCode, event)
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                vm.sendMediaCommand("play-pause")
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                vm.sendMediaCommand("previous")
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                vm.sendMediaCommand("next")
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                vm.adjustOffset(-100L)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                vm.adjustOffset(100L)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_PAGE_UP -> {
                vm.adjustLyricScale(1)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                vm.adjustLyricScale(-1)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
