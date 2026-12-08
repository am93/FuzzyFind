#!/usr/bin/env python3
"""Generates the 16x16 PNG icons of the FuzzyFind plug-in (stdlib only). Usage: tools/gen-icons.py [outdir]"""
import struct, sys, zlib, os, math

S = 16
SS = 4  # supersampling

def png(path, px):
    raw = b''.join(b'\x00' + bytes(v for p in row for v in p) for row in px)
    def chunk(t, d):
        c = struct.pack('>I', len(d)) + t + d
        return c + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    data = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', S, S, 8, 6, 0, 0, 0)) \
        + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b'')
    with open(path, 'wb') as f:
        f.write(data)

class Canvas:
    def __init__(self):
        self.px = [[(0, 0, 0, 0)] * S for _ in range(S)]
    def shape(self, inside, color):
        for y in range(S):
            for x in range(S):
                n = 0
                for sy in range(SS):
                    for sx in range(SS):
                        if inside(x + (sx + .5) / SS, y + (sy + .5) / SS):
                            n += 1
                if n:
                    a = n / (SS * SS) * (color[3] / 255.0 if len(color) > 3 else 1.0)
                    r, g, b, a0 = self.px[y][x]
                    ao = a + a0 / 255.0 * (1 - a)
                    if ao > 0:
                        mix = lambda c, c0: int(round((c * a + c0 * a0 / 255.0 * (1 - a)) / ao))
                        self.px[y][x] = (mix(color[0], r), mix(color[1], g), mix(color[2], b), int(round(ao * 255)))
    def rrect(self, x0, y0, x1, y1, r, color):
        def f(x, y):
            if x < x0 or x > x1 or y < y0 or y > y1:
                return False
            cx = min(max(x, x0 + r), x1 - r); cy = min(max(y, y0 + r), y1 - r)
            return (x - cx) ** 2 + (y - cy) ** 2 <= r * r
        self.shape(f, color)
    def circle(self, cx, cy, r, color, ring=None):
        d = lambda x, y: math.hypot(x - cx, y - cy)
        self.shape(lambda x, y: (d(x, y) <= r) and (ring is None or d(x, y) >= r - ring), color)
    def poly(self, pts, color):
        def f(x, y):
            c = False
            j = len(pts) - 1
            for i in range(len(pts)):
                xi, yi = pts[i]; xj, yj = pts[j]
                if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
                    c = not c
                j = i
            return c
        self.shape(f, color)
    def line(self, x0, y0, x1, y1, w, color):
        dx, dy = x1 - x0, y1 - y0; L = dx * dx + dy * dy
        def f(x, y):
            t = max(0, min(1, ((x - x0) * dx + (y - y0) * dy) / L)) if L else 0
            return math.hypot(x - (x0 + t * dx), y - (y0 + t * dy)) <= w / 2
        self.shape(f, color)

W = (255, 255, 255, 255)
def service():
    c = Canvas(); c.rrect(1, 1, 15, 15, 3, (47, 111, 190, 255)); c.poly([(5.5, 4), (12, 8), (5.5, 12)], W); return c
def document():
    c = Canvas(); c.poly([(3, 1), (10, 1), (13, 4), (13, 15), (3, 15)], (250, 250, 250, 255))
    c.poly([(10, 1), (13, 4), (10, 4)], (190, 190, 190, 255))
    for y in (6.5, 9, 11.5):
        c.line(5, y, 11, y, 1.2, (214, 128, 38, 255))
    c.line(3, 1, 3, 15, 1, (120, 120, 120, 255)); c.line(13, 4, 13, 15, 1, (120, 120, 120, 255))
    c.line(3, 15, 13, 15, 1, (120, 120, 120, 255)); c.line(3, 1, 10, 1, 1, (120, 120, 120, 255)); c.line(10, 1, 13, 4, 1, (120, 120, 120, 255)); return c
def schema():
    c = Canvas(); c.rrect(1, 1, 15, 15, 3, (60, 150, 90, 255))
    c.rrect(6, 3, 10, 6, 1, W); c.rrect(2.5, 10, 6.5, 13, 1, W); c.rrect(9.5, 10, 13.5, 13, 1, W)
    c.line(8, 6, 8, 8, 1, W); c.line(4.5, 8, 11.5, 8, 1, W); c.line(4.5, 8, 4.5, 10, 1, W); c.line(11.5, 8, 11.5, 10, 1, W); return c
