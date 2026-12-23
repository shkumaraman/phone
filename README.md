<div align="center">

# Phone

**A modern Android dialer, contacts manager, SMS/MMS client, and WebRTC VoIP / SMSIP app built with Kotlin & Jetpack Compose.**

[![Android](https://img.shields.io/badge/Android-API%2024--37-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![FastAPI](https://img.shields.io/badge/Backend-FastAPI%20%2B%20WebSocket-009688?logo=fastapi&logoColor=white)](./server)
[![Build](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF?logo=githubactions&logoColor=white)](./.github/workflows/build.yml)

</div>

---

## Overview

**Phone** combines classic dual-SIM cellular calling and SMS/MMS with peer-to-peer **WebRTC VoIP voice/video calling** and **SMSIP** internet messaging using a local Indian virtual number (`+91 XXXXX XXXXX`).

Everything is built around **Material 3 Expressive** UI patterns with adaptive layouts (`NavigationBar` on phones, `NavigationRail` on tablets/foldables) and zero broad storage permissions.

---

## Features

### Calling & Dialer
- **Dual-SIM Keypad** with smart number entry, DTMF tones, and quick SIM selection.
- **VoIP Call & Video Call** powered by Stream WebRTC (`stream-webrtc-android`).
- **Smart Safety Guards** for emergency bypass, Airplane Mode, missing SIM, and offline signaling fallback to SIM.
- **Unified Recents** with filters (`All`, `Missed`, `Outgoing`, `Incoming`, `Blocked`), inline call notes, and number blocking.

### Messaging (`SMS` / `MMS` / `SMSIP`)
- **Unified Inbox** combining carrier SMS/MMS threads and SMSIP internet chats with swipe-to-delete.
- **Google Messages–style New Chat** screen with alphabetical contact cards, real contact photos, and instant **`Send to <number>`** action for unsaved numbers.
- **Inline Multi-SIM + `SMSIP` Switcher** directly inside the chat composer bar (`SIM 1`, `SIM 2`, ..., and `SMSIP`).
- **Photo Sharing** via the zero-permission Android Photo Picker or Camera, automatic compression, carrier MMS status tracking, and SMSIP fallback when carrier MMS is unavailable.
- **Background Delivery** via Firebase Cloud Messaging (FCM) data pushes.

### Contacts & Organise Suite
- **Google Contacts–style UI** with `All contacts` account filter (`Phone`, `SIM`, `Gmail`, `VoIP Virtual`), alphabetical grouped cards, and real photo caching (`LruCache`).
- **Your Info Card** at the top displaying your virtual number with one-tap sharing.
- **Full Organise Sheet:**
  - Import & export vCard (`.vcf`) backups via Storage Access Framework (`OpenDocument` / `CreateDocument`).
  - Bulk or single-contact **Copy / Move** across storage accounts.
  - **Duplicate Finder & Cleanup** grouped by normalized phone number.
  - **Share Contact Card** as `.vcf` vCard (`FileProvider`) or plain text.

### Settings & Controls
- Dynamic color (Material You) & Light/Dark/System theme modes.
- Calling accounts, default Phone/SMS role requests, default call/SMS SIM preferences.
- Sound & vibration, voicemail settings, blocked numbers list, permissions manager.
- **Advanced Signaling** screen for custom REST & WebSocket server URLs, health check, and reconnect.
- Built-in **Help & Feedback** sheet with copyable live diagnostics.

---

## Architecture & Modules

The project follows a clean multi-module **MVVM** architecture with **Hilt** dependency injection and **Navigation Compose** type-safe routing.

```text
phone/
├── app/                 # App shell, navigation scaffold, FCM service, active call overlay
├── core-telecom/        # Dual-SIM, TelecomManager, CallLog, Contacts, SMS/MMS, vCard & photo cache
├── core-webrtc/         # WebRTC engine, signaling client, Room DB, DataStore, NetworkMonitor
├── feature-dialer/      # Keypad, Recents, Google-style Contacts, Contact Detail & Organise suite
├── feature-messages/    # Unified Inbox, New Chat contact picker, Thread with SIM/SMSIP chips
├── feature-settings/    # Settings, Calling Accounts, Permissions, Blocked Numbers, Signaling UI
└── server/              # Python FastAPI + WebSocket signaling & SMSIP relay server (Render-ready)
```

---

## Tech Stack

| Layer | Technology |
|---|---|
| Language | Kotlin `2.4.21` (Android) · Python `3.11` (Server) |
| UI | Jetpack Compose (`BOM 2026.06.01`), Material 3, Adaptive Navigation |
| Architecture | MVVM, Kotlin Coroutines & Flow, Hilt `2.61`, Navigation Compose `2.8.9` |
| Real-Time Media | Stream WebRTC `1.3.10`, OkHttp WebSockets `4.10.0` |
| Networking | Retrofit `2.12.0`, Moshi `1.15.2` |
| Local Storage | Room `2.7.0` (with explicit migrations), DataStore Preferences `1.1.7` |
| Cloud Services | Firebase BOM `35.3.0` (Cloud Messaging, Crashlytics, Analytics) |
| Backend Relay | FastAPI `0.115.6`, Uvicorn `0.34.0`, SQLite, optional Firebase Admin SDK |
| Build & CI | AGP `9.1.1`, KSP `2.3.14`, R8 minify & resource shrinking, GitHub Actions |

---

## Getting Started

### Prerequisites
- **Android Studio** (supporting AGP `9.1.1` & JDK 17)
- **Firebase Config:** place your `google-services.json` inside `app/` (configured for package `com.ska.phone`).

### Local Android Build

```bash
# Debug APK
./gradlew assembleDebug

# Release AAB (requires signing environment variables)
./gradlew bundleRelease --no-configuration-cache
```

### Unit / Robolectric Tests

```bash
./gradlew :app:testDebugUnitTest
```

---

## Signaling Server (Deploy on Render)

A complete Python signaling & SMSIP relay server lives in [`./server`](./server). It matches every REST and WebSocket contract used by the Android app:

- `GET /health` — health check
- `POST /api/v1/numbers/register` — registers virtual number, device ID & optional FCM token
- `GET /api/v1/peers/{number}` — checks online presence
- `GET /api/v1/messages/pending?number=...` — fetches & clears queued offline SMSIP messages
- `POST /api/v1/messages/send` — delivers live over WebSocket or queues + triggers FCM push
- `GET /api/v1/ice-servers` — returns STUN/TURN configuration from environment variables
- `WS /ws/{virtual_number}` — relays `offer`, `answer`, `ice_candidate`, `hangup`, `busy`, `chat_message`, and `delivery_ack`

### Quick Render Setup
1. On [Render](https://render.com), select **New → Web Service** and connect this repository.
2. Configure:
   - **Root Directory:** `server`
   - **Runtime:** `Python 3`
   - **Build Command:** `pip install -r requirements.txt`
   - **Start Command:** `uvicorn main:app --host 0.0.0.0 --port $PORT`
   - **Health Check Path:** `/health`
3. *(Optional)* Add Environment Variables: `STUN_URLS`, `TURN_URLS`, `TURN_USERNAME`, `TURN_CREDENTIAL`, `FIREBASE_CREDENTIALS_JSON`.
4. In the Android app, open **Settings → Advanced signaling** and set:
   - **REST URL:** `https://<your-service>.onrender.com/`
   - **WebSocket URL:** `wss://<your-service>.onrender.com/ws/`

See [`server/README.md`](./server/README.md) for full details.

---

## GitHub Actions CI/CD

Every push to `main` (or manual `workflow_dispatch`) runs [`.github/workflows/build.yml`](./.github/workflows/build.yml):

1. Restores `debug.keystore` from `debug.keystore.base64` (or generates a fallback keystore).
2. Builds and uploads **`app-debug`** APK artifact.
3. If release signing secrets are configured, restores `my-upload-key.jks`, builds **`app-release-aab`** (`bundleRelease --no-configuration-cache`), and uploads the signed AAB artifact.

### Required Repository Secrets (for Signed Release AAB)

| Secret Name | Description |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded contents of your upload keystore (`.jks`) |
| `STORE_PASSWORD` | Keystore password |
| `KEY_PASSWORD` | Key alias password (`upload`) |

Reference template: [`.env.example`](./.env.example).

> **Note:** Keep private keystores and passwords strictly inside GitHub Secrets or local environment variables—never commit `.jks` or `.env` files.

---

## Permissions & Privacy

- Uses **Storage Access Framework** (`OpenDocument` / `CreateDocument`) and **Android Photo Picker** — no broad storage permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, or `READ_MEDIA_IMAGES`).
- Runtime permissions (`CONTACTS`, `CALL_LOG`, `SMS`, `PHONE_STATE`, `RECORD_AUDIO`, `CAMERA`, `POST_NOTIFICATIONS`) are requested gracefully when needed.
- Release builds enforce HTTPS/WSS (`cleartextTrafficPermitted="false"`) via `network_security_config.xml`.

---

## Support & Feedback

- **Package ID:** `com.ska.phone`
- **Email:** [kumarsharma2580@gmail.com](mailto:kumarsharma2580@gmail.com)
