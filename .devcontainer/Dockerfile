FROM mcr.microsoft.com/devcontainers/base:ubuntu-24.04

ENV DEBIAN_FRONTEND=noninteractive
ENV DISPLAY=:0

RUN apt-get update && apt-get install -y --no-install-recommends \
    curl \
    dbus-x11 \
    novnc \
    python3-websockify \
    xfce4 \
    xfce4-terminal \
    x11-utils \
    x11vnc \
    xvfb \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*

EXPOSE 6080
