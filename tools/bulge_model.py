#!/usr/bin/env python3
"""Generates the hyper mess bulge models for the resource pack (stdlib only).
usage: bulge_model.py <pack_root> [levels to draw in the terminal, e.g. 0 3 6 9]
Writes, for each fullness level 0-10, assets/storynook/items/bulge_<n>.json and
models/item/bulge_<n>.json, plus the shared textures/item/bulge.png.

Each level is its own model, so the diaper itself (waistband, tapes, leg holes) stays the size of
the player while the sag below and behind it grows. Levels 0-6 hang from the waist; levels 7-10
rest on the ground with the player sitting in the top.
The model's FRONT is +Z (south). The sizes below MUST match BulgeMath.java.
Tune the constants and run again; nothing here is hand-edited afterwards."""
import json, math, os, random, struct, sys, zlib

# ---- the same numbers as BulgeMath.java
MAX_LEVEL, LIFT_LEVEL = 10, 7
WAIST_Y, FRONT = 0.82, 0.17
def lifted(l): return l >= LIFT_LEVEL
def lerp(a, b, t): return a + (b - a) * t
def tt(l): return (l - LIFT_LEVEL) / (MAX_LEVEL - LIFT_LEVEL) if lifted(l) else l / (LIFT_LEVEL - 1)
def width(l):  return lerp(1.35, 2.0, tt(l)) if lifted(l) else lerp(0.62, 1.10, tt(l))
def height(l): return lerp(0.85, 1.25, tt(l)) if lifted(l) else lerp(0.36, 0.64, tt(l))
def depth(l):  return lerp(1.45, 2.1, tt(l)) if lifted(l) else lerp(0.50, 1.15, tt(l))
def centre_y(l): return height(l) / 2 if lifted(l) else WAIST_Y - height(l) / 2
def back(l): return depth(l) * 0.12 if lifted(l) else depth(l) / 2 - FRONT
def voxel(l): return 1 / 16                                 # one game pixel at every level (display scale 1)

# ---- the diaper itself, in blocks, the same at every level
POWER = 2.6                 # 2 = ball, higher = boxier pillow
BRIEF_X, BRIEF_Y, BRIEF_Z = 0.31, 0.18, 0.25     # half sizes of the level 0 diaper
BRIEF_ZC = -0.08            # its centre sits a little behind the body
BAND_H = 0.125              # waistband height
BAND_X, BAND_Z, BAND_ZC = 0.31, 0.19, -0.02
SACK_TOP = 0.03             # the sag starts this far under the top of the waistband
SACK_TAPER_FROM = 0.45      # 0-1 up the top half: below this the sag keeps its full width (no shelf)
SACK_TOP_KEEP = 0.78        # how much of its width and depth the sag keeps at the very top
LEG_SWING = 0.62            # room behind the legs for walking: blocks back per block below the hips
HIP_Y = 0.75                # the legs turn about this height
WET_GROW = (0.0, 0.0, 0.0625, 0.125)   # per wet stage: how far a wet diaper puffs out, front and back alike
WET_TOP_KEEP = 0.92         # a wet sag stays full nearly up to the waistband (padding, not a hanging load)
DISH_X, DISH_Z, DISH_ZC, DISH_DEPTH = 0.36, 0.34, 0.05, 0.25   # where the player sits once lifted

PALETTE = {
    "white":  (244, 244, 247), "white2": (232, 233, 240), "shade": (214, 216, 226),
    "band":   (203, 221, 246), "band2": (181, 204, 240),      # waistband and leg cuffs
    "panel":  (190, 214, 245), "tape":  (86, 140, 214),       # front panel and the tapes on it
    "stain":  (233, 222, 172), "stain2": (219, 200, 128),     # wet: pale yellow, deeper yellow
    "mess":   (176, 142, 92),  "mess2":  (141, 106, 66),      # the load showing through at the back
    "grey":   (205, 203, 200),                                # worn, sagging padding
}
# How used it looks grows with the level (0 = fresh, 1 = level 10).
WET_START, WET_END = 1.05, -0.35     # the yellow climbs from the bottom to above the middle
MESS_START, MESS_END = 1.45, 0.30    # the brown spreads from the lower back
NAMES = list(PALETTE)

