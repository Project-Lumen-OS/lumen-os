#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Generates the quick panel (layout D) icons: res/drawable/lumen_qpd_ic_<name>.xml (animated-vector) from the approved
prototype's 24x24 SVG icons and their CSS focus animations (qp_design/proto_d3.py). Run from apps/core/lumen-menu:
    python3 tools/qpd_icons.py [--check]      --check only compares (./gradlew guardGenerated)
The output is committed; this script only documents and repeats the port.

Port rules (CSS -> AnimatedVectorDrawable):
  * transform-box: fill-box + transform-origin: center -> a group with pivotX/pivotY at the element's own centre
  * stroke-dasharray on pathLength=1 ("draw")          -> trimPathEnd 0 -> 1
  * animation-fill-mode both with a delay              -> a 0 ms animator at t=0 to the start value, then the real one
  * cubic-bezier(.3,1.45,.55,1) "spring" / (0,0,.58,1)  -> @interpolator/lumen_qpd_spring / @interpolator/lumen_qpd_ease,
    written from the theme's Curves.SPRING / Curves.EASE_OUT (tools/theme/tokens.json)
The static drawable is the unfocused look; CardTile starts the animation on focus and resets it on blur.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, '..', 'res')
TOKENS = os.path.join(HERE, '..', '..', '..', '..', 'tools', 'theme', 'tokens.json')
SW = '2.1'


def circ(cx, cy, r):
    return f'M{cx - r:g},{cy:g}a{r:g},{r:g} 0 1,0 {2 * r:g},0a{r:g},{r:g} 0 1,0 {-2 * r:g},0z'


def rrect(x, y, w, h, r):
    return (f'M{x + r:g},{y:g}h{w - 2 * r:g}a{r:g},{r:g} 0 0 1 {r:g},{r:g}v{h - 2 * r:g}a{r:g},{r:g} 0 0 1 {-r:g},{r:g}'
            f'h{-(w - 2 * r):g}a{r:g},{r:g} 0 0 1 {-r:g},{-r:g}v{-(h - 2 * r):g}a{r:g},{r:g} 0 0 1 {r:g},{-r:g}z')


def P(name, d, kind='stroke', fa=1.0, sa=1.0, sw=SW, trim=1.0):
    """kind: stroke | fill | both"""
    return dict(t='p', name=name, d=d, kind=kind, fa=fa, sa=sa, sw=sw, trim=trim)


def G(name, px, py, kids, **kw):
    return dict(t='g', name=name, px=px, py=py, kids=kids, **kw)


def A(target, prop, frm, to, dur, delay=0, ease='ease'):
    return (target, prop, frm, to, dur, delay, ease)


def hold(target, prop, v):
    """CSS fill-mode 'both' before a delayed start: jump to the start value at t=0."""
    return (target, prop, v, v, 0, 0, 'ease')


TRAP = 'M7,6h10l3,12H4z'
ICONS = {}

# Autocorrect: the trapezoid fades out, a rectangle draws itself, then the four corners pop in
ICONS['ak'] = ([
    G('g_tz', 12, 12, [P('p_tz', TRAP)]),
    P('p_rc', rrect(4, 6, 16, 12, 1.5), sa=0.0),
    G('g_c1', 4, 6, [P('p_c1', circ(4, 6, 1.7), 'fill', fa=0.0)]),
    G('g_c2', 20, 6, [P('p_c2', circ(20, 6, 1.7), 'fill', fa=0.0)]),
    G('g_c3', 20, 18, [P('p_c3', circ(20, 18, 1.7), 'fill', fa=0.0)]),
    G('g_c4', 4, 18, [P('p_c4', circ(4, 18, 1.7), 'fill', fa=0.0)]),
], [
    A('p_tz', 'strokeAlpha', 1, 0, 360), A('g_tz', 'scaleX', 1, 1.15, 360), A('g_tz', 'scaleY', 1, 0.85, 360),
    hold('p_rc', 'trimPathEnd', 0), A('p_rc', 'strokeAlpha', 0, 1, 1, 140), A('p_rc', 'trimPathEnd', 0, 1, 460, 140),
] + sum([[hold(f'g_c{i}', 'scaleX', 0), hold(f'g_c{i}', 'scaleY', 0),
          A(f'p_c{i}', 'fillAlpha', 0, 1, 1, d),
          A(f'g_c{i}', 'scaleX', 0, 1, 360, d, 'spring'), A(f'g_c{i}', 'scaleY', 0, 1, 360, d, 'spring')]
         for i, d in ((1, 420), (2, 470), (3, 520), (4, 570))], []))

