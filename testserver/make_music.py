"""Makes the test Library: about 600 short tones with covers, tags and lyrics.

    python make_music.py            into ./music (git-ignored)

Every sound is a quiet sine tone made by ffmpeg, so nothing here is anybody's music.
"""
import colorsys
import os
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

OUT = Path(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).parent / "music")
FORMATS = [("flac", ["-c:a", "flac", "-sample_fmt", "s16"]), ("mp3", ["-c:a", "libmp3lame", "-b:a", "192k", "-id3v2_version", "3"]),
           ("opus", ["-c:a", "libopus", "-b:a", "96k"]), ("m4a", ["-c:a", "alac", "-sample_fmt", "s16p"])]
ARTISTS = [
    "The Paper Lanterns", "Velvet Static", "Nova Harbour", "Élodie Brûlée", "北の星", "東京サイン", "Glass Meridian",
    "Orchard & Wren", "Low Tide Choir", "Marble Fox", "Sørens Kvartet", "Copper Rain", "The Long Afternoon",
    "Hologram Diner", "Ivory Circuit", "Señor Niebla", "Quiet Machinery", "Lighthouse Keepers", "Pale Comets",
    "The Extraordinarily Long-Winded Philharmonic Orchestra of Upper Lower Middlebury",
]
WORDS = ["Amber", "Signal", "Paper", "Moon", "Harbour", "Glass", "Winter", "Neon", "River", "Echo", "Velvet", "Static",
         "Garden", "Orbit", "Salt", "Mirror", "Cinder", "Tide", "Lantern", "Hollow"]
KINDS = ["Rock", "Electronic", "Jazz", "Ambient", "Folk", "Classical"]


def title(n):
    if n % 37 == 5:
        return f"{n}. An Unreasonably Long Song Title That Keeps Going Well Past the Edge of Any Sensible Television Screen (Extended Remaster)"
    if n % 23 == 7:
        return ["夜明けの歌", "Déjà Vu à Montréal", "Größe", "雨のプラットホーム"][n % 4] + f" {n}"
    # Unique, as Aurral takes the same title by the same artist for one song.
    first, second = WORDS[n % 20], WORDS[(n // 20 + n) % 20]
    return f"{first} {second}" + ("" if n < 400 else " II") if first != second else f"{first} No. {n}"


def cover(path, seed):
    a = colorsys.hsv_to_rgb((seed * 0.137) % 1, 0.75, 0.85)
    b = colorsys.hsv_to_rgb((seed * 0.137 + 0.33) % 1, 0.8, 0.35)
    hexa = ["0x%02x%02x%02x" % tuple(int(c * 255) for c in col) for col in (a, b)]
    run(["-f", "lavfi", "-i", f"gradients=s=800x800:c0={hexa[0]}:c1={hexa[1]}:x0=0:y0=0:x1=800:y1=800:n=2:seed={seed}",
         "-vf", f"drawbox=x={80 + seed * 37 % 400}:y={80 + seed * 53 % 400}:w=240:h=240:color=white@0.35:t=fill",
         "-frames:v", "1", "-q:v", "3", str(path)])


def run(args):
    subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-y", *args], check=True)


def lyrics(path, seconds):
    lines = [f"[00:{s:02d}.00]Line {i + 1}, sung at {s} seconds" for i, s in enumerate(range(1, int(seconds), 4))]
    path.write_text("\n".join(lines), encoding="utf-8")


def album(n):
    artist = ARTISTS[n % len(ARTISTS)]
    name = f"{WORDS[(n * 3 + n // 20) % 20]} {WORDS[(n * 11 + 5 + n // 20 * 3) % 20]}" + (" (Live)" if n % 9 == 4 else "")
    folder = OUT / artist.replace("/", "_") / f"{name} ({1980 + n % 46})"
    folder.mkdir(parents=True, exist_ok=True)
    if n % 12 != 7:  # Some albums have no cover, on purpose.
        cover(folder / "cover.jpg", n)
    ext, codec = FORMATS[n % 4]
    for t in range(1, 11):
        # The first album has songs long enough to test seeking and running on.
        seconds = 200 if n == 0 else 40 + (n * t) % 50
        song = title(n * 10 + t)
        file = folder / f"{t:02d} {song[:60].strip()}.{ext}"
        if not file.exists():
            run(["-f", "lavfi", "-i", f"sine=frequency={180 + 20 * ((n + t) % 24)}:duration={seconds}:sample_rate={48000 if ext == 'opus' else 44100}",
                 "-af", "volume=-24dB", *codec, "-metadata", f"title={song}", "-metadata", f"artist={artist}",
                 "-metadata", f"album_artist={artist}", "-metadata", f"album={name}", "-metadata", f"track={t}/10",
                 "-metadata", f"date={1980 + n % 46}", "-metadata", f"genre={KINDS[n % 6]}", str(file)])
        if n % 3 == 0:
            lyrics(file.with_suffix(".lrc"), seconds)


if __name__ == "__main__":
    with ThreadPoolExecutor(max(2, (os.cpu_count() or 4) // 2)) as pool:
        list(pool.map(album, range(60)))
    print(sum(1 for f in OUT.rglob("*") if f.suffix in {".flac", ".mp3", ".opus", ".m4a"}), "songs in", OUT)
