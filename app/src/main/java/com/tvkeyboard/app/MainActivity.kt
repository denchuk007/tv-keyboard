package com.tvkeyboard.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material.icons.filled.SubdirectoryArrowLeft
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.atv.remote.RemoteProto.RemoteKeyCode
import com.tvkeyboard.app.ui.ConnectionPhase
import com.tvkeyboard.app.ui.MainUiState
import com.tvkeyboard.app.ui.TvStrings
import com.tvkeyboard.app.ui.TvViewModel
import com.tvkeyboard.app.ui.theme.TvKeyboardTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TvKeyboardRoot()
        }
    }
}

@Composable
fun TvKeyboardRoot(vm: TvViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    TvKeyboardTheme(themePreference = state.theme) {
        TvKeyboardApp(state = state, vm = vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvKeyboardApp(state: MainUiState, vm: TvViewModel) {
    val str = remember(state.language) { TvStrings.resolve(state.language) }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(state.errorMessage, state.statusMessage) {
        val message = state.errorMessage ?: state.statusMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            vm.clearMessages()
        }
    }

    if (showSettings) {
        SettingsDialog(
            str = str,
            currentLanguage = state.language,
            currentTheme = state.theme,
            onLanguageSelected = { vm.setLanguage(it) },
            onThemeSelected = { vm.setTheme(it) },
            onCheckUpdates = { vm.checkForUpdates() },
            onDismiss = { showSettings = false }
        )
    }

    val pairingPhase = state.phase as? ConnectionPhase.PairingRequired
    if (pairingPhase != null) {
        PinPairingDialog(
            str = str,
            tvName = pairingPhase.name,
            tvHost = pairingPhase.host,
            errorText = pairingPhase.pinError,
            isSubmitting = state.isSubmittingPin,
            onSubmit = { vm.submitPin(it) },
            onCancel = { vm.cancelPairing() }
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Tv,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = str.appTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            val subtitle = when (val phase = state.phase) {
                                is ConnectionPhase.Connected -> str.connectedTo(phase.name)
                                is ConnectionPhase.Connecting -> str.connectingTo(phase.name)
                                is ConnectionPhase.PairingRequired -> str.waitingPin
                                is ConnectionPhase.Disconnected -> str.disconnected
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.phase is ConnectionPhase.Connected) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    if (state.phase is ConnectionPhase.Connected) {
                        IconButton(onClick = { vm.disconnect() }) {
                            Icon(Icons.Default.LinkOff, contentDescription = str.disconnect)
                        }
                    } else if (state.phase is ConnectionPhase.Disconnected) {
                        IconButton(onClick = { vm.restartDiscovery() }) {
                            Icon(Icons.Default.Refresh, contentDescription = str.refresh)
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = str.settings)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val update = state.updateInfo
            if (update != null) {
                val pct = state.updateDownloadPct
                Button(
                    onClick = {
                        if (update.downloadUrl.endsWith(".apk", ignoreCase = true)) {
                            vm.downloadAndInstallUpdate(str.updateInstallPerm)
                        } else {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl)))
                        }
                    },
                    enabled = pct == null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    if (pct != null) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str.updateDownloading(pct), fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str.updateAvailable(update.latestTag), fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (val phase = state.phase) {
                    is ConnectionPhase.Connected -> ConnectedScreen(str = str, state = state, vm = vm)
                    is ConnectionPhase.Connecting -> ConnectingScreen(
                        str = str,
                        name = phase.name,
                        host = phase.host
                    ) { vm.disconnect() }
                    else -> ConnectScreen(str = str, state = state, vm = vm)
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    str: TvStrings,
    currentLanguage: String,
    currentTheme: String,
    onLanguageSelected: (String) -> Unit,
    onThemeSelected: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str.settings) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(str.languageLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = currentLanguage == "system",
                        onClick = { onLanguageSelected("system") },
                        label = { Text(str.optSystem, maxLines = 1) }
                    )
                    FilterChip(
                        selected = currentLanguage == "en",
                        onClick = { onLanguageSelected("en") },
                        label = { Text("EN") }
                    )
                    FilterChip(
                        selected = currentLanguage == "ru",
                        onClick = { onLanguageSelected("ru") },
                        label = { Text("RU") }
                    )
                }

                Text(str.themeLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = currentTheme == "system",
                        onClick = { onThemeSelected("system") },
                        label = { Text(str.optThemeSystem, maxLines = 1) }
                    )
                    FilterChip(
                        selected = currentTheme == "light",
                        onClick = { onThemeSelected("light") },
                        label = { Text(str.optLight, maxLines = 1) }
                    )
                    FilterChip(
                        selected = currentTheme == "dark",
                        onClick = { onThemeSelected("dark") },
                        label = { Text(str.optDark, maxLines = 1) }
                    )
                }

                OutlinedButton(
                    onClick = onCheckUpdates,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(str.checkUpdates)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(str.save)
            }
        }
    )
}

@Composable
private fun ConnectingScreen(str: TvStrings, name: String, host: String, onCancel: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(text = str.connectingTo(name), style = MaterialTheme.typography.titleMedium)
        Text(text = host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) {
            Text(str.cancel)
        }
    }
}