# Keystone: the corner handles pop in one after the other
_k = []
for i, (x, y, d) in enumerate(((7, 6, 0), (17, 6, 70), (20, 18, 140), (4, 18, 210)), 1):
    if d:
        _k += [hold(f'g_k{i}', 'scaleX', 0), hold(f'g_k{i}', 'scaleY', 0)]
    _k += [A(f'g_k{i}', 'scaleX', 0, 1, 380, d, 'spring'), A(f'g_k{i}', 'scaleY', 0, 1, 380, d, 'spring')]
ICONS['kst'] = ([
    P('p_tf', TRAP, 'fill', fa=0.18), P('p_ts', TRAP),
] + [G(f'g_k{i}', x, y, [P(f'p_k{i}', circ(x, y, 1.9), 'fill')])
     for i, (x, y) in enumerate(((7, 6), (17, 6), (20, 18), (4, 18)), 1)], _k)

# Zoom: the lens springs out, the plus spins in
ICONS['zoom'] = ([
    G('g_lens', 10.5, 10.5, [P('p_lf', circ(10.5, 10.5, 6.5), 'fill', fa=0.18), P('p_ls', circ(10.5, 10.5, 6.5))]),
    P('p_h', 'M15.5,15.5l5,5'),
    G('g_plus', 10.5, 10.5, [P('p_plus', 'M10.5,7.8v5.4M7.8,10.5h5.4')]),
], [
    A('g_lens', 'scaleX', 0.8, 1, 520, 0, 'spring'), A('g_lens', 'scaleY', 0.8, 1, 520, 0, 'spring'),
    A('g_plus', 'rotation', -90, 0, 520, 0, 'spring'),
    A('g_plus', 'scaleX', 0.4, 1, 520, 0, 'spring'), A('g_plus', 'scaleY', 0.4, 1, 520, 0, 'spring'),
])

# Picture: three colour discs settle into place
ICONS['pic'] = ([
    G('g_p1', 0, 0, [P('p_p1', circ(12, 8.5, 5), 'fill', fa=0.95)]),
    G('g_p2', 0, 0, [P('p_p2', circ(8.5, 14.5, 5), 'fill', fa=0.6)]),
    G('g_p3', 0, 0, [P('p_p3', circ(15.5, 14.5, 5), 'fill', fa=0.35)]),
], [
    A('g_p1', 'translateY', 3.5, 0, 600, 0, 'spring'),
    A('g_p2', 'translateX', 3, 0, 600, 0, 'spring'), A('g_p2', 'translateY', -2, 0, 600, 0, 'spring'),
    A('g_p3', 'translateX', -3, 0, 600, 0, 'spring'), A('g_p3', 'translateY', -2, 0, 600, 0, 'spring'),
])

# Sound: the two waves draw out of the speaker
ICONS['snd'] = ([
    P('p_body', 'M3.5,9.5h3.5l5,-4v13l-5,-4H3.5z', 'both'),
    P('p_w1', 'M15.5,9.2a4,4 0 0 1 0,5.6'),
    P('p_w2', 'M18.3,6.5a8,8 0 0 1 0,11'),
], [
    hold('p_w1', 'trimPathEnd', 0), A('p_w1', 'trimPathEnd', 0, 1, 320, 60),
    hold('p_w2', 'trimPathEnd', 0), A('p_w2', 'trimPathEnd', 0, 1, 380, 200),
])

# Focus: the brackets close in, then the dot pops
ICONS['focus'] = ([
    G('g_b1', 0, 0, [P('p_b1', 'M4,9V5.5A1.5,1.5 0 0 1 5.5,4H9')]),
    G('g_b2', 0, 0, [P('p_b2', 'M15,4h3.5A1.5,1.5 0 0 1 20,5.5V9')]),
    G('g_b3', 0, 0, [P('p_b3', 'M20,15v3.5a1.5,1.5 0 0 1 -1.5,1.5H15')]),
    G('g_b4', 0, 0, [P('p_b4', 'M9,20H5.5A1.5,1.5 0 0 1 4,18.5V15')]),
    G('g_dot', 12, 12, [P('p_dot', circ(12, 12, 2.6), 'fill')]),
], [
    A('g_b1', 'translateX', -2.8, 0, 460, 0, 'spring'), A('g_b1', 'translateY', -2.8, 0, 460, 0, 'spring'),
    A('g_b2', 'translateX', 2.8, 0, 460, 0, 'spring'), A('g_b2', 'translateY', -2.8, 0, 460, 0, 'spring'),
    A('g_b3', 'translateX', 2.8, 0, 460, 0, 'spring'), A('g_b3', 'translateY', 2.8, 0, 460, 0, 'spring'),
    A('g_b4', 'translateX', -2.8, 0, 460, 0, 'spring'), A('g_b4', 'translateY', 2.8, 0, 460, 0, 'spring'),
    hold('g_dot', 'scaleX', 0), hold('g_dot', 'scaleY', 0),
    A('g_dot', 'scaleX', 0, 1, 360, 260, 'spring'), A('g_dot', 'scaleY', 0, 1, 360, 260, 'spring'),
])

