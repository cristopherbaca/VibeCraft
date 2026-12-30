#!/usr/bin/env python3
"""Draws every VibeCraft texture and writes the item models. Plain Python, no packages: python3 tools/textures.py

Each item is a dark metal shape (static) under an energy layer (animated, glows in the dark). Shapes are given in a
32 x 32 grid, so the whole collection shares one light direction, one outline and one palette.
"""
import json, math, os, random, re, shutil, struct, zlib

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
ASSETS = os.path.join(ROOT, 'resources', 'assets', 'vibecraft')
FRAMES = 8
# Design tokens, explained in docs/DESIGN_SYSTEM.md
OUT, WEAVE, SHELL, GRAPHITE, METAL, EDGE, GLASS = (6, 7, 9), (19, 21, 26), (31, 34, 41), (50, 55, 66), (78, 86, 102), (122, 132, 152), (16, 26, 48)
BLUE, CYAN, VIOLET, RED, GREEN = (57, 139, 255), (51, 217, 255), (137, 104, 255), (217, 86, 95), (79, 181, 138)
TRIAD = (CYAN, BLUE, VIOLET)


def mix(a, b, t): return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def write(path, w, h, px):
    path = os.path.join(ASSETS, 'textures', path + '.png')
    os.makedirs(os.path.dirname(path), exist_ok=True)
    raw = b''.join(b'\0' + bytes(v for x in range(w) for v in (px[y][x] or (0, 0, 0, 0))) for y in range(h))
    chunk = lambda t, d: struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d))
    with open(path, 'wb') as f:
        f.write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b''))
    return path


def blank(w, h): return [[None] * w for _ in range(h)]


def inside(pts, x, y):
    c, j = False, len(pts) - 1
    for i in range(len(pts)):
        (xi, yi), (xj, yj) = pts[i], pts[j]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi: c = not c
        j = i
    return c


def away(x, y, a, b):
    """Distance of a point from a segment, and how far along it is."""
    dx, dy = b[0] - a[0], b[1] - a[1]
    n = dx * dx + dy * dy
    t = 0 if n == 0 else max(0, min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / n))
    return math.hypot(x - a[0] - t * dx, y - a[1] - t * dy), t


class Art:
    """One item: metal and energy."""
    def __init__(self, size=32):
        self.n = size
        self.metal = blank(size, size)
        self.glow = {}  # (x, y) -> (color, phase, strength)

    def cells(self):
        for y in range(self.n):
            for x in range(self.n): yield x, y

    def poly(self, pts, color=SHELL, to=None):
        """Filled shape; with 'to' it shades from top left to bottom right."""
        for x, y in self.cells():
            if inside(pts, x + .5, y + .5): self.metal[y][x] = mix(color, to, (x + y) / (2 * self.n)) if to else color
        return self

    def bar(self, pts, width, color=SHELL, taper=None):
        lengths = [math.dist(a, b) for a, b in zip(pts, pts[1:])]
        total = sum(lengths)
        for x, y in self.cells():
            done = 0
            for (a, b), l in zip(zip(pts, pts[1:]), lengths):
                d, t = away(x + .5, y + .5, a, b)
                w = width if taper is None else width + (taper - width) * (done + t * l) / total
                if d <= w / 2: self.metal[y][x] = color
                done += l
        return self

    def disc(self, cx, cy, r, color=SHELL):
        for x, y in self.cells():
            if math.hypot(x + .5 - cx, y + .5 - cy) <= r: self.metal[y][x] = color
        return self

    def line(self, pts, color=BLUE, width=1.1, strength=1, start=0):
        """Energy that runs along a path. Only drawn where there is metal, unless strength is above 1."""
        done = 0
        for a, b in zip(pts, pts[1:]):
            # Straight thin lines lie on pixels, not between them.
            if width < 2 and a[0] == b[0]: a, b = (math.floor(a[0]) + .5, a[1]), (math.floor(b[0]) + .5, b[1])
            if width < 2 and a[1] == b[1]: a, b = (a[0], math.floor(a[1]) + .5), (b[0], math.floor(b[1]) + .5)
            l = math.dist(a, b)
            for x, y in self.cells():
                d, t = away(x + .5, y + .5, a, b)
                if d <= width / 2 and (self.metal[y][x] or strength > 1): self.glow[x, y] = (color, start + (done + t * l) / 14, min(1, strength))
            done += l
        return self

    def orb(self, cx, cy, r, color=RED):
        for x, y in self.cells():
            d = math.hypot(x + .5 - cx, y + .5 - cy)
            if d <= r: self.glow[x, y] = (mix((255, 255, 255), color, min(1, .35 + d / r * .8)), 0, 1)
        return self

    def cut(self, pts):
        for x, y in self.cells():
            if inside(pts, x + .5, y + .5): self.metal[y][x] = None
        return self

    def dots(self, *at):
        """The status triad."""
        for (x, y), c in zip(at, TRIAD): self.glow[int(x), int(y)] = (c, 0, 1)
        return self

    def finish(self):
        """Light from the top left, then a dark outline."""
        n, m = self.n, self.metal
        full = lambda x, y: 0 <= x < n and 0 <= y < n and m[y][x] is not None
        out = blank(n, n)
        for x, y in self.cells():
            c = m[y][x]
            if c is None: continue
            lit = (not full(x - 1, y)) + (not full(x, y - 1))
            dim = (not full(x + 1, y)) + (not full(x, y + 1))
            c = mix(c, EDGE, .17 * lit) if lit > dim else mix(c, (0, 0, 0), .2 * dim) if dim > lit else c
            out[y][x] = c + (255,)
        for x, y in self.cells():
            if m[y][x] is None and (x, y) not in self.glow and any(full(x + a, y + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))): out[y][x] = OUT + (255,)
        return out

    def energy(self, frame):
        px = blank(self.n, self.n)
        for (x, y), (c, phase, s) in self.glow.items():
            v = .5 + .5 * math.sin(2 * math.pi * (frame / FRAMES - phase))
            px[y][x] = mix(mix(c, (0, 0, 0), .22), mix(c, (255, 255, 255), .18), v) + (int(255 * s),)
        return px


