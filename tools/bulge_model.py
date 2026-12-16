#!/usr/bin/env python3
"""Generates the hyper mess bulge model for the resource pack (stdlib only).
usage: bulge_model.py <pack_root>      e.g. src/main/resources/StoryNook1.2.4
Writes assets/storynook/items/bulge.json, models/item/bulge.json and textures/item/bulge.png.

The shape is voxel art at normal Minecraft pixel size: a pillowy rounded diaper seat, 16 wide,
12 high and 16 deep, with a waist opening on top, two leg notches at the front and tapes.
The model's FRONT is +Z (south). The plugin scales it per fullness level.
Tune the constants below and run again; nothing here is hand-edited afterwards."""
import json, os, random, struct, sys, zlib

W, H, D = 16, 12, 16
POWER = 2.6            # 2 = ball, higher = boxier pillow
PALETTE = {            # name: (r, g, b)
    "white":  (244, 244, 247),
    "white2": (232, 233, 240),
    "shade":  (214, 216, 226),
    "band":   (203, 221, 246),   # waistband and leg cuffs
    "band2":  (181, 204, 240),
    "panel":  (190, 214, 245),   # front panel the tapes stick to
    "tape":   (86, 140, 214),
    "stain":  (226, 212, 170),   # lower back, light
    "stain2": (201, 178, 124),   # lower back, deeper
}
NAMES = list(PALETTE)

def body(i, j, k):
    x = (i + 0.5 - W / 2) / (W / 2); y = (j + 0.5 - H / 2) / (H / 2); z = (k + 0.5 - D / 2) / (D / 2)
    return abs(x) ** POWER + abs(y) ** POWER + abs(z) ** POWER <= 1.0

def notch(i, j, k):
    """Leg notches: front, lower half, either side of the middle strip."""
    x = (i + 0.5 - W / 2) / (W / 2); y = (j + 0.5 - H / 2) / (H / 2); z = (k + 0.5 - D / 2) / (D / 2)
    return z > 0.30 and y < -0.05 and 0.22 < abs(x) < 0.80

def inside(i, j, k):
    if not (0 <= i < W and 0 <= j < H and 0 <= k < D) or not body(i, j, k): return False
    x = (i + 0.5 - W / 2) / (W / 2); z = (k + 0.5 - D / 2) / (D / 2)
    # waist opening: a shallow dish in the top where the body goes in
    if j >= H - 2 and (x / 0.50) ** 2 + ((z - 0.10) / 0.42) ** 2 < 1.0: return False
    return not notch(i, j, k)

def colour(i, j, k, solid, rnd):
    x = (i + 0.5 - W / 2) / (W / 2); y = (j + 0.5 - H / 2) / (H / 2); z = (k + 0.5 - D / 2) / (D / 2)
    def empty(a, b, c): return not (0 <= a < W and 0 <= b < H and 0 <= c < D and solid[a][b][c])
    surface = any(empty(*p) for p in ((i+1,j,k),(i-1,j,k),(i,j+1,k),(i,j-1,k),(i,j,k+1),(i,j,k-1)))
    if not surface: return "white"
    if j >= H - 2:                                                              # top: white like the rest, so no ring shows
        return "white2" if j == H - 1 else "white"                              # round the body once the model has grown
    if z > 0.55 and H - 5 <= j < H - 2:                                         # upper front
        return "tape" if 0.45 < abs(x) < 0.80 else "panel"
    nb = ((i+1,j,k),(i-1,j,k),(i,j+1,k),(i,j-1,k),(i,j,k+1),(i,j,k-1))
    if any(0 <= a < W and 0 <= b < H and 0 <= c < D and body(a, b, c) and notch(a, b, c) for a, b, c in nb):
        return "band"                                                           # leg cuffs: the rim of each notch
    if z < -0.10 and y < -0.15:                                                 # lower back
        return "stain2" if (y < -0.45 and z < -0.35 and rnd.random() < 0.75) else "stain"
    if y < -0.55: return "shade"
    return "white2" if rnd.random() < 0.14 else "white"

def png(path, pixels, size):
    raw = b"".join(b"\x00" + b"".join(bytes(p) + b"\xff" for p in row) for row in pixels)
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) \
        + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    open(path, "wb").write(data)

def main():
    root = sys.argv[1]; rnd = random.Random(626)
    solid = [[[inside(i, j, k) for k in range(D)] for j in range(H)] for i in range(W)]
    col = [[[colour(i, j, k, solid, rnd) if solid[i][j][k] else None for k in range(D)] for j in range(H)] for i in range(W)]
    # palette texture: 16x16, each colour a 4x4 block
    px = [[(255, 255, 255)] * 16 for _ in range(16)]
    cell = {}
    for n, name in enumerate(NAMES):
        cx, cy = n % 4, n // 4; cell[name] = (cx, cy)
        for yy in range(4):
            for xx in range(4): px[cy * 4 + yy][cx * 4 + xx] = PALETTE[name]
    y0 = (16 - H) / 2
    elements = []
    for j in range(H):
        for k in range(D):
            i = 0
            while i < W:
                c = col[i][j][k]
                if c is None: i += 1; continue
                e = i
                while e + 1 < W and col[e + 1][j][k] == c: e += 1
                cx, cy = cell[c]; uv = [cx * 4 + 1, cy * 4 + 1, cx * 4 + 3, cy * 4 + 3]
                face = {"uv": uv, "texture": "#0"}
                elements.append({"from": [i, y0 + j, k], "to": [e + 1, y0 + j + 1, k + 1],
                                 "faces": {d: face for d in ("north", "south", "east", "west", "up", "down")}})
                i = e + 1
    for sub in ("items", "models/item", "textures/item"):
        os.makedirs(os.path.join(root, "assets/storynook", sub), exist_ok=True)
    json.dump({"model": {"type": "minecraft:model", "model": "storynook:item/bulge"}},
              open(os.path.join(root, "assets/storynook/items/bulge.json"), "w"), indent=2)
    json.dump({"textures": {"0": "storynook:item/bulge", "particle": "storynook:item/bulge"}, "elements": elements},
              open(os.path.join(root, "assets/storynook/models/item/bulge.json"), "w"), separators=(",", ":"))
    png(os.path.join(root, "assets/storynook/textures/item/bulge.png"), px, 16)
    print("elements:", len(elements), "voxels:", sum(1 for i in range(W) for j in range(H) for k in range(D) if solid[i][j][k]))
    # a rough picture for the terminal: front view (looking at +Z face) and side view
    for title, view in (("front", lambda a, j: next((col[a][j][k] for k in range(D - 1, -1, -1) if col[a][j][k]), None)),
                        ("side (front is right)", lambda a, j: next((col[i][j][a] for i in range(W - 1, -1, -1) if col[i][j][a]), None))):
        print(title)
        sym = {None: " ", "white": "#", "white2": "#", "shade": "=", "band": "~", "band2": "~", "panel": "+", "tape": "T", "stain": ":", "stain2": "%"}
        for j in range(H - 1, -1, -1): print("  " + "".join(sym[view(a, j)] * 2 for a in range(16)))

main()
