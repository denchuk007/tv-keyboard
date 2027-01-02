package com.tvkeyboard.app.media

import com.tvkeyboard.app.cast.proto.CastChannelProto.CastMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Pure-Kotlin Google Cast v2 sender over TLS port 8009.
 * Works directly with Android TV / Google TV built-in Chromecast receiver (CC1AD845)
 * without requiring Google Play Services or any app installed on the TV.
 */
class CastSender {

    private var socket: SSLSocket? = null
    private var heartbeatJob: Job? = null
    private var readerJob: Job? = null
    private val writeLock = Any()
    private val requestIds = AtomicInteger(1)
    private var activeTransportId: String? = null

    suspend fun castMedia(
        tvHost: String,
        mediaUrl: String,
        contentType: String,
        title: String,
        scope: CoroutineScope
    ) = withContext(Dispatchers.IO) {
        disconnect()

        val sslContext = createTrustAllSslContext()
        val sslSocket = sslContext.socketFactory.createSocket() as SSLSocket
        sslSocket.soTimeout = 10_000
        sslSocket.connect(InetSocketAddress(tvHost, CAST_PORT), 6_000)
        sslSocket.startHandshake()

        socket = sslSocket
        val input = DataInputStream(sslSocket.inputStream)
        val output = DataOutputStream(sslSocket.outputStream)

        // 1. Connect to receiver platform
        sendJson(output, RECEIVER_ID, NS_CONNECTION, JSONObject().put("type", "CONNECT"))

        // 2. Launch Default Media Receiver (CC1AD845)
        val launchReqId = requestIds.getAndIncrement()
        sendJson(
            output,
            RECEIVER_ID,
            NS_RECEIVER,
            JSONObject()
                .put("type", "LAUNCH")
                .put("appId", DEFAULT_MEDIA_RECEIVER_APP_ID)
                .put("requestId", launchReqId)
        )

        // 3. Wait for RECEIVER_STATUS with CC1AD845 transportId
        var transportId: String? = null
        val deadline = System.currentTimeMillis() + 10_000L
        while (transportId == null && System.currentTimeMillis() < deadline) {
            val msg = readCastMessage(input)
            if (msg.namespace == NS_HEARTBEAT && msg.payloadUtf8.contains("PING")) {
                sendJson(output, RECEIVER_ID, NS_HEARTBEAT, JSONObject().put("type", "PONG"))
                continue
            }
            if (msg.namespace == NS_RECEIVER && msg.payloadType == CastMessage.PayloadType.STRING) {
                val json = JSONObject(msg.payloadUtf8)
                if (json.optString("type") == "RECEIVER_STATUS") {
                    val apps = json.optJSONObject("status")?.optJSONArray("applications")
                    if (apps != null) {
                        for (i in 0 until apps.length()) {
                            val app = apps.getJSONObject(i)
                            if (app.optString("appId") == DEFAULT_MEDIA_RECEIVER_APP_ID) {
                                transportId = app.optString("transportId").takeIf { it.isNotBlank() }
                                break
                            }
                        }
                    }
                }
            }
        }

        val resolvedTransport = transportId
            ?: throw IOException("Chromecast на ТВ не запустил медиаплеер")
        activeTransportId = resolvedTransport

        // 4. Connect to launched receiver app
        sendJson(output, resolvedTransport, NS_CONNECTION, JSONObject().put("type", "CONNECT"))

        // 5. Send LOAD media command
        val metadata = JSONObject()
            .put("type", 0)
            .put("metadataType", 0)
            .put("title", title.ifBlank { "TV Клавиатура" })

        val media = JSONObject()
            .put("contentId", mediaUrl)
            .put("streamType", "BUFFERED")
            .put("contentType", contentType)
            .put("metadata", metadata)

        val loadPayload = JSONObject()
            .put("type", "LOAD")
            .put("requestId", requestIds.getAndIncrement())
            .put("autoplay", true)
            .put("currentTime", 0)
            .put("media", media)

        sendJson(output, resolvedTransport, NS_MEDIA, loadPayload)

        // 6. Keep heartbeats alive in background so session stays responsive
        sslSocket.soTimeout = 0
        readerJob = scope.launch(Dispatchers.IO) {
            try {
                while (isActive && !sslSocket.isClosed) {
                    val msg = readCastMessage(input)
                    if (msg.namespace == NS_HEARTBEAT && msg.payloadUtf8.contains("PING")) {
                        sendJson(output, RECEIVER_ID, NS_HEARTBEAT, JSONObject().put("type", "PONG"))
                    }
                }
            } catch (_: Exception) {
            }
        }

        heartbeatJob = scope.launch(Dispatchers.IO) {
            try {
                while (isActive && !sslSocket.isClosed) {
                    delay(5_000)
                    sendJson(output, RECEIVER_ID, NS_HEARTBEAT, JSONObject().put("type", "PING"))
                }
            } catch (_: Exception) {
            }
        }
    }

    fun disconnect() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        readerJob?.cancel()
        readerJob = null
        activeTransportId = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    private fun sendJson(out: DataOutputStream, destinationId: String, namespace: String, payload: JSONObject) {
        val msg = CastMessage.newBuilder()
            .setProtocolVersion(CastMessage.ProtocolVersion.CASTV2_1_0)
            .setSourceId(SENDER_ID)
            .setDestinationId(destinationId)
            .setNamespace(namespace)
            .setPayloadType(CastMessage.PayloadType.STRING)
            .setPayloadUtf8(payload.toString())
            .build()
        val bytes = msg.toByteArray()
        synchronized(writeLock) {
            out.writeInt(bytes.size)
            out.write(bytes)
            out.flush()
        }
    }

    private fun readCastMessage(input: DataInputStream): CastMessage {
        val length = input.readInt()
        if (length <= 0 || length > 1024 * 1024) {
            throw IOException("Invalid Cast message length: $length")
        }
        val buf = ByteArray(length)
        input.readFully(buf)
        return CastMessage.parseFrom(buf)
    }

    private fun createTrustAllSslContext(): SSLContext {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        )
        return SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }
    }

    companion object {
        const val CAST_PORT = 8009
        private const val SENDER_ID = "sender-0"
        private const val RECEIVER_ID = "receiver-0"
        private const val DEFAULT_MEDIA_RECEIVER_APP_ID = "CC1AD845"

        private const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        private const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        private const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
    }
}
