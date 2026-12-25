#!/usr/bin/env python3
"""Draws the pictures of the README: `python3 assets/draw.py`. It needs nothing but Python.

Each picture is an SVG that moves by CSS alone. Without animations, or if the reader does not want any, it shows its last state.
What the terminals say, the digits and the FPGAs of the chart come from Heddle itself. The two films and `titan.webp` were made elsewhere.
"""
import html
import math
import pathlib
import random
import re

HERE = pathlib.Path(__file__).resolve().parent
SANS = "-apple-system,BlinkMacSystemFont,'Segoe UI','Noto Sans',Helvetica,Arial,sans-serif"
MONO = "ui-monospace,SFMono-Regular,'SF Mono',Menlo,Consolas,'Liberation Mono',monospace"
LIGHT = dict(name='light', ink='#1f2328', soft='#59636e', line='#d1d9e0', card='#ffffff', panel='#f6f8fa', tile='#e6eaf2', blue='#4763e0', deep='#3550c8',
             wash='#eef1fd', gold='#f0b400', rust='#8a6500', sand='#fff7dc', red='#cf3f33', faint='#a9b1bd')
DARK = dict(name='dark', ink='#e6edf3', soft='#9198a1', line='#30363d', card='#0d1117', panel='#151b23', tile='#1c2436', blue='#5f7cf2', deep='#a3b5ff',
            wash='#141c3a', gold='#f0b400', rust='#f5c94a', sand='#2b2208', red='#ff7b6e', faint='#5b6572')


def esc(text):
    return html.escape(str(text), quote=False)


class Picture:
    """An SVG with one loop of `seconds`. Everything that moves gets its own keyframes, so that all of it starts again together."""

    def __init__(self, name, width, height, label, seconds, theme, framed=True):
        self.name, self.w, self.h, self.label, self.T, self.c = name, width, height, label, seconds, theme
        self.rules, self.body = {}, []
        if framed:
            self.add(f'<rect x=".5" y=".5" width="{width - 1}" height="{height - 1}" rx="12" fill="{theme["card"]}" stroke="{theme["line"]}"/>')

    def add(self, *parts):
        self.body += parts

    def moves(self, *frames):
        """A class for keyframes, given as (time, css). Between two of them, the browser fills in."""
        css = ''.join(f'{min(100, 100 * t / self.T):.2f}%'.replace('.00%', '%') + '{' + style + '}' for t, style in frames)
        if css not in self.rules:
            self.rules[css] = f'm{len(self.rules)}'
        return self.rules[css]

    def shows(self, at, until=None, fade=.3):
        """Appears at a time, and goes away at the end of the loop or before."""
        until = self.T - .55 if until is None else until
        return self.moves((0, 'opacity:0'), (at, 'opacity:0'), (at + fade, 'opacity:1'), (until, 'opacity:1'), (until + .4, 'opacity:0'), (self.T, 'opacity:0'))

    def text(self, x, y, text, size=15, fill=None, weight=None, anchor=None, mono=False, extra=''):
        a = f' font-weight="{weight}"' if weight else ''
        a += f' text-anchor="{anchor}"' if anchor else ''
        a += f' font-family="{MONO}"' if mono else ''
        return f'<text x="{x:g}" y="{y:g}" font-size="{size:g}" fill="{fill or self.c["ink"]}"{a}{extra}>{esc(text)}</text>'

    def save(self, suffix=None):
        rules = ''.join(f'@keyframes {n}{{{css}}}.{n}{{animation:{n} {self.T:g}s linear infinite both}}' for css, n in self.rules.items())
        style = f'<style>{rules}@media (prefers-reduced-motion:reduce){{*{{animation:none!important}}}}</style>' if rules else ''
        file = f'{self.name}-{self.c["name"]}.svg' if suffix is None else f'{self.name}{suffix}.svg'
        (HERE / file).write_text(
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {self.w} {self.h}" role="img" aria-label="{html.escape(self.label)}" '
            f'font-family="{SANS}">{style}\n' + '\n'.join(self.body) + '\n</svg>\n')


# ---- The logo: a thread goes over and under, and then light passes over the name

