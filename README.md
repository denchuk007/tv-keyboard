<div align="center">

# TV Клавиатура

**Печатайте с клавиатуры телефона прямо в Android TV / Google TV по Wi-Fi**
*Ничего не нужно устанавливать на телевизор — работает через встроенный протокол Android TV Remote v2.*

[![Download APK](https://img.shields.io/badge/Download-tv--keyboard.apk-34D399?style=for-the-badge&logo=android&logoColor=white)](https://github.com/denchuk007/tv-keyboard/releases/latest/download/tv-keyboard.apk)

[![Build Android APK](https://github.com/denchuk007/tv-keyboard/actions/workflows/build.yml/badge.svg)](https://github.com/denchuk007/tv-keyboard/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-34D399)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.20-7F52FF)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-60A5FA)

</div>

---

## О проекте

**TV Клавиатура** — лёгкое Android-приложение для быстрого ввода текста (включая кириллицу) на телевизорах и приставках с **Android TV / Google TV**.

Вместо того чтобы мучиться с экранной клавиатурой на ТВ и стрелками обычного пульта, просто наберите запрос на смартфоне (или вставьте из буфера обмена) и отправьте его в одно нажатие.

## Скриншоты интерфейса

<div align="center">

| Поиск и подключение | Сопряжение по PIN | Клавиатура и пульт |
| :---: | :---: | :---: |
| <img src="docs/screenshots/connect.jpg" width="240" alt="Экран подключения по Wi-Fi" /> | <img src="docs/screenshots/pairing.jpg" width="240" alt="Диалог ввода PIN-кода" /> | <img src="docs/screenshots/keyboard.jpg" width="240" alt="Клавиатура и пульт управления" /> |

</div>

<sub><i>* Представлены визуальные макеты экранов приложения.</i></sub>

## Возможности

- **Без установки на ТВ** — использует системную службу `Android TV Remote Service`, уже встроенную в Android TV / Google TV.
- **Автопоиск в сети** — находит телевизоры по Wi-Fi через mDNS (`_androidtvremote2._tcp.`), также поддерживается ручной ввод IP.
- **Безопасное сопряжение** — mTLS + проверка 6-значного HEX PIN-кода (SHA-256). Сертификат сохраняется, повторный ввод PIN не требуется.
- **Полноценный ввод текста и кириллицы**:
  - отправка всего текста кнопкой **«Отправить»** или **«+ Enter»**;
  - режим **«Живой ввод»** для отправки символов сразу при наборе;
  - вставка из буфера обмена и быстрые кнопки `Backspace`, `Пробел`, `Enter`.
- **Компактный пульт** — D-Pad (вверх/вниз/влево/вправо/OK), Назад, Домой, Поиск, Громкость (`-` / `Mute` / `+`), Питание.
- **Автоматическая сборка APK** — каждый push в `main` собирает свежий APK в GitHub Actions.

## Скачивание и установка APK

**[⬇️ Скачать tv-keyboard.apk (прямая ссылка)](https://github.com/denchuk007/tv-keyboard/releases/latest/download/tv-keyboard.apk)**

Или откройте страницу [**Releases**](https://github.com/denchuk007/tv-keyboard/releases/latest) и выберите `tv-keyboard.apk` в разделе **Assets**.

1. Скачайте **`tv-keyboard.apk`** прямо на телефон (архив не нужен, заходить в Actions не требуется).
2. Откройте скачанный файл и нажмите **«Установить»** (при необходимости разрешите установку из неизвестных источников).

> Каждый push в ветку `main` автоматически обновляет релиз `latest` со свежим APK.

## Как пользоваться

1. Подключите телефон и телевизор к одной **Wi-Fi** сети.
2. Откройте **TV Клавиатура** и выберите телевизор из списка (или введите его IP-адрес).
3. При первом подключении на экране ТВ появится 6-значный код (например, `A1B2C3`) — введите его в приложении.
4. Откройте любое поле поиска или ввода на ТВ и печатайте с клавиатуры телефона.

## Как это работает

Приложение реализует **Android TV Remote Protocol v2** поверх mutual TLS с varint length-prefixed Protobuf:

| Порт | Назначение | Схема |
| :---: | :--- | :--- |
| `6467/TCP` | Первичное сопряжение (Polo v2 + SHA-256 PIN challenge) | `app/src/main/proto/polo.proto` |
| `6466/TCP` | Управление, ping/pong и IME ввод текста | `app/src/main/proto/remotemessage.proto` |

## Стек технологий

- **Kotlin 2.0.20** & **Coroutines**
- **Jetpack Compose** + **Material 3** (тёмная тема)
- **Protocol Buffers (Lite)** — `protobuf-javalite 3.25.5`
- **BouncyCastle** — генерация клиентского RSA-2048 X.509 сертификата
- **Android NSD (`NsdManager`)** — автообнаружение устройств по mDNS
- **GitHub Actions** — автоматическая сборка Debug APK (JDK 17, Gradle 8.9)

## Лицензия

Проект распространяется под лицензией [MIT](LICENSE) © 2027 [denchuk007](https://github.com/denchuk007).
