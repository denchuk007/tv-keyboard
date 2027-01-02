package com.tvkeyboard.app.protocol

import com.google.atv.remote.RemoteProto.RemoteAppLinkLaunchRequest
import com.google.atv.remote.RemoteProto.RemoteConfigure
import com.google.atv.remote.RemoteProto.RemoteDeviceInfo
import com.google.atv.remote.RemoteProto.RemoteDirection
import com.google.atv.remote.RemoteProto.RemoteEditInfo
import com.google.atv.remote.RemoteProto.RemoteImeBatchEdit
import com.google.atv.remote.RemoteProto.RemoteImeObject
import com.google.atv.remote.RemoteProto.RemoteKeyCode
import com.google.atv.remote.RemoteProto.RemoteKeyInject
import com.google.atv.remote.RemoteProto.RemoteMessage
import com.google.atv.remote.RemoteProto.RemotePingResponse
import com.google.atv.remote.RemoteProto.RemoteSetActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import javax.net.ssl.SSLSocket

data class TvRemoteState(
    val isConnected: Boolean = false,
    val isOn: Boolean = false,
    val deviceModel: String = "",
    val currentApp: String = "",
    val textFieldActive: Boolean = false,
    val textFieldLabel: String = "",
    val textFieldValue: String = "",
    val volumeLevel: Int = 0,
    val volumeMax: Int = 0,
    val volumeMuted: Boolean = false
)

/**
 * Implements the Android TV Remote v2 control & IME session on TCP port 6466.
 */
