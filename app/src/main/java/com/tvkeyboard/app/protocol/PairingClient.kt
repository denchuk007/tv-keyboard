package com.tvkeyboard.app.protocol

import android.os.Build
import com.google.polo.wire.protobuf.PoloProto.Configuration
import com.google.polo.wire.protobuf.PoloProto.Options
import com.google.polo.wire.protobuf.PoloProto.OuterMessage
import com.google.polo.wire.protobuf.PoloProto.PairingRequest
import com.google.polo.wire.protobuf.PoloProto.Secret
import com.google.protobuf.ByteString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLSocket

/**
 * Implements the Android TV Remote v2 Polo pairing protocol on TCP port 6467.
 */
class PairingClient(
    private val certificateManager: CertificateManager
) {
    private var socket: SSLSocket? = null
    private var serverCert: X509Certificate? = null

    suspend fun startPairing(host: String, port: Int = PAIRING_PORT, clientName: String = defaultClientName()) =
        withContext(Dispatchers.IO) {
            close()
            val sslFactory = certificateManager.createSslContext().socketFactory
            val sslSocket = sslFactory.createSocket() as SSLSocket
            sslSocket.soTimeout = TIMEOUT_MS
            sslSocket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            sslSocket.startHandshake()

            val peerCert = sslSocket.session.peerCertificates.firstOrNull() as? X509Certificate
                ?: throw IOException("Не удалось получить сертификат телевизора")

            socket = sslSocket
            serverCert = peerCert

            val out = sslSocket.outputStream
            val input = sslSocket.inputStream

            // 1. Send PairingRequest
            val request = OuterMessage.newBuilder()
                .setProtocolVersion(2)
                .setStatus(OuterMessage.Status.STATUS_OK)
                .setPairingRequest(
                    PairingRequest.newBuilder()
                        .setServiceName("atvremote")
                        .setClientName(clientName)
                        .build()
                )
                .build()
            VarintIO.writeDelimitedMessage(out, request.toByteArray())

            // 2. Drive handshake until configuration_ack
            while (true) {
                val raw = VarintIO.readDelimitedMessage(input)
                val msg = OuterMessage.parseFrom(raw)
                if (msg.status != OuterMessage.Status.STATUS_OK) {
                    throw IOException("Телевизор отклонил сопряжение: ${msg.status}")
                }

                when {
                    msg.hasPairingRequestAck() -> {
                        val encoding = Options.Encoding.newBuilder()
                            .setType(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL)
                            .setSymbolLength(6)
                            .build()
                        val optionsMsg = OuterMessage.newBuilder()
                            .setProtocolVersion(2)
                            .setStatus(OuterMessage.Status.STATUS_OK)
                            .setOptions(
                                Options.newBuilder()
                                    .setPreferredRole(Options.RoleType.ROLE_TYPE_INPUT)
                                    .addInputEncodings(encoding)
                                    .build()
                            )
                            .build()
                        VarintIO.writeDelimitedMessage(out, optionsMsg.toByteArray())
                    }

                    msg.hasOptions() -> {
                        val encoding = Options.Encoding.newBuilder()
                            .setType(Options.Encoding.EncodingType.ENCODING_TYPE_HEXADECIMAL)
                            .setSymbolLength(6)
                            .build()
                        val configMsg = OuterMessage.newBuilder()
                            .setProtocolVersion(2)
                            .setStatus(OuterMessage.Status.STATUS_OK)
                            .setConfiguration(
                                Configuration.newBuilder()
                                    .setClientRole(Options.RoleType.ROLE_TYPE_INPUT)
                                    .setEncoding(encoding)
                                    .build()
                            )
                            .build()
                        VarintIO.writeDelimitedMessage(out, configMsg.toByteArray())
                    }

                    msg.hasConfigurationAck() -> {
                        return@withContext
                    }

                    else -> {
                        throw IOException("Неожиданный ответ при сопряжении")
                    }
                }
            }
        }

    suspend fun finishPairing(rawPin: String) = withContext(Dispatchers.IO) {
        val sslSocket = socket ?: throw IOException("Соединение для сопряжения закрыто")
        val peerCert = serverCert ?: throw IOException("Нет сертификата телевизора")

        val pin = rawPin.trim().uppercase()
        if (pin.length != 6 || !pin.all { it in '0'..'9' || it in 'A'..'F' }) {
            throw IllegalArgumentException("PIN-код должен состоять из 6 шестнадцатеричных символов (0-9, A-F)")
        }

        val serverPublicKey = peerCert.publicKey as? RSAPublicKey
            ?: throw IOException("Сертификат телевизора не содержит RSA-ключ")

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(bigIntToUnsignedBytes(certificateManager.clientModulus))
        digest.update(bigIntToUnsignedBytes(certificateManager.clientExponent))
        digest.update(bigIntToUnsignedBytes(serverPublicKey.modulus))
        digest.update(bigIntToUnsignedBytes(serverPublicKey.publicExponent))
        digest.update(hexToBytes(pin.substring(2)))
        val hash = digest.digest()

        val expectedFirstByte = pin.substring(0, 2).toInt(16).toByte()
        if (hash[0] != expectedFirstByte) {
            throw IllegalArgumentException("Неверный PIN-код. Проверьте код на экране телевизора.")
        }

        val secretMsg = OuterMessage.newBuilder()
            .setProtocolVersion(2)
            .setStatus(OuterMessage.Status.STATUS_OK)
            .setSecret(
                Secret.newBuilder()
                    .setSecret(ByteString.copyFrom(hash))
                    .build()
            )
            .build()

        VarintIO.writeDelimitedMessage(sslSocket.outputStream, secretMsg.toByteArray())

        val responseRaw = VarintIO.readDelimitedMessage(sslSocket.inputStream)
        val response = OuterMessage.parseFrom(responseRaw)
        if (response.status != OuterMessage.Status.STATUS_OK || !response.hasSecretAck()) {
            throw IOException("Телевизор не подтвердил PIN-код (${response.status})")
        }

        close()
    }

    fun close() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        serverCert = null
    }

    private fun bigIntToUnsignedBytes(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) {
            bytes.copyOfRange(1, bytes.size)
        } else {
            bytes
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val result = ByteArray(hex.length / 2)
        for (i in result.indices) {
            result[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }

    companion object {
        const val PAIRING_PORT = 6467
        private const val TIMEOUT_MS = 12_000

        fun defaultClientName(): String {
            val model = Build.MODEL.ifBlank { "Телефон" }
            return "TV Клавиатура ($model)"
        }
    }
}