# Source: the cable slides into the socket
ICONS['src'] = ([
    P('p_bf', rrect(3, 7, 18, 10, 2.5), 'fill', fa=0.18), P('p_bs', rrect(3, 7, 18, 10, 2.5)),
    G('g_plug', 12, 12, [P('p_plug', 'M7.5,12h9', sw='2.6')]),
], [
    A('g_plug', 'scaleX', 0, 1, 520, 0, 'spring'), A('p_plug', 'strokeAlpha', 0, 1, 520, 0, 'spring'),
])

# Bluetooth: the rune draws itself
ICONS['bt'] = ([P('p_bt', 'M7,7.5l10,9 -5,4.5V3l5,4.5 -10,9')], [A('p_bt', 'trimPathEnd', 0, 1, 620)])

# Network: dot first, then the arcs from small to big
ICONS['wifi'] = ([
    P('p_w3', 'M2.5,9a14,14 0 0 1 19,0'), P('p_w2', 'M5.8,12.4a9.3,9.3 0 0 1 12.4,0'),
    P('p_w1', 'M9,15.7a4.5,4.5 0 0 1 6,0'), G('g_w0', 12, 19, [P('p_w0', circ(12, 19, 1.5), 'fill')]),
], [
    A('g_w0', 'scaleX', 0, 1, 260, 0, 'spring'), A('g_w0', 'scaleY', 0, 1, 260, 0, 'spring'),
    hold('p_w1', 'trimPathEnd', 0), A('p_w1', 'trimPathEnd', 0, 1, 260, 120),
    hold('p_w2', 'trimPathEnd', 0), A('p_w2', 'trimPathEnd', 0, 1, 280, 230),
    hold('p_w3', 'trimPathEnd', 0), A('p_w3', 'trimPathEnd', 0, 1, 300, 340),
])

PAD = ('M7,7h10a5,5 0 0 1 4.8,6.4l-1,3.3a2.6,2.6 0 0 1 -4.4,1L14.6,16H9.4l-1.8,1.7a2.6,2.6 0 0 1 -4.4,-1l-1,-3.3'
       'A5,5 0 0 1 7,7z')
# Game mode: the pad tilts back, the buttons blink
ICONS['game'] = ([
    G('g_pad', 12, 12.6, [
        P('p_pf', PAD, 'fill', fa=0.18), P('p_ps', PAD), P('p_dp', 'M8,10v3.6M6.2,11.8h3.6'),
        P('p_g1', circ(16, 10.6, 1.1), 'fill'), P('p_g2', circ(17.6, 13, 1.1), 'fill'),
    ]),
], [
    A('g_pad', 'rotation', -12, 0, 620, 0, 'spring'),
    A('p_g1', 'fillAlpha', 1, 0.15, 300, 200, 'linear'), A('p_g1', 'fillAlpha', 0.15, 1, 300, 500, 'linear'),
    A('p_g2', 'fillAlpha', 1, 0.15, 300, 330, 'linear'), A('p_g2', 'fillAlpha', 0.15, 1, 300, 630, 'linear'),
])

# Projection: the beam opens out of the lens
ICONS['proj'] = ([
    G('g_beam', 14, 12, [P('p_beam', 'M14,9 22,4v16l-8,-5z', 'fill', fa=0.0)]),
    P('p_rf', rrect(2, 8, 13, 8, 2), 'fill', fa=0.18), P('p_rs', rrect(2, 8, 13, 8, 2)),
    P('p_lens', circ(11, 12, 1.8), 'fill'),
], [
    A('p_beam', 'fillAlpha', 0, 0.55, 700), A('g_beam', 'scaleX', 0, 1, 700),
])

