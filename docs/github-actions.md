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
| `docker` | Wasm + backend server build, cached `docker build`, container smoke (`/api/health`), Playwright e2e |
| `playwright` | Playwright screenshots against the server-served bundle |

Artifacts (Roborazzi diffs, Playwright report, server logs) are uploaded when a job fails.

The CI never hits real Spotify, YouTube, ListenBrainz or Plex. Backend tests use fixture
servers and `backend/testing/fake-yt-dlp`; the Docker smoke run points
`SAYONARA_YTDLP_PATH` at that script.

## `release.yml`

Runs on a push to `main` (or manually with a version input):

1. Computes the version from the current UTC time as `YYYY.MM.DD.HHMM` (e.g. `2026.12.13.1142`),
   so every push to `main` gets a unique release tag. The manual `version` input overrides the
   name. Alongside it the job derives:
   - `version_code`: minutes since the Unix epoch, used as the Android `versionCode`.
   - `package_version`: `1.<yy>.<dayOfYear * 24 + hour>` for the DMG/MSI/DEB bundle version, since
     Windows MSI only allows `MAJOR.MINOR.BUILD` with `MAJOR`/`MINOR` ≤ 255 and `BUILD` ≤ 65535.
   `gradle.properties` holds the local build defaults; the workflow passes the computed values via
   `SAYONARA_VERSION_NAME`, `SAYONARA_VERSION_CODE` and `SAYONARA_PACKAGE_VERSION`.
2. Builds the Wasm bundle and backend distribution once on `ubuntu-latest`, then builds native
   `linux/amd64` (`ubuntu-latest`) and `linux/arm64` (`ubuntu-24.04-arm`) images in parallel with
   Buildx GHA layer caching and merges them into `ghcr.io/j-roskopf/sayonara:{version}` and
   `:latest`.
3. Builds client packages in parallel:
   - **Android** (`ubuntu-latest`): signed `.apk` and `.aab` when Android signing secrets are set.
   - **macOS** (`macos-latest`): `.dmg` signed with Developer ID (and notarized/stapled when
     notarization secrets are set).
   - **Windows** (`windows-latest`): `.msi` (optionally Authenticode-signed if Windows cert
     secrets are set).
   - **Linux** (`ubuntu-latest`): `.deb`.
4. Publishes a GitHub Release with notes and attaches all produced artifacts.

Repository permissions needed: `packages: write` (default `GITHUB_TOKEN` is enough for GHCR),
and `contents: write` for the release.

### Repository secrets

| Secret | Platform | Notes |
|---|---|---|
| `ANDROID_KEYSTORE_BASE64` | Android | Base64-encoded `.jks` keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Android | Keystore password |
| `ANDROID_KEY_ALIAS` | Android | Signing key alias |
| `ANDROID_KEY_PASSWORD` | Android | Signing key password |
| `MACOS_CERT_BASE64` | macOS | Base64-encoded Developer ID Application `.p12` |
| `MACOS_CERT_PASSWORD` | macOS | `.p12` export password |
| `MACOS_NOTARY_APPLE_ID` | macOS (optional) | Apple ID email for `notarytool` |
| `MACOS_NOTARY_PASSWORD` | macOS (optional) | App-specific password for `notarytool` |
| `APPLE_TEAM_ID` | macOS (optional) | Apple Developer Team ID (required for macOS notarization) |
| `WINDOWS_CERT_BASE64` | Windows (optional) | Base64-encoded Authenticode `.pfx` |
| `WINDOWS_CERT_PASSWORD` | Windows (optional) | `.pfx` password |

## Local equivalents

```bash
./gradlew desktopTest
./gradlew :backend:app:test
./gradlew :composeApp:wasmJsBrowserTest
./gradlew testAndroidHostTest
./gradlew verifyRoborazziDesktop verifyRoborazziAndroidHostTest
npm run web:e2e
```
