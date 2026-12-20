#!/usr/bin/env bash
set -euo pipefail

if pgrep -x Xvfb >/dev/null && pgrep -f "websockify.*6080" >/dev/null; then
  exit 0
fi

export DISPLAY=:0
mkdir -p /tmp/xvm

if ! pgrep -x Xvfb >/dev/null; then
  nohup Xvfb :0 -screen 0 1280x800x24 -ac \
    >/tmp/xvm/xvfb.log 2>&1 &
fi

for _ in $(seq 1 30); do
  if xdpyinfo -display :0 >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

if ! pgrep -f "xfce4-session" >/dev/null; then
  nohup dbus-run-session -- startxfce4 \
    >/tmp/xvm/xfce.log 2>&1 &
fi

if ! pgrep -x x11vnc >/dev/null; then
  nohup x11vnc -display :0 -forever -shared -nopw \
    -listen 127.0.0.1 -rfbport 5900 \
    >/tmp/xvm/x11vnc.log 2>&1 &
fi

if ! pgrep -f "websockify.*6080" >/dev/null; then
  nohup websockify --web=/usr/share/novnc 6080 127.0.0.1:5900 \
    >/tmp/xvm/novnc.log 2>&1 &
fi

echo "Xvm Linux desktop is starting on forwarded port 6080."