def animate(path, frames, time=3):
    w = len(frames[0][0])
    p = write(path, w, w * len(frames), [row for f in frames for row in f])
    with open(p + '.mcmeta', 'w') as f: json.dump({'animation': {'frametime': time, 'interpolate': True}}, f)


def model(name, data, kind='item'):
    path = os.path.join(ASSETS, 'models', kind, name + '.json')
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w') as f: json.dump(data, f, indent=1)


LIT = {'block_light': 15, 'sky_light': 15}


def item(name, art, parent='item/generated', **extra):
    write('item/' + name, art.n, art.n, art.finish())
    animate('item/' + name + '_glow', [art.energy(f) for f in range(FRAMES)])
    model(name, {'parent': parent, 'loader': 'neoforge:item_layers', 'textures': {'layer0': 'vibecraft:item/' + name, 'layer1': 'vibecraft:item/' + name + '_glow'},
                 'neoforge_data': {'layers': {'1': LIT}}, **extra})


def at(u, v):
    """Tools are drawn along their axis: u from the end of the handle to the tip, v to the right of it."""
    return 3 + (u + v) * .7071, 29 - (u - v) * .7071


def P(*pts): return [at(u, v) for u, v in pts]


def rect(u0, u1, v0, v1): return P((u0, v0), (u1, v0), (u1, v1), (u0, v1))


def grip(a, end, w=1.35):
    """The handle all tools share: woven grip, plain shaft, graphite collar with the triad."""
    a.poly(rect(0, end, -w, w), SHELL).poly(rect(1.5, 11, -w, w), WEAVE).poly(rect(-.6, 1.5, -w - .3, w + .3), GRAPHITE)
    return a


def collar(a, u, w=2.3):
    a.poly(rect(u - 2, u + 2, -w, w), GRAPHITE)
    return a.dots(at(u - 1.5, 0), at(u, 0), at(u + 1.5, 0))


def big(scale):
    """Held larger than ordinary tools."""
    s = [scale] * 3
    return {'display': {'thirdperson_righthand': {'rotation': [0, -90, 55], 'translation': [0, 4 + 3 * (scale - .85), .5], 'scale': s}, 'thirdperson_lefthand': {'rotation': [0, 90, -55], 'translation': [0, 4 + 3 * (scale - .85), .5], 'scale': s},
                        'firstperson_righthand': {'rotation': [0, -90, 25], 'translation': [1.13, 3.2, 1.13], 'scale': [.68 * scale] * 3}, 'firstperson_lefthand': {'rotation': [0, 90, -25], 'translation': [1.13, 3.2, 1.13], 'scale': [.68 * scale] * 3}}}


