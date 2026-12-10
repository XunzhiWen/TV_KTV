package com.tvlyric.stage.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToLong

fun normalizeBtMetadata(
    rawTitle: String?,
    rawArtist: String?,
    rawAlbum: String?
): Triple<String, String, String> {
    val t = rawTitle?.trim().orEmpty()
    val a = rawArtist?.trim().orEmpty()
    val al = rawAlbum?.trim().orEmpty()

    val dashIdx = a.indexOf('-')
    if (dashIdx > 0 && dashIdx < a.length - 1) {
        // KG Bluetooth Lyrics puts current lyric line in title and "Artist-Song" in artist
        val parsedArtist = a.substring(0, dashIdx).trim()
        val parsedTitle = a.substring(dashIdx + 1).trim()
        if (parsedArtist.isNotBlank() && parsedTitle.isNotBlank()) {
            return Triple(parsedTitle, parsedArtist, al)
        }
    }
    return Triple(t, a, al)
}

fun toBtNowPlaying(
    rawTitle: String?,
    rawArtist: String?,
    rawAlbum: String?,
    stateCode: Int,
    positionMs: Long,
    lastUpdateMs: Long,
    speed: Float,
    nowElapsedMs: Long
): NowPlaying? {
    val (title, artist, album) = normalizeBtMetadata(rawTitle, rawArtist, rawAlbum)
    if (title.isBlank()) return null

    val playing = stateCode == PlaybackState.STATE_PLAYING
    val posAtSample = if (playing && lastUpdateMs > 0L) {
        val delta = max(0L, nowElapsedMs - lastUpdateMs)
        max(0L, positionMs + (delta * speed).roundToLong())
    } else {
        max(0L, positionMs)
    }

    return NowPlaying(
        packageName = "bluetooth",
        title = title,
        artist = artist,
        album = album,
        playing = playing,
        positionAtSampleMs = posAtSample,
        sampleLocalElapsedMs = nowElapsedMs
    )
}

