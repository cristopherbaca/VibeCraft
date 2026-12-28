#!/usr/bin/env python3
"""Draws every VibeCraft texture and writes the item models. Plain Python, no packages: python3 tools/textures.py

Each item is a dark metal shape (static) under an energy layer (animated, glows in the dark). Shapes are given in a
32 x 32 grid, so the whole collection shares one light direction, one outline and one palette.
"""
import json, math, os, random, re, shutil, struct, zlib

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main')
ASSETS = os.path.join(ROOT, 'resources', 'assets', 'vibecraft')
FRAMES = 8
OUT, DARK, STEEL, LIGHT, NAVY = (5, 7, 13), (20, 25, 38), (36, 44, 64), (66, 80, 112), (16, 28, 62)
BLUE, CYAN, VIOLET, RED, GREEN = (47, 150, 255), (110, 232, 255), (143, 107, 255), (255, 45, 70), (62, 232, 160)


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

    def poly(self, pts, color=STEEL, to=None):
        """Filled shape; with 'to' it shades from top left to bottom right."""
        for x, y in self.cells():
            if inside(pts, x + .5, y + .5): self.metal[y][x] = mix(color, to, (x + y) / (2 * self.n)) if to else color
        return self

    def bar(self, pts, width, color=STEEL, taper=None):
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

    def disc(self, cx, cy, r, color=STEEL):
        for x, y in self.cells():
            if math.hypot(x + .5 - cx, y + .5 - cy) <= r: self.metal[y][x] = color
        return self

    def line(self, pts, color=BLUE, width=1.1, strength=1, start=0):
        """Energy that runs along a path. Only drawn where there is metal, unless strength is above 1."""
        done = 0
        for a, b in zip(pts, pts[1:]):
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
            c = mix(c, (150, 175, 220), .24 * lit) if lit > dim else mix(c, (0, 0, 0), .22 * dim) if dim > lit else c
            out[y][x] = mix(c, (255, 255, 255) if (x * 7 + y * 13) % 5 == 0 else (0, 0, 0), .03) + (255,)
        for x, y in self.cells():
            if m[y][x] is None and (x, y) not in self.glow and any(full(x + a, y + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))): out[y][x] = OUT + (255,)
        return out

    def energy(self, frame):
        px = blank(self.n, self.n)
        for (x, y), (c, phase, s) in self.glow.items():
            v = .5 + .5 * math.sin(2 * math.pi * (frame / FRAMES - phase))
            px[y][x] = mix(mix(c, (0, 0, 20), .35), mix(c, (255, 255, 255), .45), v) + (int(255 * s),)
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


def grip(a, x=5, y=27, tx=21, ty=11, w=2.6):
    """The common handle: wrapped metal with a red pommel."""
    a.bar([(x, y), (tx, ty)], w, DARK)
    for i in range(1, 6): a.disc(x + (tx - x) * i / 12, y + (ty - y) * i / 12, 1, STEEL if i % 2 else NAVY)
    a.disc(x - .3, y + .3, 1.9, STEEL).orb(x - .3, y + .3, 1.1)
    return a


def big(scale):
    """Held larger than ordinary tools."""
    s = [scale] * 3
    return {'display': {'thirdperson_righthand': {'rotation': [0, -90, 55], 'translation': [0, 4 + 3 * (scale - .85), .5], 'scale': s}, 'thirdperson_lefthand': {'rotation': [0, 90, -55], 'translation': [0, 4 + 3 * (scale - .85), .5], 'scale': s},
                        'firstperson_righthand': {'rotation': [0, -90, 25], 'translation': [1.13, 3.2, 1.13], 'scale': [.68 * scale] * 3}, 'firstperson_lefthand': {'rotation': [0, 90, -25], 'translation': [1.13, 3.2, 1.13], 'scale': [.68 * scale] * 3}}}


