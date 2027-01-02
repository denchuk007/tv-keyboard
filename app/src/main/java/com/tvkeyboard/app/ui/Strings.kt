package com.tvkeyboard.app.ui

import java.util.Locale

class TvStrings(val isRu: Boolean) {
    val appTitle get() = if (isRu) "TV Клавиатура" else "TV Keyboard"
    fun connectedTo(name: String) = if (isRu) "Подключено: $name" else "Connected: $name"
    fun connectingTo(name: String) = if (isRu) "Подключение к $name..." else "Connecting to $name..."
    val waitingPin get() = if (isRu) "Ожидание PIN-кода..." else "Waiting for PIN..."
    val waitingLgConfirm get() = if (isRu) "Подтвердите на LG TV..." else "Confirm on LG TV..."
    val disconnected get() = if (isRu) "Не подключено" else "Disconnected"
    val disconnect get() = if (isRu) "Отключиться" else "Disconnect"
    val refresh get() = if (isRu) "Обновить поиск" else "Refresh discovery"
    val exit get() = if (isRu) "Выход" else "Exit"
    val settings get() = if (isRu) "Настройки" else "Settings"
    val cancel get() = if (isRu) "Отмена" else "Cancel"
    val save get() = if (isRu) "Сохранить" else "Save"
    val confirm get() = if (isRu) "Подтвердить" else "Confirm"
    val select get() = if (isRu) "Выбрать" else "Select"
    val clear get() = if (isRu) "Очистить" else "Clear"

    val connectWifiTitle get() = if (isRu) "Подключение по Wi-Fi" else "Connect over Wi-Fi"
    val connectWifiHint get() = if (isRu)
        "Телефон и телевизор должны быть в одной Wi-Fi сети. На ТВ ничего устанавливать не нужно."
    else
        "Keep your phone and TV on the same Wi-Fi network. Nothing needs to be installed on the TV."
    val tvIpLabel get() = if (isRu) "IP-адрес телевизора" else "TV IP address"
    val connect get() = if (isRu) "Подключиться" else "Connect"
    val lastDevice get() = if (isRu) "Последнее устройство" else "Last device"
    val foundTvs get() = if (isRu) "Найденные телевизоры" else "Discovered TVs"
    val scanning get() = if (isRu) "Поиск..." else "Scanning..."
    val noneFound get() = if (isRu)
        "Пока ничего не найдено. Убедитесь, что телевизор включён и находится в той же сети, или введите его IP вручную выше."
    else
        "No TVs found yet. Make sure your TV is on the same Wi-Fi network or enter its IP manually above."

    val textInputTitle get() = if (isRu) "Ввод текста на ТВ" else "Text input on TV"
    val textInputPlaceholder get() = if (isRu) "Введите текст с клавиатуры телефона..." else "Type text from your phone keyboard..."
    val send get() = if (isRu) "Отправить" else "Send"
    val sent get() = if (isRu) "Отправлено" else "Sent"
    val paste get() = if (isRu) "Вставить" else "Paste"
    val backspace get() = if (isRu) "Стереть на ТВ" else "Backspace on TV"
    val space get() = if (isRu) "Пробел" else "Space"
    val liveTyping get() = if (isRu) "Живой ввод" else "Live typing"
    val liveTypingSub get() = if (isRu) "Отправлять символы сразу при наборе" else "Send characters immediately as you type"

    val openLinkTitle get() = if (isRu) "Открыть ссылку или видео на ТВ" else "Open link or video on TV"
    val openLinkHint get() = if (isRu) "Выберите сезон/серию и отправьте видео на ТВ или откройте ссылку напрямую" else "Pick season/episode and cast video to TV, or open the link directly"
    val openLinkPasteOpen get() = if (isRu) "Сразу на ТВ" else "Direct to TV"
    val openLinkBrowseMedia get() = if (isRu) "Выбрать серию" else "Pick episode"
    val openLinkButton get() = if (isRu) "Открыть" else "Open"
    val linkSent get() = if (isRu) "Ссылка отправлена на ТВ" else "Link sent to TV"
    val linkEmpty get() = if (isRu) "Вставьте или введите ссылку" else "Paste or enter a link"
    val linkInvalid get() = if (isRu) "Некорректная ссылка" else "Invalid link"
    val linkSendError get() = if (isRu) "Не удалось открыть ссылку" else "Failed to open link"

