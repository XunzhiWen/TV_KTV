package com.tvlyric.stage.adb

import android.content.Context
import android.util.Log
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface LinkState {
    data object Disconnected : LinkState
    data object Searching : LinkState
    data object NeedsPairing : LinkState
    data class Connected(val host: String, val port: Int?) : LinkState
    data class Error(val message: String) : LinkState
}

class PhoneLink(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val prefs = context.getSharedPreferences("ktv_prefs", Context.MODE_PRIVATE)
    private val connectMutex = Mutex()
    private val connectDiscovery = AdbServiceDiscovery(context, "_adb-tls-connect._tcp")
    private val openExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ktv-adb-open").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow<LinkState>(LinkState.Disconnected)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private var loopJob: Job? = null

    @Volatile
    private var manualTarget: Pair<String, Int>? = null

    fun startAutoConnect() {
        connectDiscovery.start()
        if (loopJob?.isActive == true) return
        loopJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val mgr = runCatching { AdbManager.getInstance(context) }.getOrNull()
                if (mgr != null && mgr.isConnected) {
                    if (_state.value !is LinkState.Connected) {
                        val h = mgr.hostAddress.ifBlank { loadLastHost().orEmpty() }
                        _state.value = LinkState.Connected(h, null)
                    }
                    delay(2000L)
                    continue
                }

                tryConnectOnce()
                delay(5000L)
            }
        }
    }

    fun stopAutoConnect() {
        loopJob?.cancel()
        loopJob = null
        connectDiscovery.stop()
        disconnectQuietly()
    }

    fun startConnectDiscovery() {
        connectDiscovery.start()
    }

    fun stopConnectDiscovery() {
        connectDiscovery.stop()
    }

    fun triggerReconnect() {
        connectDiscovery.start()
        scope.launch(Dispatchers.IO) {
            tryConnectOnce()
        }
    }

    fun setManualEndpoint(host: String, port: Int) {
        val cleanHost = host.trim()
        manualTarget = cleanHost to port
        prefs.edit().putString(KEY_LAST_HOST, cleanHost).putInt(KEY_LAST_PORT, port).apply()
        scope.launch(Dispatchers.IO) {
            disconnectQuietly()
            tryConnectOnce()
        }
    }

    fun disconnectQuietly() {
        runCatching { AdbManager.getInstance(context).disconnect() }
        _state.value = LinkState.Disconnected
    }

    suspend fun pairAndConnect(host: String, port: Int, code: String): Result<Unit> {
        val cleanHost = host.trim()
        val pairResult = withContext(Dispatchers.IO) {
            connectMutex.withLock {
                try {
                    Log.i(TAG, "Pairing with $cleanHost:$port")
                    val mgr = AdbManager.getInstance(context)
                    val ok = withTimeout(15_000L) {
                        mgr.pair(cleanHost, port, code.trim())
                    }
                    if (!ok) {
                        return@withContext Result.failure<Unit>(
                            IllegalStateException("配对未成功，请确认配对码未过期")
                        )
                    }
                    prefs.edit()
                        .putString(KEY_PAIRED_ONCE, "1")
                        .putString(KEY_LAST_HOST, cleanHost)
                        .apply()
                    Log.i(TAG, "Pairing succeeded for $cleanHost")
                    Result.success(Unit)
                } catch (t: Throwable) {
                    Log.e(TAG, "Pairing failed", t)
                    Result.failure(t)
                }
            }
        }
        if (pairResult.isFailure) return pairResult

        connectDiscovery.start()
        for (attempt in 1..10) {
            tryConnectOnce()
            if (_state.value is LinkState.Connected) {
                break
            }
            delay(1000L)
        }
        return Result.success(Unit)
    }

    private suspend fun tryConnectOnce() = withContext(Dispatchers.IO) {
        connectMutex.withLock {
            val mgr = runCatching { AdbManager.getInstance(context) }.getOrElse { e ->
                _state.value = LinkState.Error("ADB 初始化失败: ${e.message}")
                return@withLock
            }
            if (mgr.isConnected) {
                val h = mgr.hostAddress.ifBlank { loadLastHost().orEmpty() }
                _state.value = LinkState.Connected(h, null)
                return@withLock
            }

            if (_state.value !is LinkState.NeedsPairing) {
                _state.value = LinkState.Searching
            }

            val savedHost = loadLastHost()
            val discovered = connectDiscovery.endpoints.value
            val sortedDiscovered = if (!savedHost.isNullOrBlank()) {
                discovered.sortedByDescending { it.host == savedHost }
            } else {
                discovered
            }

            val candidates = LinkedHashSet<Pair<String, Int>>()
            for (ep in sortedDiscovered) {
                candidates += ep.host to ep.port
            }
            manualTarget?.let { candidates += it }
            loadLastEndpoint()?.let { candidates += it }

            val pairedOnce = prefs.contains(KEY_PAIRED_ONCE)

            for ((host, port) in candidates) {
                try {
                    runCatching { mgr.disconnect() }
                    Log.i(TAG, "Trying connect to $host:$port")
                    val ok = mgr.connect(host, port)
                    if (ok && mgr.isConnected) {
                        Log.i(TAG, "Direct connect succeeded: $host:$port")
                        saveLastHost(host, port)
                        _state.value = LinkState.Connected(host, port)
                        return@withLock
                    }
                } catch (e: AdbPairingRequiredException) {
                    if (!pairedOnce) {
                        Log.w(TAG, "ADB pairing required ($host:$port)", e)
                        _state.value = LinkState.NeedsPairing
                        return@withLock
                    } else {
                        Log.w(TAG, "key 未被该设备信任: $host:$port (${e.message})")
                    }
                } catch (t: Throwable) {
                    Log.d(TAG, "Connect $host:$port failed: ${t.message}")
                }
            }

            _state.value = if (!pairedOnce) {
                LinkState.NeedsPairing
            } else if (discovered.isEmpty()) {
                LinkState.Error("未找到手机（请确认手机「无线调试」已开启且与电视在同一 Wi-Fi；也可在设置里手动输入手机无线调试页面的 IP:端口）")
            } else {
                LinkState.Error("未连上手机（请在设置里手动输入手机无线调试页面的 IP:端口，或点「重新配对」）")
            }
        }
    }

    fun open(destination: String, timeoutMs: Long = 5_000L): AdbStream {
        val mgr = AdbManager.getInstance(context)
        if (!mgr.isConnected) {
            throw IOException("ADB not connected")
        }
        val future = openExecutor.submit(Callable { mgr.openStream(destination) })
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            Log.e(TAG, "openStream timeout: $destination")
            onConnectionLost("打开 ADB 通道超时")
            throw IOException("openStream timeout: $destination", e)
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            if (cause is IOException) throw cause
            throw IOException("openStream failed: ${cause.message}", cause)
        }
    }

    suspend fun shell(cmd: String, timeoutMs: Long = 6_000L): String =
        withContext(Dispatchers.IO) {
            val stream = open("shell:$cmd")
            val timedOut = AtomicBoolean(false)
            val watchdog = scope.launch(Dispatchers.IO) {
                delay(timeoutMs)
                timedOut.set(true)
                runCatching { stream.close() }
            }
            try {
                val mgr = AdbManager.getInstance(context)
                stream.openInputStream().use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    while (true) {
                        val n = try {
                            input.read(buf)
                        } catch (e: IOException) {
                            // libadb-android AdbStream.read() throws IOException("Stream closed.")
                            // when A_CLSE arrives after mReadQueue is drained; treat as EOF if still connected.
                            if (!timedOut.get() &&
                                mgr.isConnected &&
                                e.message?.contains("Stream closed", ignoreCase = true) == true
                            ) {
                                -1
                            } else {
                                throw e
                            }
                        }
                        if (n < 0) break
                        if (n == 0) continue
                        out.write(buf, 0, n)
                    }
                    if (timedOut.get()) {
                        throw IOException("shell 超时: $cmd")
                    }
                    out.toString(StandardCharsets.UTF_8.name())
                }
            } finally {
                watchdog.cancel()
                runCatching { stream.close() }
            }
        }

    suspend fun dispatchMediaCommand(action: String) {
        val keycode = when (action) {
            "play-pause" -> 85
            "next" -> 87
            "previous" -> 88
            else -> 85
        }
        runCatching {
            val out = shell("cmd media_session dispatch $action", 3_000L)
            if (out.contains("Exception", ignoreCase = true) || out.contains("Error", ignoreCase = true)) {
                shell("input keyevent $keycode", 3_000L)
            }
        }.onFailure {
            runCatching { shell("input keyevent $keycode", 3_000L) }
        }
    }

    fun onConnectionLost(reason: String) {
        Log.w(TAG, "Connection lost: $reason")
        runCatching { AdbManager.getInstance(context).disconnect() }
        if (_state.value is LinkState.Connected) {
            _state.value = LinkState.Error("手机连接已断开：$reason")
        }
    }

    private fun saveLastHost(host: String, port: Int?) {
        prefs.edit().apply {
            putString(KEY_LAST_HOST, host)
            if (port != null && port > 0) putInt(KEY_LAST_PORT, port)
        }.apply()
    }

    private fun loadLastHost(): String? {
        return prefs.getString(KEY_LAST_HOST, null)?.takeIf { it.isNotBlank() }
    }

    private fun loadLastEndpoint(): Pair<String, Int>? {
        val h = loadLastHost() ?: return null
        val p = prefs.getInt(KEY_LAST_PORT, 0)
        return if (p > 0) h to p else null
    }

    companion object {
        private const val TAG = "KTV-PhoneLink"
        private const val KEY_LAST_HOST = "last_host"
        private const val KEY_LAST_PORT = "last_port"
        private const val KEY_PAIRED_ONCE = "paired_once"
    }
}