def items():
    # Weapons
    a = Art()
    a.poly([(8.5, 19), (24, 3), (30.5, 1.5), (29, 8), (13, 23.5)], LIGHT, DARK).poly([(12, 19.8), (27, 4.5), (28.5, 3.5), (27.8, 5.2), (12.6, 20.6)], NAVY)
    a.bar([(9.5, 22.5), (4.5, 27.5)], 2.6, DARK).bar([(5, 16.5), (8, 19), (13, 24), (15.5, 27)], 3, STEEL).disc(10.5, 21.5, 2.6, STEEL).disc(3.7, 28.3, 1.9, STEEL)
    a.line([(12.4, 19.8), (28.3, 3.9)], CYAN, 1.5).line([(5.5, 17), (8.5, 19.5)], VIOLET).line([(12.5, 23.5), (15, 26.5)], VIOLET).line([(15, 21.6), (28.4, 8)], RED, 1).orb(10.5, 21.5, 1.6).orb(3.7, 28.3, 1)
    item('vibe_sword', a, 'item/handheld', **big(1.15))

    for i, pull in enumerate((0, .35, .7, 1)):
        a = Art()
        a.bar([(5, 28.5), (4, 20), (7, 12), (12, 7), (20, 4), (28.5, 5)], 3.4, STEEL).bar([(6, 15), (10, 9.5), (15, 6)], 5, DARK)
        a.poly([(3, 26), (7.5, 25), (6.5, 30.5), (3.5, 30)], LIGHT).poly([(26, 3), (25, 7.5), (30.5, 6.5), (30, 3.5)], LIGHT)
        a.line([(5, 27), (4.2, 20), (7, 12.2), (12.2, 7), (20, 4.2), (27, 5)], BLUE, 1.2).orb(10, 10, 1.9)
        k = 17 + pull * 7
        a.line([(5.5, 29), (k, k), (29, 5.5)], CYAN, 1, 2)
        if pull: a.line([(k, k), (4 + pull * 3, 4 + pull * 3)], RED if pull == 1 else VIOLET, 1.6, 2)
        item('vibe_bow' + (f'_pulling_{i - 1}' if i else ''), a, 'item/bow' if i == 0 else 'vibecraft:item/vibe_bow',
             **({'overrides': [{'predicate': {'pulling': 1}, 'model': 'vibecraft:item/vibe_bow_pulling_0'}, {'predicate': {'pulling': 1, 'pull': .55}, 'model': 'vibecraft:item/vibe_bow_pulling_1'}, {'predicate': {'pulling': 1, 'pull': .95}, 'model': 'vibecraft:item/vibe_bow_pulling_2'}]} if i == 0 else {'overrides': []}))

    a = Art()
    a.bar([(8, 8), (27, 27)], 5, DARK).poly([(22, 21), (28, 22), (30.5, 30.5), (22, 28)], STEEL, DARK).bar([(3, 21), (5, 13), (13, 5), (21, 3)], 3.4, STEEL).poly([(5, 4), (12, 7), (13, 13), (7, 12), (4, 5)], LIGHT, STEEL)
    a.line([(3, 20), (5.2, 13), (13, 5.2), (20, 3)], BLUE).line([(3, 22), (17, 17), (22, 3)], CYAN, 1, 2).line([(8, 8), (22, 22)], RED, 1.3).orb(19, 19, 1.8).line([(25, 24), (28, 28)], VIOLET)
    item('vibe_crossbow', a, 'item/crossbow', overrides=[])

    # Tools
    a = grip(Art()); a.bar([(8, 6), (15, 4.5), (22, 8), (27, 16), (26, 24)], 4.4, STEEL).disc(21.5, 10.5, 3.1, LIGHT)
    a.poly([(5.5, 7), (10, 3.5), (12, 8)], LIGHT).poly([(25, 27.5), (28.5, 21), (23.5, 20)], LIGHT)
    a.line([(7, 6.5), (15, 4.8), (22, 8.2), (26.8, 16), (26, 25)], BLUE, 1.3).line([(9, 23), (18, 14)], VIOLET, 1).orb(21.5, 10.5, 1.8)
    item('vibe_pickaxe', a, 'item/handheld')

    a = grip(Art(), tx=22, ty=10); a.poly([(13, 8), (17, 2), (22, 4), (29, 4.5), (29.5, 13), (27, 19), (22, 17), (22, 12), (17, 11)], LIGHT, DARK).disc(21, 11, 2.8, STEEL)
    a.line([(14, 7.5), (17.3, 3)], CYAN, 1.2).line([(27.2, 18), (29, 12.5)], CYAN, 1.2).line([(18, 6), (26, 6.5), (26, 14)], BLUE).line([(9, 23), (18, 14)], VIOLET, 1).orb(21, 11, 1.6)
    item('vibe_axe', a, 'item/handheld', **big(1))

    a = grip(Art(), tx=19, ty=13); a.poly([(15, 11), (20, 4), (27, 2.5), (29.5, 5), (28, 12), (21, 17)], LIGHT, DARK).poly([(19.5, 10.5), (22, 7), (25.5, 6.5), (25, 10), (21.5, 12.5)], NAVY)
    a.line([(20, 4.6), (27, 3), (29, 5), (27.5, 12)], CYAN).line([(20, 12), (25, 7)], BLUE, 1.3).line([(8, 24), (16, 16)], VIOLET, 1).orb(18.6, 13.4, 1.6)
    item('vibe_shovel', a, 'item/handheld')

    a = grip(Art(), tx=23, ty=9); a.bar([(10, 8), (16, 4.5), (24, 6), (27.5, 10)], 4, STEEL, 3).poly([(8, 11.5), (10, 5.5), (15, 3), (15, 7)], LIGHT)
    a.line([(9, 9.5), (11, 6.5), (16, 4.3), (24, 6)], GREEN, 1.2).line([(9, 23), (19, 13)], VIOLET, 1).orb(24, 8, 1.8)
    item('vibe_hoe', a, 'item/handheld')

    a = Art(); a.bar([(4, 13), (13, 16), (28, 5)], 3.6, STEEL, 1.6).bar([(19, 28), (16, 19), (27, 4)], 3.6, LIGHT, 1.6)
    a.bar([(4, 13), (3.5, 20), (9, 21), (13, 16)], 2.4, DARK).bar([(19, 28), (12, 28.5), (11, 23), (16, 19)], 2.4, DARK).disc(15.5, 16.5, 2.4, STEEL)
    a.line([(16, 15), (27.5, 5)], CYAN, 1.2).line([(4, 14), (3.8, 19.5), (9, 20.7)], VIOLET).line([(18.5, 27.8), (12.3, 28), (11.3, 23)], VIOLET).orb(15.5, 16.5, 1.4)
    item('vibe_shears', a)

    # Devices
    a = Art(); a.bar([(4, 28), (21, 11)], 2.8, DARK)
    for t in (.15, .45, .75): a.disc(4 + 17 * t, 28 - 17 * t, 2.1, STEEL)
    a.bar([(18, 14), (16, 7), (21, 2.5)], 2.6, STEEL, 1.4).bar([(18, 14), (25, 16), (29.5, 11)], 2.6, STEEL, 1.4).bar([(20, 12), (22, 10)], 3, LIGHT)
    a.line([(5, 27), (19, 13)], BLUE, 1).line([(17, 12), (16.2, 7.2), (20, 3.5)], VIOLET).line([(20, 15), (25, 15.8), (28.5, 12)], VIOLET).orb(23.5, 8.5, 3.6, CYAN).orb(23.5, 8.5, 1.4, RED)
    item('vibe_staff', a, 'item/handheld', **big(1.25))

    a = Art(); a.poly([(9, 30), (7, 20), (9, 12), (23, 12), (25, 20), (23, 30)], STEEL, DARK)
    for i, top in enumerate((7, 4, 4.5, 7.5)): a.poly([(9 + i * 3.6, 14), (9 + i * 3.6, top), (12.1 + i * 3.6, top), (12.1 + i * 3.6, 14)], LIGHT, STEEL)
    a.poly([(8, 21), (3, 16), (4, 12.5), (6, 12.5), (10, 17)], LIGHT, STEEL).poly([(7, 24), (25, 24), (24.4, 27), (7.6, 27)], NAVY)
    for i, top in enumerate((8, 5, 5.5, 8.5)): a.line([(10.5 + i * 3.6, top), (10.5 + i * 3.6, 13)], BLUE, 1, start=i * .2)
    a.line([(8, 25.5), (24, 25.5)], VIOLET, 1.2).line([(4.7, 14), (8.5, 18.5)], BLUE).orb(16, 18.5, 3, RED)
    item('vibe_gauntlet', a)

    a = Art(); a.bar([(5, 27), (22, 10)], 3.2, STEEL).bar([(7, 25), (12, 20)], 4.2, DARK).poly([(20, 6), (26, 6), (26, 12), (20, 12)], LIGHT).poly([(21, 2), (30, 2), (30, 11), (28, 11), (28, 4), (21, 4)], STEEL)
    a.line([(13, 19), (20, 12)], CYAN, 1.2).line([(21.5, 3), (29, 3), (29, 10.5)], BLUE).orb(23, 9, 2.1, VIOLET).orb(5, 27, 1.2)
    item('vibe_wand', a, 'item/handheld')

    a = Art(); a.poly([(9, 7), (12, 4), (20, 4), (23, 7), (26, 12), (26, 27), (23, 30), (9, 30), (6, 27), (6, 12)], STEEL, DARK).poly([(8, 8), (24, 8), (24.5, 15), (16, 18), (7.5, 15)], LIGHT, STEEL).poly([(9, 20), (23, 20), (23, 28), (9, 28)], NAVY)
    a.poly([(3, 15), (6, 14), (6, 26), (3, 25)], DARK).poly([(29, 15), (26, 14), (26, 26), (29, 25)], DARK)
    a.line([(8, 14.6), (16, 17.5), (24, 14.6)], BLUE, 1.2).line([(10, 21), (22, 21), (22, 27), (10, 27), (10, 21)], VIOLET, 1).line([(4.5, 16), (4.5, 24)], BLUE).line([(27.5, 16), (27.5, 24)], BLUE).orb(16, 24, 2, CYAN).orb(16, 13.5, 1.6)
    item('vibe_backpack', a)

    frames = []
    for i in range(16):
        a = Art(); a.disc(16, 16, 12.5, STEEL).disc(16, 16, 10, DARK).disc(16, 16, 8.6, NAVY)
        for k in range(8): a.line([(16 + 11.2 * math.sin(k * math.pi / 4), 16 - 11.2 * math.cos(k * math.pi / 4))] * 2, VIOLET if k % 2 else BLUE, 2)
        t = i * math.pi / 8 + math.pi  # vanilla's frame 0 points down
        dx, dy = math.sin(t), -math.cos(t)
        a.line([(16, 16), (16 + dx * 7.6, 16 + dy * 7.6)], RED, 2).line([(16, 16), (16 - dx * 6, 16 - dy * 6)], CYAN, 1.4).orb(16, 16, 1.4, CYAN)
        name = 'vibe_compass' + ('' if i == 0 else f'_{i:02d}')
        frames.append(name)
        if i: item(name, a)
        else: first = a
    item('vibe_compass', first, overrides=[{'predicate': {'angle': max(0, (i - .5) / 16)}, 'model': 'vibecraft:item/' + frames[i % 16]} for i in range(17)])

    a = Art(); a.poly([(5, 3), (27, 3), (29, 5), (29, 27), (27, 29), (5, 29), (3, 27), (3, 5)], STEEL, DARK).poly([(6, 6), (26, 6), (26, 24), (6, 24)], (8, 16, 40))
    a.line([(9, 21), (9, 13), (16, 8), (23, 13), (23, 21), (9, 21)], CYAN, 1).line([(14, 21), (14, 16), (18, 16), (18, 21)], BLUE, 1).line([(7, 23), (25, 23)], VIOLET, 1).orb(16, 26.6, 1.2)
    item('blueprint_tablet', a)

    # Armor icons
    a = Art(); a.poly([(6, 12), (10, 5), (16, 3), (22, 5), (26, 12), (26, 23), (22, 28), (18, 26), (14, 26), (10, 28), (6, 23)], STEEL, DARK).poly([(14.5, 2), (17.5, 2), (17.5, 12), (14.5, 12)], LIGHT).poly([(8, 14), (24, 14), (23, 19), (17, 20), (15, 20), (9, 19)], NAVY)
    a.poly([(3.5, 11), (6, 9), (6, 19), (3.5, 17)], LIGHT).poly([(28.5, 11), (26, 9), (26, 19), (28.5, 17)], LIGHT)
    a.line([(9, 16.2), (15.5, 17.8), (16.5, 17.8), (23, 16.2)], CYAN, 2.4).line([(11, 22), (12, 26)], BLUE).line([(21, 22), (20, 26)], BLUE).line([(16, 4), (16, 11)], VIOLET, 1).orb(16, 23.4, 1, RED)
    item('vibe_helmet', a)
    a = Art(); a.poly([(4, 5), (11, 3), (13, 6), (19, 6), (21, 3), (28, 5), (30, 12), (25, 14), (24, 28), (16, 30), (8, 28), (7, 14), (2, 12)], STEEL, DARK).poly([(9, 9), (15, 10), (15, 17), (9, 15)], LIGHT, STEEL).poly([(23, 9), (17, 10), (17, 17), (23, 15)], LIGHT, STEEL)
    a.poly([(12.5, 11), (19.5, 11), (19.5, 18), (12.5, 18)], DARK).line([(16, 19), (16, 28)], RED, 1.2).line([(13, 18), (9, 25)], BLUE).line([(19, 18), (23, 25)], BLUE).line([(4, 10.5), (9, 6.5)], BLUE).line([(28, 10.5), (23, 6.5)], BLUE).line([(10, 27), (22, 27)], VIOLET, 1)
    for x in range(14, 18):
        for y in range(12, 17): a.glow[x, y] = (CYAN if x in (14, 17) or y in (12, 16) else RED, 0, 1)
    item('vibe_chestplate', a)
    a = Art(); a.poly([(7, 3), (25, 3), (27, 14), (26, 29), (19, 29), (17.5, 13), (14.5, 13), (13, 29), (6, 29), (5, 14)], STEEL, DARK).poly([(7, 15), (12.5, 15), (12, 20), (7, 20)], LIGHT).poly([(25, 15), (19.5, 15), (20, 20), (25, 20)], LIGHT).poly([(8, 4), (24, 4), (24, 7), (8, 7)], NAVY)
    a.line([(9, 5.5), (23, 5.5)], VIOLET, 1.2).line([(8, 9), (9.5, 14), (9.5, 28)], BLUE).line([(24, 9), (22.5, 14), (22.5, 28)], BLUE).orb(16, 5.5, 1.4)
    item('vibe_leggings', a)
    a = Art(); a.poly([(5, 6), (12, 6), (13, 20), (13, 27), (2, 27), (2, 22), (5, 19)], STEEL, DARK).poly([(20, 6), (27, 6), (27, 19), (30, 22), (30, 27), (19, 27), (19, 20)], STEEL, DARK).poly([(4.5, 10), (12.5, 10), (12.6, 13), (4.5, 13)], LIGHT).poly([(19.5, 10), (27.5, 10), (27.5, 13), (19.4, 13)], LIGHT)
    a.line([(2.5, 26.3), (12.5, 26.3)], CYAN, 1.4).line([(19.5, 26.3), (29.5, 26.3)], CYAN, 1.4).line([(8.5, 14), (8.5, 22), (4, 23)], BLUE).line([(23.5, 14), (23.5, 22), (28, 23)], BLUE).orb(8.5, 8.2, 1.1).orb(23.5, 8.2, 1.1)
    for x in (5, 9, 22, 26): a.line([(x + .5, 28.5), (x + .5, 30.5)], CYAN, 1, .7 + 1)
    item('vibe_boots', a)

    # Materials
    a = Art(); a.poly([(13, 3), (19, 8), (22, 20), (16, 29), (10, 22), (9, 11)], NAVY, DARK).poly([(13, 3), (16, 14), (16, 29), (10, 22), (9, 11)], (28, 60, 130)).poly([(23, 16), (27, 20), (25, 28), (21, 26)], NAVY)
    a.line([(13, 4), (16, 14), (16, 27)], CYAN, 1.1).line([(16, 14), (20, 11)], BLUE).line([(23.5, 17), (24, 26)], BLUE)
    item('vibe_shard', a)
    a = Art(); a.poly([(16, 2), (24, 11), (20, 28), (12, 28), (8, 11)], (30, 50, 130), (40, 20, 90)).poly([(16, 2), (24, 11), (16, 14), (8, 11)], (60, 90, 190)).poly([(25, 17), (29, 21), (26, 30), (22, 29)], (50, 34, 110)).poly([(6, 18), (10, 29), (5, 30), (3, 23)], (50, 34, 110))
    a.line([(16, 3), (16, 14), (16, 27)], CYAN, 1.2).line([(8.6, 11), (16, 14), (23.6, 11)], VIOLET, 1.1).line([(25, 19), (25, 28)], VIOLET).line([(6, 20), (7, 28)], VIOLET)
    item('vibe_crystal', a)
    for name, c, stripe in (('vibe_ingot', STEEL, BLUE), ('vibe_alloy', (58, 40, 84), RED)):
        a = Art(); a.poly([(8, 12), (25, 7), (30, 15), (28, 22), (9, 27), (2, 19)], c, DARK).poly([(8, 12), (25, 7), (28.5, 13), (11, 18)], mix(c, (170, 190, 230), .28))
        a.line([(11, 14.5), (25, 10.3)], stripe, 1.3).line([(11, 18.5), (10, 26)], BLUE, 1).line([(14, 22), (27, 18.3)], VIOLET if stripe == RED else CYAN, 1.2)
        if stripe == RED: a.line([(15, 25), (26, 22)], RED, 1)
        item(name, a)
    a = Art(); a.poly([(11, 4), (21, 4), (21, 7), (11, 7)], LIGHT).poly([(8, 7), (24, 7), (24, 28), (22, 30), (10, 30), (8, 28)], STEEL, DARK).poly([(11, 11), (21, 11), (21, 26), (11, 26)], (8, 16, 40))
    for i in range(4): a.line([(12, 24.5 - i * 3.6), (20, 24.5 - i * 3.6)], [CYAN, CYAN, BLUE, RED][i], 2.2, start=i * .18)
    item('vibe_energy_cell', a)
    a = Art(); a.disc(16, 17, 11, NAVY).disc(16, 17, 9.5, (24, 18, 60))
    for k in range(3): a.line([(16 + r * math.cos(k * 2.094 + r * .32), 17 + r * math.sin(k * 2.094 + r * .32)) for r in range(2, 10)], (CYAN, VIOLET, BLUE)[k], 1.6, start=k / 3)
    a.orb(16, 17, 2.2, CYAN)
    for x, y in ((5, 5), (27, 7), (25, 28), (6, 27)): a.line([(x, y)] * 2, VIOLET, 1.8, 2)
    item('vibe_essence', a)
    a = Art(); a.poly([(16, 3), (27, 9), (27, 23), (16, 29), (5, 23), (5, 9)], STEEL, DARK).poly([(16, 3), (27, 9), (16, 15), (5, 9)], LIGHT)
    a.line([(5.5, 9.3), (16, 15), (26.5, 9.3)], BLUE, 1.1).line([(16, 15), (16, 28)], BLUE, 1.1).orb(10.5, 18.5, 2.4, CYAN).orb(21.5, 18.5, 2.4, CYAN).orb(16, 9, 2, VIOLET)
    item('vibe_core', a)
    a = Art(); a.poly([(16, 1.5), (28.5, 8.7), (28.5, 23.3), (16, 30.5), (3.5, 23.3), (3.5, 8.7)], STEEL, DARK).disc(16, 16, 8.4, DARK).disc(16, 16, 6.6, (40, 6, 18))
    a.orb(16, 16, 4.8, RED)
    for k in range(6): t = k * math.pi / 3 + math.pi / 6; a.line([(16 + 8 * math.cos(t), 16 + 8 * math.sin(t)), (16 + 13 * math.cos(t), 16 + 13 * math.sin(t))], CYAN if k % 2 else VIOLET, 1.4)
    item('vibe_energy_core', a)


