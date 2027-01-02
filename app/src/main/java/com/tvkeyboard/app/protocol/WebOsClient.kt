package com.tvkeyboard.app.protocol

import com.google.atv.remote.RemoteProto.RemoteKeyCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Implements LG webOS SSAP (Simple Service Access Protocol) over WebSocket
 * (`wss://<host>:3001` for webOS 6+/22+ with fallback to `ws://<host>:3000` for older webOS).
 *
 * Requires nothing installed on the TV — on first connect the TV displays an
 * "Allow connection?" prompt and issues a persistent `client-key`.
 */
class WebOsClient(
    private val onPromptRequired: () -> Unit,
    private val onClientKeyIssued: (String) -> Unit,
    private val onDisconnected: (String?) -> Unit
) {
    private val okHttpClient: OkHttpClient = createTrustAllOkHttpClient()
    private val reqCounter = AtomicInteger(1)

    @Volatile
    private var mainSocket: WebSocket? = null

    @Volatile
    private var pointerSocket: WebSocket? = null

    @Volatile
    private var isRegistered = false

    @Volatile
    private var isClosingIntentionally = false

    @Volatile
    private var isMuted = false

    suspend fun connect(host: String, savedClientKey: String?) = withContext(Dispatchers.IO) {
        disconnect(silent = true)
        isClosingIntentionally = false

        var lastError: Throwable? = null
        // Newer LG TVs require WSS on 3001; older webOS TVs use WS on 3000.
        val endpoints = listOf("wss://$host:$PORT_WSS", "ws://$host:$PORT_WS")
        for (url in endpoints) {
            try {
                connectSingleEndpoint(url, savedClientKey)
                return@withContext
            } catch (e: Exception) {
                lastError = e
                closeSocketsOnly()
                // If user explicitly rejected the prompt on TV, don't retry the other port
                if (e is WebOsPairingRejectedException) throw e
            }
        }
        throw IOException(lastError?.message ?: "Не удалось подключиться к LG webOS ($host)")
    }

    private suspend fun connectSingleEndpoint(wsUrl: String, savedClientKey: String?) {
        val openDeferred = CompletableDeferred<Unit>()
        val registerDeferred = CompletableDeferred<Unit>()

        val request = Request.Builder().url(wsUrl).build()
        val socket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    openDeferred.complete(Unit)
                    webSocket.send(buildRegisterPayload(savedClientKey).toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val json = JSONObject(text)
                        val type = json.optString("type")
                        val id = json.optString("id")
                        val payload = json.optJSONObject("payload")

                        when {
                            id == REGISTER_ID && type == "response" -> {
                                if (payload?.optString("pairingType") == "PROMPT") {
                                    onPromptRequired()
                                }
                            }

                            id == REGISTER_ID && type == "registered" -> {
                                val newKey = payload?.optString("client-key").orEmpty()
                                if (newKey.isNotBlank()) {
                                    onClientKeyIssued(newKey)
                                }
                                isRegistered = true
                                requestPointerInputSocket(webSocket)
                                registerDeferred.complete(Unit)
                            }

                            id == REGISTER_ID && type == "error" -> {
                                val err = json.optString("error", "Запрос отклонён на телевизоре LG")
                                registerDeferred.completeExceptionally(WebOsPairingRejectedException(err))
                            }

                            id == POINTER_REQ_ID && type == "response" -> {
                                val socketPath = payload?.optString("socketPath").orEmpty()
                                if (socketPath.isNotBlank()) {
                                    openPointerSocket(socketPath)
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val err = IOException(t.message ?: "Ошибка WebSocket")
                    if (!openDeferred.isCompleted) openDeferred.completeExceptionally(err)
                    if (!registerDeferred.isCompleted) registerDeferred.completeExceptionally(err)
                    val wasRegistered = isRegistered
                    isRegistered = false
                    if (!isClosingIntentionally && wasRegistered) {
                        onDisconnected(t.message ?: "Соединение с LG TV разорвано")
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    val err = IOException(reason.ifBlank { "Соединение закрыто" })
                    if (!openDeferred.isCompleted) openDeferred.completeExceptionally(err)
                    if (!registerDeferred.isCompleted) registerDeferred.completeExceptionally(err)
                    val wasRegistered = isRegistered
                    isRegistered = false
                    if (!isClosingIntentionally && wasRegistered) {
                        onDisconnected(reason.ifBlank { "Соединение с LG TV закрыто" })
                    }
                }
            }
        )

        mainSocket = socket

        // Fast fail if port doesn't accept WebSocket
        withTimeout(4_500L) {
            openDeferred.await()
        }
        // Longer timeout while user clicks "Yes" on TV prompt
        withTimeout(60_000L) {
            registerDeferred.await()
        }
    }

    suspend fun sendText(text: String) = withContext(Dispatchers.IO) {
        if (text.isEmpty()) return@withContext
        sendRequest(
            uri = "ssap://com.webos.service.ime/insertText",
            payload = JSONObject()
                .put("text", text)
                .put("replace", 0)
        )
    }

    suspend fun sendKey(keyCode: RemoteKeyCode) = withContext(Dispatchers.IO) {
        when (keyCode) {
            RemoteKeyCode.KEYCODE_DEL -> sendRequest(
                uri = "ssap://com.webos.service.ime/deleteCharacters",
                payload = JSONObject().put("count", 1)
            )

            RemoteKeyCode.KEYCODE_ENTER -> sendRequest(
                uri = "ssap://com.webos.service.ime/sendEnterKey"
            )

            RemoteKeyCode.KEYCODE_SPACE -> sendText(" ")

            RemoteKeyCode.KEYCODE_POWER -> sendRequest("ssap://system/turnOff")

            RemoteKeyCode.KEYCODE_VOLUME_UP -> sendRequest("ssap://audio/volumeUp")

            RemoteKeyCode.KEYCODE_VOLUME_DOWN -> sendRequest("ssap://audio/volumeDown")

            RemoteKeyCode.KEYCODE_VOLUME_MUTE -> {
                isMuted = !isMuted
                sendRequest(
                    uri = "ssap://audio/setMute",
                    payload = JSONObject().put("mute", isMuted)
                )
            }

            RemoteKeyCode.KEYCODE_DPAD_UP -> sendPointerButton("UP")
            RemoteKeyCode.KEYCODE_DPAD_DOWN -> sendPointerButton("DOWN")
            RemoteKeyCode.KEYCODE_DPAD_LEFT -> sendPointerButton("LEFT")
            RemoteKeyCode.KEYCODE_DPAD_RIGHT -> sendPointerButton("RIGHT")
            RemoteKeyCode.KEYCODE_DPAD_CENTER -> sendPointerButton("ENTER")
            RemoteKeyCode.KEYCODE_BACK -> sendPointerButton("BACK")
            RemoteKeyCode.KEYCODE_HOME -> sendPointerButton("HOME")
            RemoteKeyCode.KEYCODE_SEARCH -> sendPointerButton("MENU")
            else -> sendPointerButton("ENTER")
        }
    }

    suspend fun launchAppLink(url: String) = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return@withContext
        sendRequest(
            uri = "ssap://system.launcher/open",
            payload = JSONObject().put("target", trimmed)
        )
    }

    fun disconnect(silent: Boolean = false) {
        isClosingIntentionally = true
        closeSocketsOnly()
        if (!silent) {
            onDisconnected(null)
        }
    }

    private fun closeSocketsOnly() {
        isRegistered = false
        try {
            pointerSocket?.close(1000, "bye")
        } catch (_: Exception) {
        }
        pointerSocket = null
        try {
            mainSocket?.close(1000, "bye")
        } catch (_: Exception) {
        }
        mainSocket = null
    }

    private fun sendRequest(uri: String, payload: JSONObject? = null) {
        val ws = mainSocket ?: throw IOException("Нет подключения к телевизору LG")
        val id = "req_${reqCounter.getAndIncrement()}"
        val msg = JSONObject()
            .put("id", id)
            .put("type", "request")
            .put("uri", uri)
        if (payload != null) {
            msg.put("payload", payload)
        }
        if (!ws.send(msg.toString())) {
            throw IOException("Не удалось отправить команду на LG TV")
        }
    }

    private fun requestPointerInputSocket(ws: WebSocket) {
        val req = JSONObject()
            .put("id", POINTER_REQ_ID)
            .put("type", "request")
            .put("uri", "ssap://com.webos.service.networkinput/getPointerInputSocket")
        ws.send(req.toString())
    }

    private fun openPointerSocket(socketPath: String) {
        try {
            pointerSocket?.close(1000, "reopen")
        } catch (_: Exception) {
        }
        val req = Request.Builder().url(socketPath).build()
        pointerSocket = okHttpClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (pointerSocket === webSocket) pointerSocket = null
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (pointerSocket === webSocket) pointerSocket = null
                }
            }
        )
    }

    private fun sendPointerButton(name: String) {
        val ps = pointerSocket
        if (ps != null) {
            ps.send("type:button\nname:$name\n\n")
        } else {
            // Re-request pointer socket if it dropped
            mainSocket?.let { requestPointerInputSocket(it) }
            throw IOException("Канал кнопок LG инициализируется — попробуйте через секунду")
        }
    }

    private fun buildRegisterPayload(savedClientKey: String?): JSONObject {
        val permissions = JSONArray(
            listOf(
                "LAUNCH",
                "LAUNCH_WEBAPP",
                "APP_TO_APP",
                "CLOSE",
                "TEST_OPEN",
                "TEST_PROTECTED",
                "CONTROL_AUDIO",
                "CONTROL_DISPLAY",
                "CONTROL_INPUT_JOYSTICK",
                "CONTROL_INPUT_MEDIA_RECORDING",
                "CONTROL_INPUT_MEDIA_PLAYBACK",
                "CONTROL_INPUT_TV",
                "CONTROL_POWER",
                "READ_APP_STATUS",
                "READ_CURRENT_CHANNEL",
                "READ_INPUT_DEVICE_LIST",
                "READ_NETWORK_STATE",
                "READ_RUNNING_APPS",
                "READ_TV_CHANNEL_LIST",
                "WRITE_NOTIFICATION_TOAST",
                "READ_POWER_STATE",
                "READ_COUNTRY_INFO",
                "CONTROL_INPUT_TEXT",
                "CONTROL_MOUSE_AND_KEYBOARD",
                "READ_INSTALLED_APPS"
            )
        )

        val signed = JSONObject()
            .put("created", "20140509")
            .put("appId", "com.lge.test")
            .put("vendorId", "com.lge")
            .put(
                "localizedAppNames",
                JSONObject()
                    .put("", "TV Клавиатура")
                    .put("ru-RU", "TV Клавиатура")
            )
            .put("localizedVendorNames", JSONObject().put("", "TV Keyboard"))
            .put("permissions", permissions)
            .put("serial", "2f930e2d2cfe083771f68e4fe7bb07")

        val manifest = JSONObject()
            .put("manifestVersion", 1)
            .put("appVersion", "1.1")
            .put("signed", signed)
            .put("permissions", permissions)

        val payload = JSONObject()
            .put("forcePairing", false)
            .put("pairingType", "PROMPT")
            .put("manifest", manifest)

        if (!savedClientKey.isNullOrBlank()) {
            payload.put("client-key", savedClientKey)
        }

        return JSONObject()
            .put("type", "register")
            .put("id", REGISTER_ID)
            .put("payload", payload)
    }

    private fun createTrustAllOkHttpClient(): OkHttpClient {
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    class WebOsPairingRejectedException(message: String) : IOException(message)

    companion object {
        const val PORT_WS = 3000
        const val PORT_WSS = 3001
        private const val REGISTER_ID = "register_0"
        private const val POINTER_REQ_ID = "pointer_req_0"
    }
}
