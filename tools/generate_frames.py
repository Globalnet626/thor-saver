"""Export the ttfx effect catalog for both Thor panels."""

import argparse
import gzip
import os
import re
import struct
import subprocess
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SIZES = {"upper": 120, "lower": 96}
ROWS = 45
FRAME_COUNT = 270
FRAME_START = f"\x1b7\x1b[{ROWS}A".encode()
SGR = re.compile(r"\x1b\[([\d;]*)m")
INK = re.compile(r"[^ ]")
DEFAULT_INK = 0xEBEBEB
EFFECT_OPTIONS = {
    "matrix": ["--rain-time", "6"],
    "thunderstorm": ["--storm-time", "6"],
}


def change_colors(parameters, foreground, background):
    values = iter(map(int, parameters.split(";"))) if parameters else iter((0,))
    for code in values:
        if code in (38, 48):
            if next(values, None) != 2:
                raise ValueError(f"Unexpected color mode: {parameters!r}")
            color = (next(values) << 16) | (next(values) << 8) | next(values)
            if code == 38:
                foreground = color
            else:
                background = color
        elif code == 0:
            foreground, background = DEFAULT_INK, 0
        elif code == 39:
            foreground = DEFAULT_INK
        elif code == 49:
            background = 0
        else:
            raise ValueError(f"Unexpected SGR: {parameters!r}")
    return foreground, background


def append_text(cells, text, position, foreground, background):
    if "\x1b" in text:
        raise ValueError(f"Unexpected terminal escape: {text[:40]!r}")
    glyphs = (enumerate(text) if background else
              ((match.start(), match.group()) for match in INK.finditer(text)))
    cells.extend((position + x, ord(char), foreground, background) for x, char in glyphs)


def parse_frame(raw, columns):
    frame = raw.decode("utf-8").removesuffix("\x1b7\x1b8").removesuffix("\x1b8").removesuffix("\n")
    foreground, background = DEFAULT_INK, 0
    cells = []
    lines = frame.split("\n")
    if len(lines) != ROWS:
        raise ValueError(f"Expected {ROWS} rows, got {len(lines)}")
    for row, line in enumerate(lines):
        x = offset = 0
        for sgr in SGR.finditer(line):
            append_text(cells, line[offset:sgr.start()], row * columns + x, foreground, background)
            x += sgr.start() - offset
            foreground, background = change_colors(sgr.group(1), foreground, background)
            offset = sgr.end()
        append_text(cells, line[offset:], row * columns + x, foreground, background)
        width = x + len(line) - offset
        if width != columns:
            raise ValueError(f"Expected {columns} columns, got {width}")
    return cells


def export(engine, effect):
    counts = []
    for panel, columns in SIZES.items():
        output = subprocess.check_output(
            [
                engine, "-i", str(ROOT / "tools" / "omarchy-logo.txt"),
                "--frame-rate", "0", "--canvas-width", str(columns),
                "--canvas-height", str(ROWS), "--ignore-terminal-dimensions",
                "--reuse-canvas", "--anchor-canvas", "c", "--anchor-text", "c",
                "--no-eol", "--no-restore-cursor", "--seed", "23", effect,
                *EFFECT_OPTIONS.get(effect, ()),
            ],
            timeout=90,
        )
        source = output.split(FRAME_START)[1:]
        del output
        if len(source) < 2:
            raise ValueError(f"{effect}/{panel} produced {len(source)} frames")
        samples = [round(index * (len(source) - 1) / (FRAME_COUNT - 1))
                   for index in range(FRAME_COUNT)]
        parsed = {sample: parse_frame(source[sample], columns) for sample in set(samples)}
        del source
        if all(cells == parsed[samples[0]] for cells in parsed.values()):
            raise ValueError(f"{effect}/{panel} exported a static image")
        glyphs = sorted({cell[1] for cells in parsed.values() for cell in cells})
        indices = {glyph: index for index, glyph in enumerate(glyphs)}
        path = ROOT / "assets" / f"{effect}-{panel}.frames.gz"
        temporary = path.with_suffix(".tmp")
        with temporary.open("wb") as file, gzip.GzipFile(
            fileobj=file, mode="wb", filename="", mtime=0, compresslevel=6
        ) as out:
            out.write(struct.pack(">4sBBHH", b"TTS2", columns, ROWS, FRAME_COUNT, len(glyphs)))
            out.write(struct.pack(f">{len(glyphs)}I", *glyphs))
            for sample in samples:
                cells = parsed[sample]
                frame = bytearray(2 + len(cells) * 12)
                struct.pack_into(">H", frame, 0, len(cells))
                for n, (position, glyph, foreground, background) in enumerate(cells):
                    struct.pack_into(">HHII", frame, 2 + n * 12, position, indices[glyph],
                                     foreground, background)
                out.write(frame)
        os.replace(temporary, path)
        counts.append(f"{panel}: up to {max(map(len, parsed.values()))} cells")
    return f"{effect}: {', '.join(counts)}"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("engine", nargs="?", default="ttfx")
    parser.add_argument("effects", nargs="*")
    parser.add_argument("--jobs", type=int, default=3)
    args = parser.parse_args()
    help_text = subprocess.check_output([args.engine, "--help"], text=True)
    block = help_text.split("Commands:\n", 1)[1].split("\nOptions:", 1)[0]
    catalog = [effect for effect in re.findall(r"^  ([a-z]+)\s", block, re.M) if effect != "help"]
    effects = args.effects or catalog
    if not set(effects) <= set(catalog):
        parser.error("unknown effect")
    failed = []
    with ThreadPoolExecutor(max_workers=args.jobs) as threads:
        futures = {effect: threads.submit(export, args.engine, effect) for effect in effects}
        for effect, future in futures.items():
            try:
                print(future.result(), flush=True)
            except Exception as error:
                print(f"{effect}: {error}", flush=True)
                failed.append(effect)
    if failed:
        raise SystemExit("Could not export: " + ", ".join(failed))
    assets = ROOT / "assets"
    missing = [effect for effect in catalog
               if not all((assets / f"{effect}-{panel}.frames.gz").is_file() for panel in SIZES)]
    if missing:
        raise SystemExit("Missing effects: " + ", ".join(missing))
    (assets / "effects.txt").write_text("\n".join(catalog) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
