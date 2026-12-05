// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Host stub of Canvas drawing into a BufferedImage with Java2D (offscreen, no device). */
public class Canvas {
    private final Graphics2D g;

    public Canvas(BufferedImage img) {
        g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    /** Not Android: the Java2D target (the test's stub Drawable paints into it). */
    public Graphics2D graphics() { return g; }

    private final java.util.ArrayList<java.awt.geom.AffineTransform> saved = new java.util.ArrayList<>();

    public int save() {
        saved.add(g.getTransform());
        return saved.size();
    }

    public void restoreToCount(int count) {
        while (saved.size() >= count && !saved.isEmpty()) g.setTransform(saved.remove(saved.size() - 1));
    }

    public void scale(float sx, float sy, float px, float py) {
        g.translate(px, py);
        g.scale(sx, sy);
        g.translate(-px, -py);
    }

    public void drawRect(float l, float t, float r, float b, Paint p) { paint(new Rectangle2D.Float(l, t, r - l, b - t), p); }

    public void drawRoundRect(RectF r, float rx, float ry, Paint p) {
        paint(new RoundRectangle2D.Float(r.left, r.top, r.width(), r.height(), 2 * rx, 2 * ry), p);
    }

    public void drawCircle(float cx, float cy, float rad, Paint p) {
        paint(new Ellipse2D.Float(cx - rad, cy - rad, 2 * rad, 2 * rad), p);
    }

    public void drawPath(Path path, Paint p) { paint(path.p, p); }

    public void drawText(String t, float x, float y, Paint p) {
        g.setColor(p.awt());
        g.setFont(Typeface.font(p.typeface, p.textSize));
        g.drawString(t, x, y);
    }

    private void paint(Shape s, Paint p) {
        if (p.shader instanceof LinearGradient) {
            LinearGradient l = (LinearGradient) p.shader;
            g.setPaint(new java.awt.GradientPaint(l.x0, l.y0, new java.awt.Color(l.c0, true), l.x1, l.y1, new java.awt.Color(l.c1, true)));
        } else {
            g.setColor(p.awt());
        }
        if (p.style == Paint.Style.STROKE) {
            g.setStroke(p.stroke());
            g.draw(s);
        } else {
            g.fill(s);
        }
    }
}
