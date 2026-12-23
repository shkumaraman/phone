import asyncio
import json
import mimetypes
import os
import re
import sqlite3
import threading
import time
from contextlib import asynccontextmanager, suppress
from typing import Dict, List, Optional, Tuple

from fastapi import FastAPI, HTTPException, Query, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from pydantic import BaseModel

try:
    import firebase_admin
    from firebase_admin import credentials, messaging
except ImportError:
    firebase_admin = None
    credentials = None
    messaging = None

DB_PATH = os.getenv("DB_PATH", os.path.join(os.path.dirname(__file__), "signaling.db"))
ASSETS_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets")
CALL_AUDIO_FILES: Dict[str, str] = {
    "ringing": "ringing.mp3",
    "incoming_ring": "incoming_ring.mp3",
    "busy": "busy.mp3",
    "not_connecting": "not_connecting.mp3",
    "switched_off": "switched_off.mp3",
    "not_registered": "not_registered.mp3",
    "call_ended": "call_ended.mp3",
}
APP_VERSION = "1.1.0"
MAX_PENDING_PER_USER = 200
MAX_MEDIA_BASE64_CHARS = 900_000
MAX_GREETING_BASE64_CHARS = 1_500_000
MAX_VOICEMAIL_BASE64_CHARS = 2_800_000
INACTIVE_RETENTION_DAYS = max(1, int(os.getenv("INACTIVE_RETENTION_DAYS", "90")))
PENDING_TTL_DAYS = max(1, int(os.getenv("PENDING_TTL_DAYS", "30")))
CLEANUP_INTERVAL_SECONDS = max(60, int(os.getenv("CLEANUP_INTERVAL_SECONDS", "21600")))

db_lock = threading.Lock()
fcm_initialized = False


