# Phone Signaling Server (Python / FastAPI)

Deployable WebRTC signaling and SMSIP message relay server for the **Phone** Android app, with permanent `device_id` binding, multi-identity Virtual + auto-detected SIM routing, peer availability checks, and automatic 90-day background cleanup.

## Key Capabilities

- **Permanent `device_id` Binding:** Restores a phone's active virtual number on reinstall when `replace_existing` is `false`.
- **Multi-Number SIM Alias Routing (`POST /api/v1/numbers/register-aliases`):** Binds active hardware-detected `sim_numbers` (`number_type = 'sim'`) alongside the device's `virtual_number` (`number_type = 'virtual'`) on one shared WebSocket and FCM token. Automatically deactivates removed/swapped SIMs, transfers physical SIM ownership when moved to a new phone, and rejects spoofing attempts against existing `virtual` numbers (`rejected_sim_numbers`).
- **Instant Virtual Number Replacement:** When a phone regenerates a new virtual number (`replace_existing: true`), previous `virtual` numbers are marked `is_active = 0`, their pending queues are cleared, and live WebSockets are disconnected (`4001`) without deactivating active SIM aliases.
- **Cross-Alias Delivery & Self-Call Guard:** Signaling `offer` / `answer` / `ice_candidate` / `chat_message` / `delete_message` / `voicemail` traffic addressed to any active SIM or Virtual number resolves to the owning `device_id`'s single WebSocket (preserving `photo_timer_mode`, `disappearing_ttl_seconds`, and the targeted `to` number for line labels and FCM pushes), while blocking self-calls across aliases on the same `device_id`.
- **Unified Sync Queries & Remote Deletes:** `GET /api/v1/messages/pending`, `GET /api/v1/messages/deletes/pending`, `GET /api/v1/receipts/pending`, and `GET /api/v1/voicemail/inbox/{virtual_number}` accept an optional `device_id` parameter (and resolve same-device identities) so offline messages and `POST /api/v1/messages/delete` actions sync immediately on connect (or wake offline peers via silent FCM).
- **Real Peer Status (`GET /api/v1/peers/{number}`):** Returns `registered`, `active`, `online`, `last_seen_at`, and `status` (`online | offline | inactive | unregistered`).
- **Send Guards:** Refuses to queue messages for `unregistered` (`404`) or `inactive` (`410`) numbers on REST and emits `delivery_error` on WebSocket.
- **Background Cleanup:** Runs on startup and periodically inside FastAPI's `lifespan` hook to purge inactive or abandoned numbers after **90 days** and stale pending messages/deletes after **30 days**.

## Deploy on Render

1. Push this repository to GitHub.
2. On [Render](https://render.com), click **New → Web Service** and connect the repository.
3. Configure the service:
   - **Root Directory:** `server`
   - **Runtime:** `Python 3`
   - **Build Command:** `pip install -r requirements.txt`
   - **Start Command:** `uvicorn app:app --host 0.0.0.0 --port $PORT`
   - **Health Check Path:** `/health`
4. Optional environment variables (under Render **Environment**):
   - `STUN_URLS` — defaults to `stun:stun.l.google.com:19302,stun:stun1.l.google.com:19302`
   - `TURN_URLS` — comma-separated TURN server URLs (e.g. `turn:host:3478`)
   - `TURN_USERNAME` / `TURN_CREDENTIAL` — TURN credentials
   - `FIREBASE_CREDENTIALS_JSON` — raw Firebase service account JSON string for background FCM wake pushes
   - `DB_PATH` — path to SQLite database file (defaults to `server/signaling.db`)
   - `INACTIVE_RETENTION_DAYS` — days before inactive/abandoned numbers are deleted (defaults to `90`)
   - `PENDING_TTL_DAYS` — days before stale queued messages are deleted (defaults to `30`)
   - `CLEANUP_INTERVAL_SECONDS` — interval between background cleanup runs (defaults to `21600`, i.e., 6 hours)

Or use **New → Blueprint** on Render to deploy automatically using `server/render.yaml`.

> **Note:** On Render's free tier the local SQLite filesystem is ephemeral across restarts/redeploys. Attach a persistent disk (pointed to by `DB_PATH`) if you want registrations and queued messages to survive redeploys.

## Call-Status Audio Assets (`server/assets/`)

Upload your `.mp3` audio files directly to [`server/assets/`](https://github.com/shkumaraman/phone/tree/main/server/assets) using these **exact filenames** (no env vars needed — they are hardcoded in `server/app.py`):

| Sound Key | Exact Filename | When It Plays |
|---|---|---|
| `ringing` | `ringing.mp3` | Outgoing VoIP ringback tone (looped) |
| `incoming_ring` | `incoming_ring.mp3` | Incoming VoIP ringtone (looped) |
| `busy` | `busy.mp3` | Peer rejected call or is busy |
| `not_connecting` | `not_connecting.mp3` | Connection, network, or timeout failure |
| `switched_off` | `switched_off.mp3` | Peer is offline / unreachable |
| `not_registered` | `not_registered.mp3` | Peer number is unregistered or inactive |
| `call_ended` | `call_ended.mp3` | Short call disconnect tone |

Audio API endpoints:
- `GET /api/v1/audio` — returns all 7 cues with `filename`, `available` (`true`/`false`), and `url`
- `GET /api/v1/audio/{sound_key}` — streams the `.mp3` file (returns `404` gracefully until uploaded; the Android app silently skips missing files)

## Connect the Android App

Open the app → **Settings → Signaling server** and enter:
- **REST URL:** `https://<your-service>.onrender.com/`
- **WebSocket URL:** `wss://<your-service>.onrender.com/ws/`