def banner():
    word = re.search(r'<path d="(M135\.14[^"]*)"', (HERE / 'banner.svg').read_text())[1]
    (HERE / 'banner-animated.svg').write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="-8 0 624 120" role="img" aria-label="Heddle"><style>'
        '.thread{animation:thread 1s cubic-bezier(.3,.7,.3,1) .25s both}@keyframes thread{from{transform:translateX(-120px)}}'
        '.shine{animation:shine 7s ease-in-out infinite}@keyframes shine{0%,16%{transform:translateX(-170px)}46%,100%{transform:translateX(640px)}}'
        '@media (prefers-reduced-motion:reduce){*{animation:none!important}}</style>'
        '<defs><clipPath id="over"><path d="M8 50H70V70H8Z M98 50H112V70H98Z"/></clipPath>'
        f'<clipPath id="word"><path d="{word}"/><path d="M18 2H38V38H18Z M18 66H38V102H18Z M66 2H86V102H66Z"/></clipPath>'
        '<linearGradient id="light"><stop offset="0" stop-color="#fff" stop-opacity="0"/><stop offset=".5" stop-color="#e4eaff" stop-opacity=".7"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient></defs>\n'
        '<g transform="translate(0 8)"><g transform="translate(-8 -8)"><path d="M26 10H46V46H26Z M26 74H46V110H26Z M74 10H94V110H74Z" fill="#4763e0"/><g clip-path="url(#over)"><path class="thread" d="M0 50H120V70H0Z" fill="#f0b400"/></g></g>'
        f'<path d="{word}" fill="#4763e0"/><g clip-path="url(#word)"><rect class="shine" x="0" y="-10" width="120" height="130" fill="url(#light)" transform="translate(-170 0)"/></g></g></svg>\n')


# ---- The terminals

def terminal(name, title, label, script, columns=80):
    """Lines as (kind, text): `in` is typed after a prompt, `out` is an answer, `bad` and `good` are answers in red and gold."""
    size, wide, line = 14.5, 8.7, 21
    p = Picture(name, 28 * 2 + int(columns * wide), 58 + line * len(script) + 18, label, 1, DARK)
    p.body[0] = f'<rect x=".5" y=".5" width="{p.w - 1}" height="{p.h - 1}" rx="12" fill="#0d1117" stroke="#30363d"/>'
    p.add(f'<clipPath id="inside"><rect x="1" y="39" width="{p.w - 2}" height="{p.h - 40}"/></clipPath>')
    p.add(f'<path d="M1 38H{p.w - 1}" stroke="#30363d"/>', *(f'<circle cx="{26 + 20 * i}" cy="19.5" r="6" fill="{tone}"/>' for i, tone in enumerate(('#f0b400', '#4763e0', '#30363d'))),
          p.text(p.w / 2, 24.5, title, 13.5, '#8b949e', anchor='middle', mono=True))
    t, rules = .5, []
    tones = dict(out='#9da7b1', head='#6e7b92', bad='#ff7b6e', good='#f5c94a', code='#c3cfff')
    fixed = lambda text: f' textLength="{len(text) * wide:.1f}" xml:space="preserve"'
    for i, (kind, text) in enumerate(script):
        y = 64 + line * i
        if kind == 'in':
            prompt, typed = text.split(' ', 1)
            x, n = 28 + (len(prompt) + 1) * wide, len(typed)
            t += .55
            rules.append(f'.p{i}{{animation:s .01s {t - .5:.2f}s both}}.c{i}{{animation:c{i} {n * .042:.2f}s steps({n}) {t:.2f}s both,h .01s {t + n * .042 + .32:.2f}s both}}@keyframes c{i}{{from{{transform:none}}to{{transform:translateX({n * wide:.1f}px)}}}}')
            p.add(f'<g class="p{i}">' + p.text(28, y, prompt, size, '#6d87f5', 600, mono=True) + p.text(x, y, typed, size, '#e6edf3', mono=True, extra=fixed(typed))
                  + f'<g clip-path="url(#inside)"><g class="c{i}" opacity="0"><rect x="{x - .5:.1f}" y="{y - 14}" width="{n * wide + 3:.1f}" height="19" fill="#0d1117"/><rect x="{x:.1f}" y="{y - 12.5}" width="8" height="16" fill="#9da7b1"/></g></g></g>')
            t += n * .042 + .4
        elif text:
            t += .5 if kind in ('good', 'bad') and i and script[i - 1][0] == 'in' else .07
            rules.append(f'.l{i}{{animation:s .01s {t:.2f}s both}}')
            p.add(f'<g class="l{i}">' + p.text(28, y, text, size, tones[kind], 600 if kind in ('good', 'bad') else None, mono=True, extra=fixed(text)) + '</g>')
    style = '<style>@keyframes s{from{opacity:0}}@keyframes h{from{opacity:1}to{opacity:0}}' + ''.join(rules) + '@media (prefers-reduced-motion:reduce){*{animation:none!important}}</style>'
    p.body.insert(0, style)
    p.save('')


