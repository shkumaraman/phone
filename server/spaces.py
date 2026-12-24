import json
import re
import time
import uuid
from typing import Callable, Dict, List, Optional

from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel

MAX_SPACE_MEDIA_BASE64_CHARS = 900_000
MAX_PENDING_SPACE_EVENTS_PER_USER = 300
ALLOWED_SLOW_MODES = {0, 10, 30, 60, 300, 900, 3600}

URL_REGEX = re.compile(
    r"(https?://\S+|www\.\S+|[a-zA-Z0-9-]+\.(com|in|org|net|io|co|me|dev|app|ai)\b)",
    re.IGNORECASE,
)


class SpaceMemberInput(BaseModel):
    member_number: str
    display_name: str = ""


class CreateSpaceRequest(BaseModel):
    space_id: Optional[str] = None
    name: str
    description: str = ""
    owner_number: str
    owner_name: str = ""
    avatar_tint_index: int = 0
    members: List[SpaceMemberInput] = []
    can_send_messages: bool = True
    can_send_media: bool = True
    can_send_links: bool = True
    can_add_members: bool = True
    can_edit_info: bool = False
    can_pin_messages: bool = False
    slow_mode_seconds: int = 0


class UpdateSpaceInfoRequest(BaseModel):
    actor_number: str
    name: str
    description: str = ""


class UpdateSpaceRulesRequest(BaseModel):
    actor_number: str
    can_send_messages: bool = True
    can_send_media: bool = True
    can_send_links: bool = True
    can_add_members: bool = True
    can_edit_info: bool = False
    can_pin_messages: bool = False
    slow_mode_seconds: int = 0


class AddSpaceMembersRequest(BaseModel):
    actor_number: str
    members: List[SpaceMemberInput] = []


class UpdateMemberRoleRequest(BaseModel):
    actor_number: str
    role: str = "MEMBER"
    admin_can_edit_info: bool = False
    admin_can_delete_messages: bool = False
    admin_can_restrict_members: bool = False
    admin_can_pin_messages: bool = False
    admin_can_add_members: bool = False
    admin_can_manage_rules: bool = False
    is_restricted: bool = False
    restricted_can_send_messages: bool = False
    restricted_can_send_media: bool = False
    restricted_can_send_links: bool = False


class TransferOwnershipRequest(BaseModel):
    actor_number: str
    new_owner_number: str


class PinSpaceMessageRequest(BaseModel):
    actor_number: str
    message_id: Optional[str] = None
    preview: Optional[str] = None
    sender_name: Optional[str] = None


class SendSpaceMessageRequest(BaseModel):
    id: Optional[str] = None
    sender_number: str
    sender_name: str = ""
    body: str = ""
    timestamp: Optional[int] = None
    media_base64: Optional[str] = None
    media_mime_type: Optional[str] = None


class DeleteSpaceMessageRequest(BaseModel):
    actor_number: str
    message_id: str
    sender_number: Optional[str] = None
    timestamp: Optional[int] = None


