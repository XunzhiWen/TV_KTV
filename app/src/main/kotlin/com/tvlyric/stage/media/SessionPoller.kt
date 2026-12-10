package com.tvlyric.stage.media

import android.os.SystemClock
import android.util.Log
import com.tvlyric.stage.adb.LinkState
import com.tvlyric.stage.adb.PhoneLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SessionPoller(
    private val phoneLink: PhoneLink,
    private val scope: CoroutineScope
) {
    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private var pollJob: Job? = null
    private var consecutiveFailures = 0
    private var lastNullLogAt = 0L
    private var lastLoggedTrackKey: String? = null

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                if (phoneLink.state.value !is LinkState.Connected) {
                    consecutiveFailures = 0
                    delay(500L)
                    continue
                }
                try {
                    val out = phoneLink.shell(
                        "dumpsys media_session; echo __UPTIME__; cat /proc/uptime",
                        timeoutMs = 6_000L
                    )
                    consecutiveFailures = 0
                    val sampleTime = SystemClock.elapsedRealtime()
                    val parsed = parseMediaSession(out, sampleTime)
                    if (parsed != null) {
                        val key = "${parsed.title}|${parsed.artist}"
                        if (key != lastLoggedTrackKey) {
                            lastLoggedTrackKey = key
                            Log.i(
                                TAG,
                                "parsed: ${parsed.title} / ${parsed.artist} / playing=${parsed.playing} pos=${parsed.positionAtSampleMs}"
                            )
                        }
                        _nowPlaying.value = parsed
                    } else if (sampleTime - lastNullLogAt >= 10_000L) {
                        lastNullLogAt = sampleTime
                        Log.i(
                            TAG,
                            "dumpsys len=${out.length} parsed=null head=${out.take(400).replace('\n', ' ')}"
                        )
                    }
                } catch (t: Throwable) {
                    consecutiveFailures++
                    Log.w(TAG, "Poll failed ($consecutiveFailures): ${t.message}")
                    if (consecutiveFailures >= 8) {
                        phoneLink.onConnectionLost(t.message ?: "ADB 轮询超时")
                    }
                }
                delay(500L)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    companion object {
        private const val TAG = "KTV-Poller"
    }
}