def items():
    both = (1, -1)
    # Weapons
    a = grip(Art(), 12)
    a.poly(rect(11, 13.6, -3.4, 3.4), GRAPHITE).poly(P((13.6, -1.9), (35.5, -1.9), (38, 1.6), (13.6, 1.9)), METAL).poly(P((13.6, .2), (36.5, .2), (38, 1.6), (13.6, 1.9)), SHELL)
    a.line(P((14.5, -1.5), (35.3, -1.5), (37.2, .8)), CYAN, 1).dots(at(12.3, -1.6), at(12.3, 0), at(12.3, 1.6))
    item('vibe_sword', a, 'item/handheld', **big(1.1))

    for i, pull in enumerate((0, .35, .7, 1)):
        a, s = Art(), 1 + pull * 9
        a.line(P((37, .5), (20, s), (3, .5)), (150, 190, 225), .9, 2)
        a.bar(P((14, -9), (4.5, -3.2), (3, .8)), 2.6, SHELL, 1.8).bar(P((26, -9), (35.5, -3.2), (37, .8)), 2.6, SHELL, 1.8).bar(P((13, -9.4), (27, -9.4)), 3.4, GRAPHITE).bar(P((17, -8.6), (23, -8.6)), 3.6, WEAVE)
        a.line(P((11, -8.2), (6, -5)), BLUE, .9).line(P((29, -8.2), (34, -5)), BLUE, .9).dots(at(18.5, -10), at(20, -10), at(21.5, -10))
        if i: a.line(P((20, s), (20, -12.5)), CYAN, 1.2, 2)
        item('vibe_bow' + (f'_pulling_{i - 1}' if i else ''), a, 'item/bow' if i == 0 else 'vibecraft:item/vibe_bow',
             **({'overrides': [{'predicate': {'pulling': 1, **({'pull': p} if p else {})}, 'model': f'vibecraft:item/vibe_bow_pulling_{k}'} for k, p in enumerate((0, .55, .95))]} if i == 0 else {'overrides': []}))
    a = Art()
    a.line(P((34, -4), (20, -1), (6, -4)), (150, 190, 225), .9, 2)
    a.poly(rect(18, 22, -11, 9), SHELL).poly(P((18.4, 8), (21.6, 8), (23, 16), (18.4, 16)), SHELL).poly(P((22, 3), (26, 5), (25, 7.5), (22, 6)), WEAVE)
    a.bar(P((20, -8), (30, -7.5), (35, -4)), 2.6, GRAPHITE, 1.6).bar(P((20, -8), (10, -7.5), (5, -4)), 2.6, GRAPHITE, 1.6).poly(rect(17.4, 22.6, -11.5, -7), GRAPHITE)
    a.line(P((20, -11), (20, -2)), CYAN, 1).dots(at(20, 3), at(20, 4.5), at(20, 6))
    item('vibe_crossbow', a, 'item/crossbow', overrides=[])

    # Tools
    a = grip(Art(), 28)
    a.poly(P((26, -2.6), (31.5, -2.6), (31.5, 2.6), (26, 2.6)), GRAPHITE)
    for f in both: a.poly(P((27, 2.4 * f), (31, 2.4 * f), (28.5, 8.5 * f), (22.5, 13 * f), (25.2, 7.6 * f)), SHELL).poly(P((28.3, 8.2 * f), (22, 13.4 * f), (25.2, 8 * f)), METAL).line(P((28.6, 3.6 * f), (26.6, 8 * f)), BLUE, .9)
    item('vibe_pickaxe', collar(a, 22), 'item/handheld')
    a = grip(Art(), 30)
    a.poly(P((28, 0), (28, -3), (30, -8), (15, -8), (18, -5.5), (21.5, -3), (21.5, 0)), SHELL).poly(P((29.6, -7), (30.2, -9.6), (14, -9.6), (16, -7)), METAL).poly(rect(21.5, 28, -3, 2.4), GRAPHITE)
    a.line(P((29.8, -9.4), (14.6, -9.4)), CYAN, .95)
    item('vibe_axe', collar(a, 13.5), 'item/handheld', **big(1))
    a = grip(Art(), 26)
    a.poly(P((24, -3.8), (33.5, -3.8), (37, -1.6), (37, 1.6), (33.5, 3.8), (24, 3.8)), SHELL).poly(P((33, -3.8), (37.4, -1.6), (37.4, 1.6), (33, 3.8)), METAL).poly(rect(23, 26, -2.2, 2.2), GRAPHITE).line(P((27, 0), (32, 0)), BLUE, .9)
    item('vibe_shovel', collar(a, 19), 'item/handheld')
    a = grip(Art(), 29)
    a.poly(rect(25.4, 28.4, -11.5, 2.4), SHELL).poly(rect(24.6, 29.2, -2.4, 2.6), GRAPHITE)
    for v in (-10.6, -7.4, -4.2): a.poly(P((25.6, v - .9), (25.6, v + .9), (19.5, v + .5), (19.5, v - .5)), METAL)
    a.line(P((27, -11), (27, -3.4)), GREEN, .95)
    item('vibe_hoe', collar(a, 15), 'item/handheld')
    a = Art()
    for f in both: a.bar(P((3, 4.6 * f), (10, 4.6 * f), (17, 1.2 * f)), 2.7, WEAVE).poly(P((16, -1.6 * f), (20, -2.4 * f), (35.5, -2.7 * f), (37, -1 * f), (20, .6 * f)), METAL if f > 0 else SHELL)
    a.disc(*at(18, 0), 2.4, GRAPHITE).line(P((21, 1.9), (34, 2.2)), CYAN, .9).dots(at(16.8, 0), at(18.2, 0), at(19.6, 0))
    item('vibe_shears', a)

    # Devices
    a = grip(Art(), 25, 1.1)
    a.poly(P((25, -2), (31, -6), (37, -2), (39, 0), (37, 2), (31, 6), (25, 2)), GRAPHITE).cut(P((27, 0), (31, -3.6), (35.4, 0), (31, 3.6)))
    a.poly(P((28.8, 0), (31, -1.9), (33.2, 0), (31, 1.9)), GLASS).orb(*at(31, 0), 1.3, CYAN).line(P((27.5, -3), (31, -5.1)), BLUE, .8).line(P((27.5, 3), (31, 5.1)), BLUE, .8)
    item('vibe_staff', collar(a, 20, 1.9), 'item/handheld', **big(1.25))
    a = Art()
    for i, top in enumerate((8, 5, 5.5, 8.5)):
        x = 8 + i * 4
        a.poly([(x, 16), (x, top), (x + 3, top), (x + 3, 16)], WEAVE).poly([(x, top + 3.5), (x + 3, top + 3.5), (x + 3, 13), (x, 13)], SHELL)
    a.poly([(7.5, 14), (24, 14), (24, 23), (22, 25), (9.5, 25), (7.5, 23)], SHELL).poly([(24, 17), (28, 13), (29.5, 15), (25, 23)], WEAVE).poly([(9, 25), (22.5, 25), (23.5, 30.5), (8, 30.5)], GRAPHITE)
    a.poly([(10.5, 16), (21, 16), (21, 22), (10.5, 22)], GLASS).line([(12.5, 18.5), (15.5, 18.5), (17.5, 20.5), (19.5, 20.5)], CYAN, .9).dots((13, 27), (15, 27), (17, 27))
    item('vibe_gauntlet', a)
    a = Art()
    a.poly(rect(1, 23, -2.3, 2.3), SHELL).poly(rect(1, 4, -2.6, 2.6), GRAPHITE).poly(rect(6, 13, -2.3, 2.3), WEAVE).poly(P((23, -2.3), (27, -4), (36.5, -4), (36.5, -2.2), (28, -2), (26.5, 0), (28, 2), (36.5, 2.2), (36.5, 4), (27, 4), (23, 2.3)), GRAPHITE)
    a.line(P((36, -1.7), (36, 1.7)), CYAN, 1, 2).line(P((29, 0), (32.5, 0)), BLUE, .9, 2).dots(at(16.5, 0), at(18, 0), at(19.5, 0))
    item('vibe_wand', a, 'item/handheld')
    a = Art()
    a.poly([(11, 5), (12, 2.5), (20, 2.5), (21, 5)], WEAVE).cut([(13, 5), (13.4, 4), (18.6, 4), (19, 5)]).poly([(8, 5), (24, 5), (27, 9), (27, 27), (25, 29), (7, 29), (5, 27), (5, 9)], SHELL).poly([(8, 17), (24, 17), (24, 26), (8, 26)], GRAPHITE)
    a.poly([(6, 14), (26, 14), (26, 15), (6, 15)], OUT).line([(10, 19.5), (22, 19.5)], BLUE, .9).dots((14, 10), (16, 10), (18, 10))
    item('vibe_backpack', a)
    frames = []
    for i in range(16):
        a = Art()
        a.poly([(8, 3), (24, 3), (29, 8), (29, 24), (24, 29), (8, 29), (3, 24), (3, 8)], SHELL).poly([(9.5, 6), (22.5, 6), (26, 9.5), (26, 22.5), (22.5, 26), (9.5, 26), (6, 22.5), (6, 9.5)], GLASS)
        for x, y in ((16, 7.4), (24.6, 16), (16, 24.6), (7.4, 16)): a.line([(x, y)] * 2, (90, 100, 120), 1.2)
        t = 2 * math.pi * i / 16 + math.pi
        a.line([(16 - 3 * math.sin(t), 16 + 3 * math.cos(t)), (16 + 7 * math.sin(t), 16 - 7 * math.cos(t))], CYAN, 1.3).disc(16, 16, 1, METAL).dots((14, 27), (16, 27), (18, 27))
        name = 'vibe_compass' if i == 0 else f'vibe_compass_{i:02d}'
        frames.append(name)
        if i: item(name, a)
        else: first = a
    item('vibe_compass', first, overrides=[{'predicate': {'angle': max(0, (i - .5) / 16)}, 'model': 'vibecraft:item/' + frames[i % 16]} for i in range(17)])
    a = Art(); a.poly([(6, 2.5), (26, 2.5), (27, 3.5), (27, 28.5), (26, 29.5), (6, 29.5), (5, 28.5), (5, 3.5)], SHELL).poly([(7, 5), (25, 5), (25, 25), (7, 25)], GLASS)
    a.line([(10, 21.5), (10, 14.5), (16, 9.5), (22, 14.5), (22, 21.5), (10, 21.5)], BLUE, .9).line([(16, 21), (16, 16.5)], CYAN, .9).dots((14, 27), (16, 27), (18, 27))
    item('blueprint_tablet', a)

    # Armor icons
    mirror = (lambda x: x, lambda x: 32 - x)
    a = Art(); a.poly([(10, 4), (22, 4), (26, 8), (26, 20), (22, 27.5), (10, 27.5), (6, 20), (6, 8)], SHELL).poly([(7, 12), (25, 12), (25, 16.5), (22, 18.5), (10, 18.5), (7, 16.5)], GLASS).poly([(12, 21), (20, 21), (18.5, 26), (13.5, 26)], GRAPHITE)
    a.line([(8.5, 16), (11, 17.4), (21, 17.4), (23.5, 16)], CYAN, .9).dots((23, 7), (23, 9), (23, 11))
    item('vibe_helmet', a)
    a = Art(); a.poly([(9, 5), (13, 5), (14, 7.5), (18, 7.5), (19, 5), (23, 5), (24, 27), (21, 29), (11, 29), (8, 27)], WEAVE)
    for f in mirror:
        m = lambda *pts: [(f(x), y) for x, y in pts]
        a.poly(m((2.5, 8), (5, 4.5), (10, 4), (9.5, 12), (3.5, 14)), GRAPHITE).poly(m((9, 8.5), (15.2, 9.5), (15.2, 17), (9.5, 18)), SHELL).poly(m((10, 20), (15.2, 19), (15.2, 23), (10.5, 24)), SHELL).poly(m((11, 25), (15.2, 24.5), (15.2, 28), (11.5, 28)), SHELL)
        a.line(m((10.5, 17), (14, 16.2)), BLUE, .8)
    a.poly([(14, 11), (18, 11), (19, 13), (18, 15), (14, 15), (13, 13)], GRAPHITE).line([(15, 13), (17, 13)], CYAN, 1.8)
    item('vibe_chestplate', a)
    a = Art(); a.poly([(7, 4), (25, 4), (26, 14), (25, 28), (18.5, 28), (17.3, 13), (14.7, 13), (13.5, 28), (7, 28), (6, 14)], WEAVE).poly([(7, 3.5), (25, 3.5), (25.3, 7), (6.7, 7)], GRAPHITE)
    for f in mirror:
        m = lambda *pts: [(f(x), y) for x, y in pts]
        a.poly(m((7, 8.5), (13.8, 8.5), (13, 16), (7.2, 17)), SHELL).poly(m((8, 18.5), (12.8, 18), (12.6, 21.5), (8, 22)), GRAPHITE).poly(m((8, 23.5), (12.4, 23.5), (12.2, 27.5), (8, 27.5)), SHELL).line(m((9.5, 20), (11.2, 20)), BLUE, .9)
    item('vibe_leggings', a.dots((14, 5), (16, 5), (18, 5)))
    a = Art()
    for f in mirror:
        m = lambda *pts: [(f(x), y) for x, y in pts]
        a.poly(m((5.5, 6), (12.5, 6), (13.2, 26), (2, 26), (2, 22), (5.5, 18)), WEAVE).poly(m((5.5, 5), (12.8, 5), (12.8, 8), (5.5, 8)), GRAPHITE).poly(m((6.5, 9.5), (11.5, 9.5), (11.5, 17), (6.5, 17)), SHELL).poly(m((2, 21.5), (9, 21.5), (9.5, 25), (2, 25)), SHELL)
        a.line(m((2.5, 26.5), (13, 26.5)), CYAN, .9, 2)
    item('vibe_boots', a)

    # Materials
    a = Art(); a.poly([(17, 3), (21, 11), (19, 26), (15, 29), (11, 24), (13, 10)], GLASS).poly([(17, 3), (16, 13), (15, 29), (11, 24), (13, 10)], (24, 40, 74)).line([(16.6, 5), (16, 13), (15.3, 27)], CYAN, .9)
    item('vibe_shard', a)
    a = Art(); a.poly([(16, 3), (23, 8), (23, 24), (16, 29), (9, 24), (9, 8)], GLASS).poly([(16, 3), (23, 8), (16, 12), (9, 8)], (40, 62, 108)).poly([(9, 8), (16, 12), (16, 29), (9, 24)], (24, 40, 74)).line([(16, 12.5), (16, 28)], CYAN, .9).line([(9.5, 8.5), (16, 12), (22.5, 8.5)], BLUE, .8)
    item('vibe_crystal', a)
    for name, c, lit, stripe in (('vibe_ingot', SHELL, METAL, CYAN), ('vibe_alloy', WEAVE, GRAPHITE, VIOLET)):
        a = Art(); a.poly([(8, 12), (25, 8), (30, 16), (28, 22), (9, 26.5), (2, 19)], c).poly([(8, 12), (25, 8), (28.6, 13.8), (11.4, 18)], lit).line([(12.5, 22.4), (26.5, 19)], stripe, .9)
        item(name, a)
    a = Art(); a.poly([(10, 5), (22, 5), (23, 6), (23, 27), (22, 28), (10, 28), (9, 27), (9, 6)], SHELL).poly([(13, 2.5), (19, 2.5), (19, 5), (13, 5)], METAL).poly([(12, 8), (20, 8), (20, 25), (12, 25)], GLASS)
    for i in range(4): a.line([(14, 22.5 - i * 4), (18, 22.5 - i * 4)], CYAN if i < 3 else (50, 70, 100), 1.6)
    item('vibe_energy_cell', a)
    a = Art(); a.poly([(16, 4), (26, 10), (26, 22), (16, 28), (6, 22), (6, 10)], WEAVE).cut([(16, 7), (23.4, 11.4), (23.4, 20.6), (16, 25), (8.6, 20.6), (8.6, 11.4)])
    a.line([(16, 10), (21, 13), (21, 19)], BLUE, 1.2, 2).line([(16, 22), (11, 19), (11, 13)], VIOLET, 1.2, 2).orb(16, 16, 2, CYAN)
    item('vibe_essence', a)
    chip = [(9, 5), (23, 5), (27, 9), (27, 23), (23, 27), (9, 27), (5, 23), (5, 9)]
    a = Art()
    for t in (10, 14, 18, 22):
        for x0, y0, x1, y1 in ((t - 1, 2.5, t + 1, 29.5), (2.5, t - 1, 29.5, t + 1)): a.poly([(x0, y0), (x1, y0), (x1, y1), (x0, y1)], METAL)
    a.poly(chip, SHELL).poly([(11, 11), (21, 11), (21, 21), (11, 21)], GRAPHITE).poly([(13, 13), (19, 13), (19, 19), (13, 19)], GLASS).line([(14, 16), (18, 16)], CYAN, 2.4)
    item('vibe_core', a)
    a = Art(); a.poly([(16, 3), (27, 9.5), (27, 22.5), (16, 29), (5, 22.5), (5, 9.5)], SHELL).poly([(16, 8), (23, 12), (23, 20), (16, 24), (9, 20), (9, 12)], OUT).poly([(16, 11), (20.4, 13.5), (20.4, 18.5), (16, 21), (11.6, 18.5), (11.6, 13.5)], GLASS)
    a.orb(16, 16, 2.4, CYAN).line([(16, 8.6), (22.4, 12.3), (22.4, 19.7), (16, 23.4), (9.6, 19.7), (9.6, 12.3), (16, 8.6)], BLUE, .8).dots((14, 26), (16, 26), (18, 26))
    item('vibe_energy_core', a)


