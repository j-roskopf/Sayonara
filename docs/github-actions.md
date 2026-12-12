# GitHub Actions

Two workflows live in `.github/workflows`.

## `pr-checks.yml`

Runs on every pull request and on `main`:

| Job | What it does |
|---|---|
| `desktop` | `./gradlew desktopTest` on Ubuntu, macOS and Windows |
| `server` | `./gradlew :backend:app:test` (fake yt-dlp, temp library, FakePlexServer) |
| `web` | `./gradlew :composeApp:wasmJsBrowserTest` |
| `android` | `testAndroidHostTest`, `:androidApp:assembleDebug`, Roborazzi verify |
| `screenshots` | `verifyRoborazziDesktop` + `verifyRoborazziAndroidHostTest` |
| `ios` | simulator build of `iosApp` and `iosAppTests`, plus `:composeApp:iosSimulatorArm64Test` |
| `docker` | Wasm bundle, `docker build`, container smoke (`/api/health`), Playwright e2e |
| `playwright` | Playwright screenshots against the server-served bundle |

Artifacts (Roborazzi diffs, Playwright report, server logs) are uploaded when a job fails.

The CI never hits real Spotify, YouTube, ListenBrainz or Plex. Backend tests use fixture
servers and `backend/testing/fake-yt-dlp`; the Docker smoke run points
`SAYONARA_YTDLP_PATH` at that script.

## `release.yml`

Runs on a push to `main` (or manually with a version input):

1. Computes the version from `gradle.properties` (`sayonara.versionName` / `sayonara.versionCode`).
2. Builds the Wasm bundle.
3. Builds and pushes `ghcr.io/j-roskopf/sayonara:{version}` and `:latest` for
   `linux/amd64` and `linux/arm64`.
4. Creates a GitHub release with notes. Native installers are built locally, never in CI.

Repository settings needed: `packages: write` (default `GITHUB_TOKEN` is enough for GHCR),
and `contents: write` for the release.

## Local equivalents

```bash
./gradlew desktopTest
./gradlew :backend:app:test
./gradlew :composeApp:wasmJsBrowserTest
./gradlew testAndroidHostTest
./gradlew verifyRoborazziDesktop verifyRoborazziAndroidHostTest
npm run web:e2e
```
