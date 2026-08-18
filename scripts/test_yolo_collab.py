"""SSE 多 Agent 协作端到端测试：验证学术研究员 → 代码工匠串行"""
import sys
import json
from urllib.parse import urlencode
import urllib.request
import urllib.error
import os

sess_id = open(os.environ.get("TEMP", "/tmp") + "/test_session.txt").read().strip()
url = "http://localhost:8123/api/router/chat/sse"
params = {"message": "搜索目标检测论文并实现YOLO推理代码", "sessionId": sess_id}
full_url = f"{url}?{urlencode(params)}"

print(f"Session: {sess_id}", flush=True)
print(f"URL: {full_url}", flush=True)
print("Connecting SSE...", flush=True)

events = []
try:
    req = urllib.request.Request(full_url, headers={"Accept": "text/event-stream"})
    with urllib.request.urlopen(req, timeout=300) as r:
        print(f"HTTP status: {r.status}", flush=True)
        buf = b""
        for chunk in r:
            buf += chunk
            while b"\n\n" in buf:
                frame, buf = buf.split(b"\n\n", 1)
                text = frame.decode("utf-8", errors="ignore")
                for ln in text.splitlines():
                    if not ln.startswith("data:"):
                        continue
                    raw = ln[5:].strip()
                    if not raw:
                        continue
                    try:
                        ev = json.loads(raw)
                    except json.JSONDecodeError:
                        continue
                    t = ev.get("type", "?")
                    src = ev.get("agent_source", "?")
                    if t == "meta":
                        print(f"[meta] source={ev.get('source')} label={ev.get('label')}", flush=True)
                    elif t == "step":
                        print(f"[step] agent={src} step={ev.get('step')} content={ev.get('content')}", flush=True)
                    elif t == "handoff":
                        print(f"[handoff] agent={src} content={ev.get('content')}", flush=True)
                    elif t == "thinking":
                        pass
                    elif t == "tool_call":
                        print(f"[tool_call] agent={src} tool={ev.get('toolName')}", flush=True)
                    elif t == "tool_result":
                        print(f"[tool_result] agent={src} tool={ev.get('toolName')}", flush=True)
                    elif t == "answer":
                        cnt = ev.get("content", "")
                        print(f"[answer] agent={src} length={len(cnt)}", flush=True)
                        print(f"           preview={cnt[:120]!r}", flush=True)
                        events.append((src, cnt))
                    elif t == "done":
                        print(f"[done] agent={src} content={ev.get('content')}", flush=True)
                    elif t == "error":
                        print(f"[ERROR] agent={src} {ev.get('content')}", flush=True)

except urllib.error.URLError as e:
    print(f"URL error: {e}", flush=True)
except Exception as e:
    print(f"Exception: {type(e).__name__} {e}", flush=True)

print("\n=== SUMMARY ===", flush=True)
print(f"Total answer events: {len(events)}", flush=True)
for i, (src, cnt) in enumerate(events):
    print(f"  Event #{i+1}: agent={src}, length={len(cnt)}", flush=True)
    if i < 3:
        print(f"             preview: {cnt[:200]!r}", flush=True)
print("DONE", flush=True)
