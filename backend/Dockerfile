# syntax=docker/dockerfile:1
FROM eclipse-temurin:22-jdk AS build
WORKDIR /src
COPY gradlew gradlew.bat gradle.properties build.gradle.kts settings.backend.gradle.kts ./
COPY gradle ./gradle
COPY build-logic ./build-logic
COPY api ./api
COPY core/layout ./core/layout
COPY backend ./backend
RUN cp settings.backend.gradle.kts settings.gradle.kts \
    && chmod +x gradlew \
    && ./gradlew --no-daemon :backend:app:installDist

# The Wasm bundle is produced by ./gradlew :composeApp:wasmJsBrowserDistribution.
FROM eclipse-temurin:22-jdk AS web
WORKDIR /src
COPY composeApp/build/dist/wasmJs/productionExecutable/ /web/

FROM eclipse-temurin:22-jre

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        python3 python3-venv ffmpeg ca-certificates curl tzdata unzip gosu xz-utils passwd \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL https://deno.land/install.sh | DENO_INSTALL=/usr/local sh \
    && ln -sf /usr/local/bin/deno /usr/bin/deno || true

RUN python3 -m venv /opt/yt-dlp \
    && /opt/yt-dlp/bin/pip install --no-cache-dir --upgrade pip \
    && /opt/yt-dlp/bin/pip install --no-cache-dir "yt-dlp[default]"

COPY --from=build /src/backend/app/build/install/sayonara-server/ /app/
COPY --from=web /web /app/web
COPY backend/entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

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

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=5 \
    CMD curl -fsS http://127.0.0.1:${SAYONARA_PORT}/api/health || exit 1

ENTRYPOINT ["/entrypoint.sh"]