def now_millis() -> int:
    return int(time.time() * 1000)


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
                    device_id TEXT,
                    fcm_token TEXT,
                    is_active INTEGER NOT NULL DEFAULT 1,
                    last_seen_at INTEGER NOT NULL DEFAULT 0,
                    deactivated_at INTEGER,
                    updated_at INTEGER NOT NULL
                )
                """
            )
            cols = {row["name"] for row in conn.execute("PRAGMA table_info(devices)").fetchall()}
            if "device_id" not in cols:
                conn.execute("ALTER TABLE devices ADD COLUMN device_id TEXT")
            if "is_active" not in cols:
                conn.execute("ALTER TABLE devices ADD COLUMN is_active INTEGER NOT NULL DEFAULT 1")
            if "last_seen_at" not in cols:
                conn.execute("ALTER TABLE devices ADD COLUMN last_seen_at INTEGER NOT NULL DEFAULT 0")
            if "deactivated_at" not in cols:
                conn.execute("ALTER TABLE devices ADD COLUMN deactivated_at INTEGER")
            conn.execute(
                """
                UPDATE devices
                SET last_seen_at = updated_at
                WHERE last_seen_at = 0 AND updated_at > 0
                """
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_devices_device_id ON devices(device_id, is_active)"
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
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS voicemail_greetings (
                    owner_number TEXT PRIMARY KEY,
                    audio_base64 TEXT NOT NULL,
                    mime_type TEXT NOT NULL DEFAULT 'audio/mp4',
                    duration_seconds INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS voicemails (
                    id TEXT PRIMARY KEY,
                    from_number TEXT NOT NULL,
                    to_number TEXT NOT NULL,
                    audio_base64 TEXT NOT NULL,
                    mime_type TEXT NOT NULL DEFAULT 'audio/mp4',
                    duration_seconds INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL
                )
                """
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_voicemails_to ON voicemails(to_number, created_at)"
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS pending_receipts (
                    id TEXT PRIMARY KEY,
                    receipt_type TEXT NOT NULL,
                    message_id TEXT NOT NULL,
                    from_number TEXT NOT NULL,
                    to_number TEXT NOT NULL,
                    status TEXT NOT NULL,
                    timestamp INTEGER NOT NULL
                )
                """
            )
            conn.execute(
                "CREATE INDEX IF NOT EXISTS idx_receipts_to ON pending_receipts(to_number, timestamp)"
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


def register_or_restore_device(
    requested_number: str,
    device_id: str,
    fcm_token: Optional[str],
    replace_existing: bool,
) -> Tuple[str, bool, List[str]]:
    now_ms = now_millis()
    deactivated: List[str] = []
    with db_lock:
        conn = get_db()
        try:
            active_rows = conn.execute(
                """
                SELECT virtual_number, fcm_token
                FROM devices
                WHERE device_id = ? AND is_active = 1
                ORDER BY last_seen_at DESC, updated_at DESC
                """,
                (device_id,),
            ).fetchall()

            if not replace_existing and active_rows:
                current = active_rows[0]
                current_number = str(current["virtual_number"])
                final_token = fcm_token if fcm_token else current["fcm_token"]
                conn.execute(
                    """
                    UPDATE devices
                    SET fcm_token = ?, last_seen_at = ?, updated_at = ?, device_id = ?
                    WHERE virtual_number = ?
                    """,
                    (final_token, now_ms, now_ms, device_id, current_number),
                )
                for extra in active_rows[1:]:
                    extra_num = str(extra["virtual_number"])
                    conn.execute(
                        """
                        UPDATE devices
                        SET is_active = 0, deactivated_at = ?, fcm_token = NULL, updated_at = ?
                        WHERE virtual_number = ?
                        """,
                        (now_ms, now_ms, extra_num),
                    )
                    conn.execute("DELETE FROM pending_messages WHERE to_number = ?", (extra_num,))
                    deactivated.append(extra_num)
                conn.commit()
                return current_number, True, deactivated

            owner_row = conn.execute(
                "SELECT device_id, is_active FROM devices WHERE virtual_number = ?",
                (requested_number,),
            ).fetchone()
            if (
                owner_row is not None
                and int(owner_row["is_active"]) == 1
                and owner_row["device_id"]
                and str(owner_row["device_id"]) != device_id
            ):
                raise HTTPException(
                    status_code=409,
                    detail="Virtual number is already bound to another device",
                )

            existing_token = None
            for row in active_rows:
                old_num = str(row["virtual_number"])
                if old_num != requested_number:
                    if not existing_token and row["fcm_token"]:
                        existing_token = str(row["fcm_token"])
                    conn.execute(
                        """
                        UPDATE devices
                        SET is_active = 0, deactivated_at = ?, fcm_token = NULL, updated_at = ?
                        WHERE virtual_number = ?
                        """,
                        (now_ms, now_ms, old_num),
                    )
                    conn.execute("DELETE FROM pending_messages WHERE to_number = ?", (old_num,))
                    deactivated.append(old_num)

            final_token = fcm_token if fcm_token else existing_token
            conn.execute(
                """
                INSERT INTO devices (
                    virtual_number, device_id, fcm_token,
                    is_active, last_seen_at, deactivated_at, updated_at
                )
                VALUES (?, ?, ?, 1, ?, NULL, ?)
                ON CONFLICT(virtual_number) DO UPDATE SET
                    device_id = excluded.device_id,
                    fcm_token = COALESCE(excluded.fcm_token, devices.fcm_token),
                    is_active = 1,
                    last_seen_at = excluded.last_seen_at,
                    deactivated_at = NULL,
                    updated_at = excluded.updated_at
                """,
                (requested_number, device_id, final_token, now_ms, now_ms),
            )
            conn.commit()
            return requested_number, False, deactivated
        finally:
            conn.close()


def touch_last_seen(virtual_number: str) -> Optional[bool]:
    now_ms = now_millis()
    with db_lock:
        conn = get_db()
        try:
            row = conn.execute(
                "SELECT is_active FROM devices WHERE virtual_number = ?",
                (virtual_number,),
            ).fetchone()
            if row is None:
                return None
            if int(row["is_active"]) == 0:
                return False
            conn.execute(
                "UPDATE devices SET last_seen_at = ?, updated_at = ? WHERE virtual_number = ?",
                (now_ms, now_ms, virtual_number),
            )
            conn.commit()
            return True
        finally:
            conn.close()


def get_device_record(virtual_number: str) -> Optional[dict]:
    with db_lock:
        conn = get_db()
        try:
            row = conn.execute(
                """
                SELECT virtual_number, device_id, fcm_token, is_active, last_seen_at, deactivated_at, updated_at
                FROM devices
                WHERE virtual_number = ?
                """,
                (virtual_number,),
            ).fetchone()
            if row is None:
                return None
            return {
                "virtual_number": str(row["virtual_number"]),
                "device_id": row["device_id"],
                "fcm_token": row["fcm_token"],
                "is_active": int(row["is_active"]) == 1,
                "last_seen_at": int(row["last_seen_at"] or row["updated_at"] or 0),
                "deactivated_at": int(row["deactivated_at"]) if row["deactivated_at"] is not None else None,
            }
        finally:
            conn.close()


def get_health_counts() -> Tuple[int, int]:
    with db_lock:
        conn = get_db()
        try:
            active_row = conn.execute("SELECT COUNT(*) AS cnt FROM devices WHERE is_active = 1").fetchone()
            inactive_row = conn.execute("SELECT COUNT(*) AS cnt FROM devices WHERE is_active = 0").fetchone()
            return int(active_row["cnt"]), int(inactive_row["cnt"])
        finally:
            conn.close()


def cleanup_stale_records() -> dict:
    now_ms = now_millis()
    retention_cutoff = now_ms - (INACTIVE_RETENTION_DAYS * 86_400_000)
    pending_cutoff = now_ms - (PENDING_TTL_DAYS * 86_400_000)
    with db_lock:
        conn = get_db()
        try:
            cur_devices = conn.execute(
                """
                DELETE FROM devices
                WHERE (is_active = 0 AND COALESCE(deactivated_at, updated_at) < ?)
                   OR (is_active = 1 AND COALESCE(NULLIF(last_seen_at, 0), updated_at) < ?)
                """,
                (retention_cutoff, retention_cutoff),
            )
            cur_pending = conn.execute(
                """
                DELETE FROM pending_messages
                WHERE timestamp < ?
                   OR to_number NOT IN (SELECT virtual_number FROM devices WHERE is_active = 1)
                """,
                (pending_cutoff,),
            )
            cur_receipts = conn.execute(
                """
                DELETE FROM pending_receipts
                WHERE timestamp < ?
                   OR to_number NOT IN (SELECT virtual_number FROM devices WHERE is_active = 1)
                """,
                (pending_cutoff,),
            )
            conn.commit()
            return {
                "deleted_devices": cur_devices.rowcount or 0,
                "deleted_pending_messages": cur_pending.rowcount or 0,
                "deleted_pending_receipts": cur_receipts.rowcount or 0,
            }
        finally:
            conn.close()


def resolve_peer_status(virtual_number: str) -> dict:
    record = get_device_record(virtual_number)
    if record is None:
        return {
            "virtual_number": virtual_number,
            "registered": False,
            "active": False,
            "online": False,
            "last_seen_at": None,
            "status": "unregistered",
        }
    if not record["is_active"]:
        return {
            "virtual_number": virtual_number,
            "registered": True,
            "active": False,
            "online": False,
            "last_seen_at": record["last_seen_at"] or None,
            "status": "inactive",
        }
    is_online = manager.is_online(virtual_number)
    return {
        "virtual_number": virtual_number,
        "registered": True,
        "active": True,
        "online": is_online,
        "last_seen_at": record["last_seen_at"] or None,
        "status": "online" if is_online else "offline",
    }


def get_fcm_token(virtual_number: str) -> Optional[str]:
    record = get_device_record(virtual_number)
    if record and record["is_active"] and record["fcm_token"]:
        return str(record["fcm_token"])
    return None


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
            with suppress(Exception):
                await previous.close(code=1000)
        self._connections[virtual_number] = websocket

    async def force_disconnect(self, virtual_number: str, code: int = 4001, reason: str = "Number inactive") -> None:
        ws = self._connections.pop(virtual_number, None)
        if ws is not None:
            with suppress(Exception):
                await ws.close(code=code, reason=reason)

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


async def cleanup_loop() -> None:
    while True:
        await asyncio.sleep(CLEANUP_INTERVAL_SECONDS)
        with suppress(Exception):
            cleanup_stale_records()


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    init_fcm()
    cleanup_stale_records()
    task = asyncio.create_task(cleanup_loop())
    try:
        yield
    finally:
        task.cancel()
        with suppress(asyncio.CancelledError):
            await task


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
    replace_existing: bool = False


class SendMessageRequest(BaseModel):
    id: str
    from_number: str
    to_number: str
    body: str = ""
    timestamp: int
    media_base64: Optional[str] = None
    media_mime_type: Optional[str] = None


class UploadGreetingRequest(BaseModel):
    owner_number: str
    audio_base64: str
    mime_type: str = "audio/mp4"
    duration_seconds: int = 0


class LeaveVoicemailRequest(BaseModel):
    id: str
    from_number: str
    to_number: str
    audio_base64: str
    mime_type: str = "audio/mp4"
    duration_seconds: int = 0
    timestamp: int


@app.get("/")
async def root():
    return {"status": "ok", "service": "phone-signaling", "version": APP_VERSION}


@app.get("/health")
async def health():
    active_count, inactive_count = get_health_counts()
    return {
        "status": "ok",
        "version": APP_VERSION,
        "active_numbers": active_count,
        "inactive_numbers": inactive_count,
        "retention_days": INACTIVE_RETENTION_DAYS,
    }


@app.get("/api/v1/audio")
async def list_call_audio():
    items = []
    for sound_key, filename in CALL_AUDIO_FILES.items():
        file_path = os.path.join(ASSETS_DIR, filename)
        items.append(
            {
                "key": sound_key,
                "filename": filename,
                "available": os.path.isfile(file_path),
                "url": f"/api/v1/audio/{sound_key}",
            }
        )
    return {"assets_dir": "server/assets", "sounds": items}


@app.get("/api/v1/audio/{sound_key}")
async def get_call_audio(sound_key: str):
    filename = CALL_AUDIO_FILES.get(sound_key.strip().lower())
    if not filename:
        raise HTTPException(status_code=404, detail="Unknown audio cue key")
    file_path = os.path.join(ASSETS_DIR, filename)
    if not os.path.isfile(file_path):
        raise HTTPException(status_code=404, detail=f"Audio asset not uploaded: {filename}")
    media_type = mimetypes.guess_type(file_path)[0] or "audio/mpeg"
    return FileResponse(path=file_path, media_type=media_type, filename=filename)


@app.post("/api/v1/numbers/register")
async def register_number(request: RegisterNumberRequest):
    number = normalize_number(request.virtual_number)
    did = request.device_id.strip()
    if not number or not did:
        raise HTTPException(status_code=400, detail="virtual_number and device_id are required")
    token = request.fcm_token.strip() if request.fcm_token else None
    active_number, restored, deactivated = register_or_restore_device(
        requested_number=number,
        device_id=did,
        fcm_token=token,
        replace_existing=request.replace_existing,
    )
    for old_num in deactivated:
        await manager.force_disconnect(old_num, code=4001, reason="Number replaced")
    return {
        "virtual_number": active_number,
        "device_id": did,
        "registered": True,
        "active": True,
        "restored": restored,
        "deactivated_numbers": deactivated,
    }


@app.get("/api/v1/peers/{number}")
async def peer_status(number: str):
    normalized = normalize_number(number)
    if not normalized:
        return {
            "virtual_number": "",
            "registered": False,
            "active": False,
            "online": False,
            "last_seen_at": None,
            "status": "unregistered",
        }
    return resolve_peer_status(normalized)


@app.get("/api/v1/messages/pending")
async def pending_messages(number: str = Query(...)):
    normalized = normalize_number(number)
    if not normalized:
        return []
    touch_last_seen(normalized)
    return pop_pending_messages(normalized)


@app.post("/api/v1/messages/send")
async def send_message(request: SendMessageRequest):
    from_num = normalize_number(request.from_number)
    to_num = normalize_number(request.to_number)
    if not from_num or not to_num:
        raise HTTPException(status_code=400, detail="from_number and to_number are required")
    if request.media_base64 and len(request.media_base64) > MAX_MEDIA_BASE64_CHARS:
        raise HTTPException(status_code=413, detail="Media attachment too large")

    peer = resolve_peer_status(to_num)
    if not peer["registered"]:
        raise HTTPException(
            status_code=404,
            detail={"status": "unregistered", "message": "Recipient is not registered on SMSIP"},
        )
    if not peer["active"]:
        raise HTTPException(
            status_code=410,
            detail={"status": "inactive", "message": "Recipient virtual number is no longer active"},
        )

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


@app.put("/api/v1/voicemail/greeting")
async def upload_voicemail_greeting(request: UploadGreetingRequest):
    owner = normalize_number(request.owner_number)
    if not owner or not request.audio_base64.strip():
        raise HTTPException(status_code=400, detail="owner_number and audio_base64 are required")
    if len(request.audio_base64) > MAX_GREETING_BASE64_CHARS:
        raise HTTPException(status_code=413, detail="Greeting audio exceeds size limit")
    updated = now_millis()
    duration = max(0, min(60, int(request.duration_seconds)))
    mime = request.mime_type.strip() or "audio/mp4"
    with db_lock:
        conn = get_db()
        try:
            conn.execute(
                """
                INSERT INTO voicemail_greetings(owner_number, audio_base64, mime_type, duration_seconds, updated_at)
                VALUES(?, ?, ?, ?, ?)
                ON CONFLICT(owner_number) DO UPDATE SET
                    audio_base64 = excluded.audio_base64,
                    mime_type = excluded.mime_type,
                    duration_seconds = excluded.duration_seconds,
                    updated_at = excluded.updated_at
                """,
                (owner, request.audio_base64.strip(), mime, duration, updated),
            )
            conn.commit()
        finally:
            conn.close()
    return {"status": "ok", "owner_number": owner, "duration_seconds": duration, "updated_at": updated}


@app.get("/api/v1/voicemail/greeting/{virtual_number}")
async def get_voicemail_greeting(virtual_number: str):
    owner = normalize_number(virtual_number)
    if not owner:
        raise HTTPException(status_code=400, detail="Invalid virtual number")
    with db_lock:
        conn = get_db()
        try:
            row = conn.execute(
                """
                SELECT owner_number, audio_base64, mime_type, duration_seconds, updated_at
                FROM voicemail_greetings
                WHERE owner_number = ?
                """,
                (owner,),
            ).fetchone()
        finally:
            conn.close()
    if not row:
        raise HTTPException(status_code=404, detail="No custom greeting uploaded")
    return dict(row)


@app.delete("/api/v1/voicemail/greeting/{virtual_number}")
async def delete_voicemail_greeting(virtual_number: str):
    owner = normalize_number(virtual_number)
    if not owner:
        raise HTTPException(status_code=400, detail="Invalid virtual number")
    with db_lock:
        conn = get_db()
        try:
            conn.execute("DELETE FROM voicemail_greetings WHERE owner_number = ?", (owner,))
            conn.commit()
        finally:
            conn.close()
    return {"status": "ok"}


@app.post("/api/v1/voicemail/leave")
async def leave_voicemail(request: LeaveVoicemailRequest):
    from_num = normalize_number(request.from_number)
    to_num = normalize_number(request.to_number)
    vm_id = request.id.strip() or f"vm_{now_millis()}"
    if not from_num or not to_num or not request.audio_base64.strip():
        raise HTTPException(status_code=400, detail="from_number, to_number, and audio_base64 are required")
    if len(request.audio_base64) > MAX_VOICEMAIL_BASE64_CHARS:
        raise HTTPException(status_code=413, detail="Voicemail audio exceeds size limit")
    peer = resolve_peer_status(to_num)
    if not peer["registered"] or not peer["active"]:
        raise HTTPException(status_code=404, detail="Recipient is not registered or active")
    duration = max(0, min(120, int(request.duration_seconds)))
    mime = request.mime_type.strip() or "audio/mp4"
    created_at = request.timestamp if request.timestamp > 0 else now_millis()

    envelope = {
        "type": "voicemail",
        "id": vm_id,
        "from": from_num,
        "to": to_num,
        "body": str(duration),
        "media_base64": request.audio_base64.strip(),
        "media_mime_type": mime,
        "timestamp": created_at,
    }
    delivered = await manager.send_json(to_num, envelope)
    if not delivered:
        with db_lock:
            conn = get_db()
            try:
                conn.execute(
                    """
                    INSERT OR REPLACE INTO voicemails(id, from_number, to_number, audio_base64, mime_type, duration_seconds, created_at)
                    VALUES(?, ?, ?, ?, ?, ?, ?)
                    """,
                    (vm_id, from_num, to_num, request.audio_base64.strip(), mime, duration, created_at),
                )
                conn.execute(
                    """
                    DELETE FROM voicemails
                    WHERE to_number = ? AND id NOT IN (
                        SELECT id FROM voicemails WHERE to_number = ? ORDER BY created_at DESC LIMIT ?
                    )
                    """,
                    (to_num, to_num, MAX_PENDING_PER_USER),
                )
                conn.commit()
            finally:
                conn.close()
        send_fcm_data(
            to_num,
            {
                "type": "voicemail",
                "id": vm_id,
                "from": from_num,
                "duration_seconds": str(duration),
                "mime_type": mime,
                "timestamp": str(created_at),
            },
            high_priority=True,
        )
        return {"status": "queued", "id": vm_id}
    return {"status": "delivered", "id": vm_id}


@app.get("/api/v1/voicemail/inbox/{virtual_number}")
async def get_voicemail_inbox(virtual_number: str):
    owner = normalize_number(virtual_number)
    if not owner:
        raise HTTPException(status_code=400, detail="Invalid virtual number")
    with db_lock:
        conn = get_db()
        try:
            rows = conn.execute(
                """
                SELECT id, from_number, to_number, audio_base64, mime_type, duration_seconds, created_at
                FROM voicemails
                WHERE to_number = ?
                ORDER BY created_at DESC
                LIMIT 50
                """,
                (owner,),
            ).fetchall()
        finally:
            conn.close()
    return [dict(r) for r in rows]


@app.delete("/api/v1/voicemail/{voicemail_id}")
async def delete_voicemail(voicemail_id: str):
    vid = voicemail_id.strip()
    if not vid:
        raise HTTPException(status_code=400, detail="Invalid voicemail id")
    with db_lock:
        conn = get_db()
        try:
            conn.execute("DELETE FROM voicemails WHERE id = ?", (vid,))
            conn.commit()
        finally:
            conn.close()
    return {"status": "ok"}


DEFAULT_STUN_URLS = (
    "stun:stun.l.google.com:19302,"
    "stun:stun1.l.google.com:19302,"
    "stun:stun2.l.google.com:19302,"
    "stun:stun3.l.google.com:19302,"
    "stun:stun4.l.google.com:19302,"
    "stun:stun.cloudflare.com:3478,"
    "stun:global.stun.twilio.com:3478"
)


class ReceiptAckRequest(BaseModel):
    receipt_type: str = "delivery_ack"
    message_id: str
    from_number: str
    to_number: str
    status: str = "DELIVERED"
    timestamp: Optional[int] = None


def store_pending_receipt(
    receipt_type: str,
    message_id: str,
    from_number: str,
    to_number: str,
    status: str,
    timestamp: int,
) -> None:
    safe_type = "read_receipt" if receipt_type == "read_receipt" else "delivery_ack"
    rec_id = f"{safe_type}:{message_id}:{to_number}"
    with db_lock:
        conn = get_db()
        try:
            conn.execute(
                """
                INSERT OR REPLACE INTO pending_receipts
                (id, receipt_type, message_id, from_number, to_number, status, timestamp)
                VALUES(?, ?, ?, ?, ?, ?, ?)
                """,
                (rec_id, safe_type, message_id, from_number, to_number, status, timestamp),
            )
            conn.commit()
        finally:
            conn.close()


def pop_pending_receipts(to_number: str) -> List[dict]:
    with db_lock:
        conn = get_db()
        try:
            rows = conn.execute(
                """
                SELECT receipt_type, message_id, from_number, to_number, status, timestamp
                FROM pending_receipts
                WHERE to_number = ?
                ORDER BY timestamp ASC
                """,
                (to_number,),
            ).fetchall()
            if rows:
                conn.execute("DELETE FROM pending_receipts WHERE to_number = ?", (to_number,))
                conn.commit()
            return [
                {
                    "type": r["receipt_type"],
                    "id": r["message_id"],
                    "from": r["from_number"],
                    "to": r["to_number"],
                    "status": r["status"],
                    "timestamp": int(r["timestamp"]),
                }
                for r in rows
            ]
        finally:
            conn.close()


@app.post("/api/v1/receipts/ack")
async def post_receipt_ack(request: ReceiptAckRequest):
    from_num = normalize_number(request.from_number)
    to_num = normalize_number(request.to_number)
    msg_id = request.message_id.strip()
    if not from_num or not to_num or not msg_id:
        raise HTTPException(status_code=400, detail="from_number, to_number, and message_id are required")
    safe_type = "read_receipt" if request.receipt_type == "read_receipt" else "delivery_ack"
    safe_status = "READ" if safe_type == "read_receipt" else (request.status.strip().upper() or "DELIVERED")
    ts = int(request.timestamp or now_millis())
    envelope = {
        "type": safe_type,
        "id": msg_id,
        "from": from_num,
        "to": to_num,
        "status": safe_status,
        "timestamp": ts,
    }
    delivered = await manager.send_json(to_num, envelope)
    if not delivered:
        store_pending_receipt(safe_type, msg_id, from_num, to_num, safe_status, ts)
    return {"status": "delivered" if delivered else "queued"}


@app.get("/api/v1/receipts/pending")
async def get_pending_receipts(number: str = Query(...)):
    normalized = normalize_number(number)
    if not normalized:
        raise HTTPException(status_code=400, detail="Invalid virtual number")
    return pop_pending_receipts(normalized)


@app.get("/api/v1/ice-servers")
async def ice_servers():
    raw_stun = os.getenv("STUN_URLS", "").strip()
    if not raw_stun:
        raw_stun = DEFAULT_STUN_URLS
    stun_urls = [u.strip() for u in raw_stun.split(",") if u.strip()]
    if not stun_urls:
        stun_urls = [u.strip() for u in DEFAULT_STUN_URLS.split(",") if u.strip()]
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

    owner_active = touch_last_seen(owner)
    if owner_active is False:
        await websocket.close(code=4001, reason="Number inactive")
        return

    await manager.connect(owner, websocket)
    try:
        for receipt in pop_pending_receipts(owner):
            await manager.send_json(owner, receipt)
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
                touch_last_seen(owner)
                await manager.send_json(owner, {"type": "pong", "timestamp": now_millis()})
                continue

            if not to_num:
                continue

            if msg_type == "chat_message":
                msg_id = str(envelope.get("id") or f"{now_millis()}")
                peer = resolve_peer_status(to_num)
                if not peer["registered"] or not peer["active"]:
                    reason = "unregistered" if not peer["registered"] else "inactive"
                    await manager.send_json(
                        owner,
                        {
                            "type": "delivery_error",
                            "id": msg_id,
                            "from": to_num,
                            "to": owner,
                            "status": "FAILED",
                            "body": reason,
                            "timestamp": now_millis(),
                        },
                    )
                    continue

                delivered = await manager.send_json(to_num, envelope)
                if not delivered:
                    body = str(envelope.get("body") or "")
                    ts = int(envelope.get("timestamp") or now_millis())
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

            if msg_type == "offer" and to_num == from_num:
                await manager.send_json(
                    owner,
                    {
                        "type": "delivery_error",
                        "id": str(envelope.get("id") or f"{now_millis()}"),
                        "from": to_num,
                        "to": owner,
                        "status": "FAILED",
                        "body": "self_call",
                        "timestamp": now_millis(),
                    },
                )
                continue

            delivered = await manager.send_json(to_num, envelope)
            if not delivered and msg_type in ("delivery_ack", "read_receipt"):
                rec_msg_id = str(envelope.get("id") or "").strip()
                if rec_msg_id:
                    rec_status = "READ" if msg_type == "read_receipt" else str(envelope.get("status") or "DELIVERED")
                    store_pending_receipt(
                        receipt_type=msg_type,
                        message_id=rec_msg_id,
                        from_number=from_num,
                        to_number=to_num,
                        status=rec_status,
                        timestamp=int(envelope.get("timestamp") or now_millis()),
                    )
                continue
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