# Screen mirroring (2026-11-11, not in the prototype, drawn in its style): the screen
# with a cast corner (Material cast proportions). Focus: the signal pops out of the corner, ring after ring, then the
# screen draws itself round and its face lights up. The face is cut along y = x + 3.5, which only touches the outer
# ring, so the fill never sits behind the signal; every stroke end keeps 1.2 px or more of air.
MIRROR_FRAME = 'M3,8V6.5A2.5,2.5 0 0 1 5.5,4h13A2.5,2.5 0 0 1 21,6.5v11A2.5,2.5 0 0 1 18.5,20H15'
MIRROR_FACE = 'M5.5,4h13A2.5,2.5 0 0 1 21,6.5v11A2.5,2.5 0 0 1 18.5,20H16.5L3,6.5A2.5,2.5 0 0 1 5.5,4z'
ICONS['mirror'] = ([
    P('p_mf', MIRROR_FACE, 'fill', fa=0.18),
    P('p_ms', MIRROR_FRAME),
    G('g_m0', 3, 20, [P('p_m0', 'M3,17.6a2.4,2.4 0 0 1 2.4,2.4H3z', 'fill')]),
    G('g_m1', 3, 20, [P('p_m1', 'M3,14.8a5.2,5.2 0 0 1 5.2,5.2')]),
    G('g_m2', 3, 20, [P('p_m2', 'M3,11.5a8.5,8.5 0 0 1 8.5,8.5')]),
], [
    A('g_m0', 'scaleX', 0, 1, 300, 0, 'spring'), A('g_m0', 'scaleY', 0, 1, 300, 0, 'spring'),
    hold('g_m1', 'scaleX', 0), hold('g_m1', 'scaleY', 0),
    A('g_m1', 'scaleX', 0, 1, 360, 90, 'spring'), A('g_m1', 'scaleY', 0, 1, 360, 90, 'spring'),
    hold('g_m2', 'scaleX', 0), hold('g_m2', 'scaleY', 0),
    A('g_m2', 'scaleX', 0, 1, 380, 180, 'spring'), A('g_m2', 'scaleY', 0, 1, 380, 180, 'spring'),
    hold('p_ms', 'trimPathEnd', 0), A('p_ms', 'trimPathEnd', 0, 1, 460, 260),
    hold('p_mf', 'fillAlpha', 0), A('p_mf', 'fillAlpha', 0, 0.18, 300, 560),
])

EYE = 'M2,12s3.6,-6.5 10,-6.5S22,12 22,12s-3.6,6.5 -10,6.5S2,12 2,12z'
# Eye protection: one blink
ICONS['eye'] = ([
    G('g_lid', 12, 12, [P('p_ef', EYE, 'fill', fa=0.18), P('p_es', EYE), P('p_ep', circ(12, 12, 3.2), 'fill')]),
], [
    A('g_lid', 'scaleY', 1, 0.08, 182), A('g_lid', 'scaleY', 0.08, 1, 338, 182),
])
ICONS['eyeoff'] = ([
    P('p_o1', 'M2,12s3.6,-6.5 10,-6.5c1.7,0 3.2,0.4 4.5,1M22,12s-1.3,2.3 -3.6,4.1M9.6,18.1c0.8,0.3 1.6,0.4 2.4,0.4 '
              '6.4,0 10,-6.5 10,-6.5'),
    P('p_o2', 'M3.5,3.5l17,17'),
], [A('p_o2', 'trimPathEnd', 0, 1, 360)])

GEAR = ('M12.22,2h-0.44a2,2 0 0 0 -2,2v0.18a2,2 0 0 1 -1,1.73l-0.43,0.25a2,2 0 0 1 -2,0l-0.15,-0.08a2,2 0 0 0 '
        '-2.73,0.73l-0.22,0.38a2,2 0 0 0 0.73,2.73l0.15,0.1a2,2 0 0 1 1,1.72v0.51a2,2 0 0 1 -1,1.74l-0.15,0.09a2,2 0 0 0 '
        '-0.73,2.73l0.22,0.38a2,2 0 0 0 2.73,0.73l0.15,-0.08a2,2 0 0 1 2,0l0.43,0.25a2,2 0 0 1 1,1.73V20a2,2 0 0 0 2,2h0.44'
        'a2,2 0 0 0 2,-2v-0.18a2,2 0 0 1 1,-1.73l0.43,-0.25a2,2 0 0 1 2,0l0.15,0.08a2,2 0 0 0 2.73,-0.73l0.22,-0.39a2,2 0 0 0 '
        '-0.73,-2.73l-0.15,-0.08a2,2 0 0 1 -1,-1.74v-0.5a2,2 0 0 1 1,-1.74l0.15,-0.09a2,2 0 0 0 0.73,-2.73l-0.22,-0.38'
        'a2,2 0 0 0 -2.73,-0.73l-0.15,0.08a2,2 0 0 1 -2,0l-0.43,-0.25a2,2 0 0 1 -1,-1.73V4a2,2 0 0 0 -2,-2z')
