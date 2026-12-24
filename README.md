<div align="center">

# Phone

**A modern Android dialer, contacts manager, SMS/MMS client, and WebRTC VoIP / SMSIP app built with Kotlin & Jetpack Compose.**

[![Android](https://img.shields.io/badge/Android-API%2024--37-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![FastAPI](https://img.shields.io/badge/Backend-FastAPI%20%2B%20WebSocket-009688?logo=fastapi&logoColor=white)](./server)
[![Build](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF?logo=githubactions&logoColor=white)](./.github/workflows/build.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-D22128?logo=apache&logoColor=white)](./LICENSE)

</div>

---

## Overview

**Phone** combines classic dual-SIM cellular calling and SMS/MMS with peer-to-peer **WebRTC VoIP voice/video calling** and **SMSIP** internet messaging using both a local Indian virtual number (`+91 XXXXX XXXXX`) and your auto-detected active SIM phone numbers, permanently bound to a Play-compliant **Device ID** (`DEV-...`).

Everything is built around **Material 3 Expressive** UI patterns with adaptive layouts (`NavigationBar` on phones, `NavigationRail` on tablets/foldables) and zero broad storage permissions.

## Preview

<p align="center">
  <img src="./screenshot.png" alt="Phone App Screenshot" width="320" />
</p>

---

## Features

### Calling & Dialer
- **Edge-to-Edge Dual-SIM Keypad** with smart number entry, DTMF tones, contact search matches with DP, and quick SIM selection.
- **VoIP Call & Video Call** powered by Stream WebRTC (`stream-webrtc-android`), reachable on both your Virtual Number and auto-detected SIM numbers (`on SIM 1` / `on SIM 2` / `on Virtual` line badges on incoming & active calls).
- **Smart Safety Guards** for emergency bypass, Airplane Mode, missing SIM, offline signaling fallback to SIM, and cross-alias self-call protection.
- **Unified Recents** with filters (`All`, `Missed`, `Outgoing`, `Incoming`, `Blocked`), inline call notes, contact photos, and number blocking.
- **Contact Photos Everywhere** — cached bounded bitmaps (`LruCache`) shown on Contacts, Contact Detail, Create/Edit preview, Keypad matches, Recents, Messages Inbox, New Chat, Chat Header, and Active/Incoming Call screen, with colorful first-letter monograms when no photo exists.

### Messaging (`SMS` / `MMS` / `SMSIP`)
- **Unified Inbox** combining carrier SMS/MMS threads and SMSIP internet chats with swipe-to-delete and contact DPs.
- **Google Messages–style New Chat** screen with auto-focused `To:` field, first-tap keyboard/dialpad toggle, alphabetical contact cards, real contact photos, and instant **`Send to <number>`** action for unsaved numbers.
- **Smart `SMSIP` Availability & Reply Continuity** directly inside the chat composer bar:
  - **Online / Offline (registered):** `SMSIP` chip stays **enabled** for both registered Virtual and SIM numbers (offline messages queue on the server and wake recipients via FCM).
  - **Matched Reply Identity:** Replies to an incoming SMSIP chat automatically use the matching Virtual or SIM identity so recipient threads never split.
  - **Unregistered / Inactive number:** `SMSIP` chip is **disabled** with a subtle hint and the composer automatically switches to SIM (`SIM 1` / `SIM 2`).
  - **Header Call Icons:** `VoIP Call` and `Video Call` remain clickable with automatic SIM fallback.
- **Photo Sharing & Timed / View-Once Photos (`A`, `1`, `10s`, `30s`):** Zero-permission Android Photo Picker or Camera with automatic compression, carrier MMS tracking, and SMSIP dotted-circle timer selector inside the composer bar (`Always (A)`, `Once (1)`, `10s`, `30s`). View-once and timed photos stay masked inside chat bubbles, display a live countdown bar, block screenshots/screen recording (`FLAG_SECURE`) only inside the timed viewer, and auto-expire once viewed.
- **Disappearing Messages (Local & Per-Chat):** Configure a global default disappearing timer in **Settings** (`Off`, `1 hour`, `24 hours`, `7 days`, `90 days`) or customize per contact inside **Contact Info**, with automatic local expiry cleanup of messages and media.
- **Silent Pinch-to-Zoom & Fast Android `data/` + `media/` Storage:** Two-finger pinch smoothly resizes chat message text (`1.0x`–`2.0x`) without visual zoom overlays. Like WhatsApp, the app runs its live WAL-mode Room SQLite DB & DataStore on fast internal flash (avoiding Android 11+ FUSE `SQLITE_IOERR_SHMMAP` crashes) while automatically maintaining its scoped folder hierarchy across `Android/data/<package>/files/Phone/` (database & preferences backup snapshots, Open Graph thumbnail cache, timed photos, and temp cache) and `Android/media/<package>/Phone/` (`Phone Images`, `Phone Voice Notes`, `Phone Call Recordings`, and DB backup snapshots).
- **Delete for Everyone & P2P DataChannel Routing:** Outgoing SMSIP messages support **Delete for everyone** or **Delete for me**, routing chat/receipts/deletes directly over an open WebRTC `DataChannel` (`phone_chat`) with Signaling WebSocket, REST, and silent FCM push fallback.
- **Background Delivery** via Firebase Cloud Messaging (FCM) data pushes with incoming line metadata and remote delete synchronization.

### Contacts & Organise Suite
- **Google Contacts–style UI** with `All contacts` account filter (`Phone`, `SIM`, `Gmail`, `VoIP Virtual`), alphabetical grouped cards, and real photo caching (`LruCache`).
- **Your Info Card** at the top displaying your virtual number with one-tap sharing.
- **Full Organise Sheet:**
  - Import & export vCard (`.vcf`) backups via Storage Access Framework (`OpenDocument` / `CreateDocument`).
  - Bulk or single-contact **Copy / Move** across storage accounts.
  - **Duplicate Finder & Cleanup** grouped by normalized phone number.
  - **Share Contact Card** as `.vcf` vCard (`FileProvider`) or plain text.

### Virtual Number, Auto-Detected SIMs & Permanent `Device ID`
- Each device derives a permanent, zero-permission **`Device ID`** (`DEV-<20-HEX>`, SHA-256 hash of `Settings.Secure.ANDROID_ID`, never raw IMEI/SERIAL/MAC).
- On launch, permission grant, or SIM swap, active SIM numbers (`SIM 1`, `SIM 2`) are automatically detected, normalized to E.164, and synced alongside your Indian Virtual Number on the same `Device ID` over a single WebSocket connection (carrier-hidden SIM numbers show a subtle unavailable note in Settings).
- Reinstalling the app on the same phone resolves the same `Device ID` and automatically restores the active virtual number and SIM aliases from the signaling server.
- Regenerating a virtual number in **Settings** immediately deactivates the previous virtual number (`is_active = 0`), disconnects its WebSocket, clears its queue, and binds the new virtual number while preserving active SIM aliases on the same `Device ID`.
- View and copy your Virtual Number, registered SIM lines, and `Device ID` in **Settings → VoIP Reachable Lines** and check live per-SIM VoIP status in **Calling Accounts**.

### Settings & Controls
- Dynamic color (Material You), Light/Dark/System theme modes, and global **Default disappearing messages** timer (`Off`, `1 hour`, `24 hours`, `7 days`, `90 days`).
- **Calling accounts**, default Phone/SMS role requests, default call/SMS SIM preferences, and live VoIP SIM auto-registration status pills.
- Sound & vibration, voicemail settings, call recording rules, blocked numbers list, permissions manager (including `Phone Numbers` permission).
- **Advanced Signaling** screen for custom REST & WebSocket server URLs, health check, and reconnect.
- Built-in **Help & Feedback** sheet with copyable live diagnostics.

---

## Architecture & Modules

The project follows a clean multi-module **MVVM** architecture with **Hilt** dependency injection and **Navigation Compose** type-safe routing.

```text
phone/
├── app/                 # App shell, navigation scaffold, FCM service, active call overlay
├── core-telecom/        # Dual-SIM, TelecomManager, CallLog, Contacts, SMS/MMS, vCard & photo cache
├── core-webrtc/         # WebRTC engine, DeviceIdProvider, signaling client, Room DB, DataStore
├── feature-dialer/      # Edge-to-edge Keypad, Recents, Contacts, Contact Detail & Organise suite
├── feature-messages/    # Unified Inbox, New Chat picker, Thread with smart SIM/SMSIP availability
├── feature-settings/    # Settings, Device ID card, Calling Accounts, Permissions, Signaling UI
└── server/              # Python FastAPI + WebSocket relay with Device ID binding & 90-day cleanup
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

A complete Python signaling & SMSIP relay server lives in [`./server`](./server). It includes permanent **`device_id`** binding, old-number deactivation, peer registration lookup, and an automatic **background cleanup loop** (runs on startup and every 6 hours).

### Endpoints
- `GET /health` — health status plus `active_numbers`, `inactive_numbers`, and `retention_days`
- `POST /api/v1/numbers/register` — binds/restores active virtual number (and optional `sim_numbers`) by `device_id`, or deactivates old virtual number when `replace_existing: true`
- `POST /api/v1/numbers/register-aliases` — syncs active hardware-detected `sim_numbers` alongside the device's `virtual_number`, deactivates removed SIMs, and protects existing `virtual` numbers from spoofing
- `GET /api/v1/peers/{number}` — returns `{ virtual_number, registered, active, online, last_seen_at, status }` (`online | offline | inactive | unregistered`) for both Virtual and SIM numbers
- `GET /api/v1/messages/pending?number=...&device_id=...` — fetches & clears queued offline SMSIP messages (including `photo_timer_mode` and `disappearing_ttl_seconds`) across all active lines on the device
- `GET /api/v1/receipts/pending?number=...&device_id=...` — fetches & clears queued delivery/read receipts across all active lines on the device
- `POST /api/v1/messages/send` — rejects `unregistered` (`404`) / `inactive` (`410`); delivers live over the device's WebSocket or queues + triggers FCM push for registered offline peers (preserving `photo_timer_mode` and `disappearing_ttl_seconds`)
- `POST /api/v1/messages/delete` — cancels any unpopped queued copy, delivers live WebSocket `delete_message`, or queues offline delete + triggers silent FCM push
- `GET /api/v1/messages/deletes/pending?number=...&device_id=...` — fetches & clears queued offline remote-delete commands on connect
- `GET /api/v1/voicemail/inbox/{virtual_number}?device_id=...` — retrieves voicemails addressed to any active Virtual or SIM number on the device
- `GET /api/v1/ice-servers` — returns STUN/TURN configuration from environment variables
- `GET /api/v1/audio` — lists hardcoded call-status audio cues and upload availability
- `GET /api/v1/audio/{sound_key}` — streams audio file from `server/assets/` (returns `404` until uploaded)
- `WS /ws/{virtual_number}` — relays `offer`, `answer`, `ice_candidate`, `hangup`, `busy`, `chat_message`, `delete_message`, `delivery_ack`, and `delivery_error` across same-device Virtual & SIM identities

### Call-Status Audio Assets (`server/assets/`)

Place your audio files in [`server/assets/`](https://github.com/shkumaraman/phone/tree/main/server/assets) using these exact names:

| Sound Key | Exact Filename | When It Plays |
|---|---|---|
| `ringing` | `ringing.mp3` | Outgoing VoIP ringback tone (looped) |
| `incoming_ring` | `incoming_ring.mp3` | Incoming VoIP ringtone (looped) |
| `busy` | `busy.mp3` | Peer rejected call or is busy |
| `not_connecting` | `not_connecting.mp3` | Connection, network, or timeout failure |
| `switched_off` | `switched_off.mp3` | Peer is offline / unreachable |
| `not_registered` | `not_registered.mp3` | Peer number is unregistered or inactive |
| `call_ended` | `call_ended.mp3` | Short call disconnect tone |

### Quick Render Setup
1. On [Render](https://render.com), select **New → Web Service** and connect this repository.
2. Configure:
   - **Root Directory:** `server`
   - **Runtime:** `Python 3`
   - **Build Command:** `pip install -r requirements.txt`
   - **Start Command:** `uvicorn app:app --host 0.0.0.0 --port $PORT`
   - **Health Check Path:** `/health`
3. *(Optional)* Environment Variables:
   - `STUN_URLS`, `TURN_URLS`, `TURN_USERNAME`, `TURN_CREDENTIAL`
   - `FIREBASE_CREDENTIALS_JSON` (for background FCM wake pushes)
   - `INACTIVE_RETENTION_DAYS` (default `90`)
   - `PENDING_TTL_DAYS` (default `30`)
   - `CLEANUP_INTERVAL_SECONDS` (default `21600` — every 6 hours)
4. In the Android app, open **Settings → Signaling server** and set:
   - **REST URL:** `https://<your-service>[.onrender.com/](https://.onrender.com/)`
   - **WebSocket URL:** `wss://<your-service>[.onrender.com/ws/](https://.onrender.com/ws/)`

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

- Uses **Storage Access Framework** (`OpenDocument` / `CreateDocument`), **Android Photo Picker**, and app-scoped `Android/data/<package>/files/Phone/` + `Android/media/<package>/Phone/` directories — zero broad storage permissions (`READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, or `READ_MEDIA_IMAGES`).
- Uses a hashed, app-scoped **`Device ID`** (`SHA-256(ANDROID_ID)`) instead of restricted hardware identifiers (no IMEI/SERIAL/MAC).
- Runtime permissions (`CONTACTS`, `CALL_LOG`, `SMS`, `PHONE_STATE`, `PHONE_NUMBERS`, `RECORD_AUDIO`, `CAMERA`, `POST_NOTIFICATIONS`) are requested gracefully when needed.
- Release builds enforce HTTPS/WSS (`cleartextTrafficPermitted="false"`) via `network_security_config.xml`.

---

## License

This project is licensed under the **Apache License 2.0**. See the [LICENSE](./LICENSE) file for details.

---

## Support & Feedback

- **Package ID:** `com.ska.phone`
- **Email:** [kumarsharma2580@gmail.com](mailto:kumarsharma2580@gmail.com)
