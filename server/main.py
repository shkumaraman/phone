import json
import os
import re
import sqlite3
import threading
import time
from contextlib import asynccontextmanager
from typing import Dict, List, Optional

from fastapi import FastAPI, HTTPException, Query, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

try:
    import firebase_admin
    from firebase_admin import credentials, messaging
except ImportError:
    firebase_admin = None
    credentials = None
    messaging = None

DB_PATH = os.getenv("DB_PATH", os.path.join(os.path.dirname(__file__), "signaling.db"))
APP_VERSION = "1.0.0"
MAX_PENDING_PER_USER = 200
MAX_MEDIA_BASE64_CHARS = 900_000

db_lock = threading.Lock()
fcm_initialized = False


def normalize_number(raw: str) -> str:
    cleaned = re.sub(r"[^0-9+]", "", (raw or "").strip())
    if not cleaned:
        return ""
    if cleaned.startswith("+"):
        return cleaned
    digits = re.sub(r"\D", "", cleaned)
    if len(digits) == 10:
        return f"+91{digits}"
    if len(digits) == 12 and digits.startswith("91"):
        return f"+{digits}"
    return digits


def get_db() -> sqlite3.Connection:
    conn = sqlite3.connect(DB_PATH, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    return conn


def init_db() -> None:
    os.makedirs(os.path.dirname(os.path.abspath(DB_PATH)), exist_ok=True)
    with db_lock:
        conn = get_db()
        try:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS devices (
                    virtual_number TEXT PRIMARY KEY,
                    device_id TEXT NOT NULL,
                    fcm_token TEXT,
                    updated_at INTEGER NOT NULL
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS pending_messages (
                    id TEXT PRIMARY KEY,
                    from_number TEXT NOT NULL,
                    to_number TEXT NOT NULL,
                    body TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    media_base64 TEXT,
                    media_mime_type TEXT
                )
                """
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_pending_to ON pending_messages(to_number, timestamp)"
            )
            conn.commit()
        finally:
            conn.close()


def init_fcm() -> None:
    global fcm_initialized
    if fcm_initialized or firebase_admin is None:
        return
    raw_json = os.getenv("FIREBASE_CREDENTIALS_JSON", "").strip()
    cred_path = os.getenv("FIREBASE_CREDENTIALS_PATH", "").strip()
    try:
        if raw_json:
            cert_dict = json.loads(raw_json)
            cred = credentials.Certificate(cert_dict)
            firebase_admin.initialize_app(cred)
            fcm_initialized = True
        elif cred_path and os.path.exists(cred_path):
            cred = credentials.Certificate(cred_path)
            firebase_admin.initialize_app(cred)
            fcm_initialized = True
    except Exception:
        fcm_initialized = False


def save_device(virtual_number: str, device_id: str, fcm_token: Optional[str]) -> None:
    now_ms = int(time.time() * 1000)
    with db_lock:
        conn = get_db()
        try:
            existing = conn.execute(
                "SELECT fcm_token FROM devices WHERE virtual_number = ?",
                (virtual_number,),
            ).fetchone()
            final_token = fcm_token if fcm_token else (existing["fcm_token"] if existing else None)
            conn.execute(
                """
                INSERT INTO devices (virtual_number, device_id, fcm_token, updated_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(virtual_number) DO UPDATE SET
                    device_id = excluded.device_id,
                    fcm_token = excluded.fcm_token,
                    updated_at = excluded.updated_at
                """,
                (virtual_number, device_id, final_token, now_ms),
            )
            conn.commit()
        finally:
            conn.close()


def get_fcm_token(virtual_number: str) -> Optional[str]:
    with db_lock:
        conn = get_db()
        try:
            row = conn.execute(
                "SELECT fcm_token FROM devices WHERE virtual_number = ?",
                (virtual_number,),
            ).fetchone()
            if row and row["fcm_token"]:
                return str(row["fcm_token"])
            return None
        finally:
            conn.close()


def store_pending_message(
    msg_id: str,
    from_number: str,
    to_number: str,
    body: str,
    timestamp: int,
    media_base64: Optional[str],
    media_mime_type: Optional[str],
) -> None:
    with db_lock:
        conn = get_db()
        try:
            conn.execute(
                """
                INSERT OR REPLACE INTO pending_messages
                (id, from_number, to_number, body, timestamp, media_base64, media_mime_type)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (msg_id, from_number, to_number, body, timestamp, media_base64, media_mime_type),
            )
            conn.execute(
                """
                DELETE FROM pending_messages
                WHERE to_number = ? AND id NOT IN (
                    SELECT id FROM pending_messages
                    WHERE to_number = ?
                    ORDER BY timestamp DESC
                    LIMIT ?
                )
                """,
                (to_number, to_number, MAX_PENDING_PER_USER),
            )
            conn.commit()
        finally:
            conn.close()


def pop_pending_messages(to_number: str) -> List[dict]:
    with db_lock:
        conn = get_db()
        try:
            rows = conn.execute(
                """
                SELECT id, from_number, to_number, body, timestamp, media_base64, media_mime_type
                FROM pending_messages
                WHERE to_number = ?
                ORDER BY timestamp ASC
                """,
                (to_number,),
            ).fetchall()
            if rows:
                conn.execute("DELETE FROM pending_messages WHERE to_number = ?", (to_number,))
                conn.commit()
            return [
                {
                    "id": row["id"],
                    "from_number": row["from_number"],
                    "to_number": row["to_number"],
                    "body": row["body"],
                    "timestamp": int(row["timestamp"]),
                    "media_base64": row["media_base64"],
                    "media_mime_type": row["media_mime_type"],
                }
                for row in rows
            ]
        finally:
            conn.close()


def send_fcm_data(to_number: str, data_payload: Dict[str, str], high_priority: bool = True) -> bool:
    if not fcm_initialized or messaging is None:
        return False
    token = get_fcm_token(to_number)
    if not token:
        return False
    safe_data = {k: str(v) for k, v in data_payload.items() if v is not None}
    total_size = sum(len(k) + len(v) for k, v in safe_data.items())
    if total_size > 3800 and "media_base64" in safe_data:
        safe_data.pop("media_base64", None)
    try:
        msg = messaging.Message(
            token=token,
            data=safe_data,
            android=messaging.AndroidConfig(
                priority="high" if high_priority else "normal"
            ),
        )
        messaging.send(msg)
        return True
    except Exception:
        return False


class ConnectionManager:
    def __init__(self) -> None:
        self._connections: Dict[str, WebSocket] = {}

    async def connect(self, virtual_number: str, websocket: WebSocket) -> None:
        await websocket.accept()
        previous = self._connections.get(virtual_number)
        if previous is not None and previous is not websocket:
            try:
                await previous.close(code=1000)
            except Exception:
                pass
        self._connections[virtual_number] = websocket

    def disconnect(self, virtual_number: str, websocket: WebSocket) -> None:
        if self._connections.get(virtual_number) is websocket:
            self._connections.pop(virtual_number, None)

    def is_online(self, virtual_number: str) -> bool:
        return virtual_number in self._connections

    async def send_json(self, virtual_number: str, payload: dict) -> bool:
        ws = self._connections.get(virtual_number)
        if ws is None:
            return False
        try:
            await ws.send_json(payload)
            return True
        except Exception:
            self.disconnect(virtual_number, ws)
            return False


manager = ConnectionManager()


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    init_fcm()
    yield


app = FastAPI(title="Phone Signaling Server", version=APP_VERSION, lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)


class RegisterNumberRequest(BaseModel):
    virtual_number: str
    device_id: str
    fcm_token: Optional[str] = None


class SendMessageRequest(BaseModel):
    id: str
    from_number: str
    to_number: str
    body: str = ""
    timestamp: int
    media_base64: Optional[str] = None
    media_mime_type: Optional[str] = None


@app.get("/")
async def root():
    return {"status": "ok", "service": "phone-signaling", "version": APP_VERSION}


@app.get("/health")
async def health():
    return {"status": "ok", "version": APP_VERSION}


@app.post("/api/v1/numbers/register")
async def register_number(request: RegisterNumberRequest):
    number = normalize_number(request.virtual_number)
    if not number or not request.device_id.strip():
        raise HTTPException(status_code=400, detail="virtual_number and device_id are required")
    token = request.fcm_token.strip() if request.fcm_token else None
    save_device(number, request.device_id.strip(), token)
    return {"virtual_number": number, "registered": True}


@app.get("/api/v1/peers/{number}")
async def peer_status(number: str):
    normalized = normalize_number(number)
    return {
        "virtual_number": normalized,
        "online": manager.is_online(normalized),
    }


@app.get("/api/v1/messages/pending")
async def pending_messages(number: str = Query(...)):
    normalized = normalize_number(number)
    if not normalized:
        return []
    return pop_pending_messages(normalized)


@app.post("/api/v1/messages/send")
async def send_message(request: SendMessageRequest):
    from_num = normalize_number(request.from_number)
    to_num = normalize_number(request.to_number)
    if not from_num or not to_num:
        raise HTTPException(status_code=400, detail="from_number and to_number are required")
    if request.media_base64 and len(request.media_base64) > MAX_MEDIA_BASE64_CHARS:
        raise HTTPException(status_code=413, detail="Media attachment too large")

    envelope = {
        "type": "chat_message",
        "id": request.id,
        "from": from_num,
        "to": to_num,
        "body": request.body,
        "timestamp": request.timestamp,
        "media_base64": request.media_base64,
        "media_mime_type": request.media_mime_type,
        "video": False,
    }

    delivered = await manager.send_json(to_num, envelope)
    if delivered:
        return {"status": "delivered"}

    store_pending_message(
        msg_id=request.id,
        from_number=from_num,
        to_number=to_num,
        body=request.body,
        timestamp=request.timestamp,
        media_base64=request.media_base64,
        media_mime_type=request.media_mime_type,
    )
    fcm_payload = {
        "type": "chat_message",
        "id": request.id,
        "from": from_num,
        "body": request.body,
        "timestamp": str(request.timestamp),
    }
    if request.media_mime_type:
        fcm_payload["media_mime_type"] = request.media_mime_type
    send_fcm_data(to_num, fcm_payload, high_priority=True)
    return {"status": "queued"}


@app.get("/api/v1/ice-servers")
async def ice_servers():
    raw_stun = os.getenv(
        "STUN_URLS",
        "stun:stun.l.google.com:19302,stun:stun1.l.google.com:19302",
    )
    stun_urls = [u.strip() for u in raw_stun.split(",") if u.strip()]
    servers = []
    if stun_urls:
        servers.append({"urls": stun_urls, "username": None, "credential": None})

    raw_turn = os.getenv("TURN_URLS", "").strip()
    if raw_turn:
        turn_urls = [u.strip() for u in raw_turn.split(",") if u.strip()]
        if turn_urls:
            servers.append(
                {
                    "urls": turn_urls,
                    "username": os.getenv("TURN_USERNAME") or None,
                    "credential": os.getenv("TURN_CREDENTIAL") or None,
                }
            )
    return {"ice_servers": servers}


@app.websocket("/ws/{virtual_number}")
async def signaling_ws(websocket: WebSocket, virtual_number: str):
    owner = normalize_number(virtual_number)
    if not owner:
        await websocket.close(code=1008)
        return

    await manager.connect(owner, websocket)
    try:
        while True:
            raw_text = await websocket.receive_text()
            try:
                envelope = json.loads(raw_text)
            except json.JSONDecodeError:
                continue

            if not isinstance(envelope, dict):
                continue

            msg_type = str(envelope.get("type", "")).strip()
            from_num = normalize_number(str(envelope.get("from", ""))) or owner
            to_num = normalize_number(str(envelope.get("to", "")))
            envelope["from"] = from_num
            if to_num:
                envelope["to"] = to_num

            if msg_type == "register":
                continue

            if msg_type == "ping":
                await manager.send_json(owner, {"type": "pong", "timestamp": int(time.time() * 1000)})
                continue

            if not to_num:
                continue

            if msg_type == "chat_message":
                delivered = await manager.send_json(to_num, envelope)
                if not delivered:
                    msg_id = str(envelope.get("id") or f"{int(time.time() * 1000)}")
                    body = str(envelope.get("body") or "")
                    ts = int(envelope.get("timestamp") or int(time.time() * 1000))
                    media_b64 = envelope.get("media_base64")
                    media_mime = envelope.get("media_mime_type")
                    if not media_b64 or len(str(media_b64)) <= MAX_MEDIA_BASE64_CHARS:
                        store_pending_message(
                            msg_id=msg_id,
                            from_number=from_num,
                            to_number=to_num,
                            body=body,
                            timestamp=ts,
                            media_base64=media_b64,
                            media_mime_type=media_mime,
                        )
                    fcm_payload = {
                        "type": "chat_message",
                        "id": msg_id,
                        "from": from_num,
                        "body": body,
                        "timestamp": str(ts),
                    }
                    if media_mime:
                        fcm_payload["media_mime_type"] = str(media_mime)
                    send_fcm_data(to_num, fcm_payload, high_priority=True)
                continue

            delivered = await manager.send_json(to_num, envelope)
            if not delivered and msg_type == "offer":
                send_fcm_data(
                    to_num,
                    {
                        "type": "incoming_call",
                        "from": from_num,
                        "video": "true" if envelope.get("video") else "false",
                    },
                    high_priority=True,
                )
    except WebSocketDisconnect:
        manager.disconnect(owner, websocket)
    except Exception:
        manager.disconnect(owner, websocket)