class RemoteClient(
    private val certificateManager: CertificateManager,
    private val onStateChanged: (TvRemoteState) -> Unit,
    private val onDisconnected: (String?) -> Unit
) {
    private var socket: SSLSocket? = null
    private var outputStream: OutputStream? = null
    private var readJob: Job? = null
    private val writeLock = Any()

    @Volatile
    private var state = TvRemoteState()

    @Volatile
    private var activeFeatures = REQUESTED_FEATURES

    @Volatile
    private var imeCounter: Int = 0

    @Volatile
    private var imeFieldCounter: Int = 0

    @Volatile
    private var hasImeCounter: Boolean = false

    @Volatile
    private var hasImeFieldCounter: Boolean = false

    suspend fun connect(host: String, port: Int = REMOTE_PORT, scope: CoroutineScope) =
        withContext(Dispatchers.IO) {
            disconnect(silent = true)

            activeFeatures = REQUESTED_FEATURES
            imeCounter = 0
            imeFieldCounter = 0
            hasImeCounter = false
            hasImeFieldCounter = false

            val sslFactory = certificateManager.createSslContext().socketFactory
            val sslSocket = sslFactory.createSocket() as SSLSocket
            sslSocket.soTimeout = 0 // Long-lived session; TV sends pings
            sslSocket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            sslSocket.startHandshake()

            socket = sslSocket
            outputStream = sslSocket.outputStream

            readJob = scope.launch(Dispatchers.IO) {
                var reason: String? = null
                try {
                    val input = sslSocket.inputStream
                    while (isActive && !sslSocket.isClosed) {
                        val raw = VarintIO.readDelimitedMessage(input)
                        val msg = RemoteMessage.parseFrom(raw)
                        handleMessage(msg)
                    }
                } catch (e: Exception) {
                    if (isActive && !sslSocket.isClosed) {
                        reason = e.message ?: "Соединение разорвано"
                    }
                } finally {
                    val wasConnected = state.isConnected
                    disconnectInternal()
                    if (wasConnected || reason != null) {
                        onDisconnected(reason)
                    }
                }
            }
        }

    suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (text.isEmpty()) return@withContext
        val imeObject = RemoteImeObject.newBuilder()
            .setStart(text.length)
            .setEnd(text.length)
            .setValue(text)
            .build()
        val editInfo = RemoteEditInfo.newBuilder()
            .setInsert(1)
            .setTextFieldStatus(imeObject)
            .build()
        val batchEdit = RemoteImeBatchEdit.newBuilder()
            .setImeCounter(imeCounter)
            .setFieldCounter(imeFieldCounter)
            .addEditInfo(editInfo)
            .build()
        val msg = RemoteMessage.newBuilder()
            .setRemoteImeBatchEdit(batchEdit)
            .build()
        sendMessage(msg)
    }

    suspend fun sendKey(
        keyCode: RemoteKeyCode,
        direction: RemoteDirection = RemoteDirection.SHORT
    ) = withContext(Dispatchers.IO) {
        val msg = RemoteMessage.newBuilder()
            .setRemoteKeyInject(
                RemoteKeyInject.newBuilder()
                    .setKeyCode(keyCode)
                    .setDirection(direction)
                    .build()
            )
            .build()
        sendMessage(msg)
    }

    suspend fun launchAppLink(url: String) = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return@withContext
        val msg = RemoteMessage.newBuilder()
            .setRemoteAppLinkLaunchRequest(
                RemoteAppLinkLaunchRequest.newBuilder()
                    .setAppLink(trimmed)
                    .build()
            )
            .build()
        sendMessage(msg)
    }

    fun disconnect(silent: Boolean = false) {
        readJob?.cancel()
        readJob = null
        disconnectInternal()
        if (!silent) {
            onDisconnected(null)
        }
    }

    private fun disconnectInternal() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        outputStream = null
        state = TvRemoteState()
        onStateChanged(state)
    }

    private fun sendMessage(msg: RemoteMessage) {
        val out = outputStream ?: throw IOException("Нет подключения к телевизору")
        val bytes = msg.toByteArray()
        synchronized(writeLock) {
            VarintIO.writeDelimitedMessage(out, bytes)
        }
    }

    private fun handleMessage(msg: RemoteMessage) {
        when {
            msg.hasRemoteConfigure() -> {
                val cfg = msg.remoteConfigure
                val model = cfg.deviceInfo.model.ifBlank { cfg.deviceInfo.vendor }
                activeFeatures = REQUESTED_FEATURES and cfg.code1
                val reply = RemoteMessage.newBuilder()
                    .setRemoteConfigure(
                        RemoteConfigure.newBuilder()
                            .setCode1(activeFeatures)
                            .setDeviceInfo(
                                RemoteDeviceInfo.newBuilder()
                                    .setUnknown1(1)
                                    .setUnknown2("1")
                                    .setPackageName("atvremote")
                                    .setAppVersion("1.0.0")
                                    .build()
                            )
                            .build()
                    )
                    .build()
                sendMessage(reply)
                updateState { copy(deviceModel = model) }
            }

            msg.hasRemoteSetActive() -> {
                val reply = RemoteMessage.newBuilder()
                    .setRemoteSetActive(
                        RemoteSetActive.newBuilder()
                            .setActive(activeFeatures)
                            .build()
                    )
                    .build()
                sendMessage(reply)
            }

            msg.hasRemotePingRequest() -> {
                val reply = RemoteMessage.newBuilder()
                    .setRemotePingResponse(
                        RemotePingResponse.newBuilder()
                            .setVal1(msg.remotePingRequest.val1)
                            .build()
                    )
                    .build()
                sendMessage(reply)
            }

            msg.hasRemoteImeKeyInject() -> {
                val inject = msg.remoteImeKeyInject
                val newImeCounter = inject.appInfo.counter
                val newFieldCounter = inject.textFieldStatus.counterField
                imeCounter = newImeCounter
                imeFieldCounter = newFieldCounter
                hasImeCounter = newImeCounter != 0
                hasImeFieldCounter = newFieldCounter != 0
                updateState {
                    copy(
                        currentApp = inject.appInfo.appPackage,
                        textFieldLabel = inject.textFieldStatus.label,
                        textFieldValue = inject.textFieldStatus.value
                    )
                }
            }

            msg.hasRemoteImeShowRequest() -> {
                if (msg.remoteImeShowRequest.hasRemoteTextFieldStatus()) {
                    val status = msg.remoteImeShowRequest.remoteTextFieldStatus
                    imeFieldCounter = status.counterField
                    hasImeFieldCounter = true
                    updateState {
                        copy(
                            textFieldActive = true,
                            textFieldLabel = status.label,
                            textFieldValue = status.value
                        )
                    }
                }
            }

            msg.hasRemoteImeBatchEdit() -> {
                val edit = msg.remoteImeBatchEdit
                if (!hasImeCounter) {
                    imeCounter = edit.imeCounter
                }
                if (!hasImeFieldCounter) {
                    imeFieldCounter = edit.fieldCounter
                }
            }

            msg.hasRemoteSetVolumeLevel() -> {
                val vol = msg.remoteSetVolumeLevel
                updateState {
                    copy(
                        volumeLevel = vol.volumeLevel,
                        volumeMax = vol.volumeMax,
                        volumeMuted = vol.volumeMuted
                    )
                }
            }

            msg.hasRemoteStart() -> {
                updateState {
                    copy(
                        isConnected = true,
                        isOn = msg.remoteStart.started
                    )
                }
            }
        }
    }

    private fun updateState(transform: TvRemoteState.() -> TvRemoteState) {
        val next = state.transform()
        state = next
        onStateChanged(next)
    }

    companion object {
        const val REMOTE_PORT = 6466
        private const val CONNECT_TIMEOUT_MS = 10_000

        private const val FEATURE_PING = 1 shl 0
        private const val FEATURE_KEY = 1 shl 1
        private const val FEATURE_IME = 1 shl 2
        private const val FEATURE_POWER = 1 shl 5
        private const val FEATURE_VOLUME = 1 shl 6
        private const val FEATURE_APP_LINK = 1 shl 9

        private const val REQUESTED_FEATURES =
            FEATURE_PING or FEATURE_KEY or FEATURE_IME or FEATURE_POWER or FEATURE_VOLUME or FEATURE_APP_LINK
    }
}