def plate(n, seed, base=SHELL, seams=()):
    """A matte panel: one lighter edge, narrow seams, hardly any grain."""
    r = random.Random(seed)
    px = blank(n, n)
    for y in range(n):
        for x in range(n):
            c = base
            if x == 0 or y == 0: c = mix(c, EDGE, .3)
            elif x == n - 1 or y == n - 1: c = OUT
            for s in seams:
                if x == s or y == s: c = OUT
                elif x == s + 1 or y == s + 1: c = mix(base, EDGE, .2)
            px[y][x] = mix(c, (255, 255, 255) if r.random() > .5 else (0, 0, 0), .012)
    return px


def block_face(name, seed, lines, seams=(), base=SHELL, inset=None, dots=()):
    a = Art()
    a.metal = plate(32, seed, base, seams)
    if inset: a.poly(*inset)
    for l in lines: a.line(*l)
    a.dots(*dots)
    frames = []
    for f in range(FRAMES):
        e = a.energy(f)
        frames.append([[(e[y][x][:3] if e[y][x] else a.metal[y][x]) + (255,) for x in range(32)] for y in range(32)])
    animate('block/' + name, frames)


def blocks():
    corners = [([(16 + 10.5 * a, 16 + 6 * b), (16 + 10.5 * a, 16 + 10.5 * b), (16 + 6 * a, 16 + 10.5 * b)], BLUE, .9) for a in (1, -1) for b in (1, -1)]
    block_face('vibe_block', 1, corners, (3, 28), SHELL, ([(11, 11), (21, 11), (21, 21), (11, 21)], GRAPHITE), ((14, 16), (16, 16), (18, 16)))
    block_face('vibe_forge_top', 2, [([(9, 9), (23, 9), (23, 23), (9, 23), (9, 9)], CYAN, .9)], (4, 27), SHELL, ([(9, 9), (23, 9), (23, 23), (9, 23)], GLASS))
    block_face('vibe_forge_side', 3, [([(3, 9), (22, 9)], BLUE, .9)], (12, 19), SHELL, None, ((25, 8), (27, 8), (29, 8)))
    block_face('vibe_forge_column', 4, [([(x, 0), (x, 32)], CYAN if x == 16 else BLUE, .9) for x in (10, 16, 22)], (), GLASS)
    faces = lambda tex, uv, only=('north', 'south', 'east', 'west'): {d: {'uv': uv, 'texture': tex} for d in only}
    box = lambda a, b, side, uv, top: {'from': a, 'to': b, 'faces': {**faces(side, uv), **{d: {'uv': [a[0], a[2], b[0], b[2]], 'texture': top} for d in ('up', 'down')}}}
    model('vibe_forge', {'parent': 'block/block', 'textures': {'top': 'vibecraft:block/vibe_forge_top', 'side': 'vibecraft:block/vibe_forge_side', 'column': 'vibecraft:block/vibe_forge_column', 'particle': 'vibecraft:block/vibe_forge_side'}, 'elements': [
        box([1, 0, 1], [15, 3, 15], '#side', [1, 11, 15, 14], '#side'), {**box([5, 3, 5], [11, 11, 11], '#column', [5, 2, 11, 10], '#side'), 'neoforge_data': LIT}, box([0, 11, 0], [16, 14, 16], '#side', [0, 3, 16, 6], '#top'),
        *[box([x, 3, z], [x + 2, 11, z + 2], '#side', [2, 11, 4, 16], '#side') for x in (2, 12) for z in (2, 12)]]}, 'block')
    model('vibe_forge', {'parent': 'vibecraft:block/vibe_forge'})
    with open(os.path.join(ASSETS, 'blockstates', 'vibe_forge.json'), 'w') as f: json.dump({'variants': {'': {'model': 'vibecraft:block/vibe_forge'}}}, f)


