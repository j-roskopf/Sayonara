// Fixture proxy for Spotify, ListenBrainz and Plex used by the Playwright e2e suite.
// Test-only. Never talks to a real service.
import http from "node:http";
import fs from "node:fs";
import path from "node:path";

const port = Number(process.env.E2E_FIXTURES_PORT ?? 8099);
const library = process.env.E2E_LIBRARY ?? "";
const callsFile = process.env.E2E_CALLS_FILE ?? "/tmp/sayonara-plex-calls.json";
const artist = "Test Artist";
const album = "Test Album";
const tracks = ["Track One", "Track Two", "Track Three", "Track Four", "Track Five"];
const durations = [200, 201, 202, 203, 204];
const png = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

const calls = { refreshes: [], locks: [], playlists: [], playlistDeletes: [] };
let playlists = [];

function writeCalls() {
  try {
    fs.writeFileSync(callsFile, JSON.stringify(calls, null, 2));
  } catch {}
}

function xml(res, body) {
  res.writeHead(200, { "content-type": "application/xml" });
  res.end(body);
}

function plexTracks() {
  const indexed = calls.refreshes
    .map((plexPath) => {
      const local = plexPath.replace("/data/Music", library);
      if (!fs.existsSync(local)) return [];
      return fs
        .readdirSync(local)
        .filter((name) => name.endsWith(".mp3"))
        .map((name) => ({
          title: path.basename(name, ".mp3").replace(/^\d+ - /, ""),
          plexPath: `${plexPath}/${name}`,
        }));
    })
    .flat();
  return `<MediaContainer>${indexed
    .map(
      (track, index) =>
        `<Track ratingKey="key-${index}" title="${track.title}"><Media><Part file="${track.plexPath}" /></Media></Track>`,
    )
    .join("")}</MediaContainer>`;
}

const server = http.createServer((req, res) => {
  const url = new URL(req.url, `http://127.0.0.1:${port}`);

  // Spotify
  if (url.pathname === "/v1/token") {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(JSON.stringify({ access_token: "fixture-token", expires_in: 3600 }));
    return;
  }
  if (url.pathname === "/v1/albums/album1/tracks") {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        items: tracks.map((title, index) => ({
          id: `s${index + 1}`,
          name: title,
          type: "track",
          artists: [{ name: artist }],
          track_number: index + 1,
          disc_number: 1,
          duration_ms: durations[index] * 1000,
          is_local: false,
        })),
        next: null,
      }),
    );
    return;
  }
  if (url.pathname === "/v1/albums/album1") {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        name: album,
        release_date: "2020-01-01",
        images: [{ url: `http://127.0.0.1:${port}/art.png`, width: 1200, height: 1200 }],
        artists: [{ name: artist }],
      }),
    );
    return;
  }
  if (url.pathname === "/art.png") {
    res.writeHead(200, { "content-type": "image/png" });
    res.end(png);
    return;
  }

  // ListenBrainz weekly
  if (url.pathname === "/1/user/testuser/playlists/createdfor") {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        playlists: [
          {
            playlist: {
              identifier: "https://listenbrainz.org/playlist/weekly-mbid",
              title: "Weekly Jams",
              date: "2026-05-05T00:00:00Z",
              extension: {
                "https://musicbrainz.org/doc/jspf#playlist": {
                  additional_metadata: { algorithm_metadata: { source_patch: "weekly-exploration" } },
                },
              },
            },
          },
        ],
      }),
    );
    return;
  }
  if (url.pathname === "/1/playlist/weekly-mbid") {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(
      JSON.stringify({
        playlist: {
          title: "Weekly Jams",
          date: "2026-05-05T00:00:00Z",
          extension: {
            "https://musicbrainz.org/doc/jspf#playlist": {
              additional_metadata: { algorithm_metadata: { source_patch: "weekly-exploration" } },
            },
          },
          track: [
            {
              title: "Mystery Track",
              creator: "Mystery Artist",
              duration: 180000,
              album: "Mystery Album",
            },
          ],
        },
      }),
    );
    return;
  }

  // Plex
  if (url.pathname === "/identity") {
    xml(res, `<MediaContainer machineIdentifier="fixture-machine" />`);
    return;
  }
  if (url.pathname === "/library/sections") {
    xml(res, `<MediaContainer><Directory key="1" type="artist" title="Music" /></MediaContainer>`);
    return;
  }
  if (url.pathname === "/library/sections/1/refresh") {
    const plexPath = url.searchParams.get("path");
    if (plexPath && !calls.refreshes.includes(plexPath)) calls.refreshes.push(plexPath);
    writeCalls();
    xml(res, `<MediaContainer />`);
    return;
  }
  if (url.pathname === "/library/sections/1/all" && req.method === "GET") {
    xml(res, plexTracks());
    return;
  }
  if (url.pathname === "/search") {
    xml(res, plexTracks());
    return;
  }
  if (url.pathname === "/library/sections/1/all" && req.method === "PUT") {
    calls.locks.push({ id: url.searchParams.get("id"), title: url.searchParams.get("title.value") });
    writeCalls();
    xml(res, `<MediaContainer />`);
    return;
  }
  if (url.pathname === "/playlists" && req.method === "GET") {
    xml(
      res,
      `<MediaContainer>${playlists
        .map((p) => `<Playlist ratingKey="${p.id}" title="${p.title}" playlistType="audio" />`)
        .join("")}</MediaContainer>`,
    );
    return;
  }
  if (url.pathname === "/playlists" && req.method === "POST") {
    const title = url.searchParams.get("title") ?? "";
    const uri = url.searchParams.get("uri") ?? "";
    calls.playlists.push({ title, uri });
    playlists.push({ id: `p${playlists.length + 1}`, title });
    writeCalls();
    xml(res, `<MediaContainer />`);
    return;
  }
  if (url.pathname.startsWith("/playlists/") && req.method === "DELETE") {
    const id = url.pathname.split("/").pop();
    calls.playlistDeletes.push(id);
    playlists = playlists.filter((p) => p.id !== id);
    writeCalls();
    xml(res, `<MediaContainer />`);
    return;
  }

  res.writeHead(404, { "content-type": "text/plain" });
  res.end(`fixture miss ${req.method} ${url.pathname}`);
});

server.listen(port, "127.0.0.1", () => {
  console.log(`fixtures listening on ${port}`);
});
