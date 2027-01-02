package com.tvkeyboard.app.media

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tvkeyboard.app.ui.TvStrings
import org.json.JSONObject
import java.io.ByteArrayInputStream

private const val DESKTOP_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MediaBrowserOverlay(
    str: TvStrings,
    initialUrl: String,
    isCasting: Boolean,
    onCastStream: (DetectedStream, Boolean) -> Unit,
    onOpenInTvBrowser: (DetectedStream, Boolean) -> Unit,
    onOpenPageOnTv: (String) -> Unit,
    onClose: () -> Unit
) {
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var urlInput by remember { mutableStateOf(initialUrl) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var loadProgress by remember { mutableIntStateOf(0) }
    var iframeUrl by remember { mutableStateOf("") }
    var streamsExpanded by remember { mutableStateOf(false) }
    var useProxy by remember { mutableStateOf(false) }

    val detectedStreams = remember { mutableStateListOf<DetectedStream>() }
    val detectedSeasons = remember { mutableStateListOf<DetectedSeason>() }
    val detectedEpisodes = remember { mutableStateListOf<DetectedEpisode>() }
    var selectedSeasonIndex by remember { mutableIntStateOf(0) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun addStream(stream: DetectedStream) {
        val existingIdx = detectedStreams.indexOfFirst { it.url == stream.url }
        if (existingIdx >= 0) {
            // Update if newer capture has richer headers
            if (detectedStreams[existingIdx].referer.isBlank() && stream.referer.isNotBlank()) {
                detectedStreams[existingIdx] = stream
            }
        } else {
            detectedStreams.add(0, stream)
            if (detectedStreams.size > 15) detectedStreams.removeAt(detectedStreams.lastIndex)
        }
    }

    fun triggerScan(delayMs: Long = 0L) {
        val run = Runnable {
            webViewRef?.evaluateJavascript(MediaExtractorScripts.SCAN_JS, null)
        }
        if (delayMs > 0) mainHandler.postDelayed(run, delayMs) else mainHandler.post(run)
    }

    fun loadUrl(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        urlInput = normalized
        currentUrl = normalized
        detectedStreams.clear()
        detectedSeasons.clear()
        detectedEpisodes.clear()
        iframeUrl = ""
        selectedSeasonIndex = 0
        webViewRef?.loadUrl(normalized)
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.removeJavascriptInterface("TvMediaBridge")
                wv.destroy()
            }
            webViewRef = null
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            // Top bar with URL input
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = str.cancel)
                }
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("https://...") },
                    textStyle = MaterialTheme.typography.bodySmall,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { loadUrl(urlInput) })
                )
                IconButton(onClick = {
                    webViewRef?.let { if (it.canGoBack()) it.goBack() }
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str.back)
                }
                IconButton(onClick = {
                    webViewRef?.reload()
                    triggerScan(1200)
                }) {
                    Icon(Icons.Default.Refresh, contentDescription = str.refresh)
                }
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Native Season / Episode picker bar (shown automatically whenever detected)
            val activeSeasonEpisodes = detectedSeasons.getOrNull(selectedSeasonIndex)?.episodes
                ?.takeIf { it.isNotEmpty() } ?: detectedEpisodes

            if (detectedSeasons.isNotEmpty() || activeSeasonEpisodes.isNotEmpty() || iframeUrl.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (detectedSeasons.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(detectedSeasons) { idx, season ->
                                FilterChip(
                                    selected = idx == selectedSeasonIndex,
                                    onClick = {
                                        selectedSeasonIndex = idx
                                        val sel = season.domSelector
                                        if (!sel.isNullOrBlank()) {
                                            webViewRef?.evaluateJavascript(
                                                MediaExtractorScripts.buildClickDomJs(sel, season.domIndex),
                                                null
                                            )
                                            triggerScan(1000)
                                        }
                                    },
                                    label = { Text(season.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }

                    if (activeSeasonEpisodes.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(activeSeasonEpisodes, key = { it.id }) { ep ->
                                FilterChip(
                                    selected = ep.isSelected,
                                    onClick = {
                                        if (!ep.streamUrl.isNullOrBlank()) {
                                            val cookies = CookieManager.getInstance().getCookie(ep.streamUrl).orEmpty()
                                            val stream = DetectedStream(
                                                url = ep.streamUrl,
                                                title = "${pageTitle.ifBlank { "Видео" }} — ${ep.title}",
                                                referer = currentUrl,
                                                userAgent = DESKTOP_MOBILE_UA,
                                                cookies = cookies
                                            )
                                            addStream(stream)
                                            streamsExpanded = true
                                        } else if (!ep.domSelector.isNullOrBlank()) {
                                            webViewRef?.evaluateJavascript(
                                                MediaExtractorScripts.buildClickDomJs(ep.domSelector, ep.domIndex),
                                                null
                                            )
                                            triggerScan(1200)
                                        }
                                    },
                                    label = { Text(ep.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }

                    if (iframeUrl.isNotBlank() && detectedStreams.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = str.mediaPlayerFrameFound,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { loadUrl(iframeUrl) }) {
                                Text(str.mediaOpenFrame)
                            }
                        }
                    }
                }
                HorizontalDivider()
            }

            // Embedded WebView (universal fallback + live sniffer)
            Box(modifier = Modifier.weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                userAgentString = DESKTOP_MOBILE_UA
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                builtInZoomControls = true
                                displayZoomControls = false
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onStreamFound(url: String, referer: String, title: String) {
                                        if (!MediaExtractorScripts.isMediaStreamUrl(url)) return
                                        val cookies = CookieManager.getInstance().getCookie(url).orEmpty()
                                        val origin = extractOrigin(referer)
                                        mainHandler.post {
                                            addStream(
                                                DetectedStream(
                                                    url = url,
                                                    title = title.ifBlank { pageTitle },
                                                    referer = referer,
                                                    origin = origin,
                                                    userAgent = DESKTOP_MOBILE_UA,
                                                    cookies = cookies
                                                )
                                            )
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onPageScanned(jsonStr: String) {
                                        mainHandler.post {
                                            try {
                                                val obj = JSONObject(jsonStr)
                                                val t = obj.optString("title")
                                                if (t.isNotBlank()) pageTitle = t

                                                val foundIframe = obj.optString("iframeUrl")
                                                if (foundIframe.isNotBlank() && foundIframe != currentUrl) {
                                                    iframeUrl = foundIframe
                                                }

                                                val streamsArr = obj.optJSONArray("streams")
                                                if (streamsArr != null) {
                                                    for (i in 0 until streamsArr.length()) {
                                                        val u = streamsArr.optString(i)
                                                        if (MediaExtractorScripts.isMediaStreamUrl(u)) {
                                                            addStream(
                                                                DetectedStream(
                                                                    url = u,
                                                                    title = pageTitle,
                                                                    referer = currentUrl,
                                                                    origin = extractOrigin(currentUrl),
                                                                    userAgent = DESKTOP_MOBILE_UA,
                                                                    cookies = CookieManager.getInstance().getCookie(u).orEmpty()
                                                                )
                                                            )
                                                        }
                                                    }
                                                }

                                                val seasonsArr = obj.optJSONArray("seasons")
                                                if (seasonsArr != null && seasonsArr.length() > 0) {
                                                    val parsedSeasons = mutableListOf<DetectedSeason>()
                                                    for (i in 0 until seasonsArr.length()) {
                                                        val sObj = seasonsArr.getJSONObject(i)
                                                        val epList = mutableListOf<DetectedEpisode>()
                                                        val epArr = sObj.optJSONArray("episodes")
                                                        if (epArr != null) {
                                                            for (j in 0 until epArr.length()) {
                                                                val eObj = epArr.getJSONObject(j)
                                                                epList.add(
                                                                    DetectedEpisode(
                                                                        id = eObj.optString("id", "s${i}_e$j"),
                                                                        title = eObj.optString("title", "${j + 1}"),
                                                                        seasonIndex = i,
                                                                        streamUrl = eObj.optString("streamUrl").takeIf { it.isNotBlank() },
                                                                        domSelector = eObj.optString("domSelector").takeIf { it.isNotBlank() },
                                                                        domIndex = eObj.optInt("domIndex", -1),
                                                                        isSelected = eObj.optBoolean("selected", false)
                                                                    )
                                                                )
                                                            }
                                                        }
                                                        parsedSeasons.add(
                                                            DetectedSeason(
                                                                id = sObj.optString("id", "s_$i"),
                                                                title = sObj.optString("title", "${i + 1}"),
                                                                episodes = epList,
                                                                domSelector = sObj.optString("domSelector").takeIf { it.isNotBlank() },
                                                                domIndex = sObj.optInt("domIndex", -1),
                                                                isSelected = sObj.optBoolean("selected", false)
                                                            )
                                                        )
                                                    }
                                                    detectedSeasons.clear()
                                                    detectedSeasons.addAll(parsedSeasons)
                                                    val activeIdx = parsedSeasons.indexOfFirst { it.isSelected }
                                                    if (activeIdx >= 0) selectedSeasonIndex = activeIdx
                                                }

                                                val epsArr = obj.optJSONArray("episodes")
                                                if (epsArr != null && epsArr.length() > 0) {
                                                    val parsedEps = mutableListOf<DetectedEpisode>()
                                                    for (i in 0 until epsArr.length()) {
                                                        val eObj = epsArr.getJSONObject(i)
                                                        parsedEps.add(
                                                            DetectedEpisode(
                                                                id = eObj.optString("id", "e_$i"),
                                                                title = eObj.optString("title", "${i + 1}"),
                                                                streamUrl = eObj.optString("streamUrl").takeIf { it.isNotBlank() },
                                                                domSelector = eObj.optString("domSelector").takeIf { it.isNotBlank() },
                                                                domIndex = eObj.optInt("domIndex", -1),
                                                                isSelected = eObj.optBoolean("selected", false)
                                                            )
                                                        )
                                                    }
                                                    detectedEpisodes.clear()
                                                    detectedEpisodes.addAll(parsedEps)
                                                }
                                            } catch (_: Exception) {
                                            }
                                        }
                                    }
                                },
                                "TvMediaBridge"
                            )

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) pageTitle = title
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                        urlInput = url
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    triggerScan(300)
                                    triggerScan(1800)
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString() ?: return null
                                    if (MediaExtractorScripts.isBlockedAdUrl(reqUrl)) {
                                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                    }
                                    if (MediaExtractorScripts.isMediaStreamUrl(reqUrl)) {
                                        val headers = request.requestHeaders ?: emptyMap()
                                        val referer = headers["Referer"] ?: headers["referer"] ?: currentUrl
                                        val origin = headers["Origin"] ?: headers["origin"] ?: extractOrigin(referer)
                                        val ua = headers["User-Agent"] ?: headers["user-agent"] ?: DESKTOP_MOBILE_UA
                                        val cookies = CookieManager.getInstance().getCookie(reqUrl).orEmpty()
                                        mainHandler.post {
                                            addStream(
                                                DetectedStream(
                                                    url = reqUrl,
                                                    title = pageTitle,
                                                    referer = referer,
                                                    origin = origin,
                                                    userAgent = ua,
                                                    cookies = cookies
                                                )
                                            )
                                        }
                                    }
                                    return null
                                }
                            }

                            webViewRef = this
                            if (initialUrl.isNotBlank()) {
                                val start = if (initialUrl.contains("://")) initialUrl else "https://$initialUrl"
                                loadUrl(start)
                            }
                        }
                    }
                )
            }

            // Bottom detected streams tray
            HorizontalDivider()
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (detectedStreams.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = str.mediaWaitingHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            IconButton(onClick = { triggerScan(0) }) {
                                Icon(Icons.Default.Search, contentDescription = str.mediaRescan)
                            }
                            TextButton(onClick = { onOpenPageOnTv(currentUrl) }) {
                                Text(str.mediaOpenPageOnTv)
                            }
                        }
                    } else {
                        val topStream = detectedStreams.first()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { streamsExpanded = !streamsExpanded },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = str.mediaStreamsFound(detectedStreams.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = "${topStream.formatBadge}${if (topStream.qualityHint.isNotBlank()) " · ${topStream.qualityHint}" else ""} · ${topStream.url.substringAfter("://").take(38)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (detectedStreams.size > 1) {
                                Icon(
                                    imageVector = if (streamsExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                    contentDescription = null
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { onCastStream(topStream, useProxy) },
                                enabled = !isCasting,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                if (isCasting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Default.Cast, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(str.mediaSendToTv)
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = str.mediaProxyToggle,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (useProxy) str.mediaProxyBadge else str.mediaDirectBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (useProxy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = useProxy,
                                onCheckedChange = { useProxy = it }
                            )
                        }

                        if (streamsExpanded && detectedStreams.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(detectedStreams, key = { it.url }) { stream ->
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = if (stream.qualityHint.isNotBlank()) "${stream.formatBadge} ${stream.qualityHint}" else stream.formatBadge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = stream.url.substringAfter("://"),
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { onOpenInTvBrowser(stream, useProxy) },
                                                enabled = !isCasting
                                            ) {
                                                Icon(Icons.Default.OpenInBrowser, contentDescription = str.mediaOpenInBrowser)
                                            }
                                            IconButton(
                                                onClick = { onCastStream(stream, useProxy) },
                                                enabled = !isCasting
                                            ) {
                                                Icon(
                                                    Icons.Default.Cast,
                                                    contentDescription = str.mediaSendToTv,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun extractOrigin(url: String): String {
    return try {
        val u = java.net.URI(url)
        if (u.scheme != null && u.host != null) {
            val portPart = if (u.port > 0) ":${u.port}" else ""
            "${u.scheme}://${u.host}$portPart"
        } else ""
    } catch (_: Exception) {
        ""
    }
}
