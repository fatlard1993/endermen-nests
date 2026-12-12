#!/usr/bin/env python3
"""Draw the nesting enderman's spawn egg and the mod's icon, from vanilla's own textures.

The egg is vanilla's enderman egg with a clod of grass and dirt on top: something stolen, carried home.
The icon is a nest on a 16x16 grid scaled up eight times, never smoothed: a dome cut pixel for pixel
from vanilla's grass, dirt, sand, moss, clay, gravel and pumpkin, on End stone, a dark doorway with an enderman's purple eyes in
it, against the End's sky.

Pure stdlib, deterministic: re-running gives identical bytes.

Usage: python3 generate_textures.py [path/to/minecraft-client.jar]
"""

import glob
import os
import struct
import sys
import zipfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
NS = "endermen-nests-justfatlard"
ASSETS = os.path.join(HERE, "src/main/resources/assets", NS)

# PNG in and out ---------------------------------------------------------------------------------

def read_png(data):
    """RGBA rows from PNG bytes: 8-bit greyscale, RGB, grey+alpha or RGBA, or a palette (with tRNS) of 1 to 8 bits."""
    assert data[:8] == b"\x89PNG\r\n\x1a\n", "not a PNG"
    pos, idat, palette, trns = 8, b"", None, None
    width = height = color = 0
    while pos < len(data):
        length, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, depth, color = struct.unpack(">IIBB", body[:10])
            assert depth == 8 or (color == 3 and depth in (1, 2, 4)), "only 8-bit PNGs, or smaller palettes"
        elif kind == b"PLTE":
            palette = [tuple(body[i:i + 3]) for i in range(0, len(body), 3)]
        elif kind == b"tRNS":
            trns = body
        elif kind == b"IDAT":
            idat += body
    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[color]
    raw = zlib.decompress(idat)
    stride = (width * channels * depth + 7) // 8
    step = max(1, channels * depth // 8)
    rows, prev, at = [], bytearray(stride), 0
    for _ in range(height):
        kind = raw[at]
        line = bytearray(raw[at + 1:at + 1 + stride])
        at += 1 + stride
        for i in range(stride):
            a = line[i - step] if i >= step else 0
            b = prev[i]
            c = prev[i - step] if i >= step else 0
            if kind == 1:
                line[i] = (line[i] + a) & 255
            elif kind == 2:
                line[i] = (line[i] + b) & 255
            elif kind == 3:
                line[i] = (line[i] + (a + b) // 2) & 255
            elif kind == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[i] = (line[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        prev = line
        row = []
        if depth < 8:
            per = 8 // depth
            line = bytearray((line[x // per] >> (8 - depth * (x % per + 1))) & ((1 << depth) - 1) for x in range(width))
        for x in range(width):
            px = line[x * channels:(x + 1) * channels]
            if color == 6:
                row.append(tuple(px))
            elif color == 2:
                row.append((px[0], px[1], px[2], 255))
            elif color == 0:
                row.append((px[0], px[0], px[0], 255))
            elif color == 4:
                row.append((px[0], px[0], px[0], px[1]))
            else:
                r, g, b = palette[px[0]]
                alpha = trns[px[0]] if trns is not None and px[0] < len(trns) else 255
                row.append((r, g, b, alpha))
        rows.append(row)
    return rows


def write_png(path, rows):
    height, width = len(rows), len(rows[0])
    raw = b"".join(b"\x00" + bytes(c for px in row for c in px) for row in rows)

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)

    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n")
        f.write(chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)))
        f.write(chunk(b"IDAT", zlib.compress(raw, 9)))
        f.write(chunk(b"IEND", b""))


def find_jar():
    """The client jar Loom caches after a build, for the version this mod's gradle.properties names."""
    if len(sys.argv) > 1:
        return sys.argv[1]
    version = None
    with open(os.path.join(HERE, "gradle.properties")) as f:
        for line in f:
            if line.split("=")[0].strip() == "minecraft_version":
                version = line.split("=", 1)[1].strip()
    for name in ("minecraft-client.jar", "minecraft-merged.jar"):
        found = glob.glob(os.path.expanduser(f"~/.gradle/caches/fabric-loom/{version}/{name}"))
        if found:
            return found[0]
    sys.exit(f"No Minecraft {version} jar in Loom's cache: build the mod once, or pass the jar's path.")


def vanilla(jar, path):
    with zipfile.ZipFile(jar) as z:
        return read_png(z.read("assets/minecraft/textures/" + path))


# Colour -----------------------------------------------------------------------------------------

def lum(px):
    return (px[0] * 299 + px[1] * 587 + px[2] * 114) // 1000


def shade(color, factor):
    return tuple(max(0, min(255, round(c * factor))) for c in color[:3]) + (255,)


def mix(a, b, t):
    return tuple(round(a[i] * (1 - t) + b[i] * t) for i in range(3)) + (255,)


def egg(jar):
    """Vanilla's enderman egg, a clod of grass on dirt sat on its top."""
    rows = [list(r) for r in vanilla(jar, "item/enderman_spawn_egg.png")]
    grass = vanilla(jar, "block/grass_block_side.png")
    top = min(y for y, row in enumerate(rows) if any(px[3] for px in row))
    for y in range(top, top + 4):
        for x, px in enumerate(rows[y]):
            if px[3]:
                rows[y][x] = (*grass[y - top][x][:3], 255)
    return rows


# The icon ---------------------------------------------------------------------------------------

SCALE = 8
GRID = 16
OUTLINE = (16, 10, 22, 255)
SKY = (24, 14, 34, 255)
EYE = (224, 121, 250, 255)
DARK = (8, 6, 12, 255)


def icon(jar):
    tiles = {
        "grass": vanilla(jar, "block/grass_block_side.png"),
        "dirt": vanilla(jar, "block/dirt.png"),
        "sand": vanilla(jar, "block/sand.png"),
        "moss": vanilla(jar, "block/moss_block.png"),
        "clay": vanilla(jar, "block/clay.png"),
        "gravel": vanilla(jar, "block/gravel.png"),
        "pumpkin": vanilla(jar, "block/pumpkin_side.png"),
        "end": vanilla(jar, "block/end_stone.png"),
    }
    # The dome, block by block, each a 2x2 patch on the grid: what endermen brought home, on the
    # island's End stone.
    layout = {
        (6, 2): "grass", (8, 2): "moss",
        (4, 4): "pumpkin", (6, 4): "dirt", (8, 4): "sand", (10, 4): "grass",
        (2, 6): "dirt", (4, 6): "gravel", (10, 6): "clay", (12, 6): "grass",
        (2, 8): "moss", (4, 8): "grass", (10, 8): "dirt", (12, 8): "sand",
        (2, 10): "sand", (4, 10): "clay", (10, 10): "gravel", (12, 10): "moss",
        (0, 12): "grass", (2, 12): "dirt", (4, 12): "dirt", (6, 12): "dirt", (8, 12): "dirt", (10, 12): "dirt", (12, 12): "pumpkin", (14, 12): "grass",
        (0, 14): "end", (2, 14): "end", (4, 14): "end", (6, 14): "end", (8, 14): "end", (10, 14): "end", (12, 14): "end", (14, 14): "end",
    }
    grid = [[None] * GRID for _ in range(GRID)]
    for (gx, gy), name in layout.items():
        tile = tiles[name]
        for dy in range(2):
            for dx in range(2):
                grid[gy + dy][gx + dx] = shade(tile[3 + dy * 6][3 + dx * 6], 1.0)
    # The way in, dark, two wide and four high, and a pair of eyes in it.
    for gy in range(6, 12):
        for gx in range(6, 10):
            grid[gy][gx] = DARK
    grid[8][6] = EYE
    grid[8][9] = EYE
    # A poppy on the top.
    grid[1][7] = (60, 120, 40, 255)
    grid[0][7] = (200, 40, 40, 255)

    drawn = {(x, y) for y in range(GRID) for x in range(GRID) if grid[y][x] is not None}
    for x, y in list(drawn):
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if 0 <= nx < GRID and 0 <= ny < GRID and (nx, ny) not in drawn:
                grid[ny][nx] = OUTLINE
    rows = []
    for py in range(GRID * SCALE):
        row = []
        for px in range(GRID * SCALE):
            cell = grid[py // SCALE][px // SCALE]
            row.append(cell if cell is not None else SKY)
        rows.append(row)
    return rows


def main():
    jar = find_jar()
    write_png(os.path.join(ASSETS, "textures/item/resident_spawn_egg.png"), egg(jar))
    write_png(os.path.join(ASSETS, "icon.png"), icon(jar))
    print("wrote the egg and the icon")


if __name__ == "__main__":
    main()