def plate(n, seed, base=STEEL, seams=()):
    """A square metal panel with a bevel and seams."""
    r = random.Random(seed)
    px = blank(n, n)
    for y in range(n):
        for x in range(n):
            c = mix(base, DARK, .25 + .5 * (x + y) / (2 * n))
            if x == 0 or y == 0: c = LIGHT
            elif x == n - 1 or y == n - 1: c = OUT
            for s in seams:
                if x == s or y == s: c = mix(OUT, DARK, .4)
                elif x == s + 1 or y == s + 1: c = mix(c, LIGHT, .35)
            px[y][x] = mix(c, (255, 255, 255) if r.random() > .5 else (0, 0, 0), .025)
    return px


def block_face(name, seed, lines, orbs=(), seams=(), base=STEEL):
    a = Art()
    a.metal = plate(32, seed, base, seams)
    for l in lines: a.line(*l)
    for o in orbs: a.orb(*o)
    frames = []
    for f in range(FRAMES):
        e = a.energy(f)
        frames.append([[(e[y][x][:3] if e[y][x] else a.metal[y][x]) + (255,) for x in range(32)] for y in range(32)])
    animate('block/' + name, frames)


def blocks():
    square = [(5, 5), (27, 5), (27, 27), (5, 27), (5, 5)]
    block_face('vibe_block', 1, [(square, BLUE, 1.4)] + [([(16 + 4 * a, 16 + 4 * b), (16 + 11 * a, 16 + 11 * b)], VIOLET, 1.4) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))], [(16, 16, 3.6, CYAN)], (9, 22))
    block_face('vibe_forge_top', 2, [([(3, 3), (29, 3), (29, 29), (3, 29), (3, 3)], BLUE, 1.3), ([(16, 5), (27, 16), (16, 27), (5, 16), (16, 5)], VIOLET, 1.3)], [(16, 16, 5.5, RED)], (10, 21))
    block_face('vibe_forge_side', 3, [([(2, 6), (30, 6)], CYAN, 1.3), ([(2, 26), (12, 26), (15, 22), (18, 22), (21, 26), (30, 26)], BLUE, 1.3)], (), (12, 19), DARK)
    block_face('vibe_forge_column', 4, [([(8, 0), (8, 32)], RED, 2), ([(16, 0), (16, 32)], CYAN, 2), ([(24, 0), (24, 32)], RED, 2)], (), (4, 27), NAVY)
    faces = lambda tex, uv, only=('north', 'south', 'east', 'west'): {d: {'uv': uv, 'texture': tex} for d in only}
    box = lambda a, b, side, uv, top: {'from': a, 'to': b, 'faces': {**faces(side, uv), **{d: {'uv': [a[0], a[2], b[0], b[2]], 'texture': top} for d in ('up', 'down')}}}
    model('vibe_forge', {'parent': 'block/block', 'textures': {'top': 'vibecraft:block/vibe_forge_top', 'side': 'vibecraft:block/vibe_forge_side', 'column': 'vibecraft:block/vibe_forge_column', 'particle': 'vibecraft:block/vibe_forge_side'}, 'elements': [
        box([1, 0, 1], [15, 4, 15], '#side', [1, 9, 15, 13], '#side'), {**box([4, 4, 4], [12, 10, 12], '#column', [4, 2, 12, 8], '#side'), 'neoforge_data': LIT}, box([0, 10, 0], [16, 14, 16], '#side', [0, 1, 16, 5], '#top'),
        *[box([x, 4, z], [x + 2, 10, z + 2], '#side', [2, 4, 4, 10], '#side') for x in (1, 13) for z in (1, 13)]]}, 'block')
    model('vibe_forge', {'parent': 'vibecraft:block/vibe_forge'})
    with open(os.path.join(ASSETS, 'blockstates', 'vibe_forge.json'), 'w') as f: json.dump({'variants': {'': {'model': 'vibecraft:block/vibe_forge'}}}, f)