SESSION = (('in', 'scala> val decade = Circuit.fold(U[4](0)): (count, tick: Boolean) =>'), ('code', '     |   if !tick then count else if count == 10 then 0 else (count + 1).wrap'),
           ('in', 'scala> prove(decade.always(_.out <= 9))'), ('bad', 'Refuted after 10 ticks:'), ('head', 'cycle  in    state  out  next'), ('out', '0      true  0      0    1'), ('out', '1      true  1      1    2'),
           ('out', '⋮'), ('out', '9      true  9      9    10'), ('bad', '10     true  10     10   0'),
           ('in', 'scala> val decade = Circuit.fold(U[4](0)): (count, tick: Boolean) =>'), ('code', '     |   if !tick then count else if count == 9 then 0 else (count + 1).wrap'),
           ('in', 'scala> prove(decade.always(_.out <= 9))'), ('good', 'Proven: decade: _.out <= 9'),
           ('in', 'scala> chip.implement(decade)'), ('out', 'Right(image of decade for chip: 4 LUTs, 4 registers, … 6 wires, about 220 MHz)'))

CHECK = (('in', '$ heddle-check --image recorder.bit --pins recorder.lpf --package CABGA381 recorder.v'), ('bad', 'DIFFERENT: total[0] should be 0, and is 1, at moment 4 of this run:'),
         ('out', '  moment      0   1   2   3   4'), ('out', '  address     9   9   9   9   9'), ('out', '  clk rises   1   1   1   1   1'), ('out', '  reset       1   0   0   0   0'),
         ('out', '  sample     ff  7f  ff  ff  ff'), ('out', '  start       1   1   1   1   1'), ('in', '$ make recorder.bit'),
         ('in', '$ heddle-check --image recorder.bit --pins recorder.lpf --package CABGA381 recorder.v'), ('good', 'SAME: the image does what recorder says, whatever comes in.'), ('good', 'The verified kernel has accepted the proof'))


# ---- From a function to the bits, and what each step rests on

def trust(c):
    p = Picture('trust', 820, 396, 'A Scala function becomes a netlist, Verilog, and the bits for a chip. The first step is tested. Each later step is proven for your circuit: a search finds a proof, '
                'and a small kernel, which is itself proven, has to accept it.', 9, c)
    boxes = ((24, 'Your function', 'in Scala'), (232, 'Netlist', 'what it means'), (440, 'Verilog', 'for any tool'), (648, 'Bits', 'for the chip'))
    y, w, h = 58, 148, 76
    p.add('<defs>' + ''.join(f'<marker id="{n}" viewBox="0 0 10 10" refX="8" refY="5" markerUnits="userSpaceOnUse" markerWidth="11" markerHeight="11" orient="auto"><path d="M0 0L10 5L0 10z" fill="{t}"/></marker>'
                             for n, t in (('b', c['blue']), ('g', c['gold']), ('s', c['soft']))) + '</defs>')
    p.add(p.text(24, 34, 'WHAT HAPPENS TO YOUR CIRCUIT', 12.5, c['soft'], 600, extra=' letter-spacing="1.2"'))
    for x, name, more in boxes:
        p.add(f'<rect x="{x + .75}" y="{y + .75}" width="{w - 1.5}" height="{h - 1.5}" rx="10" fill="{c["wash"]}" stroke="{c["blue"]}" stroke-width="1.5"/>', p.text(x + w / 2, y + 33, name, 17, c['deep'], 600, 'middle'), p.text(x + w / 2, y + 56, more, 14, c['soft'], anchor='middle'))
    for i in range(3):
        x = boxes[i][0] + w
        p.add(f'<path d="M{x + 5} {y + h / 2}H{x + 54}" stroke="{c["blue"]}" stroke-width="2" marker-end="url(#b)"/>')
        ball = p.moves((0, 'opacity:0;transform:none'), (.5 + 2.3 * i, 'opacity:0;transform:none'), (.6 + 2.3 * i, 'opacity:1;transform:none'), (1.3 + 2.3 * i, 'opacity:1;transform:translateX(48px)'), (1.4 + 2.3 * i, 'opacity:0;transform:translateX(48px)'), (p.T, 'opacity:0'))
        p.add(f'<circle class="{ball}" opacity="0" cx="{x + 5}" cy="{y + h / 2}" r="5.5" fill="{c["gold"]}"/>')
    # What the steps rest on
    p.add(f'<path d="M206 {y + h + 6}v26" stroke="{c["soft"]}" stroke-width="1.5" stroke-dasharray="3 4"/>', p.text(206, y + h + 52, 'tested', 15, c['ink'], 600, 'middle'), p.text(206, y + h + 72, 'on random runs', 13, c['soft'], anchor='middle'))
    ky, kh = 292, 82
    for i, x in ((1, 414), (2, 622)):
        t = 1.3 + 2.3 * i
        p.add(f'<path d="M{x} {y + h + 6}V{ky - 6}" stroke="{c["gold"]}" stroke-width="2" marker-end="url(#g)"/>')
        paper = p.moves((0, 'opacity:0;transform:none'), (t, 'opacity:0;transform:none'), (t + .2, 'opacity:1;transform:none'), (t + 1, f'opacity:1;transform:translateY({ky - y - h - 46}px)'), (t + 1.2, f'opacity:0;transform:translateY({ky - y - h - 40}px)'), (p.T, 'opacity:0'))
        p.add(f'<g class="{paper}" opacity="0"><rect x="{x - 11}" y="{y + h + 8}" width="22" height="27" rx="3" fill="{c["card"]}" stroke="{c["gold"]}" stroke-width="2"/><path d="M{x - 6} {y + h + 16}h12m-12 6h12m-12 6h7" stroke="{c["gold"]}" stroke-width="1.6"/></g>')
        p.add(p.text(x + 18, y + h + 52, 'proven', 15, c['rust'], 600), p.text(x + 18, y + h + 72, 'for each circuit' if i == 1 else 'for each image', 13, c['soft']))
        tick = p.shows(t + 1.1)
        p.add(f'<g class="{tick}"><circle cx="{x}" cy="{y + h / 2}" r="12" fill="{c["gold"]}"/><path d="M{x - 5} {y + h / 2}l4 4.500l7 -8" fill="none" stroke="#2b2000" stroke-width="2.600" stroke-linecap="round" stroke-linejoin="round"/></g>')
    p.add(f'<rect x="24.75" y="{ky + .75}" width="252" height="{kh - 1.5}" rx="10" fill="none" stroke="{c["line"]}" stroke-width="1.5" stroke-dasharray="5 5"/>', p.text(42, ky + 33, 'Everything else', 17, c['ink'], 600), p.text(42, ky + 57, 'search, synthesis, placing, routing:', 13, c['soft']), p.text(42, ky + 73, 'needs no trust', 13, c['soft']))
    p.add(f'<rect x="312.75" y="{ky + .75}" width="{820 - 24 - 313.5}" height="{kh - 1.5}" rx="10" fill="{c["sand"]}" stroke="{c["gold"]}" stroke-width="2"/>', p.text(332, ky + 31, 'The kernel, 571 lines', 17, c['rust'], 600), p.text(332, ky + 53, 'It says yes only to a proof. That it is right about this', 13, c['soft']), p.text(332, ky + 70, 'is proven too, by Stainless: 1,232 conditions', 13, c['soft']))
    p.save()


