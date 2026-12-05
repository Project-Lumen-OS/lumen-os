// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A module vector drawable (res/drawable/*.xml) drawn on the host: the viewport, a group's translation and each path's
 * fill, SVG path data with M L H V C S Q T Z (the commands Material Symbols use; anything else fails the test), the
 * non-zero fill rule of VectorDrawable. setTint paints every path in that colour, as a tint list does on Android.
 */
class VectorIcon extends Drawable {
    private static final Pattern ATTR = Pattern.compile("android:(viewportWidth|viewportHeight|translateX|translateY)=\"([-0-9.]+)\"");
    private static final Pattern PATH = Pattern.compile("<path\\b(.*?)/>", Pattern.DOTALL);
    private static final Pattern DATA = Pattern.compile("android:pathData=\"([^\"]+)\"");
    private static final Pattern FILL = Pattern.compile("android:fillColor=\"#([0-9A-Fa-f]{8})\"");
    private static final Pattern TOKEN = Pattern.compile("[MmLlHhVvCcSsQqTtZz]|[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?|[^\\s,]");

    final String name;
    private float vw = 24, vh = 24, tx, ty;
    private final List<Path2D.Float> paths = new ArrayList<>();
    private final List<Integer> fills = new ArrayList<>();

    VectorIcon(File xml) throws Exception {
        name = xml.getName();
        String t = new String(Files.readAllBytes(xml.toPath()), "UTF-8");
        Matcher a = ATTR.matcher(t);
        while (a.find()) {
            float v = Float.parseFloat(a.group(2));
            switch (a.group(1)) {
                case "viewportWidth": vw = v; break;
                case "viewportHeight": vh = v; break;
                case "translateX": tx = v; break;
                default: ty = v;
            }
        }
        Matcher p = PATH.matcher(t);
        while (p.find()) {
            Matcher d = DATA.matcher(p.group(1));
            if (!d.find()) continue;
            paths.add(parse(d.group(1)));
            Matcher f = FILL.matcher(p.group(1));
            fills.add(f.find() ? (int) Long.parseLong(f.group(1), 16) : 0xFFFFFFFF);
        }
        if (paths.isEmpty()) throw new IllegalStateException(name + ": no path");
    }

    @Override public void draw(Canvas c) {
        Graphics2D g = c.graphics();
        AffineTransform at = new AffineTransform();
        at.translate(left, top);
        at.scale((right - left) / vw, (bottom - top) / vh);
        at.translate(tx, ty);
        for (int i = 0; i < paths.size(); i++) {
            g.setColor(new Color(tint != 0 ? tint : fills.get(i), true));
            g.fill(at.createTransformedShape(paths.get(i)));
        }
    }

    /** SVG path data to a Java2D path (absolute and relative commands, implicit repeats, smooth curves). */
    static Path2D.Float parse(String d) {
        List<String> tok = new ArrayList<>();
        Matcher m = TOKEN.matcher(d);
        while (m.find()) tok.add(m.group());
        Path2D.Float p = new Path2D.Float(Path2D.WIND_NON_ZERO);
        float x = 0, y = 0, sx = 0, sy = 0, qx = 0, qy = 0, cx = 0, cy = 0;
        char cmd = 0, last = 0;
        int i = 0;
        while (i < tok.size()) {
            String t = tok.get(i);
            if (Character.isLetter(t.charAt(0))) {
                cmd = t.charAt(0);
                i++;
                if (cmd == 'Z' || cmd == 'z') {
                    p.closePath();
                    x = sx;
                    y = sy;
                    last = cmd;
                    continue;
                }
            } else if (cmd == 0) {
                throw new IllegalArgumentException("path data starts with a number: " + d);
            }
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? x : 0, oy = rel ? y : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M':
                    x = ox + num(tok, i++);
                    y = oy + num(tok, i++);
                    p.moveTo(x, y);
                    sx = x;
                    sy = y;
                    cmd = rel ? 'l' : 'L';
                    last = 'M';
                    continue;
                case 'L':
                    x = ox + num(tok, i++);
                    y = oy + num(tok, i++);
                    p.lineTo(x, y);
                    break;
                case 'H':
                    x = ox + num(tok, i++);
                    p.lineTo(x, y);
                    break;
                case 'V':
                    y = oy + num(tok, i++);
                    p.lineTo(x, y);
                    break;
                case 'C': {
                    float x1 = ox + num(tok, i++), y1 = oy + num(tok, i++);
                    cx = ox + num(tok, i++);
                    cy = oy + num(tok, i++);
                    x = ox + num(tok, i++);
                    y = oy + num(tok, i++);
                    p.curveTo(x1, y1, cx, cy, x, y);
                    break;
                }
                case 'S': {
                    boolean smooth = "CcSs".indexOf(last) >= 0;
                    float x1 = smooth ? 2 * x - cx : x, y1 = smooth ? 2 * y - cy : y;
                    cx = ox + num(tok, i++);
                    cy = oy + num(tok, i++);
                    x = ox + num(tok, i++);
                    y = oy + num(tok, i++);
                    p.curveTo(x1, y1, cx, cy, x, y);
                    break;
                }
                case 'Q':
                    qx = ox + num(tok, i++);
                    qy = oy + num(tok, i++);
                    x = ox + num(tok, i++);
                    y = oy + num(tok, i++);
                    p.quadTo(qx, qy, x, y);
                    break;
                case 'T': {
                    boolean smooth = "QqTt".indexOf(last) >= 0;
                    qx = smooth ? 2 * x - qx : x;
                    qy = smooth ? 2 * y - qy : y;
                    x = ox + num(tok, i++);
                    y = oy + num(tok, i++);
                    p.quadTo(qx, qy, x, y);
                    break;
                }
                default:
                    throw new IllegalArgumentException("path command " + cmd + " is not drawn by the host stub: " + d);
            }
            last = cmd;
        }
        return p;
    }

    private static float num(List<String> tok, int i) {
        return Float.parseFloat(tok.get(i));
    }
}
