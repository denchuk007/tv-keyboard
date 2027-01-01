package com.tvkeyboard.app.protocol

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Reads and writes base-128 varint length-prefixed protobuf messages
 * as used by the Android TV Remote Protocol v2 (both pairing and remote ports).
 */
object VarintIO {

    private const val MAX_MESSAGE_SIZE = 1024 * 1024 // 1 MB safety limit

    @Synchronized
    fun writeDelimitedMessage(out: OutputStream, payload: ByteArray) {
        var value = payload.size
        while (value and 0x7F.inv() != 0) {
            out.write((value and 0x7F) or 0x80)
            value = value ushr 7
        }
        out.write(value and 0x7F)
        out.write(payload)
        out.flush()
    }

    fun readDelimitedMessage(input: InputStream): ByteArray {
        val length = readVarint32(input)
        if (length < 0 || length > MAX_MESSAGE_SIZE) {
            throw IOException("Invalid protobuf message length: $length")
        }
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read == -1) {
                throw EOFException("Stream ended unexpectedly while reading $length bytes (got $offset)")
            }
            offset += read
        }
        return buffer
    }

    private fun readVarint32(input: InputStream): Int {
        var result = 0
        var shift = 0
        while (shift < 32) {
            val b = input.read()
            if (b == -1) {
                throw EOFException("Stream ended while reading varint length")
            }
            result = result or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) {
                return result
            }
            shift += 7
        }
        throw IOException("Malformed varint32")
    }
}
