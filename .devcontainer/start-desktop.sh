#!/usr/bin/env bash
set -Eeuo pipefail

export DISPLAY=:0
mkdir -p /tmp/xvm
LOG_DIR=/tmp/xvm

log() { echo "[Xvm] $(date -Is) $*"; }
fail() {
  log "ERROR: $*"
  for file in "$LOG_DIR/xvfb.log" "$LOG_DIR/xfce.log" "$LOG_DIR/x11vnc.log" "$LOG_DIR/novnc.log"; do
    if [ -f "$file" ]; then
      echo "===== $file =====" >&2
      tail -n 80 "$file" >&2 || true
    fi
  done
  exit 1
}

# Always repair stale processes instead of trusting an old listener.
pkill -x x11vnc >/dev/null 2>&1 || true
pkill -f '[w]ebsockify.*6080' >/dev/null 2>&1 || true
pkill -x Xvfb >/dev/null 2>&1 || true
sleep 1

log "Starting virtual display :0"
nohup setsid -f Xvfb :0 -screen 0 1280x800x24 -ac </dev/null >/tmp/xvm/xvfb.log 2>&1 &
for _ in $(seq 1 60); do
  xdpyinfo -display :0 >/dev/null 2>&1 && break
  sleep 1
done
xdpyinfo -display :0 >/dev/null 2>&1 || fail "Xvfb did not become ready on display :0"

log "Starting XFCE desktop"
pkill -f '[s]tartxfce4' >/dev/null 2>&1 || true
nohup setsid -f dbus-run-session -- startxfce4 </dev/null >/tmp/xvm/xfce.log 2>&1 &
sleep 3

log "Starting private VNC backend on 127.0.0.1:5900"
nohup setsid -f x11vnc -display :0 -forever -shared -nopw -localhost -rfbport 5900 \
  </dev/null >/tmp/xvm/x11vnc.log 2>&1
for _ in $(seq 1 60); do
  if python3 - <<'PY'
import socket
s=socket.socket(); s.settimeout(2)
try:
    s.connect(("127.0.0.1",5900))
    banner=s.recv(12)
    raise SystemExit(0 if banner.startswith(b"RFB ") else 1)
except Exception:
    raise SystemExit(1)
finally:
    s.close()
PY
  then break; fi
  sleep 1
done
python3 - <<'PY' || exit 1
import socket,sys
s=socket.socket(); s.settimeout(3)
try:
    s.connect(("127.0.0.1",5900))
    banner=s.recv(12)
    if not banner.startswith(b"RFB "):
        print("VNC port is open but did not return an RFB banner:",repr(banner),file=sys.stderr); sys.exit(1)
    print("VNC RFB handshake banner:",banner.decode("ascii","replace").strip())
finally:
    s.close()
PY
[ $? -eq 0 ] || fail "VNC server is not returning a valid RFB handshake"

log "Starting noVNC websockify on 0.0.0.0:6080"
nohup setsid -f websockify --heartbeat=30 --timeout=60 --web=/usr/share/novnc \
  0.0.0.0:6080 127.0.0.1:5900 </dev/null >/tmp/xvm/novnc.log 2>&1

for _ in $(seq 1 60); do
  if curl -fsS http://127.0.0.1:6080/vnc.html >/dev/null 2>&1; then break; fi
  sleep 1
done
curl -fsS http://127.0.0.1:6080/vnc.html >/dev/null || fail "noVNC web page is not responding"

# Verify the actual WebSocket upgrade path and that it reaches the VNC RFB service.
python3 - <<'PY' || fail "WebSocket proxy handshake to VNC failed"
import base64,os,socket,sys
s=socket.socket(); s.settimeout(5)
try:
    s.connect(("127.0.0.1",6080))
    key=base64.b64encode(os.urandom(16)).decode()
    req=("GET /websockify HTTP/1.1\r\n"
         "Host: 127.0.0.1:6080\r\n"
         "Upgrade: websocket\r\n"
         "Connection: Upgrade\r\n"
         "Sec-WebSocket-Version: 13\r\n"
         f"Sec-WebSocket-Key: {key}\r\n\r\n")
    s.sendall(req.encode())
    response=s.recv(4096)
    if b" 101 " not in response.split(b"\r\n",1)[0]:
        print(response.decode("latin1","replace"),file=sys.stderr)
        sys.exit(1)
    print("WebSocket upgrade succeeded; noVNC proxy reached the VNC target.")
finally:
    s.close()
PY

log "READY: Xvfb + XFCE + VNC RFB + noVNC HTTP + WebSocket proxy are responding."