# 3D (2026-11-14, not in the prototype, drawn in its style, Material Symbols "3d" meaning: a screen with 3D in it):
# the two eye pictures, apart left and right, slide into one screen, then the letters settle (480 ms in all). At rest
# and with animations off: one screen with 3D.
FRAME3D = rrect(2.5, 4.5, 19, 15, 3)
THREE = 'M6.2,8.6h2.5a1.7,1.7 0 0 1 0,3.4h-1.1M7.6,12h1.3a1.75,1.75 0 0 1 0,3.5h-2.7'
DEE = 'M13.4,8.6v6.9h1.6a2.6,2.6 0 0 0 2.6,-2.6v-1.7a2.6,2.6 0 0 0 -2.6,-2.6z'
ICONS['3d'] = ([
    G('g_dl', 12, 12, [P('p_dl', FRAME3D, sa=0.0)]),
    G('g_dr', 12, 12, [P('p_df', FRAME3D, 'fill', fa=0.18), P('p_ds', FRAME3D)]),
    G('g_dt', 12, 12, [P('p_d3', THREE, sw='2'), P('p_dd', DEE, sw='2')]),
], [
    hold('p_dl', 'strokeAlpha', 0.55), A('p_dl', 'strokeAlpha', 0.55, 0, 360, 0, 'ease'),
    A('g_dl', 'translateX', -1.4, 0, 360, 0, 'ease'), A('g_dr', 'translateX', 1.4, 0, 360, 0, 'ease'),   # inside the box
    hold('g_dt', 'scaleX', 0.82), hold('g_dt', 'scaleY', 0.82),
    A('g_dt', 'scaleX', 0.82, 1, 380, 100, 'spring'), A('g_dt', 'scaleY', 0.82, 1, 380, 100, 'spring'),
])

# All settings: the gear turns
ICONS['gear'] = ([G('g_gr', 12, 12, [P('p_gr', GEAR), P('p_gc', circ(12, 12, 3))])],
                 [A('g_gr', 'rotation', -60, 0, 700, 0, 'spring')])

# For developers (All settings, last page, 2026-11-19): the two braces spring open
ICONS['dev'] = ([
    G('g_dl', 5.5, 12, [P('p_dl', 'M8,3H7a2,2 0 0 0 -2,2v5a2,2 0 0 1 -2,2a2,2 0 0 1 2,2v5a2,2 0 0 0 2,2h1')]),
    G('g_dr', 18.5, 12, [P('p_dr', 'M16,21h1a2,2 0 0 0 2,-2v-5a2,2 0 0 1 2,-2a2,2 0 0 1 -2,-2V5a2,2 0 0 0 -2,-2h-1')]),
], [
    A('g_dl', 'translateX', 2.5, 0, 600, 0, 'spring'), A('g_dr', 'translateX', -2.5, 0, 600, 0, 'spring'),
])

# Brightness: the core springs, the rays turn in
ICONS['sun'] = ([
    G('g_sc', 12, 12, [P('p_sc', circ(12, 12, 4.2), 'fill')]),
    G('g_sr', 12, 12, [P('p_sr', 'M12,2.5v2M12,19.5v2M2.5,12h2M19.5,12h2M5.3,5.3l1.4,1.4M17.3,17.3l1.4,1.4M5.3,18.7l1.4,-1.4'
                             'M17.3,6.7l1.4,-1.4')]),
], [
    A('g_sc', 'scaleX', 0.8, 1, 500, 0, 'spring'), A('g_sc', 'scaleY', 0.8, 1, 500, 0, 'spring'),
    A('g_sr', 'rotation', -45, 0, 700, 0, 'spring'),
    A('g_sr', 'scaleX', 0.7, 1, 700, 0, 'spring'), A('g_sr', 'scaleY', 0.7, 1, 700, 0, 'spring'),
    A('p_sr', 'strokeAlpha', 0.3, 1, 700, 0, 'spring'),
])

# Iris (the slider under the brightness slider, 2026-11-18): the ring stays, the six blades turn in and open
def _iris_blades(r_in=3.4, r_out=8.5):
    import math
    pts = [(12 + r_in * math.cos(math.radians(60 * i - 90)), 12 + r_in * math.sin(math.radians(60 * i - 90)))
           for i in range(6)]
    d = ''
    for i in range(6):
        (x0, y0), (x1, y1) = pts[i], pts[(i + 1) % 6]
        dx, dy = x1 - x0, y1 - y0
        n = math.hypot(dx, dy)
        dx, dy = dx / n, dy / n
        b = (x0 - 12) * dx + (y0 - 12) * dy                 # from the hexagon corner along its edge to the ring
        t = -b + math.sqrt(b * b - ((x0 - 12) ** 2 + (y0 - 12) ** 2 - r_out ** 2))
        d += f'M{x0:.2f},{y0:.2f}L{x0 + dx * t:.2f},{y0 + dy * t:.2f}'
    return d


