# Capability Map: Sayonara — V1

Sayonara is one product made of independently testable capabilities. Module ids are stable kebab-case ids; never rename them mid-initiative. The full requirements for every module live in [`SPEC.md`](SPEC.md), under the heading with the matching id.

| Module id | Responsibility | Depends on |
|---|---|---|
| `foundation` | Gradle multi-module skeleton cloned from Phoebe's conventions, version catalog, CI skeleton | — |
| `api-contract` | Shared KMP wire models (`:api`), route constants, error envelope, SSE event types | foundation |
| `path-layout` | Path template engine, presets, sanitizing (MDL rules), live preview (`:core:layout`, shared by server and clients) | foundation |
| `server-core` | Ktor server shell, config/env, bearer auth, SQLite (SQLDelight), settings and secrets store, static web hosting, health | api-contract |
| `ytdlp-runtime` | `yt-dlp` process wrapper, progress parsing, version/update management, cookies | server-core |
| `sources` | Source parsing and resolution: Spotify URL/URI, Spotify CSV, YouTube Music, ListenBrainz (MDL port) | server-core, ytdlp-runtime |
| `matching` | YouTube candidate search, scoring and ranking (MDL port), Needs-review candidates | sources, ytdlp-runtime |
| `job-engine` | Draft → resolve → start lifecycle, track state machine, concurrency, cancel/retry, SSE event bus | sources, matching, publish, tagging |
| `tagging` | ID3v2.3 tagging with jaudiotagger, artwork fetch | server-core |
| `publish` | Staging dir, `Destination` interface, mounted-path destination, duplicate index, delete-from-library | path-layout, server-core |
| `plex-sync` | Post-job Plex folder refresh, index wait, playlist create/replace, title lock, connection test (MDL port) | job-engine |
| `client-data` | KMP client: Ktor client, auth, SSE, repositories, secure token storage, local prefs | api-contract |
| `client-ui` | Compose screens: Connect, New Job (Resolve/preview), Jobs, Job detail and review, Downloaded, Settings; Phoebe design system trimmed | client-data, path-layout |
| `platform-shells` | Android app (+ share target), iOS app (+ Share Extension), desktop app, web (served by server) | client-ui |
| `delivery` | Dockerfile, compose example, GHCR release workflow, PR checks matrix | all |

## Build order

```
foundation
  → api-contract, path-layout            (parallel)
  → server-core
  → ytdlp-runtime, tagging               (parallel)
  → sources → matching
  → publish
  → job-engine
  → plex-sync
client-data can start as soon as api-contract lands (parallel with server work)
  → client-ui → platform-shells
delivery runs last, but its PR-check skeleton lands with foundation
```

## Dependency rules

- Arrows point one way. Client modules never depend on `backend/*` modules; backend modules never depend on client modules.
- `:api` and `:core:layout` are the only modules that both sides compile against.
- The contract between server and clients is the HTTP API defined in `SPEC.md` §8 and modelled in `:api`.