def shield():
    """Same place as vanilla's shield, so vanilla's hand positions fit."""
    a = Art(64)
    a.poly([(4, 0), (24, 0), (28, 6), (28, 32), (20, 44), (8, 44), (0, 32), (0, 6)], STEEL, DARK).poly([(8, 5), (20, 5), (23, 9), (23, 30), (17, 39), (11, 39), (5, 30), (5, 9)], NAVY, DARK).poly([(9, 14), (19, 14), (22, 21), (19, 29), (9, 29), (6, 21)], STEEL, LIGHT)
    a.poly([(36, 0), (56, 0), (60, 6), (60, 32), (52, 44), (40, 44), (32, 32), (32, 6)], DARK).poly([(0, 48), (32, 48), (32, 64), (0, 64)], STEEL)
    a.line([(5, 3), (23, 3), (26, 8), (26, 31), (19, 42), (9, 42), (2, 31), (2, 8), (5, 3)], BLUE, 1.5).line([(14, 6), (14, 13)], RED, 1.6).line([(14, 30), (14, 38)], RED, 1.6).line([(6, 21), (2, 21)], VIOLET, 1.5).line([(22, 21), (26, 21)], VIOLET, 1.5)
    a.orb(4, 52, 5.6, CYAN).orb(4, 52, 2, RED)
    metal, frames = a.finish(), []
    for f in range(FRAMES):
        e = a.energy(f)
        frames.append([[e[y][x] or metal[y][x] for x in range(64)] for y in range(64)])
    animate('item/vibe_shield', frames)
    uv = lambda x, y, w, h: [x / 4, y / 4, (x + w) / 4, (y + h) / 4]
    edge = {'uv': uv(16, 50, 8, 8), 'texture': '#0'}
    def box(a, b, front=None, back=None, **more):
        f = {d: edge for d in ('up', 'down', 'east', 'west')}
        f['south'] = {'uv': front, 'texture': '#0'} if front else edge
        f['north'] = {'uv': back, 'texture': '#0'} if back else edge
        return {'from': a, 'to': b, 'faces': f, **more}
    body = [box([-5, -11, 1], [5, 11, 2], uv(4, 0, 20, 44), uv(36, 0, 20, 44)), box([-7, -5, .6], [-5, 8, 1.6], uv(0, 6, 4, 26), uv(56, 6, 4, 26)), box([5, -5, .6], [7, 8, 1.6], uv(24, 6, 4, 26), uv(32, 6, 4, 26)),
            box([-2, -1, 2], [2, 3, 3], uv(0, 48, 8, 8), None, neoforge_data=LIT), box([-1, -3, -5], [1, 3, 1])]
    van = {'thirdperson_righthand': ([0, 90, 0], [10, 6, -4], 1), 'thirdperson_lefthand': ([0, 90, 0], [10, 6, 12], 1), 'firstperson_righthand': ([0, 180, 5], [-10, 2, -10], 1.25), 'firstperson_lefthand': ([0, 180, 5], [10, 0, -10], 1.25), 'gui': ([15, -25, -5], [2, 3, 0], .65), 'fixed': ([0, 180, 0], [-4.5, 4.5, -5], .55), 'ground': ([0, 0, 0], [2, 4, 2], .25)}
    up = {'thirdperson_righthand': ([45, 155, 0], [-3.49, 11, -2], 1), 'thirdperson_lefthand': ([45, 155, 0], [11.51, 7, 2.5], 1), 'firstperson_righthand': ([0, 180, -5], [-15, 5, -11], 1.25), 'firstperson_lefthand': ([0, 180, -5], [5, 5, -11], 1.25), 'gui': van['gui']}
    show = lambda d: {k: {'rotation': r, 'translation': t, 'scale': [s] * 3} for k, (r, t, s) in d.items()}
    base = {'gui_light': 'front', 'textures': {'0': 'vibecraft:item/vibe_shield', 'particle': 'vibecraft:item/vibe_shield'}, 'elements': body}
    model('vibe_shield', {**base, 'display': show(van), 'overrides': [{'predicate': {'blocking': 1}, 'model': 'vibecraft:item/vibe_shield_blocking'}]})
    model('vibe_shield_blocking', {**base, 'display': show(up)})


