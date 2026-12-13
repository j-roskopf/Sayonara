# syntax=docker/dockerfile:1
# Expects prebuilt artifacts from:
#   ./gradlew :composeApp:wasmJsBrowserDistribution :backend:app:installDist
FROM eclipse-temurin:22-jre

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        python3 python3-venv ffmpeg ca-certificates curl tzdata unzip gosu xz-utils passwd \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL https://deno.land/install.sh | DENO_INSTALL=/usr/local sh \
    && ln -sf /usr/local/bin/deno /usr/bin/deno || true

RUN python3 -m venv /opt/yt-dlp \
    && /opt/yt-dlp/bin/pip install --no-cache-dir --upgrade pip \
    && /opt/yt-dlp/bin/pip install --no-cache-dir "yt-dlp[default]" \
    && chown -R 568:568 /opt/yt-dlp \
    && chmod -R a+rwX /opt/yt-dlp

COPY backend/app/build/install/sayonara-server/ /app/
COPY composeApp/build/dist/wasmJs/productionExecutable/ /app/web/
COPY backend/entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh /app/bin/sayonara-server

ENV SAYONARA_PORT=8080 \
    SAYONARA_LIBRARY_DIR=/music \
    SAYONARA_STAGING_DIR=/staging \
    SAYONARA_CONFIG_DIR=/config \
    SAYONARA_WEB_DIR=/app/web \
    SAYONARA_YTDLP_PATH=/opt/yt-dlp/bin/yt-dlp \
    SAYONARA_PIP_PATH=/opt/yt-dlp/bin/pip \
    PUID=568 \
    PGID=568 \
    UMASK=002 \
    TZ=UTC

VOLUME ["/music", "/staging", "/config"]
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=5 \
    CMD curl -fsS http://127.0.0.1:${SAYONARA_PORT}/api/health || exit 1

ENTRYPOINT ["/entrypoint.sh"]