def shield():
    """A compact barrier generator. While blocking it unfolds a thin field of light. Vanilla's hand positions fit."""
    a = Art(128)
    front = lambda x: [(x + 6, 0), (x + 34, 0), (x + 40, 6), (x + 40, 54), (x + 32, 64), (x + 8, 64), (x, 54), (x, 6)]
    a.poly(front(0), SHELL).poly([(7, 6), (33, 6), (33, 23), (28, 27), (12, 27), (7, 23)], GRAPHITE).poly([(12, 41), (28, 41), (33, 45), (33, 52), (28, 58), (12, 58), (7, 52), (7, 45)], GRAPHITE)
    a.poly(front(42), WEAVE).poly([(52, 10), (72, 10), (72, 54), (52, 54)], SHELL).poly([(84, 0), (92, 0), (92, 40), (84, 40)], GRAPHITE).poly([(96, 0), (112, 0), (112, 16), (96, 16)], GRAPHITE).poly([(99, 3), (109, 3), (109, 13), (99, 13)], GLASS).poly([(84, 48), (92, 48), (92, 56), (84, 56)], GRAPHITE)
    a.line([(3, 33), (9, 33)], BLUE, 1.6).line([(31, 33), (37, 33)], BLUE, 1.6).line([(14, 46), (26, 46)], BLUE, 1.4).line([(88, 6), (88, 34)], BLUE, 1.2).orb(104, 8, 3.2, CYAN)
    for i, c in enumerate(TRIAD): a.line([(16 + i * 4, 12)] * 2, c, 2.2)
    metal, frames = a.finish(), []
    for f in range(FRAMES):
        e = a.energy(f)
        px = [[e[y][x] or metal[y][x] for x in range(128)] for y in range(128)]
        for y in range(48):
            for x in range(36): # the field: a fine grid, brighter at the edge, with cut corners
                edge, corner = min(x, y, 35 - x, 47 - y), min(x, 35 - x) + min(y, 47 - y)
                if corner >= 7: px[80 + y][x] = CYAN + (200,) if edge == 0 or corner == 7 else BLUE + ((70 if (x + y) % 6 == 0 or (x - y) % 6 == 0 else 26) + int(10 * math.sin(2 * math.pi * (f / FRAMES - y / 24))),)
        frames.append(px)
    animate('item/vibe_shield', frames)
    uv = lambda x, y, w, h: [x / 8, y / 8, (x + w) / 8, (y + h) / 8]
    edge = {'uv': uv(84, 48, 8, 8), 'texture': '#0'}
    def box(a, b, front=None, back=None, **more):
        f = {d: edge for d in ('up', 'down', 'east', 'west')}
        f['south'] = {'uv': front, 'texture': '#0'} if front else edge
        f['north'] = {'uv': back, 'texture': '#0'} if back else edge
        return {'from': a, 'to': b, 'faces': f, **more}
    body = [box([-5, -8, 1], [5, 8, 2], uv(0, 0, 40, 64), uv(42, 0, 40, 64)), box([-6.4, -5, .7], [-5, 5, 1.7], uv(84, 0, 8, 40), uv(84, 0, 8, 40)), box([5, -5, .7], [6.4, 5, 1.7], uv(84, 0, 8, 40), uv(84, 0, 8, 40)),
            box([-2, -2, 2], [2, 2, 2.8], uv(96, 0, 16, 16), None, neoforge_data=LIT), box([-1, -3, -5], [1, 3, 1])]
    field = {'from': [-9, -12, 3.6], 'to': [9, 12, 3.6], 'neoforge_data': LIT, 'faces': {d: {'uv': uv(0, 80, 36, 48), 'texture': '#0'} for d in ('south', 'north')}}
    van = {'thirdperson_righthand': ([0, 90, 0], [10, 6, -4], 1), 'thirdperson_lefthand': ([0, 90, 0], [10, 6, 12], 1), 'firstperson_righthand': ([0, 180, 5], [-10, 2, -10], 1.25), 'firstperson_lefthand': ([0, 180, 5], [10, 0, -10], 1.25), 'gui': ([15, -25, -5], [2, 3, 0], .85), 'fixed': ([0, 180, 0], [-4.5, 4.5, -5], .7), 'ground': ([0, 0, 0], [2, 4, 2], .3)}
    up = {'thirdperson_righthand': ([45, 155, 0], [-3.49, 11, -2], 1), 'thirdperson_lefthand': ([45, 155, 0], [11.51, 7, 2.5], 1), 'firstperson_righthand': ([0, 180, -5], [-15, 5, -11], 1.25), 'firstperson_lefthand': ([0, 180, -5], [5, 5, -11], 1.25), 'gui': van['gui']}
    show = lambda d: {k: {'rotation': r, 'translation': t, 'scale': [s] * 3} for k, (r, t, s) in d.items()}
    base = {'gui_light': 'front', 'textures': {'0': 'vibecraft:item/vibe_shield', 'particle': 'vibecraft:item/vibe_shield'}}
    model('vibe_shield', {**base, 'elements': body, 'display': show(van), 'overrides': [{'predicate': {'blocking': 1}, 'model': 'vibecraft:item/vibe_shield_blocking'}]})
    model('vibe_shield_blocking', {**base, 'elements': body + [field], 'display': show(up)})