ICONS['iris'] = ([
    P('p_ir', circ(12, 12, 8.5)),
    G('g_ib', 12, 12, [P('p_ib', _iris_blades())]),
], [
    A('g_ib', 'rotation', -60, 0, 700, 0, 'spring'),
    A('g_ib', 'scaleX', 0.7, 1, 700, 0, 'spring'), A('g_ib', 'scaleY', 0.7, 1, 700, 0, 'spring'),
    A('p_ib', 'strokeAlpha', 0.3, 1, 700, 0, 'spring'),
])

# Theme (gear menu top row, 2026-11-18, in place of voice search): the mode in force, one icon each
# light: an outlined sun whose rays spin in; dark: a crescent that tilts and fills; auto: a disc whose lit half turns
ICONS['theme_light'] = ([
    G('g_tc', 12, 12, [P('p_tc', circ(12, 12, 4.2))]),
    G('g_tr', 12, 12, [P('p_tr', 'M12,2.5v2M12,19.5v2M2.5,12h2M19.5,12h2M5.3,5.3l1.4,1.4M17.3,17.3l1.4,1.4M5.3,18.7l1.4,-1.4'
                             'M17.3,6.7l1.4,-1.4')]),
], [
    A('g_tc', 'scaleX', 0.8, 1, 500, 0, 'spring'), A('g_tc', 'scaleY', 0.8, 1, 500, 0, 'spring'),
    A('g_tr', 'rotation', -90, 0, 700, 0, 'spring'),
    A('p_tr', 'strokeAlpha', 0.2, 1, 700, 0, 'spring'),
])
ICONS['theme_dark'] = ([
    G('g_tm', 12, 12, [P('p_tm', 'M20,14.5A8.5,8.5 0 1,1 9.5,4A7,7 0 0,0 20,14.5z', 'both', fa=0.35)]),
], [
    A('g_tm', 'rotation', -30, 0, 600, 0, 'spring'),
    A('p_tm', 'fillAlpha', 0, 0.35, 600, 0, 'ease'),
])
ICONS['theme_auto'] = ([
    P('p_ta', circ(12, 12, 8.5)),
    G('g_th', 12, 12, [P('p_th', 'M12,3.5a8.5,8.5 0 0,0 0,17z', 'fill')]),
], [
    A('g_th', 'rotation', -180, 0, 700, 0, 'spring'),
])

# The full menu's professional picture rows as quick tiles (2026-11-24). Paths from Lucide
# (lucide-icons/lucide, ISC License), named after each icon: every stroke draws itself.
# Motion smoothing (MEMC): Lucide wind
ICONS['memc'] = ([P('p_memc0', 'M12.8 19.6A2 2 0 1 0 14 16H2'), P('p_memc1', 'M17.5 8a2.5 2.5 0 1 1 2 4H2'), P('p_memc2', 'M9.8 4.4A2 2 0 1 1 11 8H2')],
               [A('p_memc0', 'trimPathEnd', 0, 1, 620, 0), A('p_memc1', 'trimPathEnd', 0, 1, 620, 60), A('p_memc2', 'trimPathEnd', 0, 1, 620, 120)])
# AI contrast: Lucide sparkles
ICONS['ai'] = ([P('p_ai0', 'M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594z'), P('p_ai1', 'M20 2v4'), P('p_ai2', 'M22 4h-4'), P('p_ai3', circ(4, 20, 2))],
               [A('p_ai0', 'trimPathEnd', 0, 1, 620, 0), A('p_ai1', 'trimPathEnd', 0, 1, 620, 60), A('p_ai2', 'trimPathEnd', 0, 1, 620, 120), A('p_ai3', 'trimPathEnd', 0, 1, 620, 180)])
# Dynamic black: Lucide moon
ICONS['black'] = ([P('p_black0', 'M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401')],
               [A('p_black0', 'trimPathEnd', 0, 1, 620, 0)])
# Dynamic and local contrast: Lucide contrast
ICONS['dcontrast'] = ([P('p_dcontrast0', circ(12, 12, 10)), P('p_dcontrast1', 'M12 18a6 6 0 0 0 0-12v12z')],
               [A('p_dcontrast0', 'trimPathEnd', 0, 1, 620, 0), A('p_dcontrast1', 'trimPathEnd', 0, 1, 620, 60)])
# Colour temperature: Lucide thermometer
ICONS['ctemp'] = ([P('p_ctemp0', 'M14 4v10.54a4 4 0 1 1-4 0V4a2 2 0 0 1 4 0Z')],
               [A('p_ctemp0', 'trimPathEnd', 0, 1, 620, 0)])