# ---- Seventy-two FPGAs for one circuit

# Size in square millimetres and speed in MHz, as Heddle reports them for the 38 that can hold examples/src/SoundDetector.scala
TRIED = '''6.46,10.70 7.34,11.09 7.42,12.88 8.38,13.79 8.51,11.42 8.69,9.32 8.80,12.54 8.96,9.94 9.23,12.60 9.62,12.82 9.74,12.47 9.84,13.06 10.19,9.92 10.34,10.14 10.37,11.41 10.40,8.98 10.92,12.67 11.68,13.21 11.72,12.29 11.81,9.10 11.88,10.26 12.10,12.56 12.40,11.95 13.20,13.67 13.51,11.06 13.52,12.08 13.56,10.12 13.86,13.73 15.15,11.98 15.36,12.81 15.40,10.41 15.62,13.81 16.08,11.72 16.62,11.47 17.35,12.79 17.93,12.82 18.57,13.02 20.07,13.59'''


def explored(c):
    p = Picture('explore', 820, 316, '72 FPGAs were tried for one circuit. 38 can hold it. Four of them are the best: no other is both smaller and faster. They are small and fast, and lie at the upper left.', 20, c)
    X, Y = lambda a: 64 + (a - 6) * 46.4, lambda m: 262 - (m - 8.5) * 37.5
    for m in (9, 10, 11, 12, 13, 14):
        p.add(f'<path d="M56 {Y(m):.1f}H740" stroke="{c["line"]}" stroke-width="1"/>', p.text(46, Y(m) + 4.5, m, 13, c['soft'], anchor='end'))
    for a in (6, 8, 10, 12, 14, 16, 18, 20):
        p.add(p.text(X(a), 286, a, 13, c['soft'], anchor='middle'))
    p.add(p.text(24, 26, 'MHz', 13, c['soft'], 600), p.text(796, 286, 'mm\u00b2', 13, c['soft'], 600, 'end'))
    points = [tuple(map(float, q.split(','))) for q in TRIED.split()]
    best, order = points[:4], sorted(points, key=lambda q: round(q[0] * 100) * 7919 % 1009)
    for a, m in points:
        p.add(f'<circle cx="{X(a):.1f}" cy="{Y(m):.1f}" r="5" fill="{c["faint"]}" stroke="{c["card"]}" stroke-width="1.5"/>')
    # A ring goes from one to the next, as if it tried them. Then the best ones light up
    first, hops = .5, []
    for i, (a, m) in enumerate(order):
        t, place = first + .11 * i, f'transform:translate({X(a):.1f}px,{Y(m):.1f}px)'
        hops += [(t, place), (t + .1, place)]
    end = hops[-1][0]
    ring = p.moves((0, hops[0][1] + ';opacity:0'), (first - .2, hops[0][1] + ';opacity:0'), *((t, style + ';opacity:1') for t, style in hops), (end + .3, hops[-1][1] + ';opacity:0'), (p.T, hops[-1][1] + ';opacity:0'))
    p.add(f'<circle class="{ring}" opacity="0" r="10" fill="none" stroke="{c["gold"]}" stroke-width="2.500"/>')
    line = f'M{X(best[0][0]):.1f} 262' + ''.join(f'V{Y(m):.1f}H{X(b):.1f}' for (_, m), (b, _) in zip(best, best[1:] + [(20.7, 0)]))
    p.add(f'<path class="{p.shows(end + .5)}" d="{line}" fill="none" stroke="{c["blue"]}" stroke-width="2" stroke-dasharray="2 5" stroke-linecap="round"/>')
    for i, (a, m) in enumerate(best):
        p.add(f'<circle class="{p.shows(end + .1 + .12 * i)}" cx="{X(a):.1f}" cy="{Y(m):.1f}" r="7.5" fill="{c["blue"]}" stroke="{c["card"]}" stroke-width="2"/>')
    p.add(f'<g class="{p.shows(end + .8)}">' + p.text(X(8.39) + 14, 44, '4 are the best', 15, c['deep'], 600) + p.text(X(8.39) + 122, 44, 'no other is both smaller and faster', 14, c['soft']) + '</g>')
    p.save()


