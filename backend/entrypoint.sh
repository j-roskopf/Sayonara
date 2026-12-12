#!/bin/sh
set -eu

PUID="${PUID:-568}"
PGID="${PGID:-568}"
UMASK="${UMASK:-002}"
YTDLP_PATH="${SAYONARA_YTDLP_PATH:-/opt/yt-dlp/bin/yt-dlp}"
PIP_PATH="${SAYONARA_PIP_PATH:-/opt/yt-dlp/bin/pip}"

umask "$UMASK"

if [ "$(id -u)" = "0" ]; then
    if ! getent group "$PGID" >/dev/null 2>&1; then
        groupadd -g "$PGID" sayonara
    fi
    if ! getent passwd "$PUID" >/dev/null 2>&1; then
        useradd -u "$PUID" -g "$PGID" -M -s /usr/sbin/nologin sayonara
    fi

    # Never recursively chown /music. Only the directories the server owns.
    chown -R "$PUID:$PGID" /config /staging /opt/yt-dlp 2>/dev/null || true
    mkdir -p /config /staging
    chown "$PUID:$PGID" /config /staging 2>/dev/null || true
fi

# Best-effort startup update, exactly like MDL. A failure keeps the current binary.
if [ -x "$PIP_PATH" ]; then
    if ! "$PIP_PATH" install -U "yt-dlp[default]" >/tmp/sayonara-ytdlp-update.log 2>&1; then
        echo "warning: yt-dlp update failed; keeping the installed version" >&2
        tail -n 5 /tmp/sayonara-ytdlp-update.log >&2 || true
    fi
fi
if [ -x "$YTDLP_PATH" ]; then
    "$YTDLP_PATH" --rm-cache-dir >/dev/null 2>&1 || true
fi

if [ "$(id -u)" = "0" ]; then
    exec gosu "$PUID:$PGID" /app/bin/sayonara-server
else
    exec /app/bin/sayonara-server
fi
