"""Local ZikZak integration test. Pass --chat ID --users A B C and JSON tokens on stdin.
Requires websocket-client. Creates a readiness message and a measured message.
"""
import argparse
import http.client
import json
import sys
import time
import uuid
from contextlib import ExitStack

import websocket

HOST = "127.0.0.1"


def check(ok, reason):
    if not ok:
        raise RuntimeError(reason)


def api(port, path, token, text=None):
    con = http.client.HTTPConnection(HOST, port, timeout=10)
    try:
        body = None if text is None else json.dumps({"content": text})
        con.request("GET" if body is None else "POST", path, body,
                    {"Authorization": "Bearer " + token, "Content-Type": "application/json"})
        res = con.getresponse()
        check(res.status == (200 if body is None else 201), f"{path} HTTP {res.status}")
        return json.loads(res.read())
    finally:
        con.close()


def frame(ws, label, deadline):
    while True:
        left = deadline - time.monotonic()
        check(left > 0, f"{label} timeout")
        ws.settimeout(left)
        data = ws.recv()
        check(data, f"{label} connection closed without a STOMP frame")
        if isinstance(data, bytes):
            data = data.decode()
        data = data.replace("\r\n", "\n").lstrip("\n")
        if not data:
            continue
        head, _, body = data.partition("\n\n")
        return head.splitlines()[0], head, body.rstrip("\0")


def connect(stack, label, token, topic):
    ws = websocket.create_connection(f"ws://{HOST}:8084/ws", timeout=10,
                                     subprotocols=["v12.stomp"], http_no_proxy=[HOST])
    stack.callback(ws.close, timeout=1)
    ws.send("CONNECT\naccept-version:1.2\nhost:localhost\n"
            f"Authorization:Bearer {token}\nheart-beat:0,0\n\n\0")
    check(frame(ws, label, time.monotonic()+8)[0] == "CONNECTED", f"{label} CONNECT failed")
    print(label, "CONNECTED")
    ws.send(f"SUBSCRIBE\nid:sub-{label}\ndestination:{topic}\nack:auto\n\n\0")
    return ws


def verify(msg, mid, chat, author, text, label):
    values = (msg.get("id", msg.get("messageId")), msg.get("chatId"),
              msg.get("senderAccountId"), msg.get("content"))
    check(values == (mid, chat, author, text), f"{label} message mismatch")


def receive(ws, label, topic, mid, chat, author, text):
    deadline = time.monotonic()+10
    while True:
        cmd, head, body = frame(ws, label, deadline)
        check(cmd != "ERROR", f"{label} STOMP ERROR")
        if cmd != "MESSAGE":
            continue
        msg = json.loads(body)
        if msg.get("content") != text and msg.get("id", msg.get("messageId")) != mid:
            continue
        check("destination:"+topic in head.splitlines(), f"{label} wrong topic")
        verify(msg, mid, chat, author, text, label)
        print(f"STOMP {label} ID {mid} OK")
        return


def run(chat, ids, tokens):
    check(len(set(ids)) == 3 and chat > 0 and min(ids) > 0, "Check account and chat IDs")
    base = f"/api/v1/chats/{chat}"
    topic = f"/topic/chats/{chat}"
    path = base + "/messages"
    for label, uid in zip("ABC", ids):
        token = tokens[label]
        check(api(8081, "/api/v1/auth/me", token)["id"] == uid, label+" wrong account")
        member = api(8083, base+"/membership/me", token)["member"]
        check(member is (label != "C"), label+" unexpected membership")
        print(label, uid, "membership", member)

    denied = False
    with ExitStack() as stack:
        ws = connect(stack, "C", tokens["C"], topic)
        try:
            cmd, head, body = frame(ws, "C", time.monotonic()+5)
            check(cmd != "MESSAGE", "C received a message")
            detail = (head + " " + body).lower()
            denied = cmd == "ERROR" and any(s in detail for s in
                ("not a member", "access denied", "accessdeniedexception", "forbidden", "403"))
            print("C SUBSCRIBE", cmd, "DENIED" if denied else "INCONCLUSIVE")
        except (websocket.WebSocketTimeoutException, websocket.WebSocketConnectionClosedException,
                TimeoutError, RuntimeError) as err:
            if isinstance(err, RuntimeError) and str(err) == "C received a message":
                raise
            print("C SUBSCRIBE INCONCLUSIVE", type(err).__name__)

    with ExitStack() as stack:
        clients = {k: connect(stack, k, tokens[k], topic) for k in "AB"}
        # Spring simple broker does not guarantee SUBSCRIBE receipts.
        # Only receipt of the probe by both clients permits the measured POST.
        time.sleep(0.7)
        for stage in ("READY", "TEST"):
            text = f"Day44 {stage} {uuid.uuid4().hex}"
            saved = api(8084, path, tokens["A"], text)
            mid = saved["id"]
            check(mid > 0, "Missing REST ID")
            verify(saved, mid, chat, ids[0], text, "REST")
            print(stage, "REST 201 ID", mid)
            for label, ws in clients.items():
                receive(ws, label, topic, mid, chat, ids[0], text)
        history = api(8084, path+"/cursor?size=20", tokens["B"])
        rows = [m for m in history["content"] if m["id"] == mid]
        check(len(rows) == 1, "History missing or duplicate")
        verify(rows[0], mid, chat, ids[0], text, "History")
        print("HISTORY B ID", mid, "DELIVERY PASSED")
    if not denied:
        print("C denial unconfirmed. Check message-service logs for the SUBSCRIBE failure.")
        return 2
    print("DAY 44 WEBSOCKET PASSED")
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--chat", type=int, required=True)
    parser.add_argument("--users", type=int, nargs=3, required=True)
    args = parser.parse_args()
    try:
        sys.exit(run(args.chat, args.users, json.load(sys.stdin)))
    except Exception as exc:
        print("FAILED", type(exc).__name__, str(exc) if type(exc) is RuntimeError else "")
        sys.exit(1)
