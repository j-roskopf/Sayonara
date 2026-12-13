#!/bin/sh
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
if [ -d /Applications/Docker.app/Contents/Resources/bin ]; then
  PATH="/Applications/Docker.app/Contents/Resources/bin:$PATH"
  export PATH
fi

RUN="$ROOT/.dev-docker"
mkdir -p "$RUN/library" "$RUN/staging" "$RUN/config"
chmod -R 777 "$RUN"

./gradlew :composeApp:wasmJsBrowserDistribution :backend:app:installDist --console=plain -q
docker build -f backend/Dockerfile -t sayonara:dev .
docker rm -f sayonara-dev >/dev/null 2>&1 || true

docker run -d --name sayonara-dev -p 8080:8080 \
  -e SAYONARA_API_TOKEN="${SAYONARA_API_TOKEN:-sayonara-dev-token}" \
  -e PUID="${PUID:-568}" -e PGID="${PGID:-568}" -e UMASK="${UMASK:-002}" \
  -v "$RUN/library:/music" -v "$RUN/staging:/staging" -v "$RUN/config:/config" \
  sayonara:dev

echo "Waiting for Sayonara on http://localhost:8080 ..."
for i in $(seq 1 60); do
  if curl -fsS http://localhost:8080/api/health >/dev/null 2>&1; then
    open http://localhost:8080/
    echo "Sayonara is running (token: ${SAYONARA_API_TOKEN:-sayonara-dev-token})"
    echo "Logs: docker logs -f sayonara-dev"
    exit 0
  fi
  sleep 2
done
docker logs --tail 40 sayonara-dev
exit 1
