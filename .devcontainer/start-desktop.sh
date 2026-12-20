#!/usr/bin/env bash
set -euo pipefail

export DISPLAY=:0
mkdir -p /tmp/xvm

# Start a virtual display if one is not already responding.
if ! xdpyinfo -display :0 >/dev/null 2>&1; then
  pkill -x Xvfb >/dev/null 2>&1 || true
  nohup Xvfb :0 -screen 0 1280x800x24 -ac >/tmp/xvm/xvfb.log 2>&1 &
  for _ in $(seq 1 45); do
    if xdpyinfo -display :0 >/dev/null 2>&1; then break; fi
    sleep 1
  done
fi

# Start XFCE when it is not already running.
if ! pgrep -f '[s]tartxfce4' >/dev/null; then
  nohup dbus-run-session -- startxfce4 >/tmp/xvm/xfce.log 2>&1 &
fi

# Ensure the VNC backend is actually listening. A stale x11vnc
# process must not prevent a fresh server from being started.
if ! (echo > /dev/tcp/127.0.0.1/5900) >/dev/null 2>&1; then
  pkill -x x11vnc >/dev/null 2>&1 || true
  nohup x11vnc -display :0 -forever -shared -nopw \
    -listen 127.0.0.1 -rfbport 5900 >/tmp/xvm/x11vnc.log 2>&1 &
  for _ in $(seq 1 45); do
    if (echo > /dev/tcp/127.0.0.1/5900) >/dev/null 2>&1; then break; fi
    sleep 1
  done
fi

if ! (echo > /dev/tcp/127.0.0.1/5900) >/dev/null 2>&1; then
  echo "VNC backend did not start on port 5900." >&2
  tail -n 60 /tmp/xvm/xvfb.log /tmp/xvm/xfce.log /tmp/xvm/x11vnc.log 2>/dev/null || true
  exit 1
fi

# Start/restart the noVNC proxy and verify its HTTP endpoint.
if ! curl -fsS http://127.0.0.1:6080/vnc.html >/dev/null 2>&1; then
  pkill -f '[w]ebsockify.*6080' >/dev/null 2>&1 || true
  nohup websockify --web=/usr/share/novnc 0.0.0.0:6080 127.0.0.1:5900 \
    >/tmp/xvm/novnc.log 2>&1 &
fi

for _ in $(seq 1 45); do
  if curl -fsS http://127.0.0.1:6080/vnc.html >/dev/null 2>&1; then
    echo "Xvm desktop is ready: VNC backend and noVNC HTTP endpoint are responding."
    exit 0
  fi
  sleep 1
done

echo "Xvm desktop did not become ready. Recent logs:" >&2
tail -n 60 /tmp/xvm/xvfb.log /tmp/xvm/xfce.log /tmp/xvm/x11vnc.log /tmp/xvm/novnc.log 2>/dev/null || true
exit 1
