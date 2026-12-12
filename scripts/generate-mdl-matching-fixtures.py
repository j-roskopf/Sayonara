#!/usr/bin/env python3
"""Generate MDL matching parity fixtures.

Builds 30 representative search-result sets, runs MDL's `score_youtube_candidate`,
`youtube_match_rank` and selection loop, and records the expected scores, reasons, ranking
and chosen URL. The Kotlin matcher must reproduce every value.
"""

from __future__ import annotations

import importlib.util
import json
import os
import sys
from pathlib import Path

PINNED_COMMIT = "eae5573e76cfb126f7041d642e861c6f0032865c"
ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "test-fixtures" / "mdl" / "matching"


def load_mdl():
    mdl_path = os.environ.get("SAYONARA_MDL_PATH")
    if not mdl_path:
        raise SystemExit("Set SAYONARA_MDL_PATH to a checkout of MDL at " + PINNED_COMMIT)
    spec = importlib.util.spec_from_file_location("mdl_downloader_matching", Path(mdl_path) / "downloader.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


def candidate(video_id: str, title: str, channel: str, duration_ms: int, views: int):
    return {
        "id": video_id,
        "title": title,
        "channel": channel,
        "duration": duration_ms / 1000.0,
        "view_count": views,
        "webpage_url": f"https://www.youtube.com/watch?v={video_id}",
    }


CASES = [
    ("Midnight City", "M83", "Hurry Up, We're Dreaming", 244_000, [
        candidate("mc1", "M83 - Midnight City (Official Audio)", "M83", 244_000, 90_000_000),
        candidate("mc2", "Midnight City", "M83 - Topic", 245_000, 10_000_000),
        candidate("mc3", "M83 - Midnight City (Lyrics)", "Lyrics", 244_500, 2_000_000),
        candidate("mc4", "Midnight City (Cover)", "Someone", 240_000, 5_000),
    ]),
    ("Nude", "Radiohead", "In Rainbows", 255_000, [
        candidate("n1", "Radiohead - Nude", "Radiohead", 255_000, 20_000_000),
        candidate("n2", "Nude (Live)", "Radiohead", 250_000, 900_000),
        candidate("n3", "Nude", "Radiohead - Topic", 256_000, 5_000_000),
    ]),
    ("Redbone", "Childish Gambino", "Awaken, My Love!", 326_000, [
        candidate("r1", "Childish Gambino - Redbone (Official Audio)", "Childish Gambino", 326_000, 400_000_000),
        candidate("r2", "Redbone", "Childish Gambino - Topic", 325_000, 30_000_000),
    ]),
    ("Teardrop", "Massive Attack", "Mezzanine", 330_000, [
        candidate("t1", "Massive Attack - Teardrop (Official Video)", "Massive Attack", 330_000, 60_000_000),
        candidate("t2", "Teardrop", "Massive Attack - Topic", 329_000, 10_000_000),
        candidate("t3", "Teardrop (Instrumental)", "Karaoke", 330_000, 100_000),
    ]),
    ("Time", "Pink Floyd", "The Dark Side of the Moon", 413_000, [
        candidate("p1", "Pink Floyd - Time (Official Audio)", "Pink Floyd", 413_000, 60_000_000),
        candidate("p2", "Time", "Pink Floyd - Topic", 414_000, 10_000_000),
        candidate("p3", "Time (Remastered 2011)", "Pink Floyd", 412_000, 5_000_000),
    ]),
    ("Windowlicker", "Aphex Twin", "Windowlicker", 366_000, [
        candidate("a1", "Aphex Twin - Windowlicker", "Aphex Twin", 366_000, 10_000_000),
        candidate("a2", "Windowlicker (Slowed + Reverb)", "slowed", 360_000, 500_000),
    ]),
    ("Dreams", "Fleetwood Mac", "Rumours", 257_000, [
        candidate("d1", "Fleetwood Mac - Dreams (Official Music Video)", "Fleetwood Mac", 257_000, 100_000_000),
        candidate("d2", "Dreams", "Fleetwood Mac - Topic", 256_000, 10_000_000),
        candidate("d3", "Dreams (2004 Remaster)", "Fleetwood Mac", 258_000, 5_000_000),
    ]),
    ("Space Song", "Beach House", "Depression Cherry", 320_000, [
        candidate("s1", "Beach House - Space Song", "Beach House", 320_000, 40_000_000),
        candidate("s2", "Space Song", "Beach House - Topic", 321_000, 10_000_000),
        candidate("s3", "Space Song (8D Audio)", "8D", 320_000, 1_000_000),
    ]),
    ("Kerala", "Bonobo", "Migration", 233_000, [
        candidate("k1", "Bonobo - Kerala (Official Video)", "Bonobo", 233_000, 20_000_000),
        candidate("k2", "Kerala", "Bonobo - Topic", 234_000, 2_000_000),
    ]),
    ("Feel Good Inc.", "Gorillaz; De La Soul", "Demon Days", 221_000, [
        candidate("g1", "Gorillaz - Feel Good Inc. (Official Video)", "Gorillaz", 221_000, 500_000_000),
        candidate("g2", "Feel Good Inc.", "Gorillaz - Topic", 222_000, 20_000_000),
    ]),
    ("Tadow", "Masego; FKJ", "Lady Lady", 302_000, [
        candidate("ta1", "Masego & FKJ - Tadow", "Masego", 302_000, 90_000_000),
        candidate("ta2", "Tadow", "Masego - Topic", 301_000, 5_000_000),
    ]),
    ("Hyperballad", "Björk", "Post", 322_000, [
        candidate("b1", "Björk - Hyperballad (Official Video)", "Björk", 322_000, 10_000_000),
        candidate("b2", "Hyperballad", "Björk - Topic", 323_000, 2_000_000),
    ]),
    ("Strobe", "deadmau5", "For Lack of a Better Name", 637_000, [
        candidate("st1", "deadmau5 - Strobe (Original Mix)", "deadmau5", 637_000, 50_000_000),
        candidate("st2", "Strobe", "deadmau5 - Topic", 638_000, 10_000_000),
        candidate("st3", "Strobe (Radio Edit)", "deadmau5", 200_000, 1_000_000),
    ]),
    ("Genesis", "Grimes", "Visions", 241_000, [
        candidate("gr1", "Grimes - Genesis (Official Video)", "Grimes", 241_000, 30_000_000),
        candidate("gr2", "Genesis", "Grimes - Topic", 242_000, 5_000_000),
    ]),
    ("Once in a Lifetime", "Talking Heads", "Remain in Light", 259_000, [
        candidate("th1", "Talking Heads - Once in a Lifetime (Official Video)", "Talking Heads", 259_000, 30_000_000),
        candidate("th2", "Once in a Lifetime", "Talking Heads - Topic", 260_000, 3_000_000),
    ]),
    ("The Less I Know the Better", "Tame Impala", "Currents", 216_000, [
        candidate("ti1", "Tame Impala - The Less I Know the Better (Official Video)", "Tame Impala", 216_000, 200_000_000),
        candidate("ti2", "The Less I Know the Better", "Tame Impala - Topic", 217_000, 20_000_000),
    ]),
    ("Pyramids", "Frank Ocean", "Channel Orange", 561_000, [
        candidate("fo1", "Frank Ocean - Pyramids", "Frank Ocean", 561_000, 30_000_000),
        candidate("fo2", "Pyramids", "Frank Ocean - Topic", 560_000, 5_000_000),
    ]),
    ("Fade Into You", "Mazzy Star", "So Tonight That I Might See", 295_000, [
        candidate("ms1", "Mazzy Star - Fade Into You (Official Video)", "Mazzy Star", 295_000, 40_000_000),
        candidate("ms2", "Fade Into You", "Mazzy Star - Topic", 296_000, 5_000_000),
    ]),
    ("Take Five", "The Dave Brubeck Quartet", "Time Out", 324_000, [
        candidate("db1", "The Dave Brubeck Quartet - Take Five", "Dave Brubeck", 324_000, 20_000_000),
        candidate("db2", "Take Five", "Dave Brubeck - Topic", 325_000, 3_000_000),
    ]),
    ("Svefn-g-englar", "Sigur Rós", "Ágætis byrjun", 600_000, [
        candidate("sr1", "Sigur Rós - Svefn-g-englar", "Sigur Rós", 600_000, 10_000_000),
        candidate("sr2", "Svefn-g-englar", "Sigur Rós - Topic", 601_000, 1_000_000),
    ]),
    ("Blue Monday", "New Order", "Power, Corruption & Lies", 450_000, [
        candidate("no1", "New Order - Blue Monday (Official Video)", "New Order", 450_000, 60_000_000),
        candidate("no2", "Blue Monday", "New Order - Topic", 451_000, 5_000_000),
    ]),
    ("Sing About Me, I'm Dying of Thirst", "Kendrick Lamar", "good kid, m.A.A.d city", 720_000, [
        candidate("kl1", "Kendrick Lamar - Sing About Me, I'm Dying of Thirst", "Kendrick Lamar", 720_000, 20_000_000),
        candidate("kl2", "Sing About Me", "Kendrick Lamar - Topic", 360_000, 2_000_000),
    ]),
    ("Everything in Its Right Place", "Radiohead", "Kid A", 251_000, [
        candidate("e1", "Radiohead - Everything in Its Right Place", "Radiohead", 251_000, 20_000_000),
        candidate("e2", "Everything in Its Right Place", "Radiohead - Topic", 252_000, 5_000_000),
    ]),
    ("A&W", "Lana Del Rey", "Did you know that there's a tunnel under Ocean Blvd", 435_000, [
        candidate("l1", "Lana Del Rey - A&W (Official Audio)", "Lana Del Rey", 435_000, 20_000_000),
        candidate("l2", "A&W", "Lana Del Rey - Topic", 436_000, 2_000_000),
    ]),
    ("Redbone", "Childish Gambino", "Awaken, My Love!", 326_000, [
        candidate("x1", "Redbone (Nightcore)", "nightcore", 326_000, 1_000_000),
        candidate("x2", "Redbone Karaoke", "karaoke", 326_000, 500_000),
    ]),
    ("Intro", "The xx", "xx", 127_000, [
        candidate("xx1", "The xx - Intro", "The xx", 127_000, 100_000_000),
        candidate("xx2", "Intro", "The xx - Topic", 128_000, 10_000_000),
    ]),
    ("Wait", "M83", "Hurry Up, We're Dreaming", 223_000, [
        candidate("w1", "M83 - Wait (Official Video)", "M83", 223_000, 20_000_000),
        candidate("w2", "Wait", "M83 - Topic", 224_000, 2_000_000),
    ]),
    ("Breathe (In the Air)", "Pink Floyd", "The Dark Side of the Moon", 169_000, [
        candidate("br1", "Pink Floyd - Breathe (In the Air) (Official Audio)", "Pink Floyd", 169_000, 20_000_000),
        candidate("br2", "Breathe", "Pink Floyd - Topic", 170_000, 2_000_000),
    ]),
    ("Re: Stacks", "Bon Iver", "For Emma, Forever Ago", 401_000, [
        candidate("bi1", "Bon Iver - Re: Stacks", "Bon Iver", 401_000, 10_000_000),
        candidate("bi2", "Re: Stacks", "Bon Iver - Topic", 402_000, 1_000_000),
    ]),
    ("Comfortably Numb", "Pink Floyd", "The Wall", 382_000, [
        candidate("cn1", "Pink Floyd - Comfortably Numb (Official Audio)", "Pink Floyd", 382_000, 100_000_000),
        candidate("cn2", "Comfortably Numb", "Pink Floyd - Topic", 383_000, 20_000_000),
        candidate("cn3", "Comfortably Numb (Live)", "Pink Floyd", 400_000, 5_000_000),
    ]),
]


def main() -> int:
    mdl = load_mdl()
    OUT.mkdir(parents=True, exist_ok=True)
    for index, (title, artists, album, duration_ms, candidates) in enumerate(CASES):
        min_score = 50
        track = mdl.build_track_metadata(
            title, artists, album, Path("/library"), duration_ms=duration_ms
        )
        scored = []
        for cand in candidates:
            candidate_url = mdl.youtube_candidate_url(cand)
            details = mdl.youtube_match_details(track, cand)
            delta = details["duration_delta"]
            if duration_ms and isinstance(delta, int) and delta > 10000:
                continue
            score, reasons = mdl.score_youtube_candidate(track, cand)
            scored.append((score, reasons, cand, mdl.youtube_match_rank(track, cand, score)))
        scored.sort(key=lambda item: item[3], reverse=True)
        expected_scores = {}
        for score, reasons, cand, rank in scored:
            expected_scores[cand["id"]] = {
                "score": score,
                "reasons": reasons,
                "rank": list(rank),
            }
        chosen = None
        if scored and scored[0][0] >= min_score:
            chosen = {
                "url": mdl.youtube_candidate_url(scored[0][2]),
                "score": scored[0][0],
                "reasons": scored[0][1],
            }
        fixture = {
            "track": {
                "title": title,
                "artists": artists,
                "album": album,
                "durationMs": duration_ms,
            },
            "searchResults": 10,
            "minScore": min_score,
            "candidates": [
                {
                    "videoId": cand["id"],
                    "url": cand["webpage_url"],
                    "title": cand["title"],
                    "channel": cand["channel"],
                    "durationMs": int(cand["duration"] * 1000),
                    "viewCount": cand["view_count"],
                }
                for _, _, cand, _ in scored
            ],
            "expectedScores": expected_scores,
            "rankedVideoIds": [cand["id"] for _, _, cand, _ in scored],
            "chosen": chosen,
        }
        (OUT / f"{index:02d}.json").write_text(json.dumps(fixture, ensure_ascii=False, indent=2) + "\n")
    print(f"wrote {len(CASES)} fixtures to {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