# ---- The projects: a small picture for each

def card(name, label, seconds):
    p = Picture('project-' + name, 400, 190, label, seconds, DARK)
    return p


def motor():
    p = card('motor', 'Four transistors around a motor. Two of them conduct, all four rest for a moment, and then the other two conduct.', 6)
    c, live, ways = p.c, '#f0b400', (((92, 40), (308, 150)), ((308, 40), (92, 150)))
    p.add(f'<path d="M92 22V168M308 22V168M92 95H308M60 22H340M60 168H340" stroke="#39445c" stroke-width="3"/>')
    for k, ((ax, ay), (bx, by)) in enumerate(ways):
        on = p.moves(*(((0, 'opacity:1'), (2.4, 'opacity:1'), (2.5, 'opacity:0'), (5.9, 'opacity:0'), (6, 'opacity:1')) if k == 0 else ((0, 'opacity:0'), (3, 'opacity:0'), (3.1, 'opacity:1'), (5.4, 'opacity:1'), (5.5, 'opacity:0'), (6, 'opacity:0'))))
        d = f'M{ax} 22V95H{bx}V168'
        flow = p.moves((0, 'stroke-dashoffset:0'), (6, 'stroke-dashoffset:-180'))
        p.add(f'<g class="{on}"{"" if k == 0 else " opacity=" + chr(34) + "0" + chr(34)}><path d="{d}" fill="none" stroke="{live}" stroke-width="4" class="{flow}" stroke-dasharray="10 8"/></g>')
    for (a, b), k in zip(ways, (0, 1)):
        for x, y in (a, b):
            on = p.moves(*(((0, 'fill:#f0b400'), (2.4, 'fill:#f0b400'), (2.5, 'fill:#1c2740'), (5.9, 'fill:#1c2740'), (6, 'fill:#f0b400')) if k == 0 else ((0, 'fill:#1c2740'), (3, 'fill:#1c2740'), (3.1, 'fill:#f0b400'), (5.4, 'fill:#f0b400'), (5.5, 'fill:#1c2740'), (6, 'fill:#1c2740'))))
            p.add(f'<rect class="{on}" x="{x - 19}" y="{y - 14 + (12 if y < 95 else -4)}" width="38" height="28" rx="6" fill="{"#f0b400" if k == 0 else "#1c2740"}" stroke="#6d87f5" stroke-width="2"/>')
    turn = p.moves((0, 'transform:rotate(0)'), (2.4, 'transform:rotate(620deg)'), (3.1, 'transform:rotate(700deg)'), (5.4, 'transform:rotate(80deg)'), (6, 'transform:rotate(0)'))
    p.add(f'<g transform="translate(200 95)"><circle r="37" fill="#0d1117" stroke="#6d87f5" stroke-width="3"/><g class="{turn}">' + ''.join(f'<path d="M0 0L{29 * math.cos(a):.1f} {29 * math.sin(a):.1f}" stroke="#8aa0ff" stroke-width="7" stroke-linecap="round"/>' for a in (0, 2.094, 4.189)) + '</g><circle r="8" fill="#f0b400"/></g>')
    rest = p.moves((0, 'opacity:0'), (2.5, 'opacity:0'), (2.55, 'opacity:1'), (3, 'opacity:1'), (3.05, 'opacity:0'), (5.5, 'opacity:0'), (5.55, 'opacity:1'), (5.9, 'opacity:1'), (6, 'opacity:0'))
    p.add(f'<g class="{rest}" opacity="0">' + p.text(200, 156, 'all four rest', 14, '#c3cfff', 600, 'middle') + '</g>')
    p.save('')