def init_space_tables(conn) -> None:
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS spaces (
            space_id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT '',
            owner_number TEXT NOT NULL,
            avatar_tint_index INTEGER NOT NULL DEFAULT 0,
            can_send_messages INTEGER NOT NULL DEFAULT 1,
            can_send_media INTEGER NOT NULL DEFAULT 1,
            can_send_links INTEGER NOT NULL DEFAULT 1,
            can_add_members INTEGER NOT NULL DEFAULT 1,
            can_edit_info INTEGER NOT NULL DEFAULT 0,
            can_pin_messages INTEGER NOT NULL DEFAULT 0,
            slow_mode_seconds INTEGER NOT NULL DEFAULT 0,
            pinned_message_id TEXT,
            pinned_message_preview TEXT,
            pinned_message_sender TEXT,
            created_at INTEGER NOT NULL,
            updated_at INTEGER NOT NULL
        )
        """
    )
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS space_members (
            space_id TEXT NOT NULL,
            member_number TEXT NOT NULL,
            display_name TEXT NOT NULL DEFAULT '',
            role TEXT NOT NULL DEFAULT 'MEMBER',
            is_registered_on_smsip INTEGER NOT NULL DEFAULT 0,
            admin_can_edit_info INTEGER NOT NULL DEFAULT 0,
            admin_can_delete_messages INTEGER NOT NULL DEFAULT 0,
            admin_can_restrict_members INTEGER NOT NULL DEFAULT 0,
            admin_can_pin_messages INTEGER NOT NULL DEFAULT 0,
            admin_can_add_members INTEGER NOT NULL DEFAULT 0,
            admin_can_manage_rules INTEGER NOT NULL DEFAULT 0,
            is_restricted INTEGER NOT NULL DEFAULT 0,
            restricted_can_send_messages INTEGER NOT NULL DEFAULT 0,
            restricted_can_send_media INTEGER NOT NULL DEFAULT 0,
            restricted_can_send_links INTEGER NOT NULL DEFAULT 0,
            last_sent_at INTEGER NOT NULL DEFAULT 0,
            joined_at INTEGER NOT NULL,
            PRIMARY KEY (space_id, member_number)
        )
        """
    )
    conn.execute(
        "CREATE INDEX IF NOT EXISTS idx_space_members_num ON space_members(member_number)"
    )
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS pending_space_events (
            id TEXT PRIMARY KEY,
            event_type TEXT NOT NULL,
            space_id TEXT NOT NULL,
            message_id TEXT,
            to_number TEXT NOT NULL,
            payload_json TEXT NOT NULL,
            timestamp INTEGER NOT NULL
        )
        """
    )
    conn.execute(
        "CREATE INDEX IF NOT EXISTS idx_pending_space_events_to ON pending_space_events(to_number, timestamp)"
    )


def cleanup_stale_space_events(conn, pending_cutoff_ms: int) -> int:
    cur = conn.execute(
        "DELETE FROM pending_space_events WHERE timestamp < ?",
        (pending_cutoff_ms,),
    )
    return cur.rowcount or 0


def _now_ms() -> int:
    return int(time.time() * 1000)


def _normalize_slow_mode(val: int) -> int:
    v = max(0, int(val or 0))
    if v in ALLOWED_SLOW_MODES:
        return v
    return min(ALLOWED_SLOW_MODES, key=lambda x: abs(x - v))


def _row_to_space_dict(row, members: List[dict]) -> dict:
    return {
        "space_id": str(row["space_id"]),
        "name": str(row["name"]),
        "description": str(row["description"] or ""),
        "owner_number": str(row["owner_number"]),
        "avatar_tint_index": int(row["avatar_tint_index"] or 0),
        "can_send_messages": bool(row["can_send_messages"]),
        "can_send_media": bool(row["can_send_media"]),
        "can_send_links": bool(row["can_send_links"]),
        "can_add_members": bool(row["can_add_members"]),
        "can_edit_info": bool(row["can_edit_info"]),
        "can_pin_messages": bool(row["can_pin_messages"]),
        "slow_mode_seconds": int(row["slow_mode_seconds"] or 0),
        "pinned_message_id": row["pinned_message_id"],
        "pinned_message_preview": row["pinned_message_preview"],
        "pinned_message_sender": row["pinned_message_sender"],
        "created_at": int(row["created_at"]),
        "updated_at": int(row["updated_at"]),
        "members": members,
    }


def _row_to_member_dict(row, live_registered: Optional[bool] = None) -> dict:
    is_reg = bool(row["is_registered_on_smsip"]) if live_registered is None else live_registered
    return {
        "space_id": str(row["space_id"]),
        "member_number": str(row["member_number"]),
        "display_name": str(row["display_name"] or ""),
        "role": str(row["role"] or "MEMBER").upper(),
        "is_registered_on_smsip": is_reg,
        "admin_can_edit_info": bool(row["admin_can_edit_info"]),
        "admin_can_delete_messages": bool(row["admin_can_delete_messages"]),
        "admin_can_restrict_members": bool(row["admin_can_restrict_members"]),
        "admin_can_pin_messages": bool(row["admin_can_pin_messages"]),
        "admin_can_add_members": bool(row["admin_can_add_members"]),
        "admin_can_manage_rules": bool(row["admin_can_manage_rules"]),
        "is_restricted": bool(row["is_restricted"]),
        "restricted_can_send_messages": bool(row["restricted_can_send_messages"]),
        "restricted_can_send_media": bool(row["restricted_can_send_media"]),
        "restricted_can_send_links": bool(row["restricted_can_send_links"]),
        "last_sent_at": int(row["last_sent_at"] or 0),
        "joined_at": int(row["joined_at"]),
    }


def create_spaces_router(
    *,
    get_db: Callable,
    db_lock,
    normalize_number: Callable[[str], str],
    resolve_peer_status: Callable[[str], dict],
    resolve_device_numbers_for_identity: Callable[[str, Optional[str]], List[str]],
    are_same_device: Callable[[str, str], bool],
    manager,
    send_fcm_data: Callable[..., bool],
) -> APIRouter:
    router = APIRouter(prefix="/api/v1/spaces", tags=["spaces"])

    def _is_registered(num: str) -> bool:
        peer = resolve_peer_status(num)
        return bool(peer.get("registered") and peer.get("active"))

    def _load_space_full(conn, space_id: str) -> Optional[dict]:
        row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
        if row is None:
            return None
        member_rows = conn.execute(
            """
            SELECT * FROM space_members
            WHERE space_id = ?
            ORDER BY CASE role WHEN 'OWNER' THEN 0 WHEN 'ADMIN' THEN 1 ELSE 2 END, display_name ASC, joined_at ASC
            """,
            (space_id,),
        ).fetchall()
        members = [_row_to_member_dict(r, live_registered=_is_registered(str(r["member_number"]))) for r in member_rows]
        return _row_to_space_dict(row, members)

    def _find_actor_member(conn, space_id: str, actor_num: str):
        candidates = resolve_device_numbers_for_identity(actor_num, None)
        if actor_num not in candidates:
            candidates.append(actor_num)
        for cand in candidates:
            row = conn.execute(
                "SELECT * FROM space_members WHERE space_id = ? AND member_number = ?",
                (space_id, cand),
            ).fetchone()
            if row is not None:
                return row
        return None

    def _queue_pending_event(
        conn,
        event_id: str,
        event_type: str,
        space_id: str,
        to_number: str,
        envelope: dict,
        timestamp: int,
        message_id: Optional[str] = None,
    ) -> None:
        conn.execute(
            """
            INSERT OR REPLACE INTO pending_space_events
            (id, event_type, space_id, message_id, to_number, payload_json, timestamp)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            (
                f"{event_id}:{to_number}",
                event_type,
                space_id,
                message_id,
                to_number,
                json.dumps(envelope),
                timestamp,
            ),
        )
        conn.execute(
            """
            DELETE FROM pending_space_events
            WHERE to_number = ? AND id NOT IN (
                SELECT id FROM pending_space_events
                WHERE to_number = ?
                ORDER BY timestamp DESC
                LIMIT ?
            )
            """,
            (to_number, to_number, MAX_PENDING_SPACE_EVENTS_PER_USER),
        )

    async def _fanout(
        targets: List[str],
        actor_num: str,
        envelope: dict,
        space_id: str,
        event_id: str,
        event_type: str,
        timestamp: int,
        message_id: Optional[str] = None,
        skip_actor_device: bool = True,
    ) -> Dict[str, str]:
        results: Dict[str, str] = {}
        seen = set()
        for raw_target in targets:
            target = normalize_number(raw_target)
            if not target or target in seen:
                continue
            seen.add(target)
            if skip_actor_device and are_same_device(actor_num, target):
                continue
            if not _is_registered(target):
                results[target] = "unregistered"
                continue
            delivered = await manager.send_json(target, envelope)
            if delivered:
                results[target] = "delivered"
            else:
                with db_lock:
                    conn = get_db()
                    try:
                        _queue_pending_event(
                            conn=conn,
                            event_id=event_id,
                            event_type=event_type,
                            space_id=space_id,
                            to_number=target,
                            envelope=envelope,
                            timestamp=timestamp,
                            message_id=message_id,
                        )
                        conn.commit()
                    finally:
                        conn.close()
                fcm_data = {
                    "type": event_type,
                    "id": event_id,
                    "space_id": space_id,
                    "from": actor_num,
                    "to": target,
                    "timestamp": str(timestamp),
                }
                if event_type == "space_message":
                    fcm_data["body"] = str(envelope.get("body") or "")[:200]
                    fcm_data["sender_name"] = str(envelope.get("sender_name") or "")[:80]
                send_fcm_data(target, fcm_data, high_priority=True)
                results[target] = "queued"
        return results

    def _space_event_envelope(event_id: str, event_type: str, space: dict, actor_num: str, note: str, ts: int) -> dict:
        return {
            "type": "space_event",
            "id": event_id,
            "from": actor_num,
            "to": space["space_id"],
            "status": event_type,
            "body": json.dumps({"event_type": event_type, "note": note, "space": space}),
            "timestamp": ts,
        }

    @router.get("/events/pending")
    async def get_pending_space_events(number: str = Query(...), device_id: Optional[str] = Query(default=None)):
        normalized = normalize_number(number)
        if not normalized and not (device_id or "").strip():
            return []
        targets = resolve_device_numbers_for_identity(normalized, device_id)
        clean = [n for n in dict.fromkeys(targets) if n]
        if not clean:
            return []
        placeholders = ",".join("?" for _ in clean)
        with db_lock:
            conn = get_db()
            try:
                rows = conn.execute(
                    f"""
                    SELECT payload_json
                    FROM pending_space_events
                    WHERE to_number IN ({placeholders})
                    ORDER BY timestamp ASC
                    """,
                    tuple(clean),
                ).fetchall()
                if rows:
                    conn.execute(
                        f"DELETE FROM pending_space_events WHERE to_number IN ({placeholders})",
                        tuple(clean),
                    )
                    conn.commit()
                out = []
                for r in rows:
                    try:
                        out.append(json.loads(r["payload_json"]))
                    except Exception:
                        continue
                return out
            finally:
                conn.close()

    @router.get("/mine")
    async def list_my_spaces(number: str = Query(...), device_id: Optional[str] = Query(default=None)):
        normalized = normalize_number(number)
        if not normalized and not (device_id or "").strip():
            return []
        targets = resolve_device_numbers_for_identity(normalized, device_id)
        clean = [n for n in dict.fromkeys(targets) if n]
        if not clean:
            return []
        placeholders = ",".join("?" for _ in clean)
        with db_lock:
            conn = get_db()
            try:
                ids = conn.execute(
                    f"""
                    SELECT DISTINCT space_id FROM space_members
                    WHERE member_number IN ({placeholders})
                    """,
                    tuple(clean),
                ).fetchall()
                spaces = []
                for r in ids:
                    s = _load_space_full(conn, str(r["space_id"]))
                    if s is not None:
                        spaces.append(s)
                spaces.sort(key=lambda x: x["updated_at"], reverse=True)
                return spaces
            finally:
                conn.close()

    @router.post("")
    async def create_space(request: CreateSpaceRequest):
        owner_num = normalize_number(request.owner_number)
        name = request.name.strip()
        if not owner_num or not name:
            raise HTTPException(status_code=400, detail="Space name and owner number are required")
        space_id = (request.space_id or "").strip() or f"space_{uuid.uuid4().hex[:16]}"
        now = _now_ms()
        slow_mode = _normalize_slow_mode(request.slow_mode_seconds)

        with db_lock:
            conn = get_db()
            try:
                conn.execute(
                    """
                    INSERT OR REPLACE INTO spaces (
                        space_id, name, description, owner_number, avatar_tint_index,
                        can_send_messages, can_send_media, can_send_links,
                        can_add_members, can_edit_info, can_pin_messages,
                        slow_mode_seconds, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        space_id,
                        name,
                        request.description.strip(),
                        owner_num,
                        int(request.avatar_tint_index),
                        1 if request.can_send_messages else 0,
                        1 if request.can_send_media else 0,
                        1 if request.can_send_links else 0,
                        1 if request.can_add_members else 0,
                        1 if request.can_edit_info else 0,
                        1 if request.can_pin_messages else 0,
                        slow_mode,
                        now,
                        now,
                    ),
                )
                conn.execute(
                    """
                    INSERT OR REPLACE INTO space_members (
                        space_id, member_number, display_name, role, is_registered_on_smsip,
                        admin_can_edit_info, admin_can_delete_messages, admin_can_restrict_members,
                        admin_can_pin_messages, admin_can_add_members, admin_can_manage_rules,
                        is_restricted, restricted_can_send_messages, restricted_can_send_media,
                        restricted_can_send_links, last_sent_at, joined_at
                    ) VALUES (?, ?, ?, 'OWNER', ?, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 0, ?)
                    """,
                    (space_id, owner_num, request.owner_name.strip() or owner_num, 1 if _is_registered(owner_num) else 0, now),
                )
                seen_nums = {owner_num}
                for m in request.members:
                    m_num = normalize_number(m.member_number)
                    if not m_num or m_num in seen_nums:
                        continue
                    seen_nums.add(m_num)
                    is_reg = 1 if _is_registered(m_num) else 0
                    conn.execute(
                        """
                        INSERT OR REPLACE INTO space_members (
                            space_id, member_number, display_name, role, is_registered_on_smsip, joined_at
                        ) VALUES (?, ?, ?, 'MEMBER', ?, ?)
                        """,
                        (space_id, m_num, m.display_name.strip() or m_num, is_reg, now),
                    )
                conn.commit()
                space = _load_space_full(conn, space_id)
            finally:
                conn.close()

        member_nums = [m["member_number"] for m in space["members"]]
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_created", space, owner_num, f"Created Space \"{name}\"", now)
        await _fanout(member_nums, owner_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.get("/{space_id}")
    async def get_space(space_id: str):
        with db_lock:
            conn = get_db()
            try:
                space = _load_space_full(conn, space_id)
            finally:
                conn.close()
        if space is None:
            raise HTTPException(status_code=404, detail="Space not found")
        return space

    @router.put("/{space_id}/info")
    async def update_space_info(space_id: str, request: UpdateSpaceInfoRequest):
        actor_num = normalize_number(request.actor_number)
        name = request.name.strip()
        if not name:
            raise HTTPException(status_code=400, detail="Space name cannot be empty")
        now = _now_ms()
        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                if actor is None:
                    raise HTTPException(status_code=403, detail="Not a member of this Space")
                role = str(actor["role"]).upper()
                allowed = (
                    role == "OWNER"
                    or (role == "ADMIN" and (bool(actor["admin_can_edit_info"]) or bool(s_row["can_edit_info"])))
                    or (role == "MEMBER" and bool(s_row["can_edit_info"]) and not bool(actor["is_restricted"]))
                )
                if not allowed:
                    raise HTTPException(status_code=403, detail="You do not have permission to edit Space info")
                conn.execute(
                    "UPDATE spaces SET name = ?, description = ?, updated_at = ? WHERE space_id = ?",
                    (name, request.description.strip(), now, space_id),
                )
                conn.commit()
                space = _load_space_full(conn, space_id)
            finally:
                conn.close()
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_updated", space, actor_num, f"Updated Space info", now)
        await _fanout([m["member_number"] for m in space["members"]], actor_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.put("/{space_id}/rules")
    async def update_space_rules(space_id: str, request: UpdateSpaceRulesRequest):
        actor_num = normalize_number(request.actor_number)
        slow_mode = _normalize_slow_mode(request.slow_mode_seconds)
        now = _now_ms()
        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                if actor is None:
                    raise HTTPException(status_code=403, detail="Not a member of this Space")
                role = str(actor["role"]).upper()
                allowed = role == "OWNER" or (role == "ADMIN" and bool(actor["admin_can_manage_rules"]))
                if not allowed:
                    raise HTTPException(status_code=403, detail="Only owner or authorized admins can change rules")
                conn.execute(
                    """
                    UPDATE spaces SET
                        can_send_messages = ?,
                        can_send_media = ?,
                        can_send_links = ?,
                        can_add_members = ?,
                        can_edit_info = ?,
                        can_pin_messages = ?,
                        slow_mode_seconds = ?,
                        updated_at = ?
                    WHERE space_id = ?
                    """,
                    (
                        1 if request.can_send_messages else 0,
                        1 if request.can_send_media else 0,
                        1 if request.can_send_links else 0,
                        1 if request.can_add_members else 0,
                        1 if request.can_edit_info else 0,
                        1 if request.can_pin_messages else 0,
                        slow_mode,
                        now,
                        space_id,
                    ),
                )
                conn.commit()
                space = _load_space_full(conn, space_id)
            finally:
                conn.close()
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_rules_updated", space, actor_num, "Space rules updated", now)
        await _fanout([m["member_number"] for m in space["members"]], actor_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.post("/{space_id}/members")
    async def add_space_members(space_id: str, request: AddSpaceMembersRequest):
        actor_num = normalize_number(request.actor_number)
        now = _now_ms()
        added_names: List[str] = []
        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                if actor is None:
                    raise HTTPException(status_code=403, detail="Not a member of this Space")
                role = str(actor["role"]).upper()
                allowed = (
                    role == "OWNER"
                    or (role == "ADMIN" and (bool(actor["admin_can_add_members"]) or bool(s_row["can_add_members"])))
                    or (role == "MEMBER" and bool(s_row["can_add_members"]) and not bool(actor["is_restricted"]))
                )
                if not allowed:
                    raise HTTPException(status_code=403, detail="You do not have permission to add members")
                for m in request.members:
                    m_num = normalize_number(m.member_number)
                    if not m_num:
                        continue
                    exists = conn.execute(
                        "SELECT 1 FROM space_members WHERE space_id = ? AND member_number = ?",
                        (space_id, m_num),
                    ).fetchone()
                    if exists:
                        continue
                    disp = m.display_name.strip() or m_num
                    conn.execute(
                        """
                        INSERT INTO space_members (space_id, member_number, display_name, role, is_registered_on_smsip, joined_at)
                        VALUES (?, ?, ?, 'MEMBER', ?, ?)
                        """,
                        (space_id, m_num, disp, 1 if _is_registered(m_num) else 0, now),
                    )
                    added_names.append(disp)
                conn.execute("UPDATE spaces SET updated_at = ? WHERE space_id = ?", (now, space_id))
                conn.commit()
                space = _load_space_full(conn, space_id)
            finally:
                conn.close()
        note = f"Added {', '.join(added_names)}" if added_names else "Members updated"
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_members_added", space, actor_num, note, now)
        await _fanout([m["member_number"] for m in space["members"]], actor_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.delete("/{space_id}/members/{member_number}")
    async def remove_space_member(space_id: str, member_number: str, actor_number: str = Query(...)):
        actor_num = normalize_number(actor_number)
        target_num = normalize_number(member_number)
        now = _now_ms()
        is_self_leave = are_same_device(actor_num, target_num)
        space_deleted = False
        remaining_targets: List[str] = []
        space_payload: Optional[dict] = None
        removed_name = target_num

        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                target = conn.execute(
                    "SELECT * FROM space_members WHERE space_id = ? AND member_number = ?",
                    (space_id, target_num),
                ).fetchone()
                if actor is None:
                    raise HTTPException(status_code=403, detail="Not a member of this Space")
                if target is None:
                    raise HTTPException(status_code=404, detail="Member not found")
                removed_name = str(target["display_name"] or target_num)
                actor_role = str(actor["role"]).upper()
                target_role = str(target["role"]).upper()

                if is_self_leave:
                    all_members = conn.execute("SELECT member_number FROM space_members WHERE space_id = ?", (space_id,)).fetchall()
                    if target_role == "OWNER" and len(all_members) > 1:
                        raise HTTPException(status_code=409, detail="Transfer ownership before leaving this Space")
                    if target_role == "OWNER" and len(all_members) <= 1:
                        conn.execute("DELETE FROM space_members WHERE space_id = ?", (space_id,))
                        conn.execute("DELETE FROM spaces WHERE space_id = ?", (space_id,))
                        conn.commit()
                        space_deleted = True
                else:
                    if target_role == "OWNER":
                        raise HTTPException(status_code=403, detail="The owner cannot be removed")
                    allowed = actor_role == "OWNER" or (
                        actor_role == "ADMIN" and bool(actor["admin_can_restrict_members"]) and target_role == "MEMBER"
                    )
                    if not allowed:
                        raise HTTPException(status_code=403, detail="You do not have permission to remove this member")

                if not space_deleted:
                    conn.execute(
                        "DELETE FROM space_members WHERE space_id = ? AND member_number = ?",
                        (space_id, target_num),
                    )
                    conn.execute("UPDATE spaces SET updated_at = ? WHERE space_id = ?", (now, space_id))
                    conn.commit()
                    space_payload = _load_space_full(conn, space_id)
                    remaining_targets = [m["member_number"] for m in space_payload["members"]] + [target_num]
            finally:
                conn.close()

        if space_deleted:
            return {"status": "deleted", "space_id": space_id}

        note = f"{removed_name} left the Space" if is_self_leave else f"Removed {removed_name}"
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_member_removed", space_payload, actor_num, note, now)
        await _fanout(remaining_targets, actor_num, env, space_id, ev_id, "space_event", now)
        return space_payload

    @router.put("/{space_id}/members/{member_number}/role")
    async def update_member_role(space_id: str, member_number: str, request: UpdateMemberRoleRequest):
        actor_num = normalize_number(request.actor_number)
        target_num = normalize_number(member_number)
        new_role = request.role.strip().upper()
        if new_role not in ("ADMIN", "MEMBER"):
            raise HTTPException(status_code=400, detail="Role must be ADMIN or MEMBER")
        now = _now_ms()
        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                target = conn.execute(
                    "SELECT * FROM space_members WHERE space_id = ? AND member_number = ?",
                    (space_id, target_num),
                ).fetchone()
                if actor is None or target is None:
                    raise HTTPException(status_code=404, detail="Member not found")
                actor_role = str(actor["role"]).upper()
                target_role = str(target["role"]).upper()
                if target_role == "OWNER":
                    raise HTTPException(status_code=403, detail="Use Transfer Ownership to change owner role")
                changing_admin_status = new_role != target_role or new_role == "ADMIN"
                if changing_admin_status and actor_role != "OWNER":
                    raise HTTPException(status_code=403, detail="Only the Space owner can manage admins")
                if not changing_admin_status and not (
                    actor_role == "OWNER" or (actor_role == "ADMIN" and bool(actor["admin_can_restrict_members"]))
                ):
                    raise HTTPException(status_code=403, detail="You do not have permission to restrict members")

                conn.execute(
                    """
                    UPDATE space_members SET
                        role = ?,
                        admin_can_edit_info = ?,
                        admin_can_delete_messages = ?,
                        admin_can_restrict_members = ?,
                        admin_can_pin_messages = ?,
                        admin_can_add_members = ?,
                        admin_can_manage_rules = ?,
                        is_restricted = ?,
                        restricted_can_send_messages = ?,
                        restricted_can_send_media = ?,
                        restricted_can_send_links = ?
                    WHERE space_id = ? AND member_number = ?
                    """,
                    (
                        new_role,
                        1 if (new_role == "ADMIN" and request.admin_can_edit_info) else 0,
                        1 if (new_role == "ADMIN" and request.admin_can_delete_messages) else 0,
                        1 if (new_role == "ADMIN" and request.admin_can_restrict_members) else 0,
                        1 if (new_role == "ADMIN" and request.admin_can_pin_messages) else 0,
                        1 if (new_role == "ADMIN" and request.admin_can_add_members) else 0,
                        1 if (new_role == "ADMIN" and request.admin_can_manage_rules) else 0,
                        1 if (new_role == "MEMBER" and request.is_restricted) else 0,
                        1 if request.restricted_can_send_messages else 0,
                        1 if request.restricted_can_send_media else 0,
                        1 if request.restricted_can_send_links else 0,
                        space_id,
                        target_num,
                    ),
                )
                conn.execute("UPDATE spaces SET updated_at = ? WHERE space_id = ?", (now, space_id))
                conn.commit()
                space = _load_space_full(conn, space_id)
                t_name = str(target["display_name"] or target_num)
            finally:
                conn.close()
        note = (
            f"{t_name} is now an admin" if new_role == "ADMIN"
            else (f"Updated permissions for {t_name}" if request.is_restricted else f"Updated role for {t_name}")
        )
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_member_role_updated", space, actor_num, note, now)
        await _fanout([m["member_number"] for m in space["members"]], actor_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.post("/{space_id}/transfer-ownership")
    async def transfer_ownership(space_id: str, request: TransferOwnershipRequest):
        actor_num = normalize_number(request.actor_number)
        new_owner_num = normalize_number(request.new_owner_number)
        now = _now_ms()
        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                if actor is None or str(actor["role"]).upper() != "OWNER":
                    raise HTTPException(status_code=403, detail="Only the current owner can transfer ownership")
                target = conn.execute(
                    "SELECT * FROM space_members WHERE space_id = ? AND member_number = ?",
                    (space_id, new_owner_num),
                ).fetchone()
                if target is None:
                    raise HTTPException(status_code=404, detail="New owner must be an existing member")
                old_owner_num = str(actor["member_number"])
                conn.execute(
                    "UPDATE spaces SET owner_number = ?, updated_at = ? WHERE space_id = ?",
                    (new_owner_num, now, space_id),
                )
                conn.execute(
                    """
                    UPDATE space_members SET
                        role = 'ADMIN',
                        admin_can_edit_info = 1,
                        admin_can_delete_messages = 1,
                        admin_can_restrict_members = 1,
                        admin_can_pin_messages = 1,
                        admin_can_add_members = 1,
                        admin_can_manage_rules = 1,
                        is_restricted = 0
                    WHERE space_id = ? AND member_number = ?
                    """,
                    (space_id, old_owner_num),
                )
                conn.execute(
                    """
                    UPDATE space_members SET
                        role = 'OWNER',
                        admin_can_edit_info = 1,
                        admin_can_delete_messages = 1,
                        admin_can_restrict_members = 1,
                        admin_can_pin_messages = 1,
                        admin_can_add_members = 1,
                        admin_can_manage_rules = 1,
                        is_restricted = 0
                    WHERE space_id = ? AND member_number = ?
                    """,
                    (space_id, new_owner_num),
                )
                conn.commit()
                space = _load_space_full(conn, space_id)
                new_owner_name = str(target["display_name"] or new_owner_num)
            finally:
                conn.close()
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_ownership_transferred", space, actor_num, f"Ownership transferred to {new_owner_name}", now)
        await _fanout([m["member_number"] for m in space["members"]], actor_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.put("/{space_id}/pin")
    async def pin_space_message(space_id: str, request: PinSpaceMessageRequest):
        actor_num = normalize_number(request.actor_number)
        now = _now_ms()
        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                actor = _find_actor_member(conn, space_id, actor_num)
                if actor is None:
                    raise HTTPException(status_code=403, detail="Not a member of this Space")
                role = str(actor["role"]).upper()
                allowed = (
                    role == "OWNER"
                    or (role == "ADMIN" and (bool(actor["admin_can_pin_messages"]) or bool(s_row["can_pin_messages"])))
                    or (role == "MEMBER" and bool(s_row["can_pin_messages"]) and not bool(actor["is_restricted"]))
                )
                if not allowed:
                    raise HTTPException(status_code=403, detail="You do not have permission to pin messages")
                msg_id = request.message_id.strip() if request.message_id else None
                preview = (request.preview or "").strip()[:140] if msg_id else None
                sender_name = (request.sender_name or "").strip()[:60] if msg_id else None
                conn.execute(
                    """
                    UPDATE spaces SET
                        pinned_message_id = ?,
                        pinned_message_preview = ?,
                        pinned_message_sender = ?,
                        updated_at = ?
                    WHERE space_id = ?
                    """,
                    (msg_id, preview, sender_name, now, space_id),
                )
                conn.commit()
                space = _load_space_full(conn, space_id)
            finally:
                conn.close()
        note = "Pinned a message" if msg_id else "Unpinned message"
        ev_id = f"ev_{uuid.uuid4().hex[:12]}"
        env = _space_event_envelope(ev_id, "space_pinned_updated", space, actor_num, note, now)
        await _fanout([m["member_number"] for m in space["members"]], actor_num, env, space_id, ev_id, "space_event", now)
        return space

    @router.post("/{space_id}/messages")
    async def send_space_message(space_id: str, request: SendSpaceMessageRequest):
        sender_num = normalize_number(request.sender_number)
        if not sender_num:
            raise HTTPException(status_code=400, detail="sender_number is required")
        if not request.body.strip() and not (request.media_base64 or "").strip():
            raise HTTPException(status_code=400, detail="Message body or media is required")
        if request.media_base64 and len(request.media_base64) > MAX_SPACE_MEDIA_BASE64_CHARS:
            raise HTTPException(status_code=413, detail="Media attachment too large")

        now = int(request.timestamp or _now_ms())
        msg_id = (request.id or "").strip() or f"smsg_{uuid.uuid4().hex[:16]}"
        has_media = bool((request.media_base64 or "").strip())
        has_link = bool(URL_REGEX.search(request.body or ""))

        with db_lock:
            conn = get_db()
            try:
                s_row = conn.execute("SELECT * FROM spaces WHERE space_id = ?", (space_id,)).fetchone()
                if s_row is None:
                    raise HTTPException(status_code=404, detail="Space not found")
                sender = _find_actor_member(conn, space_id, sender_num)
                if sender is None:
                    raise HTTPException(status_code=403, detail="You are not a member of this Space")
                role = str(sender["role"]).upper()
                if role == "MEMBER":
                    restricted = bool(sender["is_restricted"])
                    if not bool(s_row["can_send_messages"]):
                        raise HTTPException(status_code=403, detail="Only admins can send messages")
                    if restricted and not bool(sender["restricted_can_send_messages"]):
                        raise HTTPException(status_code=403, detail="You are restricted from sending messages")
                    if has_media and (not bool(s_row["can_send_media"]) or (restricted and not bool(sender["restricted_can_send_media"]))):
                        raise HTTPException(status_code=403, detail="Sending media is disabled in this Space")
                    if has_link and (not bool(s_row["can_send_links"]) or (restricted and not bool(sender["restricted_can_send_links"]))):
                        raise HTTPException(status_code=403, detail="Sending links is disabled in this Space")
                    slow_sec = int(s_row["slow_mode_seconds"] or 0)
                    last_sent = int(sender["last_sent_at"] or 0)
                    if slow_sec > 0 and last_sent > 0:
                        elapsed_ms = now - last_sent
                        if elapsed_ms < slow_sec * 1000:
                            wait_sec = int(((slow_sec * 1000) - elapsed_ms + 999) // 1000)
                            raise HTTPException(status_code=429, detail=f"Slow mode active. Wait {wait_sec}s")
                conn.execute(
                    "UPDATE space_members SET last_sent_at = ? WHERE space_id = ? AND member_number = ?",
                    (now, space_id, str(sender["member_number"])),
                )
                conn.execute("UPDATE spaces SET updated_at = ? WHERE space_id = ?", (now, space_id))
                conn.commit()
                member_rows = conn.execute(
                    "SELECT member_number FROM space_members WHERE space_id = ?",
                    (space_id,),
                ).fetchall()
                targets = [str(r["member_number"]) for r in member_rows]
                sender_name = request.sender_name.strip() or str(sender["display_name"] or sender_num)
            finally:
                conn.close()

        envelope = {
            "type": "space_message",
            "id": msg_id,
            "from": sender_num,
            "to": space_id,
            "status": sender_name,
            "body": request.body,
            "media_base64": request.media_base64,
            "media_mime_type": request.media_mime_type,
            "timestamp": now,
        }
        delivery = await _fanout(
            targets=targets,
            actor_num=sender_num,
            envelope=envelope,
            space_id=space_id,
            event_id=msg_id,
            event_type="space_message",
            timestamp=now,
            message_id=msg_id,
        )
        return {"status": "ok", "id": msg_id, "delivery": delivery}

    @router.post("/{space_id}/messages/delete")
    async def delete_space_message(space_id: str, request: DeleteSpaceMessageRequest):
        actor_num = normalize_number(request.actor_number)
        msg_id = request.message_id.strip()
        if not msg_id:
            raise HTTPException(status_code=400, detail="message_id is required")
        now = int(request.timestamp or _now_ms())
        with db_lock:
            conn = get_db()
            try:
                actor = _find_actor_member(conn, space_id, actor_num)
                if actor is None:
                    raise HTTPException(status_code=403, detail="Not a member of this Space")
                actor_role = str(actor["role"]).upper()
                sender_hint = normalize_number(request.sender_number or "")
                can_delete = (
                    actor_role == "OWNER"
                    or (actor_role == "ADMIN" and bool(actor["admin_can_delete_messages"]))
                    or (sender_hint and are_same_device(actor_num, sender_hint))
                )
                if not can_delete:
                    raise HTTPException(status_code=403, detail="You do not have permission to delete this message")
                conn.execute(
                    "DELETE FROM pending_space_events WHERE space_id = ? AND message_id = ?",
                    (space_id, msg_id),
                )
                conn.commit()
                member_rows = conn.execute(
                    "SELECT member_number FROM space_members WHERE space_id = ?",
                    (space_id,),
                ).fetchall()
                targets = [str(r["member_number"]) for r in member_rows]
            finally:
                conn.close()
        envelope = {
            "type": "space_message_deleted",
            "id": msg_id,
            "from": actor_num,
            "to": space_id,
            "timestamp": now,
        }
        await _fanout(
            targets=targets,
            actor_num=actor_num,
            envelope=envelope,
            space_id=space_id,
            event_id=f"sdel_{msg_id}",
            event_type="space_message_deleted",
            timestamp=now,
        )
        return {"status": "ok", "id": msg_id}

    return router
