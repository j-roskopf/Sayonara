#!/bin/sh
set -eu
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

PORT="${SAYONARA_E2E_PORT:-8080}"
RUN_DIR="${SAYONARA_E2E_DIR:-$ROOT/.e2e-run}"
rm -rf "$RUN_DIR"
mkdir -p "$RUN_DIR/library" "$RUN_DIR/staging" "$RUN_DIR/config" "$RUN_DIR/fake"

./gradlew :composeApp:wasmJsBrowserDistribution :backend:app:installDist --console=plain -q

# The server is built with the JDK 22 toolchain; make sure the launcher uses it.
if [ -z "${JAVA_HOME:-}" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q 'version "22'; then
  JAVA22_BIN=$(find "$HOME/.gradle/jdks" -type f -path '*22*/bin/java' 2>/dev/null | head -1)
  if [ -n "$JAVA22_BIN" ]; then
    export JAVA_HOME=$(dirname "$(dirname "$JAVA22_BIN")")
  fi
fi
export PATH="$JAVA_HOME/bin:$PATH"

# Preseed one duplicate track in the library.
mkdir -p "$RUN_DIR/library/Test Artist/Test Album"
printf 'already here' > "$RUN_DIR/library/Test Artist/Test Album/01 - Track One.mp3"

# Fake yt-dlp scenario.
cat > "$RUN_DIR/fake/search.json" <<'JSON'
{"entries":[
 {"id":"v1","title":"Test Artist - Track One","channel":"Test Artist","duration":200,"view_count":1000000,"webpage_url":"https://www.youtube.com/watch?v=v1"},
 {"id":"v2","title":"Test Artist - Track Two","channel":"Test Artist","duration":201,"view_count":1000000,"webpage_url":"https://www.youtube.com/watch?v=v2"},
 {"id":"v3","title":"Test Artist - Track Three","channel":"Test Artist","duration":202,"view_count":1000000,"webpage_url":"https://www.youtube.com/watch?v=v3"},
 {"id":"v4","title":"Test Artist - Track Four","channel":"Test Artist","duration":203,"view_count":1000000,"webpage_url":"https://www.youtube.com/watch?v=v4"},
 {"id":"v5","title":"Test Artist - Track Five","channel":"Test Artist","duration":204,"view_count":1000000,"webpage_url":"https://www.youtube.com/watch?v=v5"},
 {"id":"low","title":"Unknown Song","channel":"Nobody","duration":180,"view_count":10,"webpage_url":"https://www.youtube.com/watch?v=low"}
]}
JSON
printf 'success\n' > "$RUN_DIR/fake/mode.txt"
printf '2026.12.01\n' > "$RUN_DIR/fake/version.txt"
cp backend/testing/fixtures/silence.mp3 "$RUN_DIR/fake/download.mp3"

export E2E_FIXTURES_PORT=8099
export E2E_LIBRARY="$RUN_DIR/library"
export E2E_CALLS_FILE="$RUN_DIR/plex-calls.json"
node scripts/e2e/fixtures-server.mjs &
FIXTURES_PID=$!
cleanup() {
  kill "$FIXTURES_PID" 2>/dev/null || true
}
trap cleanup EXIT INT TERM

SAYONARA_PORT="$PORT" \
SAYONARA_LIBRARY_DIR="$RUN_DIR/library" \
SAYONARA_STAGING_DIR="$RUN_DIR/staging" \
SAYONARA_CONFIG_DIR="$RUN_DIR/config" \
SAYONARA_WEB_DIR="$ROOT/composeApp/build/dist/wasmJs/productionExecutable" \
SAYONARA_API_TOKEN="e2e-token" \
SAYONARA_YTDLP_PATH="$ROOT/backend/testing/fake-yt-dlp" \
FAKE_YTDLP_SCENARIO_DIR="$RUN_DIR/fake" \
SAYONARA_TEST_MODE=true \
SAYONARA_SPOTIFY_API_BASE="http://127.0.0.1:8099/v1" \
SAYONARA_LISTENBRAINZ_API_BASE="http://127.0.0.1:8099/1" \
SPOTIFY_CLIENT_ID=fixture \
SPOTIFY_CLIENT_SECRET=fixture \
PLEX_URL="http://127.0.0.1:8099" \
PLEX_TOKEN=fixture \
PLEX_SECTION_ID=1 \
PLEX_PATH_MAP="$RUN_DIR/library=/data/Music" \
"$ROOT/backend/app/build/install/sayonara-server/bin/sayonara-server"
