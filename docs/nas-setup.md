# Sayonara on TrueNAS SCALE

Sayonara runs as one Docker container on the NAS. It owns a SQLite database, a staging area
and the yt-dlp runtime; it writes finished MP3s into your existing music share. There is no
scheduled run in V1 — MDL keeps doing the weekly job.

## 1. Datasets

Create (or reuse) these paths on your pool:

| Purpose | Example |
|---|---|
| Music library | `/mnt/tank/storage-share/Music` |
| Staging (same dataset, hidden) | `/mnt/tank/storage-share/.sayonara-staging` |
| Config | `/mnt/tank/apps/sayonara/config` |

Staging must be on the same dataset as the library so publishes are atomic moves. If it is
not, Sayonara copies to `.sayonara-part`, verifies the size and renames — also safe, just
slower. Settings › Server shows `sameFilesystem`.

## 2. Permissions

TrueNAS `apps` is uid/gid `568:568` by default. Either set `PUID`/`PGID` to whatever owns the
music share, or change the share ownership. The entrypoint chowns only `/config`, `/staging`
and `/opt/yt-dlp`; it never recursively chowns `/music`.

`UMASK=002` gives group-writable files, which is what most TrueNAS shares expect.

## 3. Compose

Copy [`docker-compose.example.yml`](../docker-compose.example.yml) next to your stack and edit
the paths, `PUID`, `PGID`, `TZ`, and optionally the Plex values. Then:

```bash
docker compose up -d
docker compose logs -f sayonara
```

On first start the server generates a 32-byte API token, writes it to
`/config/api-token` with `0600`, and prints it once:

```
WARN ... Generated API token (shown once): ...
```

Paste that into the app's Connect screen. To pin your own token instead, set
`SAYONARA_API_TOKEN`.

## 4. Plex

Set `PLEX_URL`, `PLEX_TOKEN`, `PLEX_SECTION_ID` and `PLEX_PATH_MAP` in compose (or in
Settings). The map translates the container's library path to the path Plex sees:

```
PLEX_PATH_MAP=/music=/data/Music
```

A TrueNAS Plex app usually sees the share as `/data/Music`. Settings › Plex › Test connection
verifies the section, the token and that published files are indexed at the mapped path.

## 5. Remote access

Sayonara speaks plain HTTP on your LAN. For access away from home, put it behind Tailscale
(or a reverse proxy with HTTPS). Do not expose the port to the internet without TLS: the
bearer token travels in the request.

## 6. Updating yt-dlp

The entrypoint runs `pip install -U "yt-dlp[default]"` and clears the cache on every start.
The server also checks daily while idle and has an **Update now** button in Settings › yt-dlp.
A failed update keeps the current binary and shows a warning.