@Composable
private fun ConnectScreen(str: TvStrings, state: MainUiState, vm: TvViewModel) {
    var manualIp by remember { mutableStateOf(state.lastTv?.host ?: "") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = str.connectWifiTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = str.connectWifiHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text(str.tvIpLabel) },
                        placeholder = { Text("192.168.1.50") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { vm.connectToTv(manualIp) })
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { vm.connectToTv(manualIp) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = manualIp.isNotBlank()
                    ) {
                        Text(str.connect)
                    }
                }
            }
        }

        val last = state.lastTv
        if (last != null) {
            item {
                Text(
                    text = str.lastDevice,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            item {
                TvListItem(
                    selectLabel = str.select,
                    name = last.name,
                    host = last.host,
                    onClick = { vm.connectToTv(last.host, last.name) }
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = str.foundTvs,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.isScanning) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = str.scanning,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (state.discoveredTvs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = str.noneFound,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(state.discoveredTvs, key = { it.host }) { tv ->
                TvListItem(
                    selectLabel = str.select,
                    name = tv.name,
                    host = tv.host,
                    onClick = { vm.connectToTv(tv.host, tv.name) }
                )
            }
        }
    }
}

@Composable
private fun TvListItem(selectLabel: String, name: String, host: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Tv,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = host,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = selectLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun ConnectedScreen(str: TvStrings, state: MainUiState, vm: TvViewModel) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = str.textInputTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (state.remoteState.textFieldLabel.isNotBlank()) {
                        Text(
                            text = state.remoteState.textFieldLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = state.inputText,
                    onValueChange = { vm.onInputChanged(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(str.textInputPlaceholder) },
                    minLines = 2,
                    maxLines = 4,
                    trailingIcon = {
                        if (state.inputText.isNotEmpty()) {
                            IconButton(onClick = { vm.clearInput() }) {
                                Icon(Icons.Default.Clear, contentDescription = str.clear)
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(onSend = { vm.sendCurrentText(pressEnterAfter = true) })
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { vm.sendCurrentText(pressEnterAfter = false) },
                        modifier = Modifier.weight(1f),
                        enabled = state.inputText.isNotEmpty()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(str.send)
                    }
                    FilledTonalButton(
                        onClick = { vm.sendCurrentText(pressEnterAfter = true) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.SubdirectoryArrowLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("+ Enter")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val pasted = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!pasted.isNullOrEmpty()) vm.onInputChanged(state.inputText + pasted)
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = str.paste)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_DEL) }) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = str.backspace)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_SPACE) }) {
                        Icon(Icons.Default.SpaceBar, contentDescription = str.space)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_ENTER) }) {
                        Icon(Icons.Default.SubdirectoryArrowLeft, contentDescription = "Enter")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = str.liveTyping, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = str.liveTypingSub,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = state.liveTyping, onCheckedChange = { vm.toggleLiveTyping(it) })
                }
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_POWER) }) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = str.power, tint = MaterialTheme.colorScheme.error)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_SEARCH) }) {
                        Icon(Icons.Default.Search, contentDescription = str.search)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_BACK) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str.back)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_HOME) }) {
                        Icon(Icons.Default.Home, contentDescription = str.home)
                    }
                }

                IconButton(
                    onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_DPAD_UP) },
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = str.up, modifier = Modifier.size(32.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_DPAD_LEFT) },
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(Icons.Default.KeyboardArrowLeft, contentDescription = str.left, modifier = Modifier.size(32.dp))
                    }
                    Button(
                        onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_DPAD_CENTER) },
                        shape = CircleShape,
                        modifier = Modifier.size(64.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("OK", fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_DPAD_RIGHT) },
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(Icons.Default.KeyboardArrowRight, contentDescription = str.right, modifier = Modifier.size(32.dp))
                    }
                }

                IconButton(
                    onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_DPAD_DOWN) },
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = str.down, modifier = Modifier.size(32.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_VOLUME_DOWN) }) {
                        Icon(Icons.Default.VolumeDown, contentDescription = str.volDown)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_VOLUME_MUTE) }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = str.volMute)
                    }
                    FilledTonalIconButton(onClick = { vm.sendKey(RemoteKeyCode.KEYCODE_VOLUME_UP) }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = str.volUp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinPairingDialog(
    str: TvStrings,
    tvName: String,
    tvHost: String,
    errorText: String?,
    isSubmitting: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit
) {
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onCancel() },
        title = { Text(str.pinDialogTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = str.pinDialogBody(tvName, tvHost), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { value ->
                        pin = value.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                    },
                    label = { Text(str.pinLabel) },
                    placeholder = { Text("A1B2C3") },
                    singleLine = true,
                    isError = errorText != null,
                    supportingText = errorText?.let { err -> { Text(err) } },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (pin.length == 6 && !isSubmitting) onSubmit(pin) }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = pin.length == 6 && !isSubmitting
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(str.confirm)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !isSubmitting) {
                Text(str.cancel)
            }
        }
    )
}
