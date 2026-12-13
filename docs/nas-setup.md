# Sayonara on TrueNAS SCALE

Sayonara runs as one Docker container on the NAS. It owns a SQLite database, a staging area
and the yt-dlp runtime; it writes finished MP3s into your existing music share. There is no
scheduled run in V1 — MDL keeps doing the weekly job.

You do not need to build anything or use the NAS shell. The published image is
`ghcr.io/j-roskopf/sayonara:latest` (linux/amd64 and linux/arm64).

## 1. Datasets

Create (or reuse) these paths on your pool:

| Purpose | Example |
|---|---|
| Music library | `/mnt/tank/storage-share/Music` |
| Staging (same dataset, hidden) | `/mnt/tank/storage-share/.sayonara-staging` |
| Config | `/mnt/tank/apps/sayonara/config` |

The folders may already exist — if they do, reuse them. If not, create them in
**Datasets** (or with `mkdir -p` over SSH). The config folder is created automatically on
first start if the parent exists.

Staging must be on the same dataset as the library so publishes are atomic moves. If it is
not, Sayonara copies to `.sayonara-part`, verifies the size and renames — also safe, just
slower. Settings › Server shows `sameFilesystem`.

## 2. Permissions

TrueNAS `apps` is uid/gid `568:568` by default. Either set `PUID`/`PGID` to whatever owns the
music share, or change the share ownership. The entrypoint chowns only `/config`, `/staging`
and `/opt/yt-dlp`; it never recursively chowns `/music`.

`UMASK=002` gives group-writable files, which is what most TrueNAS shares expect.

## 3. Install the app

In the TrueNAS web UI:

1. **Apps → Discover → Custom App** (older versions: **Apps → Available Applications → Custom App**),
   then choose **Install via YAML**.
2. Name it `sayonara`.
3. Paste this, replacing the three `/mnt/tank/...` paths with yours:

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

   Notes:

   - `8080:8080` means "port 8080 on the NAS → port 8080 in the container". Change the left
     number only if something else already uses 8080.
   - `PUID`/`PGID` and `UMASK` control who owns written files. Leave 568/568 unless the music
     share is owned by a different user.
   - `TZ` only affects log timestamps.
   - If you copied [`docker-compose.example.yml`](../docker-compose.example.yml) instead, delete
     its `build:` block. The NAS pulls the image; it has no source tree to build from.

4. Install and wait for the app to show **Running**.
5. Open `http://<nas-ip>:8080` in a browser. That is the web app; it needs no separate client.

Other Docker hosts work the same way with `docker compose up -d` and
`docker compose logs -f sayonara`.

## 4. First start and the API token

On first start the server generates a 32-byte API token, writes it to `/config/api-token`
with `0600`, and prints it once at WARN level in the logs:

```
WARN ... Generated API token (shown once): ...
```

If you missed it, read the file from the container:

- UI: **Installed Apps → sayonara → ⋮ → Shell**, then `cat /config/api-token`
- Or: **Installed Apps → sayonara → ⋮ → Logs** and scroll to the first start.

Paste the token into the app's Connect screen (web, desktop, Android or iOS). To pin your own
token instead, set `SAYONARA_API_TOKEN` in the environment block before the first start.

## 5. Plex

Set `PLEX_URL`, `PLEX_TOKEN`, `PLEX_SECTION_ID` and `PLEX_PATH_MAP` in the YAML (or in
Settings afterwards). The map translates the container's library path to the path Plex sees:

```
PLEX_PATH_MAP=/music=/data/Music
```

A TrueNAS Plex app usually sees the share as `/data/Music`. Settings › Plex › Test connection
verifies the section, the token and that published files are indexed at the mapped path.

## 6. Remote access

Sayonara speaks plain HTTP on your LAN. For access away from home, put it behind Tailscale
(or a reverse proxy with HTTPS). Do not expose the port to the internet without TLS: the
bearer token travels in the request.

## 7. Updating

The entrypoint runs `pip install -U "yt-dlp[default]"` and clears the cache on every start,
so yt-dlp stays current on its own. The server also checks daily while idle and has an
**Update now** button in Settings › yt-dlp. A failed update keeps the current binary and shows
a warning.

To update Sayonara itself, pull the newer image and recreate the app:

- UI: **Installed Apps → sayonara → ⋮ → Update** (or stop/start after pulling), or
- Shell: `docker compose pull && docker compose up -d`

Volumes are untouched, so the library, database and token survive the update.

## 8. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Page does not load | Check the app is **Running** and you used `http://<nas-ip>:8080`, not HTTPS |
| "port is already allocated" | Another app uses 8080; change the left side of the port mapping |
| Files land as root or are not group-writable | `PUID`/`PGID` do not match the share owner, or `UMASK` is not `002` |
| Plex shows nothing new | `PLEX_PATH_MAP` points at the wrong Plex path, or the library was not refreshed |
| Token prompt on every device | The Connect screen does not save the token; copy `/config/api-token` again |
| Downloads fail with a yt-dlp error | Check the log line from the entrypoint update; retry later, then **Settings › yt-dlp › Update now** |