def network():
    p = card('network', 'Bytes of a frame go through a circuit that computes a check sum of 32 bits.', 6)
    data, sums = b'Heddle weaves', []
    crc = 0xffffffff
    for b in data:
        crc ^= b
        for _ in range(8): crc = crc >> 1 ^ (0xedb88320 if crc & 1 else 0)
        sums.append(crc)
    n, slot = len(data), 6 / len(data)
    # A row of bytes that moves one place in each step, twice as long as it has to be, so that the loop has no seam
    flow = p.moves((0, 'transform:translateX(0)'), (6, f'transform:translateX({46 * n}px)'))
    p.add('<clipPath id="in"><rect x="12" y="20" width="172" height="60"/></clipPath><g clip-path="url(#in)"><g class="' + flow + '">' + ''.join(
        f'<rect x="{148 - 46 * i}" y="32" width="38" height="34" rx="6" fill="#1c2740" stroke="#4763e0" stroke-width="1.5"/>' + p.text(167 - 46 * i, 54, f'{data[i % n]:02x}', 15, '#c3cfff', anchor='middle', mono=True) for i in range(2 * n + 4)) + '</g></g>')
    p.add('<rect x="186" y="18" width="92" height="62" rx="10" fill="#141c3a" stroke="#6d87f5" stroke-width="2"/>', p.text(232, 45, '32', 17, '#e6edf3', 600, 'middle'), p.text(232, 65, 'parities', 13, '#9198a1', anchor='middle'), '<path d="M232 82v20" stroke="#6d87f5" stroke-width="2"/>')
    for bit in range(32):
        values = [s >> (31 - bit) & 1 for s in sums]
        frames, last = [(0, f'fill:{"#f0b400" if values[-1] else "#1c2740"}')], None
        for k, v in enumerate(values):
            tone = "#f0b400" if v else "#1c2740"
            frames += [(k * slot + .12, frames[-1][1]), (k * slot + .16, f'fill:{tone}')]
        frames.append((6, frames[-1][1]))
        p.add(f'<rect class="{p.moves(*frames)}" x="{24 + bit % 16 * 22.2:g}" y="{108 + bit // 16 * 27}" width="18" height="21" rx="4" fill="{"#f0b400" if values[-1] else "#1c2740"}"/>')
    p.add(p.text(298, 45, 'one byte', 14, '#9198a1'), p.text(298, 65, 'each cycle', 14, '#9198a1'))
    p.save('')


