<div align="center">

<img src="docs/images/banner.jpg" alt="TV Keyboard Banner" width="100%" />

# TV Keyboard

**Type directly from your phone keyboard to Android TV / Google TV over Wi-Fi**
*Nothing to install on your TV — works via the built-in Android TV Remote v2 protocol.*

**English** | [Русский](README.ru.md)

[![Download APK](https://img.shields.io/badge/Download-tv--keyboard.apk-34D399?style=for-the-badge&logo=android&logoColor=white)](https://github.com/denchuk007/tv-keyboard/releases/latest/download/tv-keyboard.apk)

[![Build Android APK](https://github.com/denchuk007/tv-keyboard/actions/workflows/build.yml/badge.svg)](https://github.com/denchuk007/tv-keyboard/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-34D399)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.20-7F52FF)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-2563EB)
![Theme](https://img.shields.io/badge/Theme-Light%20%2F%20Dark%20(System)-38BDF8)
![i18n](https://img.shields.io/badge/Language-EN%20%7C%20RU-60A5FA)

</div>

---

## Overview

**TV Keyboard** is a lightweight Android app for fast text entry (including Cyrillic & Unicode) on **Android TV / Google TV** devices over local Wi-Fi. Instead of struggling with an on-screen TV keyboard and arrow keys, just type on your phone or paste from the clipboard and send it in one tap.

## Download & Install

| Platform | File | Description |
| --- | --- | --- |
| **Android (8.0+)** | [**tv-keyboard.apk**](https://github.com/denchuk007/tv-keyboard/releases/latest/download/tv-keyboard.apk) | Direct APK download (no archive required) |

> All versions are also available on the [**Releases**](https://github.com/denchuk007/tv-keyboard/releases) page. The app automatically checks for updates and shows an **Update available** button when a newer version is released.

## Screenshots

<div align="center">

| Discovery & Connect | PIN Pairing | Keyboard & Remote |
| :---: | :---: | :---: |
| <img src="docs/screenshots/connect.jpg" width="240" alt="Wi-Fi discovery screen" /> | <img src="docs/screenshots/pairing.jpg" width="240" alt="PIN pairing dialog" /> | <img src="docs/screenshots/keyboard.jpg" width="240" alt="Keyboard and remote control" /> |

</div>

<sub><i>* Illustrative UI mockups.</i></sub>

## Features

| Feature | Details |
| --- | --- |
| **Nothing to Install on TV** | Uses the system `Android TV Remote Service` built into Android TV / Google TV |
| **Wi-Fi Auto-Discovery** | Finds TVs automatically via mDNS (`_androidtvremote2._tcp.`), plus manual IP input |
| **Secure mTLS Pairing** | 6-character HEX PIN challenge (SHA-256); client certificate is saved automatically |
| **Full Text & Cyrillic Input** | **Send**, **+ Enter**, **Live typing** mode, clipboard paste, Backspace, Space & Enter |
| **Compact Remote Control** | D-Pad (Up/Down/Left/Right/OK), Back, Home, Search, Volume (`-` / Mute / `+`), Power |
| **Light & Dark Theme** | Matches your system theme (`System / Light / Dark` in Settings) |
| **English & Russian UI** | Matches your system language (`System / EN / RU` in Settings) |
| **In-App Updates** | Checks GitHub Releases and shows a one-tap download button |

## Quick Start

1. Connect your phone and Android TV to the same **Wi-Fi** network.
2. Open **TV Keyboard** and pick your TV from the list (or enter its IP address).
3. Enter the 6-character pairing code shown on your TV screen (first time only).
4. Focus any input field on the TV and type from your phone keyboard.

## How It Works

Implements **Android TV Remote Protocol v2** over mutual TLS with varint length-prefixed Protobuf:

| Port | Protocol | Purpose | Schema |
| :---: | :---: | :--- | :--- |
| `6467` | TCP (mTLS) | Initial pairing (Polo v2 + SHA-256 PIN challenge) | `app/src/main/proto/polo.proto` |
| `6466` | TCP (mTLS) | Remote control, ping/pong & IME text injection | `app/src/main/proto/remotemessage.proto` |

## Tech Stack

- **Kotlin 2.0.20** & **Coroutines**
- **Jetpack Compose** + **Material 3** (unified Light & Dark Slate design system)
- **Protocol Buffers (Lite)** — `protobuf-javalite 3.25.5`
- **BouncyCastle** — RSA-2048 X.509 client certificate generation
- **Android NSD (`NsdManager`)** — mDNS auto-discovery
- **GitHub Actions** — automated APK builds (JDK 17, Gradle 8.9)

## License

Licensed under the [MIT License](LICENSE) © 2027 [denchuk007](https://github.com/denchuk007).