# Gamma: Lucide spline
ICONS['gamma'] = ([P('p_gamma0', circ(19, 5, 2)), P('p_gamma1', circ(5, 19, 2)), P('p_gamma2', 'M5 17A12 12 0 0 1 17 5')],
               [A('p_gamma0', 'trimPathEnd', 0, 1, 620, 0), A('p_gamma1', 'trimPathEnd', 0, 1, 620, 60), A('p_gamma2', 'trimPathEnd', 0, 1, 620, 120)])
# HDR and its tone mapping: Lucide sun-moon
ICONS['hdr'] = ([P('p_hdr0', 'M12 2v2'), P('p_hdr1', 'M14.837 16.385a6 6 0 1 1-7.223-7.222c.624-.147.97.66.715 1.248a4 4 0 0 0 5.26 5.259c.589-.255 1.396.09 1.248.715'), P('p_hdr2', 'M16 12a4 4 0 0 0-4-4'), P('p_hdr3', 'm19 5-1.256 1.256'), P('p_hdr4', 'M20 12h2')],
               [A('p_hdr0', 'trimPathEnd', 0, 1, 620, 0), A('p_hdr1', 'trimPathEnd', 0, 1, 620, 60), A('p_hdr2', 'trimPathEnd', 0, 1, 620, 120), A('p_hdr3', 'trimPathEnd', 0, 1, 620, 180), A('p_hdr4', 'trimPathEnd', 0, 1, 620, 240)])
# Noise reduction: Lucide eraser
ICONS['noise'] = ([P('p_noise0', 'M21 21H8a2 2 0 0 1-1.42-.587l-3.994-3.999a2 2 0 0 1 0-2.828l10-10a2 2 0 0 1 2.829 0l5.999 6a2 2 0 0 1 0 2.828L12.834 21'), P('p_noise1', 'm5.082 11.09 8.828 8.828')],
               [A('p_noise0', 'trimPathEnd', 0, 1, 620, 0), A('p_noise1', 'trimPathEnd', 0, 1, 620, 60)])
# Super resolution: Lucide scan
ICONS['sres'] = ([P('p_sres0', 'M3 7V5a2 2 0 0 1 2-2h2'), P('p_sres1', 'M17 3h2a2 2 0 0 1 2 2v2'), P('p_sres2', 'M21 17v2a2 2 0 0 1-2 2h-2'), P('p_sres3', 'M7 21H5a2 2 0 0 1-2-2v-2')],
               [A('p_sres0', 'trimPathEnd', 0, 1, 620, 0), A('p_sres1', 'trimPathEnd', 0, 1, 620, 60), A('p_sres2', 'trimPathEnd', 0, 1, 620, 120), A('p_sres3', 'trimPathEnd', 0, 1, 620, 180)])
# White balance: Lucide pipette
ICONS['wb'] = ([P('p_wb0', 'm12 9-8.414 8.414A2 2 0 0 0 3 18.828v1.344a2 2 0 0 1-.586 1.414A2 2 0 0 1 3.828 21h1.344a2 2 0 0 0 1.414-.586L15 12'), P('p_wb1', 'm18 9 .4.4a1 1 0 1 1-3 3l-3.8-3.8a1 1 0 1 1 3-3l.4.4 3.4-3.4a1 1 0 1 1 3 3z'), P('p_wb2', 'm2 22 .414-.414')],
               [A('p_wb0', 'trimPathEnd', 0, 1, 620, 0), A('p_wb1', 'trimPathEnd', 0, 1, 620, 60), A('p_wb2', 'trimPathEnd', 0, 1, 620, 120)])
# Colour management: Lucide palette
ICONS['cc'] = ([P('p_cc0', 'M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z'), P('p_cc1', circ(13.5, 6.5, 0.5)), P('p_cc2', circ(17.5, 10.5, 0.5)), P('p_cc3', circ(6.5, 12.5, 0.5)), P('p_cc4', circ(8.5, 7.5, 0.5))],
               [A('p_cc0', 'trimPathEnd', 0, 1, 620, 0), A('p_cc1', 'trimPathEnd', 0, 1, 620, 60), A('p_cc2', 'trimPathEnd', 0, 1, 620, 120), A('p_cc3', 'trimPathEnd', 0, 1, 620, 180), A('p_cc4', 'trimPathEnd', 0, 1, 620, 240)])
# Rainbow effect reduction: Lucide rainbow
ICONS['rbe'] = ([P('p_rbe0', 'M22 17a10 10 0 0 0-20 0'), P('p_rbe1', 'M6 17a6 6 0 0 1 12 0'), P('p_rbe2', 'M10 17a2 2 0 0 1 4 0')],
               [A('p_rbe0', 'trimPathEnd', 0, 1, 620, 0), A('p_rbe1', 'trimPathEnd', 0, 1, 620, 60), A('p_rbe2', 'trimPathEnd', 0, 1, 620, 120)])