def armor():
    """Paints the boxes that VibeArmorModel.java declares: one place defines the shape, this only colors it."""
    source = open(os.path.join(ROOT, 'java', 'dev', 'vibecraft', 'ui', 'VibeArmorModel.java')).read()
    K = 4  # pixels per model unit
    boxes = [(m[0] == 'OUTER', m[1], *map(int, m[2].split(','))) for m in re.findall(r'(OUTER|INNER), "(\w+)", new int\[]\{([-\d, ]+)}', source)]
    vanilla = [('head', 0, 0, 8, 8, 8), ('body', 16, 16, 8, 12, 4), ('arm', 40, 16, 4, 12, 4), ('leg', 0, 16, 4, 12, 4)]
    for outer in (True, False):
        size = 64 * K
        metal, glow, core, eyes = blank(size, size), blank(size, size), blank(size, size), blank(size, size)
        r = random.Random(7 if outer else 8)

        def side(x, y, w, h, base, deep=False):
            """One face: beveled plate."""
            X, Y, W, H = x * K, y * K, w * K, h * K
            for j in range(H):
                for i in range(W):
                    c = mix(base, DARK, .15 + .6 * j / H)
                    if i == 0 or j == 0: c = mix(c, LIGHT, .8)
                    if i == W - 1 or j == H - 1: c = OUT
                    if deep and 0 < i < W - 1 and (j // 2) % 2 == 0 and 0 < j < H - 1: c = mix(c, OUT, .35)
                    metal[Y + j][X + i] = mix(c, (255, 255, 255) if r.random() > .5 else (0, 0, 0), .03) + (255,)

        def groove(x, y, w, h, path, on=glow, width=1, color=(255, 255, 255)):
            """A light line in the units of the model, with a soft edge and a dark bed below it."""
            for j in range(h * K):
                for i in range(w * K):
                    d = min(away(i + .5, j + .5, (a[0] * K, a[1] * K), (b[0] * K, b[1] * K))[0] for a, b in zip(path, path[1:]))
                    if d > width + 1: continue
                    v = 1 if d <= width * .6 else .55 if d <= width else .18
                    X, Y = x * K + i, y * K + j
                    if on[Y][X] is None or on[Y][X][0] < 255 * v: on[Y][X] = tuple(int(c * v) for c in color) + (255,)
                    if d <= width and metal[Y][X]: metal[Y][X] = mix(metal[Y][X][:3], NAVY, .75) + (255,)

        def cube(u, v, w, h, d, base, deep=False):
            """Faces as the game unfolds them: right, front, left, back below; top and bottom above."""
            f = {'right': (u, v + d, d, h), 'front': (u + d, v + d, w, h), 'left': (u + d + w, v + d, d, h), 'back': (u + 2 * d + w, v + d, w, h), 'top': (u + d, v, w, d), 'bottom': (u + d + w, v, w, d)}
            for s in f.values(): side(*s, base, deep)
            return f

        for part, u, v, w, h, d in vanilla:
            if outer or part in ('body', 'leg'):
                f = cube(u, v, w, h, d, STEEL if part != 'body' else NAVY, part == 'body')
                if part == 'head' and outer:
                    fr = f['front']
                    groove(*fr, [(.9, 4.1), (3.4, 4.8), (4.6, 4.8), (7.1, 4.1)], eyes, 3, CYAN)
                    groove(*fr, [(2, 6.2), (2.6, 7.6)]); groove(*fr, [(6, 6.2), (5.4, 7.6)])
                    for s in ('right', 'left'): groove(*f[s], [(1, 6.5), (3, 4.5), (6, 4.5), (7.2, 2)])
                    groove(*f['back'], [(4, 1), (4, 5), (2, 7)]); groove(*f['back'], [(4, 5), (6, 7)]); groove(*f['top'], [(1.5, 7), (1.5, 1)]); groove(*f['top'], [(6.5, 7), (6.5, 1)])
                elif part == 'body':
                    fr, bk = f['front'], f['back']
                    if outer:
                        groove(*fr, [(4, 5.5), (4, 11.5)], core, 1.4); groove(*fr, [(3, 5), (1, 8), (1, 11.5)]); groove(*fr, [(5, 5), (7, 8), (7, 11.5)]); groove(*fr, [(.6, .8), (3.2, 3)], core); groove(*fr, [(7.4, .8), (4.8, 3)], core)
                        groove(*bk, [(1, 1), (2, 4), (2, 11)]); groove(*bk, [(7, 1), (6, 4), (6, 11)])
                    else: groove(*fr, [(.5, 10.2), (7.5, 10.2)]); groove(*bk, [(.5, 10.2), (7.5, 10.2)])
                    for s in ('right', 'left'): groove(*f[s], [(2, 6), (2, 11.5)])
                elif part == 'arm':
                    groove(*f['front'], [(2, 4.5), (2, 9), (3.2, 11)]); groove(*f['right'], [(2, 5), (2, 11.3)]); groove(*f['back'], [(2, 5), (2, 9)]); groove(*f['bottom'], [(1, 2), (3, 2)], core)
                elif part == 'leg' and outer:
                    for s in ('front', 'right', 'left', 'back'): groove(*f[s], [(0, 11.5), (4, 11.5)], glow, 1.5); groove(*f[s], [(2, 7), (2, 11)])
                    groove(*f['bottom'], [(1, 1), (3, 1), (3, 3), (1, 3), (1, 1)])
                elif part == 'leg':
                    groove(*f['front'], [(1, .5), (1, 4), (2, 5.5), (2, 9)]); groove(*f['right'], [(2, .5), (2, 9)]); groove(*f['back'], [(2, 1), (2, 9)]); groove(*f['left'], [(2, 1), (2, 4)])
        if outer:  # feet and legs share a sheet in vanilla; only the lower half of the leg is a boot
            for y in range(16 * K, 26 * K):
                for x in range(16 * K):
                    if y >= 20 * K or x < 16 * K:
                        if y < 20 * K and x >= 8 * K: continue  # keep the sole
                        metal[y][x] = glow[y][x] = core[y][x] = None
        else:  # leggings end at the ankle
            for y in range(16 * K, 32 * K):
                for x in range(16 * K):
                    if y >= 30 * K or (y < 20 * K): metal[y][x] = glow[y][x] = None
        for o, name, u, v, x, y, z, w, h, d in boxes:
            if o != outer: continue
            f = cube(u, v, w, h, d, {'core': DARK, 'crest': LIGHT, 'shoulder': STEEL, 'plate': LIGHT, 'brow': LIGHT}.get(name, STEEL), name in ('spine', 'thruster'))
            fr, mid = f['front'], lambda s: [(s[2] / 2, .4), (s[2] / 2, s[3] - .4)]
            if name == 'core':
                for s in f.values(): groove(*s, [(0, 0), (s[2], 0), (s[2], s[3]), (0, s[3]), (0, 0)], glow, 1.2)
                groove(*fr, [(1.5, 1.5), (1.5, 1.5)], core, 3.6)
            elif name in ('shoulder',):
                for s in ('front', 'back', 'right', 'left'): groove(*f[s], [(.5, h - .7), (f[s][2] - .5, h - .7)])
                groove(*f['top'], [(1, 1), (w - 1, 1), (w - 1, d - 1), (1, d - 1), (1, 1)])
            elif name == 'pauldron': groove(*f['top'], mid(f['top']), core, 1.4)
            elif name == 'crest': groove(*f['top'], [(.5, .5), (.5, d - .5)], core, .9)
            elif name == 'spine': groove(*f['back'], mid(f['back']), core, 1.6); groove(*f['back'], [(.6, 1), (.6, h - 1)]); groove(*f['back'], [(w - .6, 1), (w - .6, h - 1)])
            elif name == 'thruster': groove(*f['bottom'], [(w / 2, d / 2)] * 2, glow, 2.6); groove(*f['back'], mid(f['back']), core)
            elif name in ('fin', 'cuff', 'hip'):
                for s in ('right', 'left'): groove(*f[s], mid(f[s]))
            elif name in ('knee', 'toe', 'belt'): groove(*fr, [(.5, fr[3] / 2), (w - .5, fr[3] / 2)], core if name == 'belt' else glow)
            elif name == 'plate': groove(*fr, [(.5, 4.3), (2.5, 4.3)])
        n = '1' if outer else '2'
        write('models/armor/vibe_layer_' + n, size, size, metal)
        write('models/armor/vibe_glow_' + n, size, size, glow)
        write('models/armor/vibe_plasma_' + n, size, size, core)
        if outer: write('models/armor/vibe_glow_eyes', size, size, eyes)


if __name__ == '__main__':
    for old in ('textures/item', 'models/item'): shutil.rmtree(os.path.join(ASSETS, old), ignore_errors=True)
    items(); blocks(); shield(); armor()
    model('vibe_block', {'parent': 'vibecraft:block/vibe_block'})