def space():
    p = card('space', 'A register of 22 bits. A ray turns a bit over, and it is repaired in the next cycle. What the others see never changes.', 6)
    pick, word = random.Random(4), 0b1011001110001101
    place = lambda i: (28 + (i % 11) * 32, 74 + i // 11 * 32)
    bits = [word >> (15 - i) & 1 for i in range(16)] + [1, 0, 1, 1, 0, 1]
    for i, b in enumerate(bits):
        x, y = place(i)
        p.add(f'<rect x="{x}" y="{y}" width="26" height="26" rx="5" fill="{("#f0b400" if i >= 16 else "#4763e0") if b else "#1c2740"}"/>')
    for k, i in enumerate((3, 18, 9, 13, 6, 20)):
        x, y = place(i); t = .3 + .95 * k
        ray = p.moves((0, 'opacity:0'), (t, 'opacity:0'), (t + .04, 'opacity:1'), (t + .30, 'opacity:0'), (6, 'opacity:0'))
        hurt = p.moves((0, 'opacity:0'), (t, 'opacity:0'), (t + .04, 'opacity:1'), (t + .5, 'opacity:1'), (t + .56, 'opacity:0'), (6, 'opacity:0'))
        ring = p.moves((0, 'opacity:0;transform:scale(1)'), (t + .52, 'opacity:0;transform:scale(1)'), (t + .56, 'opacity:1;transform:scale(1)'), (t + .9, 'opacity:0;transform:scale(1.7)'), (6, 'opacity:0;transform:scale(1.7)'))
        p.add(f'<path class="{ray}" opacity="0" d="M{x + 13 + 60} 4L{x + 13} {y + 13}" stroke="#ff8a7c" stroke-width="3" stroke-linecap="round"/><g class="{hurt}" opacity="0"><rect x="{x}" y="{y}" width="26" height="26" rx="5" fill="#ff5a48"/><path d="M{x + 8} {y + 8}l10 10m0 -10l-10 10" stroke="#2b0b08" stroke-width="3" stroke-linecap="round"/></g>'
              f'<rect class="{ring}" opacity="0" x="{x}" y="{y}" width="26" height="26" rx="5" fill="none" stroke="#ffe28a" stroke-width="2.5" style="transform-box:fill-box;transform-origin:center"/>')
    p.add(p.text(28, 164, 'read:', 14, '#9198a1'), p.text(72, 164, f'{word:016b}', 15, '#c3cfff', mono=True), p.text(372, 164, 'always', 14, '#f5c94a', 600, 'end'))
    p.save('')


DIGITS = (('5', '5', '@@NLLM@@@AOHHF@@@DOHD@@@@BLLOMA@@@@@AMH@@@@@@KG@@ENDGOB@@AJOOE@@'),
          ('1', '9', '@@@@CNC@@@@ANOE@@AIOOOD@@DLGCOD@@@@@DOD@@@@@DOD@@@@@FOD@@@@@EOD@'),
          ('0', '0', '@@CLHA@@@@NOOOA@@COBALD@@FI@@GH@@GH@@EH@@DL@@IF@@@OKIOB@@@CKOG@@'),
          ('0', '0', '@@CMIA@@@@MNOM@@@BNABMD@@DH@@EH@@DH@@DH@@DJ@@EH@@@NKJNE@@@DLMI@@'),
          ('2', '2', '@COOF@@@@KOLO@@@@BBBOD@@@@@@OD@@@@@EOA@@@@@KODA@@AJOOOK@@DONLHC@'),
          ('2', '2', '@AOOB@@@@GNMI@@@@IIFM@@@@A@HL@@@@@@HL@@@@@@KF@@@@@GOOOG@@@OOLLC@'),
          ('7', '7', '@@@HOOOF@@FNEHOB@@GD@FL@@@@@@LF@@@@KOOJ@@@@LOH@@@@@FO@@@@@@LI@@@'),
          ('8', '8', '@@@DNNA@@@CNLJD@@CMD@HF@@COIBOA@@@BJOM@@@@@@LND@@@@BLIC@@@@BON@@'),
          ('2', '2', '@EOOC@@@@KNKK@@@@HKDO@@@@@@DM@@@@@@HL@@@@@@MIEA@@AKOOOJ@@EONHFA@'),
          ('0', '0', '@@KOJA@@@AONOK@@@GNADOC@@GM@@JK@@IL@@HL@@EN@@GM@@AOJEOH@@@GOOO@@'),
          ('1', '9', '@@@AHOB@@@EMOO@@@KOOLO@@@CHAHO@@@@@@HOC@@@@@HOD@@@@@GOG@@@@@JOH@'),
          ('2', '2', '@AOOC@@@@HOLN@@@@HHFO@@@@@@HO@@@@@@LL@@@@@AOJJE@@AMOOOK@@COLHEA@'))  # the picture, and what the circuit answered: numbers 25 to 36 of those it had never seen


def digits():
    p = card('digits', 'Twelve handwritten digits of 8 by 8 pixels, and what the circuit reads: ' + ', '.join(a for _, a, _ in DIGITS), 9)
    for k, (is_, said, pixels) in enumerate(DIGITS):
        x, y = 16 + k % 6 * 62.4, 14 + k // 6 * 86
        dots = ''.join(f'<rect x="{x + 6.8 * (i % 8):.1f}" y="{y + 6.8 * (i // 8):.1f}" width="6" height="6" rx="1.2" fill="#8aa0ff" opacity="{min(1, .12 + (ord(q) - 64) / 16):.2f}"/>' for i, q in enumerate(pixels) if q != '@')
        t = .3 + .55 * k
        lit = p.moves((0, 'opacity:.25'), (t, 'opacity:.25'), (t + .2, 'opacity:1'), (8.6, 'opacity:1'), (9, 'opacity:.25'))
        scan = p.moves((0, 'opacity:0;transform:none'), (t, 'opacity:0;transform:none'), (t + .02, 'opacity:1;transform:none'), (t + .45, 'opacity:1;transform:translateY(54px)'), (t + .5, 'opacity:0;transform:translateY(54px)'), (9, 'opacity:0'))
        tone = '#f5c94a' if is_ == said else '#ff7b6e'
        p.add(f'<g class="{lit}">{dots}</g><path class="{scan}" opacity="0" d="M{x - 2:.1f} {y}h58" stroke="#f0b400" stroke-width="2"/><g class="{p.shows(t + .45, 8.6, .1)}">' + p.text(x + 27, y + 75, said, 17, tone, 700, 'middle', mono=True) + '</g>')
    p.save('')


def i8080():
    p = card('i8080', 'A chip with 40 pins that is called 8080 and writes prime numbers', 9)
    pins = ''.join(f'<rect x="{52 + 15.2 * i:.1f}" y="{y}" width="8" height="15" rx="1.5" fill="#8b949e"/>' for i in range(20) for y in (20, 104))
    p.add(pins, '<rect x="40" y="33" width="320" height="73" rx="7" fill="#171e2e" stroke="#39445c" stroke-width="1.5"/><path d="M40 59a10.5 10.5 0 0 1 0 21" fill="#0d1117" stroke="#39445c" stroke-width="1.5"/><circle cx="68" cy="93" r="4" fill="#39445c"/>',
          p.text(200, 78, '8080', 30, '#e6edf3', 700, 'middle', extra=' letter-spacing="5"'), p.text(340, 52, '1974', 12, '#6e7b92', anchor='end'))
    for i in range(20):
        for y in (20, 104):
            t = (i * 7 + (y > 50) * 3) % 13 * .23
            p.add(f'<rect class="{p.moves((0, "opacity:0"), (t, "opacity:0"), (t + .05, "opacity:1"), (t + .5, "opacity:0"), (t + 3, "opacity:0"), (t + 3.05, "opacity:1"), (t + 3.5, "opacity:0"), (t + 5.7, "opacity:0"), (min(8.9, t + 5.75), "opacity:1"), (9, "opacity:0"))}" opacity="0" x="{52 + 15.2 * i:.1f}" y="{y}" width="8" height="15" rx="1.5" fill="#f0b400"/>')
    primes = [n for n in range(2, 60) if all(n % d for d in range(2, n))]
    x = 26.
    p.add(p.text(24, 152, 'G 0100', 14.5, '#f5c94a', mono=True))
    for i, n in enumerate(primes[:15]):
        p.add(f'<g class="{p.shows(.6 + .32 * i, 8.4, .05)}">' + p.text(24 + x - 26, 174, n, 14.5, '#c3cfff', mono=True) + '</g>')
        x += 8.7 * (len(str(n)) + 1)
    p.save('')


def queue():
    p = card('verilog', 'Words go into a queue and leave it in the same order. A line below says SAME.', 6)
    p.add('<rect x="96" y="34" width="208" height="58" rx="10" fill="#141c3a" stroke="#6d87f5" stroke-width="2"/>')
    flow = p.moves((0, 'transform:translateX(0)'), (6, 'transform:translateX(204px)'))
    p.add('<clipPath id="q"><rect x="8" y="30" width="384" height="66"/></clipPath><g clip-path="url(#q)"><g class="' + flow + '">' + ''.join(
        f'<rect x="{-196 + 51 * i}" y="46" width="42" height="34" rx="6" fill="{"#f0b400" if i % 4 == 1 else "#4763e0"}"/>' + p.text(-175 + 51 * i, 68, 'abcd'[i % 4] + str(1 + i % 4), 15, '#1a1400' if i % 4 == 1 else '#fff', 600, 'middle', mono=True) for i in range(12)) + '</g></g>')
    p.add(p.text(24, 132, '$ make check', 14.5, '#e6edf3', mono=True), f'<g class="{p.shows(1.1)}">' + p.text(24, 156, 'SAME: the image does what fifo says,', 14, '#f5c94a', mono=True) + p.text(24, 175, 'whatever comes in.', 14, '#f5c94a', mono=True) + '</g>')
    p.save('')

if __name__ == '__main__':
    banner()
    for theme in (LIGHT, DARK):
        trust(theme)
        explored(theme)
    for draw in (motor, network, space, digits, i8080, queue):
        draw()
    terminal('check', 'an image that somebody built before the last change', 'heddle-check says that an image does something else than its source, and shows a run in which one can see it. After the image is built again, it says that both are the same.', CHECK, 88)
    terminal('session', 'a circuit is a Scala function', 'A session: a counter that should stay below 10 is refuted after 10 ticks, with the run that shows it. After the correction it is proven, and compiled for an FPGA.',
             SESSION)
