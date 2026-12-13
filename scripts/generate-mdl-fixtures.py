#!/usr/bin/env python3
"""Generate MDL parity fixtures for Sayonara.

MDL is the behavioural oracle. This script imports `downloader.py` at the pinned commit,
runs its path and matching functions over recorded inputs, and writes the expected outputs
into `test-fixtures/mdl/`. Kotlin tests read the committed JSON; CI never runs Python.

Usage:
    SAYONARA_MDL_PATH=/path/to/MDL python3 scripts/generate-mdl-fixtures.py
"""

from __future__ import annotations

import importlib.util
import json
import os
import sys
from pathlib import Path

PINNED_COMMIT = "eae5573e76cfb126f7041d642e861c6f0032865c"
ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "test-fixtures" / "mdl"


def load_mdl() -> object:
    mdl_path = os.environ.get("SAYONARA_MDL_PATH")
    if not mdl_path:
        raise SystemExit("Set SAYONARA_MDL_PATH to a checkout of MDL at " + PINNED_COMMIT)
    script = Path(mdl_path) / "downloader.py"
    spec = importlib.util.spec_from_file_location("mdl_downloader", script)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


PATH_INPUTS = [
    ("Midnight City", "M83", "Hurry Up, We're Dreaming"),
    ("Intro", "The xx", "xx"),
    ("Never Let Me Down Again", "Depeche Mode", "Music for the Masses"),
    ("Nude", "Radiohead", "In Rainbows"),
    ("Redbone", "Childish Gambino", "Awaken, My Love!"),
    ("Time", "Pink Floyd", "The Dark Side of the Moon"),
    ("Teardrop", "Massive Attack", "Mezzanine"),
    ("Windowlicker", "Aphex Twin", "Windowlicker"),
    ("A Case of You", "Joni Mitchell", "Blue"),
    ("Dreams", "Fleetwood Mac", "Rumours"),
    ("Cherry Wine (Live)", "Hozier", "Hozier"),
    ("The Less I Know the Better", "Tame Impala", "Currents"),
    ("Los Angeles", "The Midnight", "Days of Thunder"),
    ("Blue Monday", "New Order", "Power, Corruption & Lies"),
    ("Wuthering Heights", "Kate Bush", "The Kick Inside"),
    ("Losing My Edge", "LCD Soundsystem", "Losing My Edge"),
    ("Sing About Me, I'm Dying of Thirst", "Kendrick Lamar", "good kid, m.A.A.d city"),
    ("A&W", "Lana Del Rey", "Did you know that there's a tunnel under Ocean Blvd"),
    ("Simulation Swarm", "Big Thief", "Dragon New Warm Mountain I Believe in You"),
    ("Everything in Its Right Place", "Radiohead", "Kid A"),
    ("Comfortably Numb", "Pink Floyd", "The Wall"),
    ("Hyperballad", "Björk", "Post"),
    ("Once in a Lifetime", "Talking Heads", "Remain in Light"),
    ("Re: Stacks", "Bon Iver", "For Emma, Forever Ago"),
    ("Pyramids", "Frank Ocean", "Channel Orange"),
    ("Genesis", "Grimes", "Visions"),
    ("Strobe", "deadmau5", "For Lack of a Better Name"),
    ("Wait", "M83", "Hurry Up, We're Dreaming"),
    ("Space Song", "Beach House", "Depression Cherry"),
    ("Fade Into You", "Mazzy Star", "So Tonight That I Might See"),
    ("The Chain", "Fleetwood Mac", "Rumours"),
    ("Svefn-g-englar", "Sigur Rós", "Ágætis byrjun"),
    ("Paranoid Android", "Radiohead", "OK Computer"),
    ("Such Great Heights", "The Postal Service", "Give Up"),
    ("This Must Be the Place (Naive Melody)", "Talking Heads", "Speaking in Tongues"),
    ("Take Five", "The Dave Brubeck Quartet", "Time Out"),
    ("Tadow", "Masego; FKJ", "Lady Lady"),
    ("Feel Good Inc.", "Gorillaz; De La Soul", "Demon Days"),
    ("Kerala", "Bonobo", "Migration"),
    ("Breathe (In the Air)", "Pink Floyd", "The Dark Side of the Moon"),
    ("The Artist - Some Song", "The Artist", "Album One"),
    ("AC/DC: Live?", "AC/DC", "Back in Black: The Hits"),
    ("  Spaced Out  ", "  Artist Name  ", "  Album Name  "),
    ("Unicode Ünïcödé 日本語", "Ärtist", "Álbum"),
    ("Seven", "Beach House", "7"),
    ("The Very Long Song Title That Continues Long Past The Point Where Any Sensible Song Would Have Ended And Keeps Going Because We Need To Test Long Titles", "Long Artist", "Long Album"),
    ("Artist - Title", "Artist", "Album"),
]


def write_paths(mdl) -> None:
    rows = []
    for track, artists, album in PATH_INPUTS:
        metadata = mdl.build_track_metadata(track, artists, album, Path("/library"))
        relative = str(metadata.destination.relative_to("/library"))
        rows.append(
            {
                "track": track,
                "artists": artists,
                "album": album,
                "expectedPath": relative,
            }
        )
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "paths.json").write_text(json.dumps({"inputs": rows}, ensure_ascii=False, indent=2) + "\n")
    print(f"wrote {OUT / 'paths.json'} ({len(rows)} rows)")


def write_divergences() -> None:
    (OUT / "DIVERGENCES.md").write_text(
        "# Intentional divergences from MDL\n\n"
        f"MDL oracle commit: `{PINNED_COMMIT}`.\n\n"
        "## Disc number\n\n"
        "MDL's CSV reader uses `Disc Number` as a fallback for the track number. Sayonara maps\n"
        "`Disc Number` to the disc number and never to the track number (SPEC §7.6 R3).\n\n"
        "## Album artist\n\n"
        "MDL writes the first credited artist as `TPE2`. Sayonara prefers the album artist when\n"
        "Spotify provides one and falls back to the primary artist (SPEC §7.6 R2, §7.8 R1).\n\n"
        "## Path sanitizing extras\n\n"
        "MDL does not NFC-normalize, truncate path segments to 200 UTF-8 bytes, or protect\n"
        "Windows reserved names. Sayonara does (SPEC §7.3 R4). The parity fixtures avoid those\n"
        "inputs; the sanitizer rules have dedicated tests.\n\n"
        "## Tags\n\n"
        "MDL's hand-rolled ID3 writer always uses the first artist for `TPE2` and does not write\n"
        "disc numbers. Sayonara uses jaudiotagger and writes ID3v2.3 including `TPOS` (SPEC §7.8).\n"
    )
    print(f"wrote {OUT / 'DIVERGENCES.md'}")


def main() -> int:
    mdl = load_mdl()
    write_paths(mdl)
    write_divergences()
    return 0


if __name__ == "__main__":
    sys.exit(main())
