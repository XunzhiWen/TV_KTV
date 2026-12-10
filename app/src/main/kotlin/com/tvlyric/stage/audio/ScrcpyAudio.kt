package com.tvlyric.stage.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.tvlyric.stage.adb.LinkState
import com.tvlyric.stage.adb.PhoneLink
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
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import kotlin.math.max

sealed interface AudioState {
    data object Idle : AudioState
    data object Pushing : AudioState
    data object Starting : AudioState
    data object Streaming : AudioState
    data object Stopped : AudioState
    data class Error(val message: String) : AudioState
}

class ScrcpyAudio(
    private val context: Context,
    private val phoneLink: PhoneLink,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow<AudioState>(AudioState.Idle)
    val state: StateFlow<AudioState> = _state.asStateFlow()

    @Volatile
    private var enabled = true

    private var runnerJob: Job? = null

    @Volatile
    private var serverStream: AdbStream? = null

    @Volatile
    private var audioStream: AdbStream? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    fun setEnabled(enable: Boolean) {
        enabled = enable
        if (!enable) {
            stop()
        } else if (phoneLink.state.value is LinkState.Connected) {
            start()
        }
    }

    fun start() {
        if (!enabled) return
        if (runnerJob?.isActive == true) return
        runnerJob = scope.launch(Dispatchers.IO) {
            while (isActive && enabled) {
                if (phoneLink.state.value !is LinkState.Connected) {
                    _state.value = AudioState.Idle
                    delay(1000L)
                    continue
                }
                try {
                    runSession()
                } catch (t: Throwable) {
                    if (!isActive || !enabled) break
                    Log.w(TAG, "Audio session ended: ${t.message}", t)
                    _state.value = AudioState.Error("音频中断，准备重连")
                } finally {
                    cleanupStreams()
                }
                if (isActive && enabled && phoneLink.state.value is LinkState.Connected) {
                    delay(3000L)
                }
            }
            if (!enabled) {
                _state.value = AudioState.Stopped
            }
        }
    }

    fun stop() {
        runnerJob?.cancel()
        runnerJob = null
        cleanupStreams()
        _state.value = AudioState.Stopped
    }

    private suspend fun runSession() {
        _state.value = AudioState.Pushing
        ensureServerPushed()

        _state.value = AudioState.Starting
        val scidInt = SecureRandom().nextInt(0x7FFFFFFF)
        val scidHex = String.format("%08x", scidInt)
        val cmd = "CLASSPATH=$REMOTE_JAR app_process / com.genymobile.scrcpy.Server " +
            "$SCRCPY_VERSION scid=$scidHex log_level=info video=false control=false " +
            "audio=true audio_codec=raw audio_source=output tunnel_forward=true " +
            "raw_stream=true cleanup=true"
        Log.i(TAG, "Starting scrcpy server scid=$scidHex")

        val srv = phoneLink.open("shell:$cmd")
        serverStream = srv

        // Drain server stdout/stderr in background to logcat
        val logJob = scope.launch(Dispatchers.IO) {
            runCatching {
                BufferedReader(InputStreamReader(srv.openInputStream())).use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        Log.i("KTV-scrcpy", line)
                    }
                }
            }
        }

        try {
            var socketStream: AdbStream? = null
            val socketDest = "localabstract:scrcpy_$scidHex"
            for (attempt in 1..40) {
                if (!enabled) return
                val opened = runCatching { phoneLink.open(socketDest) }.getOrNull()
                if (opened != null) {
                    socketStream = opened
                    break
                }
                delay(100L)
            }
            val audio = socketStream
                ?: throw IllegalStateException("连接 scrcpy 音频 socket 超时")
            audioStream = audio

            playPcmStream(audio)
        } finally {
            logJob.cancel()
        }
    }

    private fun playPcmStream(audio: AdbStream) {
        val sampleRate = 48_000
        val channelConfig = AudioFormat.CHANNEL_OUT_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, channelConfig, encoding)
        val bufferSize = max(minBuffer * 4, sampleRate * 4 / 5) // >= 200ms buffer

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelConfig)
                    .setEncoding(encoding)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack = track

        val input = audio.openInputStream()
        // Pre-buffer ~100ms of 48kHz stereo 16-bit PCM (48000 * 4 * 0.1 = 19200 bytes)
        val prebufferTarget = 19_200
        val prebuffer = ByteArrayOutputStream(prebufferTarget + 4096)
        val readBuf = ByteArray(4096)

        while (prebuffer.size() < prebufferTarget && enabled) {
            val n = input.read(readBuf)
            if (n <= 0) {
                throw IllegalStateException("scrcpy 音频流提前结束")
            }
            prebuffer.write(readBuf, 0, n)
        }

        if (!enabled) return

        val initialBytes = prebuffer.toByteArray()
        track.play()
        // Ensure even frame alignment (4 bytes per stereo 16-bit frame)
        var remainder = initialBytes.size % 4
        val initialAligned = initialBytes.size - remainder
        if (initialAligned > 0) {
            track.write(initialBytes, 0, initialAligned, AudioTrack.WRITE_BLOCKING)
        }
        val carry = ByteArray(4)
        var carryLen = remainder
        if (carryLen > 0) {
            System.arraycopy(initialBytes, initialAligned, carry, 0, carryLen)
        }

        _state.value = AudioState.Streaming
        Log.i(TAG, "AudioTrack streaming started")

        val writeBuf = ByteArray(readBuf.size + 4)
        while (enabled) {
            val n = input.read(readBuf)
            if (n <= 0) break
            var total = 0
            if (carryLen > 0) {
                System.arraycopy(carry, 0, writeBuf, 0, carryLen)
                total += carryLen
            }
            System.arraycopy(readBuf, 0, writeBuf, total, n)
            total += n

            remainder = total % 4
            val aligned = total - remainder
            if (aligned > 0) {
                val written = track.write(writeBuf, 0, aligned, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    throw IllegalStateException("AudioTrack write failed: $written")
                }
            }
            carryLen = remainder
            if (carryLen > 0) {
                System.arraycopy(writeBuf, aligned, carry, 0, carryLen)
            }
        }
    }

    private suspend fun ensureServerPushed() {
        val assetBytes = context.assets.open(ASSET_NAME).use { it.readBytes() }
        val expectedSize = assetBytes.size.toLong()
        Log.i(TAG, "Checking server jar on phone...")
        val remoteSizeStr = runCatching {
            phoneLink.shell("stat -c %s $REMOTE_JAR 2>/dev/null || echo 0", 4_000L).trim()
        }.getOrDefault("0")
        Log.i(TAG, "stat result='$remoteSizeStr'")
        val remoteSize = remoteSizeStr.lines().lastOrNull()?.trim()?.toLongOrNull() ?: 0L
        if (remoteSize == expectedSize) {
            Log.i(TAG, "scrcpy-server.jar already on phone ($expectedSize bytes)")
            return
        }

        Log.i(TAG, "Pushing scrcpy-server.jar ($expectedSize bytes, remote=$remoteSize)")
        // Try exec: first (binary-safe over ADB)
        val execSuccess = runCatching {
            phoneLink.open("exec:sh -c 'cat > $REMOTE_JAR'").use { stream ->
                stream.openOutputStream().use { out ->
                    out.write(assetBytes)
                    out.flush()
                }
            }
            val checkSize = phoneLink.shell("stat -c %s $REMOTE_JAR 2>/dev/null || echo 0", 4_000L)
                .trim().lines().lastOrNull()?.trim()?.toLongOrNull() ?: 0L
            checkSize == expectedSize
        }.getOrDefault(false)

        if (execSuccess) {
            Log.i(TAG, "Pushed scrcpy-server.jar via exec:")
            return
        }

        // Fallback: base64 over shell: in case exec: is unavailable
        Log.w(TAG, "exec: push size mismatch, falling back to base64 chunked shell")
        val b64 = android.util.Base64.encodeToString(assetBytes, android.util.Base64.NO_WRAP)
        phoneLink.shell("rm -f $REMOTE_JAR.b64 $REMOTE_JAR", 4_000L)
        val chunkSize = 16_384
        var offset = 0
        while (offset < b64.length) {
            val end = minOf(offset + chunkSize, b64.length)
            val chunk = b64.substring(offset, end)
            phoneLink.shell("printf '%s' '$chunk' >> $REMOTE_JAR.b64", 6_000L)
            offset = end
        }
        phoneLink.shell("base64 -d $REMOTE_JAR.b64 > $REMOTE_JAR && rm -f $REMOTE_JAR.b64", 8_000L)
        val finalSize = phoneLink.shell("stat -c %s $REMOTE_JAR 2>/dev/null || echo 0", 4_000L)
            .trim().lines().lastOrNull()?.trim()?.toLongOrNull() ?: 0L
        if (finalSize != expectedSize) {
            throw IllegalStateException("推送 scrcpy-server.jar 失败 (expected=$expectedSize, got=$finalSize)")
        }
        Log.i(TAG, "Pushed scrcpy-server.jar via base64 fallback")
    }

    private fun cleanupStreams() {
        runCatching { audioStream?.close() }
        audioStream = null
        runCatching { serverStream?.close() }
        serverStream = null
        runCatching {
            audioTrack?.apply {
                pause()
                flush()
                stop()
                release()
            }
        }
        audioTrack = null
    }

    companion object {
        private const val TAG = "KTV-Audio"
        const val SCRCPY_VERSION = "5.0.1"
        private const val ASSET_NAME = "scrcpy-server.jar"
        private const val REMOTE_JAR = "/data/local/tmp/ktv-scrcpy-server.jar"
    }
}
