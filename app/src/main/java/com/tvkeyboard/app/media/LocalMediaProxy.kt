package com.tvkeyboard.app.media

import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight local HTTP proxy running on the phone's Wi-Fi interface.
 *
 * Injects captured Referer / Origin / Cookie / User-Agent headers into upstream
 * video requests and rewrites HLS (.m3u8) playlists so the TV (Chromecast or browser)
 * can play protected video streams without 403 errors or CORS issues.
 */
class LocalMediaProxy {

    private val streams = ConcurrentHashMap<String, DetectedStream>()
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val port: Int
        get() = serverSocket?.localPort ?: 0

    @Synchronized
    fun ensureStarted(scope: CoroutineScope): Int {
        val existing = serverSocket
        if (existing != null && !existing.isClosed) return existing.localPort

        val socket = ServerSocket(0)
        serverSocket = socket
        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    launch(Dispatchers.IO) {
                        handleClient(client)
                    }
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }
        return socket.localPort
    }

    fun registerStream(stream: DetectedStream, scope: CoroutineScope): ProxiedEndpoints? {
        val listenPort = ensureStarted(scope)
        val lanIp = findLanIpv4() ?: return null
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        streams[id] = stream
        // Keep registry bounded
        if (streams.size > 20) {
            streams.keys.firstOrNull { it != id }?.let { streams.remove(it) }
        }
        val ext = when {
            stream.isHls -> ".m3u8"
            stream.url.contains(".mpd", ignoreCase = true) -> ".mpd"
            stream.url.contains(".webm", ignoreCase = true) -> ".webm"
            else -> ".mp4"
        }
        val base = "http://$lanIp:$listenPort"
        return ProxiedEndpoints(
            streamUrl = "$base/play/$id$ext",
            playerPageUrl = "$base/player/$id"
        )
    }

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        streams.clear()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 30_000
            val reader = BufferedReader(InputStreamReader(BufferedInputStream(client.inputStream), StandardCharsets.ISO_8859_1))
            val out = BufferedOutputStream(client.outputStream)

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]

            val reqHeaders = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    reqHeaders[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                writeSimpleResponse(out, 204, "No Content", "text/plain", ByteArray(0))
                return
            }

            val hostHeader = reqHeaders["host"] ?: "${findLanIpv4() ?: "127.0.0.1"}:$port"
            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")

            when {
                path.startsWith("/play/") -> {
                    val id = path.removePrefix("/play/").substringBefore('.')
                    val stream = streams[id]
                    if (stream == null) {
                        writeSimpleResponse(out, 404, "Not Found", "text/plain", "Stream not found".toByteArray())
                        return
                    }
                    proxyUrl(stream.url, id, stream, reqHeaders, method, hostHeader, out)
                }

                path == "/seg" -> {
                    val params = parseQuery(query)
                    val id = params["id"].orEmpty()
                    val encoded = params["u"].orEmpty()
                    val stream = streams[id]
                    val targetUrl = decodeBase64Url(encoded)
                    if (stream == null || targetUrl.isNullOrBlank()) {
                        writeSimpleResponse(out, 404, "Not Found", "text/plain", "Segment not found".toByteArray())
                        return
                    }
                    proxyUrl(targetUrl, id, stream, reqHeaders, method, hostHeader, out)
                }

                path.startsWith("/player/") -> {
                    val id = path.removePrefix("/player/").substringBefore('/')
                    val stream = streams[id]
                    if (stream == null) {
                        writeSimpleResponse(out, 404, "Not Found", "text/plain", "Not found".toByteArray())
                        return
                    }
                    val ext = if (stream.isHls) ".m3u8" else ".mp4"
                    val html = buildHtmlPlayer("http://$hostHeader/play/$id$ext", stream.isHls, stream.title)
                    writeSimpleResponse(out, 200, "OK", "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
                }

                else -> {
                    writeSimpleResponse(out, 404, "Not Found", "text/plain", "Not found".toByteArray())
                }
            }
        }
    }

    private fun proxyUrl(
        upstreamUrl: String,
        streamId: String,
        meta: DetectedStream,
        clientHeaders: Map<String, String>,
        method: String,
        proxyHost: String,
        out: OutputStream
    ) {
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = upstreamUrl
            var redirects = 0
            while (true) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = if (method == "HEAD") "HEAD" else "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    if (meta.userAgent.isNotBlank()) setRequestProperty("User-Agent", meta.userAgent)
                    if (meta.referer.isNotBlank()) setRequestProperty("Referer", meta.referer)
                    if (meta.origin.isNotBlank()) setRequestProperty("Origin", meta.origin)
                    if (meta.cookies.isNotBlank()) setRequestProperty("Cookie", meta.cookies)
                    clientHeaders["range"]?.let { setRequestProperty("Range", it) }
                }
                val code = c.responseCode
                if (code in 301..308 && redirects < 5) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc.isNullOrBlank()) {
                        writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", "Empty redirect".toByteArray())
                        return
                    }
                    currentUrl = resolveUri(currentUrl, loc)
                    redirects++
                    continue
                }
                conn = c
                break
            }

            val activeConn = conn ?: return
            val statusCode = activeConn.responseCode
            val statusMsg = activeConn.responseMessage ?: "OK"
            val upstreamType = activeConn.contentType ?: DetectedStream.guessContentType(currentUrl)
            val isM3u8 = upstreamType.contains("mpegurl", ignoreCase = true) ||
                currentUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

            if (isM3u8 && statusCode in 200..299 && method != "HEAD") {
                val rawBody = activeConn.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
                val rewritten = rewriteM3u8(rawBody, currentUrl, streamId, proxyHost)
                val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                writeSimpleResponse(out, 200, "OK", "application/vnd.apple.mpegurl; charset=utf-8", bytes)
                return
            }

            val headers = buildString {
                append("HTTP/1.1 $statusCode $statusMsg\r\n")
                append("Content-Type: $upstreamType\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Headers: Range, Content-Type\r\n")
                append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n")
                activeConn.getHeaderField("Content-Length")?.let { append("Content-Length: $it\r\n") }
                activeConn.getHeaderField("Content-Range")?.let { append("Content-Range: $it\r\n") }
                activeConn.getHeaderField("Accept-Ranges")?.let { append("Accept-Ranges: $it\r\n") }
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
            if (method != "HEAD") {
                val stream = if (statusCode in 200..399) activeConn.inputStream else activeConn.errorStream
                stream?.use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            out.flush()
        } catch (e: Exception) {
            try {
                writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", (e.message ?: "Proxy error").toByteArray())
            } catch (_: Exception) {
            }
        } finally {
            conn?.disconnect()
        }
    }

    private fun rewriteM3u8(content: String, baseUrl: String, streamId: String, proxyHost: String): String {
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        return content.lineSequence().map { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> {
                    uriAttrRegex.replace(line) { m ->
                        val abs = resolveUri(baseUrl, m.groupValues[1])
                        """URI="${buildSegUrl(proxyHost, streamId, abs)}""""
                    }
                }
                else -> {
                    val abs = resolveUri(baseUrl, trimmed)
                    buildSegUrl(proxyHost, streamId, abs)
                }
            }
        }.joinToString("\n")
    }

    private fun buildSegUrl(proxyHost: String, streamId: String, absoluteUrl: String): String {
        val encoded = Base64.encodeToString(
            absoluteUrl.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP
        )
        return "http://$proxyHost/seg?id=$streamId&u=$encoded"
    }

    private fun decodeBase64Url(value: String): String? = try {
        String(Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP), StandardCharsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    private fun resolveUri(base: String, relative: String): String = try {
        URI(base).resolve(relative).toString()
    } catch (_: Exception) {
        relative
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null
            else URLDecoder.decode(pair.substring(0, eq), "UTF-8") to
                URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
        }.toMap()
    }

    private fun writeSimpleResponse(
        out: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: ByteArray
    ) {
        val head = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Range, Content-Type\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(StandardCharsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
    }

    private fun buildHtmlPlayer(streamUrl: String, isHls: Boolean, title: String): String {
        val safeTitle = title.replace("<", "&lt;").replace(">", "&gt;").ifBlank { "TV Video" }
        val escapedUrl = streamUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        return """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>$safeTitle</title>
              <style>
                html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
                video{width:100vw;height:100vh;object-fit:contain;background:#000}
              </style>
              ${if (isHls) """<script src="https://cdn.jsdelivr.net/npm/hls.js@1"></script>""" else ""}
            </head>
            <body>
              <video id="v" controls autoplay playsinline></video>
              <script>
                const v = document.getElementById('v');
                const src = "$escapedUrl";
                if (${isHls} && window.Hls && Hls.isSupported()) {
                  const hls = new Hls();
                  hls.loadSource(src);
                  hls.attachMedia(v);
                  hls.on(Hls.Events.MANIFEST_PARSED, () => v.play().catch(()=>{}));
                } else {
                  v.src = src;
                  v.play().catch(()=>{});
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun findLanIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            var fallback: String? = null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (name.startsWith("wlan") || name.startsWith("eth")) return ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback
        } catch (_: Exception) {
            null
        }
    }
}

data class ProxiedEndpoints(
    val streamUrl: String,
    val playerPageUrl: String
)