class BluetoothSessionSource(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionManager =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val btBrowserComponent = ComponentName(
        "com.android.bluetooth",
        "com.android.bluetooth.avrcpcontroller.BluetoothMediaBrowserService"
    )
    private val listenerComponent = ComponentName(context, KtvNotificationListener::class.java)

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private val _btConnected = MutableStateFlow(false)
    val btConnected: StateFlow<Boolean> = _btConnected.asStateFlow()

    @Volatile
    private var running = false
    private var pollJob: Job? = null
    private var mediaBrowser: MediaBrowser? = null
    private var activeController: MediaController? = null
    private var lastLoggedTrackKey: String? = null
    private var sessionListenerRegistered = false

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            readControllerState()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            readControllerState()
        }

        override fun onSessionDestroyed() {
            Log.i(TAG, "BT MediaController session destroyed")
            mainHandler.post {
                detachController()
                scheduleBrowserReconnect()
            }
        }
    }

    private val activeSessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            val bt = controllers?.firstOrNull { it.packageName == "com.android.bluetooth" }
            if (bt != null) {
                attachController(bt, "NotificationListener")
            }
        }

    fun start() {
        if (running) return
        running = true
        Log.i(TAG, "Starting BluetoothSessionSource")
        mainHandler.post {
            connectMediaBrowser()
            tryAttachFromSessionManager()
        }
        pollJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive && running) {
                if (activeController == null) {
                    tryAttachFromSessionManager()
                }
                readControllerState()
                delay(500L)
            }
        }
    }

    fun stop() {
        running = false
        pollJob?.cancel()
        pollJob = null
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            detachController()
            runCatching { mediaBrowser?.disconnect() }
            mediaBrowser = null
            if (sessionListenerRegistered) {
                runCatching { sessionManager.removeOnActiveSessionsChangedListener(activeSessionsListener) }
                sessionListenerRegistered = false
            }
        }
        _btConnected.value = false
        _nowPlaying.value = null
    }

    fun sendCommand(action: String) {
        val ctrl = activeController
        if (ctrl == null) {
            Log.w(TAG, "sendCommand($action): no active BT controller")
            return
        }
        val controls = ctrl.transportControls
        when (action) {
            "play-pause" -> {
                val isPlaying = ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
                if (isPlaying) controls.pause() else controls.play()
            }
            "next" -> controls.skipToNext()
            "previous" -> controls.skipToPrevious()
        }
    }

    private fun connectMediaBrowser() {
        if (!running) return
        runCatching { mediaBrowser?.disconnect() }
        mediaBrowser = null

        try {
            val browser = MediaBrowser(
                context.applicationContext,
                btBrowserComponent,
                object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() {
                        if (!running) return
                        val currentBrowser = mediaBrowser ?: return
                        runCatching {
                            val token = currentBrowser.sessionToken
                            val ctrl = MediaController(context, token)
                            attachController(ctrl, "MediaBrowser")
                        }.onFailure {
                            Log.w(TAG, "Failed to create MediaController from browser", it)
                            scheduleBrowserReconnect()
                        }
                    }

                    override fun onConnectionSuspended() {
                        Log.w(TAG, "MediaBrowser connection suspended")
                        detachController()
                        scheduleBrowserReconnect()
                    }

                    override fun onConnectionFailed() {
                        Log.w(TAG, "MediaBrowser connection failed")
                        tryAttachFromSessionManager()
                        scheduleBrowserReconnect()
                    }
                },
                null
            )
            mediaBrowser = browser
            browser.connect()
        } catch (t: Throwable) {
            Log.w(TAG, "MediaBrowser connect threw: ${t.message}")
            tryAttachFromSessionManager()
            scheduleBrowserReconnect()
        }
    }

    private fun scheduleBrowserReconnect() {
        if (!running) return
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.postDelayed(reconnectRunnable, 3000L)
    }

    private val reconnectRunnable = Runnable {
        if (running && (mediaBrowser?.isConnected != true)) {
            connectMediaBrowser()
        }
    }

    private fun tryAttachFromSessionManager() {
        if (!running) return
        runCatching {
            if (!sessionListenerRegistered) {
                sessionManager.addOnActiveSessionsChangedListener(
                    activeSessionsListener,
                    listenerComponent,
                    mainHandler
                )
                sessionListenerRegistered = true
            }
            val list = sessionManager.getActiveSessions(listenerComponent)
            val bt = list.firstOrNull { it.packageName == "com.android.bluetooth" }
            if (bt != null) {
                attachController(bt, "SessionManager")
            }
        }.onFailure {
            Log.d(TAG, "SessionManager fallback unavailable: ${it.message}")
        }
    }

    private fun attachController(controller: MediaController, source: String) {
        if (activeController?.sessionToken == controller.sessionToken) return
        detachController()
        activeController = controller
        controller.registerCallback(controllerCallback, mainHandler)
        Log.i(TAG, "Attached BT MediaController via $source")
        readControllerState()
    }

    private fun detachController() {
        activeController?.let {
            runCatching { it.unregisterCallback(controllerCallback) }
        }
        activeController = null
    }

    private fun readControllerState() {
        val ctrl = activeController
        if (ctrl == null) {
            _btConnected.value = false
            return
        }
        val state = ctrl.playbackState
        val meta = ctrl.metadata
        val stateCode = state?.state ?: PlaybackState.STATE_NONE

        // Bluetooth AVRCP reports ERROR(7) / NONE(0) with "蓝牙音频已断开连接" when no phone is connected
        val connected = (meta != null) ||
            (stateCode != PlaybackState.STATE_NONE && stateCode != PlaybackState.STATE_ERROR)
        _btConnected.value = connected

        val rawTitle = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val rawArtist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
        val rawAlbum = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM)

        val np = toBtNowPlaying(
            rawTitle = rawTitle,
            rawArtist = rawArtist,
            rawAlbum = rawAlbum,
            stateCode = stateCode,
            positionMs = state?.position ?: 0L,
            lastUpdateMs = state?.lastPositionUpdateTime ?: 0L,
            speed = state?.playbackSpeed ?: 1.0f,
            nowElapsedMs = SystemClock.elapsedRealtime()
        )
        if (np != null) {
            val key = "${np.title}|${np.artist}"
            if (key != lastLoggedTrackKey) {
                lastLoggedTrackKey = key
                Log.i(
                    TAG,
                    "BT parsed: ${np.title} / ${np.artist} / album=${np.album} / playing=${np.playing} pos=${np.positionAtSampleMs}"
                )
            }
            _nowPlaying.value = np
        } else if (!connected) {
            _nowPlaying.value = null
        }
    }

    companion object {
        private const val TAG = "KTV-BtSession"
    }
}