def armor():
    """Paints the boxes that VibeArmorModel.java declares: one place defines the shape, this only colors it."""
    source = open(os.path.join(ROOT, 'java', 'dev', 'vibecraft', 'ui', 'VibeArmorModel.java')).read()
    K = 4  # pixels per model unit
    boxes = {(m[0] == 'OUTER', m[1]): tuple(map(int, m[2].split(','))) for m in re.findall(r'(OUTER|INNER), "(\w+)", new int\[]\{([\d, ]+)}', source)}
    vanilla = [('head', 0, 0, 8, 8, 8), ('body', 16, 16, 8, 12, 4), ('arm', 40, 16, 4, 12, 4), ('leg', 0, 16, 4, 12, 4)]
    for outer in (True, False):
        W, H = 64 * K, 128 * K
        metal, glow, core, eyes = (blank(W, H) for _ in range(4))
        r = random.Random(7 if outer else 8)

        def faces(u, v, w, h, d):
            return {'right': (u, v + d, d, h), 'front': (u + d, v + d, w, h), 'left': (u + d + w, v + d, d, h), 'back': (u + 2 * d + w, v + d, w, h), 'top': (u + d, v, w, d), 'bottom': (u + d + w, v, w, d)}

        def dot(x, y, c): metal[y][x] = mix(c, (255, 255, 255) if r.random() > .5 else (0, 0, 0), .01) + (255,)

        def weave(face, start=0):
            """The flexible layer below the plates."""
            x, y, w, h = (n * K for n in face)
            for j in range(int(start * K), h):
                for i in range(w): dot(x + i, y + j, mix(WEAVE, EDGE if (i // 2 + j // 2) % 2 == 0 else OUT, .06 if (i // 2 + j // 2) % 2 == 0 else .18))

        def plate(face, base=SHELL, x0=0, y0=0, x1=None, y1=None, cut=2):
            """A matte plate on a face, in model units: softer towards the bottom, one light edge on top, chamfered corners."""
            x, y, w, h = face
            X0, Y0, X1, Y1 = int((x + x0) * K), int((y + y0) * K), int((x + (w if x1 is None else x1)) * K), int((y + (h if y1 is None else y1)) * K)
            for q in range(Y0, Y1):
                for p in range(X0, X1):
                    i, j, I, J = p - X0, q - Y0, X1 - 1 - p, Y1 - 1 - q
                    if min(i, I) + min(j, J) < cut:
                        dot(p, q, OUT); continue
                    c = mix(base, OUT, .3 * j / max(1, j + J))
                    if j == 0 or min(i, I) + j == cut: c = mix(base, EDGE, .5)
                    elif i == 0: c = mix(base, EDGE, .16)
                    elif J == 0 or I == 0: c = mix(base, OUT, .75)
                    dot(p, q, c)

        def seam(face, *path):
            """A narrow gap between plates."""
            x, y, w, h = face
            for j in range(h * K):
                for i in range(w * K):
                    if min(away(i + .5, j + .5, (a[0] * K, a[1] * K), (b[0] * K, b[1] * K))[0] for a, b in zip(path, path[1:])) <= .6: dot(x * K + i, y * K + j, OUT)

        def line(face, path, on=glow, width=.5, color=(255, 255, 255)):
            """A thin light, set into a dark groove."""
            x, y, w, h = face
            path = [tuple(int(n * K) + .5 for n in p) for p in path] # through the middle of pixels, so that it stays one pixel wide
            for j in range(h * K):
                for i in range(w * K):
                    d = min(away(i + .5, j + .5, a, b)[0] for a, b in zip(path, path[1:]))
                    X, Y = x * K + i, y * K + j
                    if d <= width + 1 and metal[Y][X]: metal[Y][X] = mix(metal[Y][X][:3], OUT, .7) + (255,)
                    if d <= width:
                        on[Y][X] = color + (255,)
                        # A trace of it stays in the plain texture, for armor stands and other wearers without the light layer.
                        if metal[Y][X]: metal[Y][X] = mix(OUT, CYAN if on is not glow else BLUE, .32) + (255,)

        def triad(face, x, y, dx=0, dy=.75):
            """The signature. It keeps its own colors, so it goes with the visor's texture."""
            for k, c in enumerate(TRIAD):
                X, Y = int((face[0] + x + dx * k) * K), int((face[1] + y + dy * k) * K)
                eyes[Y][X] = metal[Y][X] = mix(c, (0, 0, 0), .15) + (255,)

        for part, u, v, w, h, d in vanilla:
            f = faces(u, v, w, h, d)
            if not outer and part not in ('body', 'leg'): continue
            boots = outer and part == 'leg'
            sides = [f[n] for n in ('front', 'right', 'left', 'back')]
            if part == 'head':
                for n, s in f.items(): plate(s, SHELL if n != 'bottom' else GRAPHITE, cut=0)
                fr = f['front']
                # A visor of dark glass that is narrowest in the middle and runs out around the sides; one light along its lower edge.
                for s, x0, x1, low in ((fr, 0, 8, lambda p: 4.55 + .07 * abs(p - 4)), (f['right'], 5, 8, lambda p: 4.83 - .22 * (8 - p)), (f['left'], 0, 3, lambda p: 4.83 - .22 * p)):
                    for q in range(int(2.4 * K), int(5.4 * K)):
                        for p in range(x0 * K, x1 * K):
                            e = low((p + .5) / K) * K - q
                            if e < -1: continue
                            dot(s[0] * K + p, s[1] * K + q, OUT if e < 0 or q < 2.4 * K + 1 else mix(GLASS, (40, 62, 98), max(0, .5 - abs(q / K - 3) * .6)))
                line(fr, [(.7, 4.35), (1.6, 4.35), (2.2, 4.1), (5.7, 4.1), (6.3, 4.35), (7.2, 4.35)], eyes, .5, CYAN)
                seam(f['top'], (2, 0), (2, 8)); seam(f['top'], (6, 0), (6, 8)); seam(f['back'], (0, 3.4), (2.4, 3.4), (3, 2.6), (5, 2.6), (5.6, 3.4), (8, 3.4)); plate(f['back'], GRAPHITE, 2.9, .6, 5.1, 2)
                for s in ('right', 'left'): seam(f[s], (0, 6), (8, 5)); seam(f[s], (4, 0), (4, 2.4))
                # Painted bevels take the cube out of the shell.
                for s in sides:
                    for q in range(3 * K):
                        for p in range(8 * K):
                            e = min(p, 8 * K - 1 - p) * 1.5 + q
                            if e < 2.6 * K: dot(s[0] * K + p, s[1] * K + q, mix(SHELL, EDGE, .16) if e > 2.6 * K - 1.5 else mix(SHELL, OUT, .2))
            else:
                for n, s in f.items():
                    if boots and n == 'top': continue
                    if n in ('top', 'bottom'): plate(s, GRAPHITE if n == 'bottom' else SHELL, cut=0)
                    else: weave(s, 6 if boots or (not outer and part == 'body') else 0)
            if part == 'body' and outer:
                # Only the ribcage is armored; the waist stays flexible, which makes it look narrow.
                plate(f['front'], SHELL, 0, 0, 8, 5, 0); plate(f['back'], SHELL, 0, 0, 8, 5.6, 0)
                for s in ('right', 'left'): plate(f[s], SHELL, 0, 0, 4, 5.4, 0); plate(f[s], GRAPHITE, 1, 6.2, 3, 7.4); plate(f[s], GRAPHITE, 1, 8, 3, 9.2)
                for y in (6.4, 8.2): plate(f['back'], GRAPHITE, 1, y, 7, y + 1.2)
            elif part == 'body':
                for s in sides: plate(s, GRAPHITE, 0, 10, s[2], 12, 0)
            elif part == 'arm':
                for s in sides: plate(s, SHELL, 0, 5, 4, 9.6, 0); plate(s, GRAPHITE, 0, 10, 4, 11, 0)
                for s in ('right', 'left'): seam(f[s], (0, 7.2), (4, 7.2))
            elif boots:
                for s in sides: plate(s, SHELL, 0, 6, 4, 8.7, 0); plate(s, SHELL, 0, 10, 4, 11.4, 0); plate(s, METAL, 0, 11.5, 4, 12, 0)
            elif part == 'leg':
                for n in ('front', 'right', 'left', 'back'): plate(f[n], SHELL, .25, .4, 3.75, 4.3)
                for s in sides: plate(s, SHELL, .25, 7, 3.75, 12, 0)

        joints, frame = ('elbow', 'ankle', 'pivot', 'hip'), ('nape', 'crest', 'sternum', 'spine', 'vent', 'thruster', 'buckle', 'optic', 'lame', 'rib', 'knee')
        for (o, name), (u, v, w, h, d) in boxes.items():
            if o != outer: continue
            f = faces(u, v, w, h, d)
            for n, s in f.items(): plate(s, METAL if name in ('piston', 'rod') else GRAPHITE if name in joints + frame else SHELL, cut=2 if n in ('front', 'back', 'right', 'left') and min(s[2:]) > 1 else 0)
            fr, sides = f['front'], [f['right'], f['left']]
            if name in joints: # a round bearing with its axle
                for s in sides:
                    c = s[2] / 2
                    ring = [(c + (c - .4) * math.cos(a * math.pi / 8), c + (c - .4) * math.sin(a * math.pi / 8)) for a in range(17)]
                    seam(s, *ring)
                    plate(s, METAL, c - .25, c - .25, c + .25, c + .25, 0)
            elif name in ('piston', 'rod'): # the rod runs into a darker cylinder
                for s in (fr, f['back'], *sides): plate(s, GRAPHITE, 0, 0, 1, h * .55, 0); seam(s, (0, h * .58), (1, h * .58))
            elif name == 'crest': seam(f['top'], (1, 0), (1, 5.5))
            elif name == 'brow': seam(f['top'], (3.5, 0), (3.5, 2))
            elif name == 'fairing':
                for s in sides: seam(s, (0, 1.3), (7, 1.3))
                for s, x in ((f['left'], 4.4), (f['right'], .9)): triad(s, x, .6, .75, 0)
            elif name == 'cheek':
                for s in sides: seam(s, (1, 0), (2, 3)); seam(s, (2.6, 0), (3.6, 3))
            elif name == 'jaw': seam(fr, (.8, .7), (3.2, .7)); seam(fr, (1.2, 1.4), (2.8, 1.4))
            elif name == 'optic': plate(fr, OUT, .35, .35, 1.65, 1.65); line(fr, [(.75, .75), (1, .75), (1, 1), (.75, 1)], eyes, .5, CYAN)
            elif name == 'nape': [seam(f['back'], (1, y), (5, y)) for y in (1, 2)]
            elif name == 'chest': seam(fr, (.2, 2.7), (3.8, 1.9)); line(fr, [(.6, 3.3), (3, 3.3)])
            elif name == 'sternum': line(fr, [(.9, .7), (.9, 2.7)], core, .5)
            elif name == 'abs': [seam(fr, (0, y), (2, y)) for y in (1.25, 2.5, 3.75)]
            elif name == 'pack':
                b = f['back']
                seam(b, (0, 3.6), (6, 3.6)); seam(b, (2, 0), (2, 5)); seam(b, (4, 0), (4, 5)); line(b, [(2.6, 4.3), (3.4, 4.3)])
            elif name == 'vent': line(f['back'], [(.5, .7), (.5, 3.3)])
            elif name == 'spine':
                b = f['back']
                for y in (1.25, 2.5, 3.75): seam(b, (0, y), (2, y))
                triad(b, .9, .6, 0, 1.25)
            elif name == 'pauldron':
                seam(f['top'], (3.4, 0), (3.4, 6))
                for n in ('front', 'back'): seam(f[n], (.4, 1.2), (4.6, 1.2))
                line(f['left'], [(.8, 1.4), (5.2, 1.4)])
            elif name == 'lame': [seam(s, (0, 1.6), (5, 1.6)) for s in sides]
            elif name == 'gauntlet':
                for s in sides: seam(s, (0, 3.9), (4, 3.9)); line(s, [(2, .8), (2, 2.9)])
            elif name == 'vambrace': seam(fr, (.3, 2.9), (2.7, 2.9)); seam(fr, (1.5, 0), (1.5, 2.9))
            elif name == 'shin': seam(fr, (.2, 3.6), (2.8, 3.6)); line(fr, [(1.5, 1), (1.5, 2.8)])
            elif name == 'calf': [seam(f['back'], (.4, y), (2.6, y)) for y in (1, 2)]
            elif name == 'toe': seam(f['top'], (0, 1), (4, 1))
            elif name == 'thruster': line(f['back'], [(.6, 1.1), (1.3, 1.1)], core, .5); line(f['bottom'], [(.5, .5), (1.5, .5)], core, 1)
            elif name == 'thigh': seam(fr, (0, 2.6), (3, 1.8))
            elif name == 'knee': seam(fr, (.4, 1.2), (2.6, 1.2))
            elif name == 'buckle': line(fr, [(1.1, .9), (1.8, .9)])
        n = '1' if outer else '2'
        write('models/armor/vibe_layer_' + n, W, H, metal)
        write('models/armor/vibe_glow_' + n, W, H, glow)
        write('models/armor/vibe_plasma_' + n, W, H, core)
        if outer: # the field that runs over the suit when Vibe Mode starts
            write('models/armor/vibe_field', 128, 128, [[(255, 255, 255, 255) if (x + y) % 16 == 0 or (x - y) % 16 == 0 else (0, 0, 0, 255) for x in range(128)] for y in range(128)])
        write('models/armor/vibe_glow_eyes' + ('' if outer else '_2'), W, H, eyes)


if __name__ == '__main__':
    for old in ('textures/item', 'models/item'): shutil.rmtree(os.path.join(ASSETS, old), ignore_errors=True)
    items(); blocks(); shield(); armor()
    model('vibe_block', {'parent': 'vibecraft:block/vibe_block'})
