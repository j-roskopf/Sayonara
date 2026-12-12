# Intentional divergences from MDL

MDL oracle commit: `eae5573e76cfb126f7041d642e861c6f0032865c`.

## Disc number

MDL's CSV reader uses `Disc Number` as a fallback for the track number. Sayonara maps
`Disc Number` to the disc number and never to the track number (SPEC §7.6 R3).

## Album artist

MDL writes the first credited artist as `TPE2`. Sayonara prefers the album artist when
Spotify provides one and falls back to the primary artist (SPEC §7.6 R2, §7.8 R1).

## Path sanitizing extras

MDL does not NFC-normalize, truncate path segments to 200 UTF-8 bytes, or protect
Windows reserved names. Sayonara does (SPEC §7.3 R4). The parity fixtures avoid those
inputs; the sanitizer rules have dedicated tests.

## Tags

MDL's hand-rolled ID3 writer always uses the first artist for `TPE2` and does not write
disc numbers. Sayonara uses jaudiotagger and writes ID3v2.3 including `TPOS` (SPEC §7.8).
