package com.tvlyric.stage.ui

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tvlyric.stage.adb.DiscoveredPairing
import com.tvlyric.stage.adb.LinkState
import com.tvlyric.stage.adb.PairingDiscovery
import com.tvlyric.stage.adb.PhoneLink
import com.tvlyric.stage.audio.AudioState
import com.tvlyric.stage.audio.ScrcpyAudio
import com.tvlyric.stage.lyrics.LyricRepository
import com.tvlyric.stage.lyrics.Lyrics
import com.tvlyric.stage.lyrics.SongInfo
import com.tvlyric.stage.media.BluetoothSessionSource
import com.tvlyric.stage.media.NowPlaying
import com.tvlyric.stage.media.SessionPoller
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class LinkMode {
    BLUETOOTH,
    ADB
}

data class ToastNotice(
    val text: String,
    val id: Long = SystemClock.elapsedRealtime()
)

class KtvViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("ktv_prefs", Context.MODE_PRIVATE)

    val phoneLink = PhoneLink(application, viewModelScope)
    val pairingDiscovery = PairingDiscovery(application)
    val scrcpyAudio = ScrcpyAudio(application, phoneLink, viewModelScope)
    val sessionPoller = SessionPoller(phoneLink, viewModelScope)
    val btSource = BluetoothSessionSource(application, viewModelScope)
    private val lyricRepo = LyricRepository(application)

    private val _mode = MutableStateFlow(loadSavedMode())
    val mode: StateFlow<LinkMode> = _mode.asStateFlow()

    val linkState: StateFlow<LinkState> = phoneLink.state
    val audioState: StateFlow<AudioState> = scrcpyAudio.state
    val btConnected: StateFlow<Boolean> = btSource.btConnected
    val discoveredPairing: StateFlow<DiscoveredPairing?> = pairingDiscovery.discovered

    val nowPlaying: StateFlow<NowPlaying?> = combine(
        _mode,
        btSource.nowPlaying,
        sessionPoller.nowPlaying
    ) { m, btNp, adbNp ->
        if (m == LinkMode.BLUETOOTH) btNp else adbNp
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _songInfo = MutableStateFlow<SongInfo?>(null)
    val songInfo: StateFlow<SongInfo?> = _songInfo.asStateFlow()

    private val _lyrics = MutableStateFlow(Lyrics.EMPTY)
    val lyrics: StateFlow<Lyrics> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _lyricOffsetMs = MutableStateFlow(loadOffsetFor(_mode.value))
    val lyricOffsetMs: StateFlow<Long> = _lyricOffsetMs.asStateFlow()

    private val _lyricScale = MutableStateFlow(prefs.getFloat(KEY_LYRIC_SCALE, DEFAULT_LYRIC_SCALE))
    val lyricScale: StateFlow<Float> = _lyricScale.asStateFlow()

    private val _audioForwardEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUDIO_ENABLED, true))
    val audioForwardEnabled: StateFlow<Boolean> = _audioForwardEnabled.asStateFlow()

    private val _forcePairingScreen = MutableStateFlow(false)
    val forcePairingScreen: StateFlow<Boolean> = _forcePairingScreen.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _pairingBusy = MutableStateFlow(false)
    val pairingBusy: StateFlow<Boolean> = _pairingBusy.asStateFlow()

    private val _pairingError = MutableStateFlow<String?>(null)
    val pairingError: StateFlow<String?> = _pairingError.asStateFlow()

    private val _toast = MutableStateFlow<ToastNotice?>(null)
    val toast: StateFlow<ToastNotice?> = _toast.asStateFlow()

    private var lastTrackKey: String? = null
    private var fetchJob: Job? = null
    private var toastJob: Job? = null

    init {
        scrcpyAudio.setEnabled(_audioForwardEnabled.value)
        startActiveMode()

        viewModelScope.launch {
            linkState.collectLatest { state ->
                if (_mode.value != LinkMode.ADB) return@collectLatest
                when (state) {
                    is LinkState.Connected -> {
                        _forcePairingScreen.value = false
                        pairingDiscovery.stop()
                        sessionPoller.start()
                        if (_audioForwardEnabled.value) {
                            scrcpyAudio.start()
                        }
                    }
                    is LinkState.NeedsPairing -> {
                        pairingDiscovery.start()
                    }
                    else -> Unit
                }
            }
        }

        viewModelScope.launch {
            nowPlaying.collectLatest { np ->
                if (np == null) return@collectLatest
                val trackKey = "${np.title.trim()}|${np.artist.trim()}"
                if (trackKey == lastTrackKey) return@collectLatest
                lastTrackKey = trackKey

                fetchJob?.cancel()
                fetchJob = viewModelScope.launch {
                    _lyricsLoading.value = true
                    _lyrics.value = Lyrics.EMPTY
                    _songInfo.value = SongInfo(
                        title = np.title,
                        artist = np.artist,
                        albumName = np.album,
                        coverUrl = null,
                        hash = null,
                        durationMs = 0L
                    )
                    Log.i(TAG, "Fetching metadata & lyrics for: $trackKey")
                    val bundle = runCatching {
                        lyricRepo.fetchSongAndLyrics(np.title, np.artist, np.album)
                    }.getOrNull()
                    if (bundle != null) {
                        _songInfo.value = bundle.info
                        _lyrics.value = bundle.lyrics
                        Log.i(
                            TAG,
                            "Loaded lyrics lines=${bundle.lyrics.lines.size} (${bundle.lyrics.source}), cover=${bundle.info.coverUrl != null}"
                        )
                    }
                    _lyricsLoading.value = false
                }
            }
        }
    }

    fun setMode(newMode: LinkMode, showNotice: Boolean = true) {
        if (_mode.value == newMode) return
        Log.i(TAG, "Switching mode: ${_mode.value} -> $newMode")
        stopAllModes()

        _mode.value = newMode
        prefs.edit().putString(KEY_LINK_MODE, newMode.name).apply()
        _lyricOffsetMs.value = loadOffsetFor(newMode)
        _forcePairingScreen.value = false
        lastTrackKey = null
        fetchJob?.cancel()
        _songInfo.value = null
        _lyrics.value = Lyrics.EMPTY

        startActiveMode()
        if (showNotice) {
            showToast(
                if (newMode == LinkMode.BLUETOOTH) "已切到蓝牙模式（推荐）" else "已切到无线调试模式"
            )
        }
    }

    fun toggleMode() {
        val next = if (_mode.value == LinkMode.BLUETOOTH) LinkMode.ADB else LinkMode.BLUETOOTH
        setMode(next)
    }

    private fun startActiveMode() {
        if (_mode.value == LinkMode.BLUETOOTH) {
            btSource.start()
        } else {
            phoneLink.startAutoConnect()
            if (linkState.value is LinkState.Connected) {
                sessionPoller.start()
                if (_audioForwardEnabled.value) {
                    scrcpyAudio.start()
                }
            } else if (linkState.value is LinkState.NeedsPairing || _forcePairingScreen.value) {
                pairingDiscovery.start()
            }
        }
    }

    private fun stopAllModes() {
        btSource.stop()
        scrcpyAudio.stop()
        sessionPoller.stop()
        pairingDiscovery.stop()
        phoneLink.stopAutoConnect()
    }

    fun onForeground() {
        if (_mode.value == LinkMode.BLUETOOTH) {
            btSource.start()
        } else {
            phoneLink.startAutoConnect()
            phoneLink.startConnectDiscovery()
            if (linkState.value is LinkState.Connected) {
                sessionPoller.start()
                if (_audioForwardEnabled.value) {
                    scrcpyAudio.start()
                }
            } else if (linkState.value is LinkState.NeedsPairing || _forcePairingScreen.value) {
                pairingDiscovery.start()
            }
            phoneLink.triggerReconnect()
        }
    }

    fun onBackground() {
        if (_mode.value == LinkMode.BLUETOOTH) {
            btSource.stop()
        } else {
            scrcpyAudio.stop()
            sessionPoller.stop()
            pairingDiscovery.stop()
            phoneLink.stopConnectDiscovery()
        }
    }

    fun openPairingScreen() {
        _showSettings.value = false
        _pairingError.value = null
        _forcePairingScreen.value = true
        pairingDiscovery.start()
    }

    fun closePairingScreen() {
        _forcePairingScreen.value = false
        if (linkState.value !is LinkState.NeedsPairing) {
            pairingDiscovery.stop()
        }
    }

    fun submitPairing(host: String, port: Int, code: String) {
        if (_pairingBusy.value) return
        viewModelScope.launch {
            _pairingBusy.value = true
            _pairingError.value = null
            val res = phoneLink.pairAndConnect(host, port, code)
            _pairingBusy.value = false
            res.onSuccess {
                _forcePairingScreen.value = false
                pairingDiscovery.stop()
                showToast("配对成功，正在连接手机")
            }.onFailure { e ->
                _pairingError.value = e.message ?: "配对失败，请重试"
            }
        }
    }

    fun connectManual(host: String, port: Int) {
        _showSettings.value = false
        _forcePairingScreen.value = false
        phoneLink.setManualEndpoint(host, port)
        showToast("正在连接 $host:$port")
    }

    fun toggleAudioForward() {
        val next = !_audioForwardEnabled.value
        _audioForwardEnabled.value = next
        prefs.edit().putBoolean(KEY_AUDIO_ENABLED, next).apply()
        scrcpyAudio.setEnabled(next)
        showToast(if (next) "已开启手机音频转发" else "已关闭音频转发（声音回到手机）")
    }

    fun adjustOffset(deltaMs: Long) {
        val next = (_lyricOffsetMs.value + deltaMs).coerceIn(-5000L, 5000L)
        _lyricOffsetMs.value = next
        saveOffsetFor(_mode.value, next)
        val sec = String.format("%+.1fs", next / 1000f)
        val hint = when {
            next > 0 -> "歌词延后 $sec"
            next < 0 -> "歌词提前 $sec"
            else -> "歌词无偏移 (0.0s)"
        }
        showToast(hint)
    }

    fun resetOffset() {
        _lyricOffsetMs.value = DEFAULT_OFFSET_MS
        saveOffsetFor(_mode.value, DEFAULT_OFFSET_MS)
        showToast("歌词偏移已重置为 +0.2s")
    }

    fun adjustLyricScale(step: Int) {
        val currentIdx = nearestScaleIndex(_lyricScale.value)
        val nextIdx = (currentIdx + step).coerceIn(0, LYRIC_SCALES.lastIndex)
        val nextScale = LYRIC_SCALES[nextIdx]
        _lyricScale.value = nextScale
        prefs.edit().putFloat(KEY_LYRIC_SCALE, nextScale).apply()
        val label = LYRIC_SCALE_LABELS[nextIdx]
        showToast("歌词字号：$label（${String.format("%.1f×", nextScale)}）")
    }

    fun resetLyricScale() {
        _lyricScale.value = DEFAULT_LYRIC_SCALE
        prefs.edit().putFloat(KEY_LYRIC_SCALE, DEFAULT_LYRIC_SCALE).apply()
        showToast("歌词字号：标准（1.0×）")
    }

    fun sendMediaCommand(action: String) {
        if (_mode.value == LinkMode.BLUETOOTH) {
            btSource.sendCommand(action)
        } else {
            viewModelScope.launch {
                phoneLink.dispatchMediaCommand(action)
            }
        }
        val label = when (action) {
            "play-pause" -> "播放 / 暂停"
            "next" -> "下一首"
            "previous" -> "上一首"
            else -> action
        }
        showToast(label)
    }

    fun toggleSettings(open: Boolean? = null) {
        _showSettings.value = open ?: !_showSettings.value
    }

    fun showNotice(text: String) = showToast(text)

    private fun showToast(text: String) {
        _toast.value = ToastNotice(text)
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(2200L)
            _toast.value = null
        }
    }

    private fun loadSavedMode(): LinkMode {
        val raw = prefs.getString(KEY_LINK_MODE, LinkMode.BLUETOOTH.name)
        return runCatching { LinkMode.valueOf(raw ?: LinkMode.BLUETOOTH.name) }
            .getOrDefault(LinkMode.BLUETOOTH)
    }

    private fun loadOffsetFor(mode: LinkMode): Long {
        val key = if (mode == LinkMode.BLUETOOTH) KEY_LYRIC_OFFSET_BT else KEY_LYRIC_OFFSET_ADB
        return prefs.getLong(key, DEFAULT_OFFSET_MS)
    }

    private fun saveOffsetFor(mode: LinkMode, value: Long) {
        val key = if (mode == LinkMode.BLUETOOTH) KEY_LYRIC_OFFSET_BT else KEY_LYRIC_OFFSET_ADB
        prefs.edit().putLong(key, value).apply()
    }

    override fun onCleared() {
        super.onCleared()
        stopAllModes()
    }

    companion object {
        private const val TAG = "KTV-VM"
        private const val KEY_LINK_MODE = "link_mode"
        private const val KEY_LYRIC_OFFSET_ADB = "lyric_offset_ms"
        private const val KEY_LYRIC_OFFSET_BT = "lyric_offset_bt_ms"
        private const val KEY_LYRIC_SCALE = "lyric_scale"
        private const val KEY_AUDIO_ENABLED = "audio_forward_enabled"
        const val DEFAULT_OFFSET_MS = 200L
        const val DEFAULT_LYRIC_SCALE = 1.0f
        val LYRIC_SCALES = listOf(0.8f, 1.0f, 1.2f, 1.4f, 1.6f, 1.8f)
        val LYRIC_SCALE_LABELS = listOf("小", "标准", "大", "较大", "特大", "超大")

        fun nearestScaleIndex(scale: Float): Int {
            return LYRIC_SCALES.indices.minByOrNull { abs(LYRIC_SCALES[it] - scale) } ?: 1
        }

        fun scaleLabel(scale: Float): String {
            val idx = nearestScaleIndex(scale)
            return "${LYRIC_SCALE_LABELS[idx]} (${String.format("%.1f×", LYRIC_SCALES[idx])})"
        }
    }
}