def adapter():
    c = Canvas(); c.rrect(1, 1, 15, 15, 3, (130, 80, 170, 255))
    c.line(6, 3, 6, 7, 1.6, W); c.line(10, 3, 10, 7, 1.6, W); c.rrect(4.5, 6.5, 11.5, 10.5, 1, W); c.line(8, 10, 8, 13.5, 1.6, W); return c
def trigger():
    c = Canvas(); c.poly([(9.5, 0.5), (3, 9), (7.5, 9), (6, 15.5), (13, 6.5), (8.5, 6.5)], (232, 160, 24, 255)); return c
def schedule():
    c = Canvas(); c.circle(8, 8, 7, (255, 255, 255, 255)); c.circle(8, 8, 7, (70, 90, 120, 255), ring=1.4)
    c.line(8, 8, 8, 3.5, 1.3, (50, 60, 80, 255)); c.line(8, 8, 11.5, 10, 1.3, (50, 60, 80, 255)); return c
def folder():
    c = Canvas(); c.poly([(1, 3), (6, 3), (7.5, 5), (15, 5), (15, 13), (1, 13)], (225, 175, 50, 255))
    c.rrect(1, 6, 15, 13.5, 1, (245, 205, 90, 255)); return c
def webservice():
    c = Canvas(); c.rrect(1, 1, 15, 15, 3, (30, 140, 160, 255))
    c.circle(8, 8, 4.6, W, ring=1.2); c.line(3.4, 8, 12.6, 8, 1, W); c.line(8, 3.4, 8, 12.6, 1, W)
    c.shape(lambda x, y: ((x - 8) / 2.2) ** 2 + ((y - 8) / 4.6) ** 2 <= 1 and ((x - 8) / 2.2) ** 2 + ((y - 8) / 4.6) ** 2 >= 0.55, W); return c
def rest():
    c = Canvas(); c.rrect(1, 1, 15, 15, 3, (200, 90, 60, 255))
    c.line(4, 5.5, 11, 5.5, 1.3, W); c.poly([(11, 3.2), (13.5, 5.5), (11, 7.8)], W)
    c.line(5, 10.5, 12, 10.5, 1.3, W); c.poly([(5, 8.2), (2.5, 10.5), (5, 12.8)], W); return c
def unknown():
    c = Canvas(); c.rrect(1, 1, 15, 15, 3, (130, 130, 130, 255))
    c.circle(8, 6, 2.6, W, ring=1.4); c.line(8, 8.5, 8, 10, 1.4, W); c.circle(8, 12.3, 0.9, W); return c
def package():
    c = Canvas(); c.poly([(8, 1), (14.5, 4.5), (8, 8), (1.5, 4.5)], (200, 150, 90, 255))
    c.poly([(1.5, 4.5), (8, 8), (8, 15), (1.5, 11.5)], (160, 112, 62, 255))
    c.poly([(14.5, 4.5), (8, 8), (8, 15), (14.5, 11.5)], (130, 90, 48, 255)); return c
def server(led):
    c = Canvas()
    for y0 in (1.5, 6, 10.5):
        c.rrect(1.5, y0, 14.5, y0 + 3.5, 1, (95, 105, 120, 255)); c.circle(4, y0 + 1.75, 0.8, (210, 215, 225, 255))
    c.circle(12, 12.25, 1.2, led); return c
def serverlead(col):
    return lambda: server(col)

ICONS = {
    'service': service, 'webservice': webservice, 'rest': rest, 'document': document, 'schema': schema, 'adapter': adapter, 'trigger': trigger,
    'schedule': schedule, 'folder': folder, 'unknown': unknown, 'package': package,
    'server-ok': lambda: server((60, 200, 90, 255)), 'server-off': lambda: server((150, 150, 150, 255)),
    'server-error': lambda: server((225, 60, 50, 255)),
}

if __name__ == '__main__':
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), '..', 'FuzzyFind', 'icons')
    os.makedirs(out, exist_ok=True)
    for name, fn in ICONS.items():
        png(os.path.join(out, name + '.png'), fn().px)
    print('wrote', len(ICONS), 'icons to', out)
