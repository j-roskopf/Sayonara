# Sayonara

Self-hosted music downloader. A Ktor server on the NAS turns Spotify, YouTube Music and
ListenBrainz sources into tagged MP3s in your library; Compose Multiplatform apps for
Android, iOS, desktop and the web control it.

The full contract is [`spec/SPEC.md`](spec/SPEC.md). This repository implements V1 as
described there.

## Quick start

```bash
# Server (fake yt-dlp is only for tests)
./gradlew :backend:app:run

# Desktop app
./gradlew :composeApp:run

# Web app (dev server)
./gradlew :composeApp:wasmJsBrowserDevelopmentRun

# Web bundle, served by the server at /
./gradlew :composeApp:wasmJsBrowserDistribution
```

JDK-only server builds (no Android SDK) use the backend settings file. Gradle 9 removed the
`-c` option, so copy it into place as the Dockerfile does:

```bash
cp settings.backend.gradle.kts settings.gradle.kts
./gradlew :backend:app:installDist
git checkout settings.gradle.kts
```

The server reads `SAYONARA_*` environment variables (see SPEC §10). On first start it
generates an API token, writes it to `/config/api-token` with `0600`, and prints it once.
Paste it into the app's Connect screen.

## Docker

Sayonara ships as one container that serves the web app at `/` and keeps its database,
staging files and API token in mounted volumes. Published images are
`ghcr.io/j-roskopf/sayonara:latest` (linux/amd64 and linux/arm64), so you do not need to
build anything to install it.

### TrueNAS SCALE (no Docker experience needed)

1. Pick three paths on your pool — a music library, a hidden staging folder on the **same
   dataset**, and a config folder, e.g. `/mnt/tank/storage-share/Music`,
   `/mnt/tank/storage-share/.sayonara-staging` and `/mnt/tank/apps/sayonara/config`.
2. In the web UI go to **Apps → Discover → Custom App → Install via YAML**, name it
   `sayonara`, and paste this with your paths substituted:

   ```yaml
   services:
     sayonara:
       image: ghcr.io/j-roskopf/sayonara:latest
       restart: unless-stopped
       ports:
         - "8080:8080"
       environment:
         PUID: "568"
         PGID: "568"
         UMASK: "002"
         TZ: "America/Chicago"
       volumes:
         - /mnt/tank/storage-share/Music:/music
         - /mnt/tank/storage-share/.sayonara-staging:/staging
         - /mnt/tank/apps/sayonara/config:/config
   ```

   `8080:8080` is NAS-port → container-port. `PUID`/`PGID` must own your music share (TrueNAS
   apps use 568:568 by default); `UMASK=002` keeps files group-writable.
3. Install, wait for **Running**, then open `http://<nas-ip>:8080`.
4. On first start the server writes a token to `/config/api-token` and prints it once in the
   logs. Read it under **Installed Apps → sayonara → ⋮ → Shell** with
   `cat /config/api-token`, then paste it into the app's Connect screen.

Updates: pull the newer image and recreate the app — **Installed Apps → sayonara → ⋮ →
Update**. Volumes are kept, so settings, library and token survive.

Details on permissions, Plex, remote access and troubleshooting:
[`docs/nas-setup.md`](docs/nas-setup.md).

### Build from source

```bash
./gradlew :composeApp:wasmJsBrowserDistribution
docker build -f backend/Dockerfile -t sayonara:dev .
docker compose -f docker-compose.example.yml up
```

Delete the `build:` block from `docker-compose.example.yml` if you are using the prebuilt image
rather than building locally.

The image bundles yt-dlp (pip venv), ffmpeg and Deno. The entrypoint drops to
`PUID`/`PGID`, applies `UMASK`, updates yt-dlp (non-fatal), and starts the server.

## Tests

```bash
./gradlew desktopTest
./gradlew :backend:app:test
./gradlew :api:allTests :core:layout:allTests
./gradlew :composeApp:wasmJsBrowserTest testAndroidHostTest
./gradlew verifyRoborazziDesktop verifyRoborazziAndroidHostTest
npm run web:e2e
```

No automated test talks to real Spotify, YouTube, ListenBrainz or Plex. The backend uses
`backend/testing/fake-yt-dlp`, fixture HTTP servers and `FakePlexServer`.

MDL is the behavioural oracle. `scripts/generate-mdl-fixtures.py` and
`scripts/generate-mdl-matching-fixtures.py` regenerate `test-fixtures/mdl/` against MDL at
its pinned commit. Intended divergences are recorded in
[`test-fixtures/mdl/DIVERGENCES.md`](test-fixtures/mdl/DIVERGENCES.md).

## Layout

```
api/                 shared wire models, routes, SSE events, SourceParser
core/layout/         template engine, presets, MDL string rules
core/platform/       secure token store, prefs, clipboard, file picker
core/di/             Metro AppGraph
data/                Ktor client, API, repositories, local prefs
feature/             connect, new job, jobs, library, settings
ui/core/             theme, adaptive shell, shared components
composeApp/          desktop/web/Android root + screenshot tests
androidApp/          Android application module (share target)
iosApp/              Xcode project (app + Share Extension + XCTest)
backend/             Ktor server, yt-dlp runtime, sources, matching, tagging,
                     publish, jobs, Plex, Docker image
test-fixtures/mdl/   MDL parity fixtures
```

## Desktop packages

```bash
./gradlew :composeApp:packageDistributionForCurrentOS
./gradlew :androidApp:assembleRelease
```

Installers are built locally and are not signed or released by CI.