def sup(*terms): return sum(abs(t) ** POWER for t in terms) <= 1.0

class Shape:
    def __init__(self, level, wet=0):
        self.wet = wet                     # 0 = a mess model; 1-3 = a wet-only sag at this level's size
        self.l = level; self.w, self.h, self.d = width(level), height(level), depth(level)
        self.v = voxel(level)
        self.zc = -back(level); self.keep = SACK_TOP_KEEP; self.sag = level > 0
        gw, gh, gd = self.w, self.h, self.d                  # the box the model is drawn in, centred where Java puts it
        if wet:
            # A wet diaper swells in the middle: it droops under the crotch and puffs out evenly front and back.
            grow = WET_GROW[wet]
            self.w, self.h, self.d = 2 * BRIEF_X + grow * 0.8, 2 * BRIEF_Y + grow * 1.1, 2 * BRIEF_Z + grow * 2
            self.zc = BRIEF_ZC; self.keep = WET_TOP_KEEP; self.sag = wet > 1
            cy0, cz0 = centre_y(level), -back(level)
            gw = self.w
            gh = 2 * max(WAIST_Y - cy0, cy0 - (WAIST_Y - self.h))
            gd = 2 * max(abs(self.zc + self.d / 2 - cz0), abs(self.zc - self.d / 2 - cz0))
        self.cy = self.h / 2 if lifted(level) else WAIST_Y - self.h / 2      # middle of the shape itself
        self.nx = 2 * math.ceil(gw / self.v / 2 - 1e-9); self.ny = math.ceil(gh / self.v - 1e-9); self.nz = math.ceil(gd / self.v - 1e-9)

    def pos(self, i, j, k):
        """Voxel centre: x, height above the feet/ground, and z from the body's middle (front is +)."""
        x = (i + 0.5 - self.nx / 2) * self.v
        y = (j + 0.5 - self.ny / 2) * self.v + centre_y(self.l)
        z = (k + 0.5 - self.nz / 2) * self.v - back(self.l)
        return x, y, z

    def hole(self, x, y, z):
        """The leg holes themselves."""
        return not lifted(self.l) and y < WAIST_Y - 0.19 and 0.07 < abs(x) < 0.25 and z > -0.02

    def notch(self, x, y, z):
        """Leg holes: channels at the front for the legs, from the hips down."""
        if self.hole(x, y, z): return True
        if lifted(self.l) or self.wet or self.l < 2 or y >= WAIST_Y - 0.19 or abs(x) >= 0.25: return False
        # and room for the legs to swing back: a wedge that widens towards the feet
        return -0.125 - (HIP_Y - y) * LEG_SWING < z <= -0.02 and y < HIP_Y - 0.12

    def body(self, x, y, z):
        l = self.l
        if lifted(l):
            return sup(x / (self.w / 2), (y - self.h / 2) / (self.h / 2), (z + back(l)) / (self.d / 2))
        if y > WAIST_Y - BAND_H and y < WAIST_Y:                                    # waistband slab
            if abs(x / BAND_X) ** 4 + abs((z - BAND_ZC) / BAND_Z) ** 4 <= 1.0: return True
        if sup(x / BRIEF_X, (y - (WAIST_Y - BRIEF_Y)) / BRIEF_Y, (z - BRIEF_ZC) / BRIEF_Z): return True
        if not self.sag: return False
        # the sag: a pear hanging from the diaper, widest low down and reaching backwards
        top, bottom = WAIST_Y - SACK_TOP, WAIST_Y - self.h
        s = (y - (top + bottom) / 2) / ((top - bottom) / 2)
        if abs(s) > 1: return False
        u = max(0.0, (s - SACK_TAPER_FROM) / (1 - SACK_TAPER_FROM)); e = u * u * (3 - 2 * u)
        a, c = self.w / 2, self.d / 2
        rx, rz = lerp(1.0, max(self.keep, BRIEF_X / a), e), lerp(1.0, max(self.keep, BRIEF_Z / c), e)
        zc = self.zc
        return sup(x / (a * rx), s, (z - zc) / (c * rz))

    def inside(self, i, j, k):
        if not (0 <= i < self.nx and 0 <= j < self.ny and 0 <= k < self.nz): return False
        x, y, z = self.pos(i, j, k)
        if not self.body(x, y, z): return False
        if lifted(self.l):
            return not (y > self.h - DISH_DEPTH and (x / DISH_X) ** 2 + ((z - DISH_ZC) / DISH_Z) ** 2 < 1.0)
        return not self.notch(x, y, z)

    def colour(self, i, j, k, solid, rnd):
        x, y, z = self.pos(i, j, k); l = self.l
        nb = ((i+1,j,k),(i-1,j,k),(i,j+1,k),(i,j-1,k),(i,j,k+1),(i,j,k-1))
        def empty(a, b, c): return not (0 <= a < self.nx and 0 <= b < self.ny and 0 <= c < self.nz and solid[a][b][c])
        if not any(empty(*p) for p in nb): return "white"
        yn = (y - self.cy) / (self.h / 2); zn = (z - self.zc) / (self.d / 2)
        if lifted(l):
            ring = (x / (DISH_X + 0.16)) ** 2 + ((z - DISH_ZC) / (DISH_Z + 0.16)) ** 2 < 1.0
            if ring and y > self.h - DISH_DEPTH:                                    # waistband: the rim of the seat
                return "band2" if j == self.ny - 1 else "band"
            if z > DISH_ZC + DISH_Z and self.h - 0.50 < y <= self.h - DISH_DEPTH + 0.13 and abs(x) < 0.50:
                return "tape" if abs(x) > 0.26 else "panel"
        else:
            if y > WAIST_Y - BAND_H and abs(x / BAND_X) ** 4 + abs((z - BAND_ZC) / BAND_Z) ** 4 <= 1.0:
                return "band2" if y > WAIST_Y - self.v else "band"                  # only the band itself, not the sag beside it
            if z > 0.09 and y > WAIST_Y - 0.32 and abs(x) <= BRIEF_X:               # upper front
                return "tape" if 0.13 < abs(x) < 0.26 else "panel"
            if y > WAIST_Y - 0.40:
                for a, b, c in nb:
                    if 0 <= a < self.nx and 0 <= b < self.ny and 0 <= c < self.nz:
                        p = self.pos(a, b, c)
                        if self.body(*p) and self.hole(*p): return "band"          # leg cuffs
        # A used look that grows with the level: blotchy (2-pixel patches plus speckle), never a clean edge.
        if self.wet:
            patch = random.Random((i // 2) * 7349 + (j // 2) * 911 + (k // 2) * 31337 + self.wet * 17).random()
            wet = -yn + 0.22 * patch + 0.10 * rnd.random() - lerp(0.75, -0.55, self.wet / 3)
            if wet > 0.55: return "stain2"
            if wet > 0.0: return "stain"
            if yn < -0.55: return "shade"
            return "white2" if rnd.random() < 0.14 else "white"
        f = (l + 2) / (MAX_LEVEL + 2)          # level 0 already holds a full mess, so it is never spotless
        patch = random.Random((i // 2) * 7349 + (j // 2) * 911 + (k // 2) * 31337 + l * 13).random()
        noise = 0.22 * patch + 0.10 * rnd.random()
        mess = -zn * 0.65 - yn * 0.75 + noise - lerp(MESS_START, MESS_END, f)
        if mess > 0.34: return "mess2"
        if mess > 0.14: return "mess"
        if mess > 0.0: return "stain2"
        wet = -yn + noise - lerp(WET_START, WET_END, f)
        if wet > 0.38: return "stain2"
        if wet > 0.0: return "stain"
        if yn < -0.55: return "shade"
        if f > 0.3 and patch < 0.10 + 0.25 * f: return "grey"
        return "white2" if rnd.random() < 0.14 else "white"

def png(path, pixels, size):
    raw = b"".join(b"\x00" + b"".join(bytes(p) + b"\xff" for p in row) for row in pixels)
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) \
        + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    open(path, "wb").write(data)

def main():
    root = sys.argv[1]; show = {int(a) for a in sys.argv[2:] if a.isdigit()}; show_wet = {a for a in sys.argv[2:] if a.startswith('w')}
    base = os.path.join(root, "assets/storynook")
    for sub in ("items", "models/item", "textures/item"): os.makedirs(os.path.join(base, sub), exist_ok=True)
    px = [[(255, 255, 255)] * 16 for _ in range(16)]; cell = {}
    for n, name in enumerate(NAMES):
        cx, cy = n % 4, n // 4; cell[name] = (cx, cy)
        for yy in range(4):
            for xx in range(4): px[cy * 4 + yy][cx * 4 + xx] = PALETTE[name]
    png(os.path.join(base, "textures/item/bulge.png"), px, 16)
    for old in ("items/bulge.json", "models/item/bulge.json"):                     # the single stretched model
        if os.path.exists(os.path.join(base, old)): os.remove(os.path.join(base, old))
    jobs = [("bulge_%d" % l, l, 0) for l in range(MAX_LEVEL + 1)] + [("bulge_wet_%d" % w, w - 1, w) for w in (1, 2, 3)]
    for name, level, wetness in jobs:
        sh = Shape(level, wetness); rnd = random.Random(626 + level + 100 * wetness)
        X, Y, Z = range(sh.nx), range(sh.ny), range(sh.nz)
        solid = [[[sh.inside(i, j, k) for k in Z] for j in Y] for i in X]
        col = [[[sh.colour(i, j, k, solid, rnd) if solid[i][j][k] else None for k in Z] for j in Y] for i in X]
        elements = []
        for j in Y:
            for k in Z:
                i = 0
                while i < sh.nx:
                    c = col[i][j][k]
                    if c is None: i += 1; continue
                    e = i
                    while e + 1 < sh.nx and col[e + 1][j][k] == c: e += 1
                    cx, cy = cell[c]; face = {"uv": [cx * 4 + 1, cy * 4 + 1, cx * 4 + 3, cy * 4 + 3], "texture": "#0"}
                    lo = [8 + i - sh.nx / 2, 8 + j - sh.ny / 2, 8 + k - sh.nz / 2]
                    hi = [8 + e + 1 - sh.nx / 2, lo[1] + 1, lo[2] + 1]
                    assert min(lo) >= -16 and max(hi) <= 32, "model too big for the game"
                    elements.append({"from": lo, "to": hi, "faces": {d: face for d in ("north", "south", "east", "west", "up", "down")}})
                    i = e + 1
        json.dump({"model": {"type": "minecraft:model", "model": "storynook:item/" + name}},
                  open(os.path.join(base, "items", name + ".json"), "w"), indent=2)
        json.dump({"textures": {"0": "storynook:item/bulge", "particle": "storynook:item/bulge"}, "elements": elements},
                  open(os.path.join(base, "models/item", name + ".json"), "w"), separators=(",", ":"))
        print("%-12s %2dx%2dx%2d voxels, %4d elements" % (name, sh.nx, sh.ny, sh.nz, len(elements)))
        if ("w%d" % wetness in show_wet) if wetness else level in show:
            sym = {None: " ", "white": "#", "white2": "#", "shade": "=", "band": "~", "band2": "~", "panel": "+", "tape": "T", "stain": ":", "stain2": "%", "mess": "m", "mess2": "M", "grey": "#"}
            print(" side (front is right)")
            for j in reversed(Y): print("   " + "".join(sym[next((col[i][j][k] for i in reversed(X) if col[i][j][k]), None)] * 2 for k in Z))
            print(" front")
            for j in reversed(Y): print("   " + "".join(sym[next((col[i][j][k] for k in reversed(Z) if col[i][j][k]), None)] * 2 for i in X))

main()