    val mediaWaitingHint get() = if (isRu) "Нажмите Play или выберите серию — видео определится автоматически" else "Press Play or pick an episode — video will be detected automatically"
    val mediaRescan get() = if (isRu) "Пересканировать" else "Rescan"
    val mediaOpenPageOnTv get() = if (isRu) "Страницу на ТВ" else "Page to TV"
    fun mediaStreamsFound(count: Int) = if (isRu) "Найдено видео: $count" else "Videos found: $count"
    val mediaSendToTv get() = if (isRu) "На ТВ" else "Cast to TV"
    val mediaOpenInBrowser get() = if (isRu) "Открыть в браузере ТВ" else "Open in TV browser"
    val mediaPlayerFrameFound get() = if (isRu) "Обнаружен встроенный плеер (iframe)" else "Embedded player (iframe) detected"
    val mediaOpenFrame get() = if (isRu) "Открыть плеер" else "Open player"
    val mediaCastStarted get() = if (isRu) "Видео запущено на ТВ (напрямую)" else "Playing on TV (direct)"
    val mediaCastProxyStarted get() = if (isRu) "Видео запущено на ТВ (через прокси)" else "Playing on TV (via proxy)"
    val mediaOpenedViaProxy get() = if (isRu) "Открыто в плеере на ТВ" else "Opened in TV player"
    val mediaNoLanIp get() = if (isRu) "Не найден локальный Wi-Fi IP телефона" else "Phone Wi-Fi IP not found"
    val mediaProxyToggle get() = if (isRu) "Прокси (если ТВ не грузит)" else "Proxy (if TV fails to load)"
    val mediaDirectBadge get() = if (isRu) "Напрямую" else "Direct"
    val mediaProxyBadge get() = if (isRu) "Прокси" else "Proxy"

    val power get() = if (isRu) "Питание" else "Power"
    val search get() = if (isRu) "Поиск" else "Search"
    val back get() = if (isRu) "Назад" else "Back"
    val home get() = if (isRu) "Домой" else "Home"
    val up get() = if (isRu) "Вверх" else "Up"
    val down get() = if (isRu) "Вниз" else "Down"
    val left get() = if (isRu) "Влево" else "Left"
    val right get() = if (isRu) "Вправо" else "Right"
    val volDown get() = if (isRu) "Тише" else "Volume down"
    val volMute get() = if (isRu) "Без звука" else "Mute"
    val volUp get() = if (isRu) "Громче" else "Volume up"

    val pinDialogTitle get() = if (isRu) "Введите код с экрана ТВ" else "Enter code from TV screen"
    fun pinDialogBody(name: String, host: String) = if (isRu)
        "На экране «$name» ($host) появился 6-значный код сопряжения (цифры 0–9 и буквы A–F)."
    else
        "A 6-character pairing code (0–9, A–F) appeared on \"$name\" ($host)."
    val pinLabel get() = if (isRu) "PIN-код (6 символов)" else "PIN code (6 chars)"

    val lgPromptTitle get() = if (isRu) "Подтвердите на телевизоре LG" else "Confirm on your LG TV"
    fun lgPromptBody(name: String, host: String) = if (isRu)
        "На экране «$name» ($host) появился запрос разрешения — нажмите «Да» пультом от телевизора.\n\nПодтверждение требуется только один раз."
    else
        "An allow-connection prompt appeared on \"$name\" ($host) — press \"Yes\" with your TV remote.\n\nYou only need to confirm once."
    val tvTypeAuto get() = if (isRu) "Авто" else "Auto"

    val languageLabel get() = if (isRu) "Язык" else "Language"
    val themeLabel get() = if (isRu) "Тема" else "Theme"
    val optSystem get() = if (isRu) "Авто" else "Auto"
    val optThemeSystem get() = if (isRu) "Авто" else "Auto"
    val optLight get() = if (isRu) "Светлая" else "Light"
    val optDark get() = if (isRu) "Тёмная" else "Dark"

    fun updateAvailable(tag: String) = if (isRu) "Доступно обновление: $tag" else "Update available: $tag"
    fun updateDownloading(pct: Int) = if (isRu) "Скачивание... $pct%" else "Downloading... $pct%"
    val updateInstallPerm get() = if (isRu)
        "Разрешите установку обновлений и нажмите кнопку снова"
    else
        "Allow installing updates, then tap again"
    val checkUpdates get() = if (isRu) "Проверить обновления" else "Check for updates"
    val checkingUpdates get() = if (isRu) "Проверка..." else "Checking..."
    fun upToDate(ver: String) = if (isRu) "Последняя версия установлена (v$ver)" else "You have the latest version (v$ver)"
    val sectionAppearance get() = if (isRu) "Внешний вид и язык" else "Appearance & Language"
    val sectionUpdates get() = if (isRu) "Обновления и о программе" else "Updates & About"
    fun versionLabel(ver: String) = if (isRu) "Версия v$ver" else "Version v$ver"

    companion object {
        fun resolve(preference: String): TvStrings {
            val isRu = when (preference.trim().lowercase()) {
                "ru" -> true
                "en" -> false
                else -> Locale.getDefault().language.equals("ru", ignoreCase = true)
            }
            return TvStrings(isRu)
        }
    }
}
