package com.tvkeyboard.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.atv.remote.RemoteProto.RemoteKeyCode
import com.tvkeyboard.app.data.SavedTv
import com.tvkeyboard.app.data.TvPreferences
import com.tvkeyboard.app.discovery.DiscoveredTv
import com.tvkeyboard.app.discovery.TvDiscovery
import com.tvkeyboard.app.media.CastSender
import com.tvkeyboard.app.media.DetectedStream
import com.tvkeyboard.app.media.LocalMediaProxy
import com.tvkeyboard.app.protocol.CertificateManager
import com.tvkeyboard.app.protocol.PairingClient
import com.tvkeyboard.app.protocol.RemoteClient
import com.tvkeyboard.app.protocol.TvPlatform
import com.tvkeyboard.app.protocol.TvRemoteState
import com.tvkeyboard.app.protocol.WebOsClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLException

sealed class ConnectionPhase {
    data object Disconnected : ConnectionPhase()
    data class Connecting(val host: String, val name: String) : ConnectionPhase()
    data class PairingRequired(val host: String, val name: String, val pinError: String? = null) : ConnectionPhase()
    data class WebOsPrompt(val host: String, val name: String) : ConnectionPhase()
    data class Connected(
        val host: String,
        val name: String,
        val platform: TvPlatform = TvPlatform.ANDROID_TV
    ) : ConnectionPhase()
}

data class MainUiState(
    val phase: ConnectionPhase = ConnectionPhase.Disconnected,
    val remoteState: TvRemoteState = TvRemoteState(),
    val discoveredTvs: List<DiscoveredTv> = emptyList(),
    val isScanning: Boolean = false,
    val lastTv: SavedTv? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val inputText: String = "",
    val liveTyping: Boolean = false,
    val isSubmittingPin: Boolean = false,
    val language: String = "system",
    val theme: String = "system",
    val updateInfo: TvUpdateInfo? = null,
    val updateDownloadPct: Int? = null,
    val isCheckingUpdates: Boolean = false,
    val updateCheckedNoNew: Boolean = false,
    val isCasting: Boolean = false
)

class TvViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = TvPreferences(application)
    private val certificateManager = CertificateManager(application)
    private val pairingClient = PairingClient(certificateManager)
    private val discovery = TvDiscovery(application)
    private val mediaProxy = LocalMediaProxy()
    private val castSender = CastSender()

    @Volatile
    private var activePlatform: TvPlatform = TvPlatform.ANDROID_TV

    @Volatile
    private var pendingWebOsHost: String = ""

    @Volatile
    private var pendingWebOsName: String = ""

    private val webOsClient = WebOsClient(
        onPromptRequired = {
            _uiState.update {
                it.copy(phase = ConnectionPhase.WebOsPrompt(pendingWebOsHost, pendingWebOsName))
            }
        },
        onClientKeyIssued = { key ->
            if (pendingWebOsHost.isNotBlank()) {
                prefs.saveWebOsClientKey(pendingWebOsHost, key)
            }
        },
        onDisconnected = { reason ->
            _uiState.update { current ->
                if (activePlatform == TvPlatform.LG_WEBOS &&
                    (current.phase is ConnectionPhase.Connected ||
                        current.phase is ConnectionPhase.Connecting ||
                        current.phase is ConnectionPhase.WebOsPrompt)
                ) {
                    current.copy(
                        phase = ConnectionPhase.Disconnected,
                        errorMessage = reason
                    )
                } else {
                    current
                }
            }
        }
    )

    private val remoteClient = RemoteClient(
        certificateManager = certificateManager,
        onStateChanged = { remoteState ->
            _uiState.update { it.copy(remoteState = remoteState) }
        },
        onDisconnected = { reason ->
            _uiState.update { current ->
                if (current.phase is ConnectionPhase.Connected || current.phase is ConnectionPhase.Connecting) {
                    current.copy(
                        phase = ConnectionPhase.Disconnected,
                        errorMessage = reason
                    )
                } else {
                    current
                }
            }
        }
    )

    private val _uiState = MutableStateFlow(
        MainUiState(
            lastTv = prefs.getLastTv(),
            language = prefs.language,
            theme = prefs.theme
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var lastSentLiveText = ""
    private var lastUpdateCheckMs = 0L
    val currentVersion: String = TvUpdateChecker.getCurrentVersion(application)

    init {
        viewModelScope.launch {
            discovery.devices.collect { list ->
                _uiState.update { it.copy(discoveredTvs = list) }
            }
        }
        viewModelScope.launch {
            discovery.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanning = scanning) }
            }
        }
        startDiscovery()
        checkForUpdates()
    }

    fun setLanguage(preference: String) {
        prefs.language = preference
        _uiState.update { it.copy(language = preference) }
    }

    fun setTheme(preference: String) {
        prefs.theme = preference
        _uiState.update { it.copy(theme = preference) }
    }

    fun checkForUpdates(force: Boolean = true, showUpToDate: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheckMs < 15 * 60 * 1000L) return
        if (_uiState.value.isCheckingUpdates) return
        lastUpdateCheckMs = now
        if (showUpToDate) {
            _uiState.update { it.copy(isCheckingUpdates = true, updateCheckedNoNew = false) }
        }
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                TvUpdateChecker.check(getApplication())
            }
            _uiState.update {
                it.copy(
                    isCheckingUpdates = false,
                    updateInfo = info ?: it.updateInfo,
                    updateCheckedNoNew = showUpToDate && info == null
                )
            }
        }
    }

    fun downloadAndInstallUpdate(permHint: String) {
        val info = _uiState.value.updateInfo ?: return
        if (_uiState.value.updateDownloadPct != null) return
        _uiState.update { it.copy(updateDownloadPct = 0) }
        viewModelScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    TvUpdateChecker.downloadApk(getApplication(), info) { pct ->
                        _uiState.update { it.copy(updateDownloadPct = pct) }
                    }
                }
                _uiState.update { it.copy(updateDownloadPct = null) }
                val launched = TvUpdateChecker.installApk(getApplication(), apk)
                if (!launched) {
                    _uiState.update { it.copy(statusMessage = permHint) }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        updateDownloadPct = null,
                        errorMessage = e.message ?: "Update failed"
                    )
                }
            }
        }
    }

    fun startDiscovery() {
        discovery.start()
    }

    fun restartDiscovery() {
        discovery.stop()
        discovery.start()
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun connectToTv(host: String, name: String = host, platform: TvPlatform? = null) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Введите IP-адрес телевизора") }
            return
        }

        val displayName = name.ifBlank { cleanHost }
        clearMessages()

        viewModelScope.launch {
            _uiState.update { it.copy(phase = ConnectionPhase.Connecting(cleanHost, displayName)) }

            val resolvedPlatform = platform ?: detectPlatform(cleanHost)
            activePlatform = resolvedPlatform

            if (resolvedPlatform == TvPlatform.LG_WEBOS) {
                connectLgWebOs(cleanHost, displayName)
                return@launch
            }

            if (prefs.isPaired(cleanHost)) {
                try {
                    openRemoteSession(cleanHost, displayName)
                    return@launch
                } catch (_: SSLException) {
                    // Pairing was likely reset on the TV side -> fall back to pairing.
                    prefs.unmarkPaired(cleanHost)
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            phase = ConnectionPhase.Disconnected,
                            errorMessage = "Не удалось подключиться: ${e.message ?: "проверьте IP и Wi-Fi"}"
                        )
                    }
                    return@launch
                }
            }

            // Start pairing handshake on port 6467
            try {
                pairingClient.startPairing(cleanHost)
                _uiState.update {
                    it.copy(phase = ConnectionPhase.PairingRequired(cleanHost, displayName))
                }
            } catch (e: Exception) {
                pairingClient.close()
                _uiState.update {
                    it.copy(
                        phase = ConnectionPhase.Disconnected,
                        errorMessage = "Ошибка сопряжения с $cleanHost: ${e.message ?: "нет ответа на порту 6467"}"
                    )
                }
            }
        }
    }

    private suspend fun connectLgWebOs(host: String, name: String) {
        pendingWebOsHost = host
        pendingWebOsName = name
        try {
            val savedKey = prefs.getWebOsClientKey(host)
            webOsClient.connect(host, savedKey)
            prefs.saveLastTv(host, name, TvPlatform.LG_WEBOS)
            discovery.stop()
            lastSentLiveText = ""
            _uiState.update {
                it.copy(
                    phase = ConnectionPhase.Connected(host, name, TvPlatform.LG_WEBOS),
                    lastTv = SavedTv(host, name, TvPlatform.LG_WEBOS),
                    errorMessage = null
                )
            }
        } catch (e: Exception) {
            webOsClient.disconnect(silent = true)
            _uiState.update {
                it.copy(
                    phase = ConnectionPhase.Disconnected,
                    errorMessage = "Не удалось подключиться к LG webOS ($host): ${e.message ?: "проверьте Wi-Fi и LG Connect Apps"}"
                )
            }
        }
    }

    private suspend fun detectPlatform(host: String): TvPlatform = withContext(Dispatchers.IO) {
        coroutineScope {
            val androidProbe = async { isPortOpen(host, PairingClient.PAIRING_PORT) || isPortOpen(host, RemoteClient.REMOTE_PORT) }
            val lgProbe = async { isPortOpen(host, WebOsClient.PORT_WSS) || isPortOpen(host, WebOsClient.PORT_WS) }
            val isLg = lgProbe.await()
            val isAndroid = androidProbe.await()
            when {
                isLg && !isAndroid -> TvPlatform.LG_WEBOS
                else -> TvPlatform.ANDROID_TV
            }
        }
    }

    private fun isPortOpen(host: String, port: Int): Boolean {
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), 1500)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun submitPin(pin: String) {
        val phase = _uiState.value.phase as? ConnectionPhase.PairingRequired ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmittingPin = true,
                    phase = phase.copy(pinError = null)
                )
            }
            try {
                pairingClient.finishPairing(pin)
                prefs.markPaired(phase.host)
                prefs.saveLastTv(phase.host, phase.name)
                _uiState.update {
                    it.copy(
                        isSubmittingPin = false,
                        lastTv = SavedTv(phase.host, phase.name),
                        phase = ConnectionPhase.Connecting(phase.host, phase.name)
                    )
                }
                openRemoteSession(phase.host, phase.name)
            } catch (e: IllegalArgumentException) {
                _uiState.update {
                    it.copy(
                        isSubmittingPin = false,
                        phase = phase.copy(pinError = e.message)
                    )
                }
            } catch (e: Exception) {
                pairingClient.close()
                _uiState.update {
                    it.copy(
                        isSubmittingPin = false,
                        phase = ConnectionPhase.Disconnected,
                        errorMessage = "Ошибка подтверждения PIN: ${e.message ?: "попробуйте снова"}"
                    )
                }
            }
        }
    }

    fun cancelPairing() {
        pairingClient.close()
        webOsClient.disconnect(silent = true)
        _uiState.update {
            it.copy(
                phase = ConnectionPhase.Disconnected,
                isSubmittingPin = false
            )
        }
    }

    fun disconnect() {
        pairingClient.close()
        castSender.disconnect()
        remoteClient.disconnect(silent = true)
        webOsClient.disconnect(silent = true)
        lastSentLiveText = ""
        _uiState.update {
            it.copy(
                phase = ConnectionPhase.Disconnected,
                inputText = "",
                statusMessage = null
            )
        }
        startDiscovery()
    }

    private suspend fun activeSendText(text: String) {
        if (activePlatform == TvPlatform.LG_WEBOS) {
            webOsClient.sendText(text)
        } else {
            remoteClient.sendText(text)
        }
    }

    private suspend fun activeSendKey(keyCode: RemoteKeyCode) {
        if (activePlatform == TvPlatform.LG_WEBOS) {
            webOsClient.sendKey(keyCode)
        } else {
            remoteClient.sendKey(keyCode)
        }
    }

    private suspend fun activeLaunchAppLink(url: String) {
        if (activePlatform == TvPlatform.LG_WEBOS) {
            webOsClient.launchAppLink(url)
        } else {
            remoteClient.launchAppLink(url)
        }
    }

    fun onInputChanged(newText: String) {
        val live = _uiState.value.liveTyping
        _uiState.update { it.copy(inputText = newText) }
        if (!live) return

        val prev = lastSentLiveText
        if (newText == prev) return

        var common = 0
        val minLen = minOf(prev.length, newText.length)
        while (common < minLen && prev[common] == newText[common]) {
            common++
        }
        val deletions = prev.length - common
        val addition = newText.substring(common)
        lastSentLiveText = newText

        viewModelScope.launch {
            try {
                repeat(deletions) {
                    activeSendKey(RemoteKeyCode.KEYCODE_DEL)
                }
                if (addition.isNotEmpty()) {
                    activeSendText(addition)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Ошибка ввода: ${e.message}") }
            }
        }
    }

    fun toggleLiveTyping(enabled: Boolean) {
        lastSentLiveText = if (enabled) _uiState.value.inputText else ""
        _uiState.update { it.copy(liveTyping = enabled) }
    }

    fun sendCurrentText(pressEnterAfter: Boolean = false, clearAfter: Boolean = true) {
        val text = _uiState.value.inputText
        if (text.isEmpty()) {
            if (pressEnterAfter) sendKey(RemoteKeyCode.KEYCODE_ENTER)
            return
        }
        viewModelScope.launch {
            try {
                activeSendText(text)
                if (pressEnterAfter) {
                    activeSendKey(RemoteKeyCode.KEYCODE_ENTER)
                }
                if (clearAfter) {
                    lastSentLiveText = ""
                    _uiState.update {
                        it.copy(
                            inputText = "",
                            statusMessage = "Отправлено"
                        )
                    }
                } else {
                    lastSentLiveText = text
                    _uiState.update { it.copy(statusMessage = "Отправлено") }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Не удалось отправить: ${e.message}") }
            }
        }
    }

    fun clearInput() {
        lastSentLiveText = ""
        _uiState.update { it.copy(inputText = "") }
    }

    fun sendKey(keyCode: RemoteKeyCode) {
        viewModelScope.launch {
            try {
                activeSendKey(keyCode)
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Ошибка отправки клавиши: ${e.message}") }
            }
        }
    }

    fun openLink(rawUrl: String) {
        val str = TvStrings.resolve(_uiState.value.language)
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = str.linkEmpty) }
            return
        }
        val normalized = when {
            trimmed.contains("://") -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> {
                _uiState.update { it.copy(errorMessage = str.linkInvalid) }
                return
            }
        }
        viewModelScope.launch {
            try {
                activeLaunchAppLink(normalized)
                _uiState.update { it.copy(statusMessage = str.linkSent) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(errorMessage = "${str.linkSendError}: ${e.message ?: ""}".trimEnd(':', ' '))
                }
            }
        }
    }

    fun castStreamToTv(stream: DetectedStream, useProxy: Boolean = false) {
        val str = TvStrings.resolve(_uiState.value.language)
        val connected = _uiState.value.phase as? ConnectionPhase.Connected ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isCasting = true) }
            try {
                if (useProxy) {
                    val endpoints = mediaProxy.registerStream(stream, viewModelScope)
                    if (endpoints == null) {
                        _uiState.update { it.copy(isCasting = false, errorMessage = str.mediaNoLanIp) }
                        return@launch
                    }
                    try {
                        castSender.castMedia(
                            tvHost = connected.host,
                            mediaUrl = endpoints.streamUrl,
                            contentType = stream.contentType,
                            title = stream.title,
                            scope = viewModelScope
                        )
                        _uiState.update { it.copy(isCasting = false, statusMessage = str.mediaCastProxyStarted) }
                    } catch (_: Exception) {
                        activeLaunchAppLink(endpoints.playerPageUrl)
                        _uiState.update { it.copy(isCasting = false, statusMessage = str.mediaOpenedViaProxy) }
                    }
                } else {
                    try {
                        castSender.castMedia(
                            tvHost = connected.host,
                            mediaUrl = stream.url,
                            contentType = stream.contentType,
                            title = stream.title,
                            scope = viewModelScope
                        )
                        _uiState.update { it.copy(isCasting = false, statusMessage = str.mediaCastStarted) }
                    } catch (_: Exception) {
                        activeLaunchAppLink(stream.url)
                        _uiState.update { it.copy(isCasting = false, statusMessage = str.mediaOpenedViaProxy) }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCasting = false,
                        errorMessage = "${str.linkSendError}: ${e.message ?: ""}".trimEnd(':', ' ')
                    )
                }
            }
        }
    }

    fun openStreamInTvBrowser(stream: DetectedStream, useProxy: Boolean = false) {
        val str = TvStrings.resolve(_uiState.value.language)
        viewModelScope.launch {
            _uiState.update { it.copy(isCasting = true) }
            try {
                if (useProxy) {
                    val endpoints = mediaProxy.registerStream(stream, viewModelScope)
                    if (endpoints == null) {
                        _uiState.update { it.copy(isCasting = false, errorMessage = str.mediaNoLanIp) }
                        return@launch
                    }
                    activeLaunchAppLink(endpoints.playerPageUrl)
                } else {
                    activeLaunchAppLink(stream.url)
                }
                _uiState.update { it.copy(isCasting = false, statusMessage = str.mediaOpenedViaProxy) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCasting = false,
                        errorMessage = "${str.linkSendError}: ${e.message ?: ""}".trimEnd(':', ' ')
                    )
                }
            }
        }
    }

    private suspend fun openRemoteSession(host: String, name: String) {
        activePlatform = TvPlatform.ANDROID_TV
        remoteClient.connect(host = host, scope = viewModelScope)
        prefs.saveLastTv(host, name, TvPlatform.ANDROID_TV)
        discovery.stop()
        lastSentLiveText = ""
        _uiState.update {
            it.copy(
                phase = ConnectionPhase.Connected(host, name, TvPlatform.ANDROID_TV),
                lastTv = SavedTv(host, name, TvPlatform.ANDROID_TV),
                errorMessage = null
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        discovery.stop()
        pairingClient.close()
        castSender.disconnect()
        mediaProxy.stop()
        remoteClient.disconnect(silent = true)
        webOsClient.disconnect(silent = true)
    }
}
