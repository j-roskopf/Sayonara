#!/bin/sh
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PORT="${SAYONARA_PORT:-8080}"
URL="http://localhost:${PORT}/"
RUN="$ROOT/.dev"

if curl -fsS "http://localhost:${PORT}/api/health" >/dev/null 2>&1; then
  echo "A Sayonara server is already running on port ${PORT}; opening ${URL}"
  open "$URL"
  exit 0
fi

./gradlew :composeApp:wasmJsBrowserDistribution --console=plain -q
mkdir -p "$RUN/library" "$RUN/staging" "$RUN/config"

export SAYONARA_LIBRARY_DIR="$RUN/library"
export SAYONARA_STAGING_DIR="$RUN/staging"
export SAYONARA_CONFIG_DIR="$RUN/config"
export SAYONARA_WEB_DIR="$ROOT/composeApp/build/dist/wasmJs/productionExecutable"
export SAYONARA_PORT="$PORT"
export SAYONARA_API_TOKEN="${SAYONARA_API_TOKEN:-sayonara-dev-token}"
export SAYONARA_YTDLP_PATH="${SAYONARA_YTDLP_PATH:-$(command -v yt-dlp || echo yt-dlp)}"
export SAYONARA_PIP_PATH="${SAYONARA_PIP_PATH:-$(command -v pip3 || echo pip3)}"
export SAYONARA_YTDLP_AUTO_UPDATE=false

echo "Sayonara web: ${URL} (token: ${SAYONARA_API_TOKEN})"
(sleep 4; open "$URL") &
exec ./gradlew :backend:app:run
