#!/bin/sh
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
RUN="$ROOT/.dev"
mkdir -p "$RUN/library" "$RUN/staging" "$RUN/config"

export SAYONARA_LIBRARY_DIR="$RUN/library"
export SAYONARA_STAGING_DIR="$RUN/staging"
export SAYONARA_CONFIG_DIR="$RUN/config"
export SAYONARA_PORT="${SAYONARA_PORT:-8080}"
export SAYONARA_API_TOKEN="${SAYONARA_API_TOKEN:-sayonara-dev-token}"
export SAYONARA_YTDLP_PATH="${SAYONARA_YTDLP_PATH:-$(command -v yt-dlp || echo yt-dlp)}"
export SAYONARA_PIP_PATH="${SAYONARA_PIP_PATH:-$(command -v pip3 || echo pip3)}"
export SAYONARA_YTDLP_AUTO_UPDATE="${SAYONARA_YTDLP_AUTO_UPDATE:-false}"

# Serve the built web UI when it exists, so the browser and API share an origin.
WEB="$ROOT/composeApp/build/dist/wasmJs/productionExecutable"
if [ -f "$WEB/index.html" ]; then
  export SAYONARA_WEB_DIR="$WEB"
fi

echo "Sayonara backend: http://localhost:${SAYONARA_PORT}"
echo "API token:        ${SAYONARA_API_TOKEN}"
echo "Library:          ${SAYONARA_LIBRARY_DIR}"
echo "Web UI:           ${SAYONARA_WEB_DIR:-not built (./gradlew :composeApp:wasmJsBrowserDistribution)}"
exec ./gradlew :backend:app:run