# Colour gamut: Lucide triangle
ICONS['gamut'] = ([P('p_gamut0', 'M13.73 4a2 2 0 0 0-3.46 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3Z')],
               [A('p_gamut0', 'trimPathEnd', 0, 1, 620, 0)])
ICONS['info'] = ([P('p_ic', circ(12, 12, 9)), P('p_il', 'M12,11v5.5M12,7.6v0.4')], [])   # the signal panel, a note of the game menu

INTERP = {'ease': '@interpolator/lumen_qpd_ease', 'spring': '@interpolator/lumen_qpd_spring',
          'linear': '@android:interpolator/linear'}


def node(n, ind):
    sp = '    ' * ind
    if n['t'] == 'g':
        attrs = f'android:name="{n["name"]}" android:pivotX="{n["px"]:g}" android:pivotY="{n["py"]:g}"'
        inner = ''.join(node(k, ind + 1) for k in n['kids'])
        return f'{sp}<group {attrs}>\n{inner}{sp}</group>\n'
    a = [f'android:name="{n["name"]}"', f'android:pathData="{n["d"]}"']
    if n['kind'] in ('fill', 'both'):
        a += ['android:fillColor="#FFFFFFFF"', f'android:fillAlpha="{n["fa"]:g}"']
    if n['kind'] in ('stroke', 'both'):
        a += ['android:strokeColor="#FFFFFFFF"', f'android:strokeAlpha="{n["sa"]:g}"',
              f'android:strokeWidth="{n["sw"]}"', 'android:strokeLineCap="round"', 'android:strokeLineJoin="round"']
    return f'{sp}<path ' + ('\n' + sp + '      ').join(a) + ' />\n'


def avd(elems, anims):
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           '<!-- Generated by tools/qpd_icons.py from the approved quick menu prototype (layout D). Do not edit. -->',
           '<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    xmlns:aapt="http://schemas.android.com/aapt">',
           '    <aapt:attr name="android:drawable">',
           '        <vector android:width="24dp" android:height="24dp" android:viewportWidth="24"'
           ' android:viewportHeight="24">']
    out.append(''.join(node(e, 3) for e in elems).rstrip('\n'))
    out += ['        </vector>', '    </aapt:attr>']
    by = {}
    for t in anims:
        by.setdefault(t[0], []).append(t)
    for tgt, lst in by.items():
        out += [f'    <target android:name="{tgt}">', '        <aapt:attr name="android:animation">',
                '            <set android:ordering="together">']
        for (_, prop, frm, to, dur, delay, ease) in lst:
            out.append(f'                <objectAnimator android:propertyName="{prop}" android:valueType="floatType"'
                       f' android:valueFrom="{frm:g}" android:valueTo="{to:g}" android:duration="{dur}"'
                       f' android:startOffset="{delay}" android:interpolator="{INTERP[ease]}" />')
        out += ['            </set>', '        </aapt:attr>', '    </target>']
    out.append('</animated-vector>')
    return '\n'.join(out) + '\n'


def files():
    """{path: text} of everything that this program makes."""
    out = {os.path.join(RES, 'drawable', f'lumen_qpd_ic_{name}.xml'): avd(elems, anims) for name, (elems, anims) in ICONS.items()}
    # the two curves are the theme's (tools/theme/tokens.json motion.curves), the same ones the code takes from Curves
    with open(TOKENS, encoding='utf-8') as t:
        curves = {name: pts for name, pts, _ in json.load(t)['motion']['curves']}
    for n, curve in (('lumen_qpd_spring', 'SPRING'), ('lumen_qpd_ease', 'EASE_OUT')):
        c = curves[curve]
        out[os.path.join(RES, 'interpolator', n + '.xml')] = (
            '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by tools/qpd_icons.py -->\n'
            '<pathInterpolator xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:controlX1="{c[0]:g}" android:controlY1="{c[1]:g}" android:controlX2="{c[2]:g}"'
            f' android:controlY2="{c[3]:g}" /> <!-- theme: Curves.{curve} of tools/theme/tokens.json -->\n')
    return out


def main(argv):
    stale = 0
    for path, text in files().items():
        if argv != ['--check']:
            with open(path, 'w') as f:
                f.write(text)
        elif not os.path.isfile(path) or open(path).read() != text:
            print('qpd_icons: %s is not what apps/core/lumen-menu/tools/qpd_icons.py makes' % os.path.basename(path))
            stale += 1
    print('qpd_icons: %d icons and two curves, %d differ' % (len(ICONS), stale))
    return 1 if stale else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
