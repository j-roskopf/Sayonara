#!/bin/sh
set -eu

PUID="${PUID:-568}"
PGID="${PGID:-568}"
UMASK="${UMASK:-002}"
YTDLP_PATH="${SAYONARA_YTDLP_PATH:-/opt/yt-dlp/bin/yt-dlp}"
PIP_PATH="${SAYONARA_PIP_PATH:-/opt/yt-dlp/bin/pip}"
AUTO_UPDATE="${SAYONARA_YTDLP_AUTO_UPDATE:-true}"
UPDATE_TIMEOUT="${SAYONARA_YTDLP_UPDATE_TIMEOUT:-60}"

umask "$UMASK"

echo "sayonara: starting (puid=$PUID pgid=$PGID umask=$UMASK)"

run_as_app() {
    if [ "$(id -u)" = "0" ]; then
        gosu "$PUID:$PGID" "$@"
    else
        "$@"
    fi
}

if [ "$(id -u)" = "0" ]; then
    if ! getent group "$PGID" >/dev/null 2>&1; then
        groupadd -K GID_MIN=1 -K GID_MAX=2147483647 -g "$PGID" sayonara
    fi
    if ! getent passwd "$PUID" >/dev/null 2>&1; then
        useradd -l -K UID_MIN=1 -K UID_MAX=2147483647 -u "$PUID" -g "$PGID" -M -d /tmp -s /usr/sbin/nologin sayonara
    fi

    # Never recursively chown /music. Only fix ownership on server-owned dirs when needed;
    # /opt/yt-dlp is pre-owned and writable in the image to avoid a multi-thousand-file
    # overlayfs copy-up on every container start.
    mkdir -p /config /staging
    for dir in /config /staging; do
        find "$dir" -xdev \( ! -user "$PUID" -o ! -group "$PGID" \) \
            -exec chown "$PUID:$PGID" {} + 2>/dev/null || true
    done
    if [ -d /opt/yt-dlp ] && ! run_as_app test -w /opt/yt-dlp; then
        echo "sayonara: adjusting permissions on /opt/yt-dlp..."
        chown -R "$PUID:$PGID" /opt/yt-dlp 2>/dev/null || true
    fi
fi

# Best-effort startup update, exactly like MDL. A failure keeps the current binary.
case "$(printf '%s' "$AUTO_UPDATE" | tr '[:upper:]' '[:lower:]')" in
    false|0|no|off)
        echo "sayonara: skipping startup yt-dlp update (SAYONARA_YTDLP_AUTO_UPDATE=$AUTO_UPDATE)"
        ;;
    *)
        if [ -x "$PIP_PATH" ]; then
            echo "sayonara: checking for yt-dlp updates..."
            if ! run_as_app timeout "$UPDATE_TIMEOUT" "$PIP_PATH" install \
                --no-cache-dir --disable-pip-version-check --timeout 15 --retries 1 \
                -U "yt-dlp[default]" >/tmp/sayonara-ytdlp-update.log 2>&1; then
                echo "sayonara: warning: yt-dlp update failed or timed out; keeping the installed version" >&2
                tail -n 5 /tmp/sayonara-ytdlp-update.log >&2 || true
            fi
        fi
        ;;
esac

if [ -x "$YTDLP_PATH" ]; then
    run_as_app "$YTDLP_PATH" --rm-cache-dir >/dev/null 2>&1 || true
fi

echo "sayonara: launching server"
if [ "$(id -u)" = "0" ]; then
    exec gosu "$PUID:$PGID" /app/bin/sayonara-server
else
    exec /app/bin/sayonara-server
fi
