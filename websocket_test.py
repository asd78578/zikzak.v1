"""ZikZak Day 41. Run with websocket-client and WS_TOKEN1 / WS_TOKEN2.
Each run posts one uniquely tagged message to local chat 5. No REST history polling.
"""
import http.client
import json
import os
import select
import sys
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from contextlib import ExitStack
import websocket

HOST = "127.0.0.1"
CHAT = 5
TOPIC = f"/topic/chats/{CHAT}"


def request(port, path, token, body=None, tag=""):
    conn = http.client.HTTPConnection(HOST, port, timeout=10)
    headers = {"Authorization": "Bearer " + token, "X-Correlation-Id": "DAY41-" + tag}
    method, expected = ("GET", 200) if body is None else ("POST", 201)
    if body is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(body).encode()
    try:
        conn.request(method, path, body=body, headers=headers)
        r = conn.getresponse()
        if r.status != expected:
            raise RuntimeError(f"{method} {path}: HTTP {r.status}")
        return json.loads(r.read())
    finally:
        conn.close()


def frame(ws, uid, deadline):
    while True:
        left = deadline - time.perf_counter()
        if left <= 0:
            raise TimeoutError(f"User {uid}: no STOMP frame")
        ws.settimeout(left)
        data = ws.recv()
        if not data:
            raise RuntimeError(f"User {uid}: socket closed")
        if isinstance(data, bytes):
            data = data.decode()
        data = data.replace("\r\n", "\n").lstrip("\n")
        if not data:
            continue
        head, _, body = data.partition("\n\n")
        cmd, *fields = head.splitlines()
        if cmd == "ERROR":
            raise RuntimeError(f"User {uid}: STOMP ERROR, check message-service logs")
        return cmd, dict(f.split(":", 1) for f in fields if ":" in f), body.rstrip("\x00")


def receive(ws, uid, content, start):
    while True:
        cmd, fields, body = frame(ws, uid, start + 15)
        elapsed = (time.perf_counter() - start) * 1000
        if cmd != "MESSAGE":
            continue
        if fields.get("destination") != TOPIC or fields.get("subscription") != f"sub-{uid}":
            raise RuntimeError(f"User {uid}: unexpected destination or subscription")
        msg = json.loads(body)
        if msg.get("content") == content:
            return msg, elapsed


def main():
    tokens = {17: os.getenv("WS_TOKEN1"), 18: os.getenv("WS_TOKEN2")}
    tag = uuid.uuid4().hex[:12]
    content = f"Привет! Проверка WebSocket Day 41 - {tag}"
    print(f"Chat {CHAT}, correlation ID DAY41-{tag}")
    for uid, token in tokens.items():
        if not token:
            raise RuntimeError(f"User {uid}: missing token")
        if request(8081, "/api/v1/auth/me", token, tag=tag).get("id") != uid:
            raise RuntimeError(f"Unexpected account for user {uid}")
        print(f"User {uid}: /me OK")

    with ExitStack() as stack:
        clients = {}
        for uid, token in tokens.items():
            ws = websocket.create_connection(f"ws://{HOST}:8084/ws", timeout=10,
                    subprotocols=["v12.stomp"], http_no_proxy=[HOST])
            stack.callback(ws.close, timeout=1)
            clients[uid] = ws
            ws.send("CONNECT\naccept-version:1.2\nhost:localhost\n"
                    f"Authorization:Bearer {token}\nheart-beat:0,0\n\n\x00")
            if frame(ws, uid, time.perf_counter()+10)[0] != "CONNECTED":
                raise RuntimeError(f"User {uid}: CONNECT failed")
            print(f"User {uid}: CONNECTED")
            ws.send(f"SUBSCRIBE\nid:sub-{uid}\ndestination:{TOPIC}\nack:auto\n\n\x00")
            print(f"User {uid}: SUBSCRIBE sent")

        # Spring simple broker may not send receipts. Only MESSAGE proves delivery.
        time.sleep(1)
        for uid, ws in clients.items():
            if select.select([ws.sock], [], [], 0)[0]:
                frame(ws, uid, time.perf_counter()+2)

        with ThreadPoolExecutor(max_workers=2) as pool:
            start = time.perf_counter()
            pending = {uid: pool.submit(receive, ws, uid, content, start)
                       for uid, ws in clients.items()}
            saved = request(8084, f"/api/v1/chats/{CHAT}/messages",
                            tokens[17], {"content": content}, tag)
            mid = saved.get("id", saved.get("messageId"))
            print(f"HTTP 201, message ID {mid}")
            if mid is None:
                raise RuntimeError("Missing message ID in POST response")
            for uid in (18, 17):
                msg, ms = pending[uid].result()
                if (msg.get("id", msg.get("messageId")), msg.get("chatId"),
                    msg.get("senderAccountId"), msg.get("content")) != (mid, CHAT, 17, content):
                    raise RuntimeError(f"User {uid}: message mismatch")
                print(f"User {uid}: MESSAGE OK, ID {mid}, {ms:.1f} ms")
    print("WEBSOCKET TEST PASSED")


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as err:
        sys.exit(f"FAIL: {err}")
    except Exception as err:
        sys.exit(f"FAIL: {type(err).__name__} (check last completed step)")
