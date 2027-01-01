<div align="center">

<img src="docs/images/banner.jpg" alt="TV Keyboard Banner" width="100%" />

# TV Клавиатура

**Печатайте с клавиатуры телефона прямо в Android TV / Google TV по Wi-Fi**
*Ничего не нужно устанавливать на телевизор — работает через встроенный протокол Android TV Remote v2.*

[English](README.md) | **Русский**

[![Download APK](https://img.shields.io/badge/Скачать-tv--keyboard.apk-34D399?style=for-the-badge&logo=android&logoColor=white)](https://github.com/denchuk007/tv-keyboard/releases/latest/download/tv-keyboard.apk)

[![Build Android APK](https://github.com/denchuk007/tv-keyboard/actions/workflows/build.yml/badge.svg)](https://github.com/denchuk007/tv-keyboard/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-34D399)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.20-7F52FF)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-2563EB)
![Theme](https://img.shields.io/badge/Theme-Light%20%2F%20Dark%20(System)-38BDF8)
![i18n](https://img.shields.io/badge/Language-EN%20%7C%20RU-60A5FA)

</div>

---

## О проекте

**TV Клавиатура** — лёгкое Android-приложение для быстрого ввода текста (включая кириллицу) на телевизорах и приставках с **Android TV / Google TV**. Вместо экранной клавиатуры и стрелок обычного пульта просто наберите текст на телефоне или вставьте из буфера обмена.

## Скачать и установить

| Платформа | Файл | Описание |
| --- | --- | --- |
| **Android (8.0+)** | [**tv-keyboard.apk**](https://github.com/denchuk007/tv-keyboard/releases/latest/download/tv-keyboard.apk) | Прямая ссылка на APK (без архива) |

> Все версии доступны на странице [**Releases**](https://github.com/denchuk007/tv-keyboard/releases). Приложение само проверяет обновления и показывает кнопку **«Доступно обновление»** при выходе новой версии.

## Скриншоты

<div align="center">

| Поиск и подключение | Сопряжение по PIN | Клавиатура и пульт |
| :---: | :---: | :---: |
| <img src="docs/screenshots/connect.jpg" width="240" alt="Экран подключения по Wi-Fi" /> | <img src="docs/screenshots/pairing.jpg" width="240" alt="Диалог ввода PIN-кода" /> | <img src="docs/screenshots/keyboard.jpg" width="240" alt="Клавиатура и пульт управления" /> |

</div>

<sub><i>* Представлены визуальные макеты экранов приложения.</i></sub>

## Возможности

| Функция | Описание |
| --- | --- |
| **Без установки на ТВ** | Использует встроенную службу `Android TV Remote Service` |
| **Автопоиск по Wi-Fi** | mDNS (`_androidtvremote2._tcp.`) и ручной ввод IP-адреса |
| **Безопасное сопряжение** | mTLS + 6-значный HEX PIN (SHA-256), сертификат сохраняется |
| **Ввод текста и кириллицы** | **«Отправить»**, **«+ Enter»**, **«Живой ввод»**, вставка из буфера, `Backspace`, `Пробел` |
| **Компактный пульт** | D-Pad (стрелки + OK), Назад, Домой, Поиск, Громкость, Питание |
| **Светлая и тёмная тема** | По умолчанию тема системы (`Системная / Светлая / Тёмная` в настройках) |
| **Язык EN / RU** | По умолчанию язык системы (`Системный / EN / RU` в настройках) |
| **Обновление внутри приложения** | Проверка GitHub Releases и кнопка скачивания новой версии |

## Быстрый старт

1. Подключите телефон и телевизор к одной **Wi-Fi** сети.
2. Откройте **TV Клавиатура** и выберите телевизор (или введите IP вручную).
3. При первом подключении введите 6-значный PIN с экрана ТВ.
4. Откройте любое поле ввода на ТВ и печатайте с клавиатуры телефона.

## Как это работает

Реализует **Android TV Remote Protocol v2** поверх mutual TLS с varint length-prefixed Protobuf:

| Порт | Протокол | Назначение | Схема |
| :---: | :---: | :--- | :--- |
| `6467` | TCP (mTLS) | Первичное сопряжение (Polo v2 + SHA-256 PIN) | `app/src/main/proto/polo.proto` |
| `6466` | TCP (mTLS) | Управление, ping/pong и ввод текста (IME) | `app/src/main/proto/remotemessage.proto` |

## Стек технологий

- **Kotlin 2.0.20** & **Coroutines**
- **Jetpack Compose** + **Material 3** (единая светлая/тёмная дизайн-система)
- **Protocol Buffers (Lite)** — `protobuf-javalite 3.25.5`
- **BouncyCastle** — генерация RSA-2048 X.509 сертификата
- **Android NSD (`NsdManager`)** — автопоиск по mDNS
- **GitHub Actions** — автосборка APK (JDK 17, Gradle 8.9)

## Лицензия

Проект распространяется под лицензией [MIT](LICENSE) © 2027 [denchuk007](https://github.com/denchuk007).
