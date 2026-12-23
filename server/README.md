# Phone Signaling Server (Python / FastAPI)

Deployable WebRTC signaling and SMSIP message relay server for the **Phone** Android app.

## Deploy on Render

1. Push this repository to GitHub.
2. On [Render](https://render.com), click **New → Web Service** and connect the repository.
3. Configure the service:
   - **Root Directory:** `server`
   - **Runtime:** `Python 3`
   - **Build Command:** `pip install -r requirements.txt`
   - **Start Command:** `uvicorn main:app --host 0.0.0.0 --port $PORT`
   - **Health Check Path:** `/health`
4. Optional environment variables (under Render **Environment**):
   - `STUN_URLS` — defaults to `stun:stun.l.google.com:19302,stun:stun1.l.google.com:19302`
   - `TURN_URLS` — comma-separated TURN server URLs (e.g. `turn:host:3478`)
   - `TURN_USERNAME` / `TURN_CREDENTIAL` — TURN credentials
   - `FIREBASE_CREDENTIALS_JSON` — raw Firebase service account JSON string for background FCM wake pushes
   - `DB_PATH` — path to SQLite database file (defaults to `server/signaling.db`)

Or use **New → Blueprint** on Render to deploy automatically using `server/render.yaml`.

## Connect the Android App

Open the app → **Settings → Advanced signaling** and enter:
- **REST URL:** `https://<your-service>.onrender.com/`
- **WebSocket URL:** `wss://<your-service>.onrender.com/ws/`
