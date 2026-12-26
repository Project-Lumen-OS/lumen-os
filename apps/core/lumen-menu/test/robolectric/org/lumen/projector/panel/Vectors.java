// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.util.PathParser;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** The vector drawables of the menu out of their files, because a test has no table of resources. */
final class Vectors {
    static final File RES = new File(System.getProperty("lumen.root"), "apps/core/lumen-menu/res");

    private Vectors() {}

    static Element xml(String folder, String name) {
        try {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new File(RES, folder + "/" + name + ".xml")).getDocumentElement();
        } catch (Exception e) {
            throw new IllegalStateException(name, e);
        }
    }

    static List<Element> all(Element in, String tag) {
        List<Element> out = new ArrayList<>();
        NodeList found = in.getElementsByTagName(tag);
        for (int i = 0; i < found.getLength(); i++) out.add((Element) found.item(i));
        return out;
    }

    static float number(Element e, String name, float otherwise) {
        String v = e.getAttribute("android:" + name);
        return v.isEmpty() ? otherwise : Float.parseFloat(v.replaceAll("(dp|px)$", ""));
    }

    static Path path(Element e) { return PathParser.createPathFromPathData(e.getAttribute("android:pathData")); }

    /** A still picture: the groups move, the paths have a colour inside or a line around them. */
    static Drawable picture(String name) {
        Element vector = xml("drawable", name);
        return new Drawable() {
            @Override public int getIntrinsicWidth() { return Math.round(number(vector, "width", 0)); }
            @Override public int getIntrinsicHeight() { return Math.round(number(vector, "height", 0)); }
            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(ColorFilter filter) { }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

            @Override public void draw(Canvas c) {
                int save = c.save();
                c.translate(getBounds().left, getBounds().top);
                c.scale(getBounds().width() / number(vector, "viewportWidth", 0), getBounds().height() / number(vector, "viewportHeight", 0));
                inside(c, vector);
                c.restoreToCount(save);
            }

            private void inside(Canvas c, Element group) {
                for (Node n = group.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (!(n instanceof Element)) continue;
                    Element e = (Element) n;
                    if (e.getTagName().equals("group")) {
                        int save = c.save();
                        c.translate(number(e, "translateX", 0), number(e, "translateY", 0));
                        inside(c, e);
                        c.restoreToCount(save);
                    } else if (e.getTagName().equals("path")) {
                        paint(c, e, "fill", Paint.Style.FILL);
                        paint(c, e, "stroke", Paint.Style.STROKE);
                    } else {
                        throw new IllegalStateException(name + " has a " + e.getTagName());
                    }
                }
            }

            private void paint(Canvas c, Element e, String kind, Paint.Style style) {
                String colour = e.getAttribute("android:" + kind + "Color");
                if (colour.isEmpty()) return;
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStyle(style);
                p.setColor(Color.parseColor(colour));
                p.setAlpha(Math.round(p.getAlpha() * number(e, kind + "Alpha", 1)));
                p.setStrokeWidth(number(e, "strokeWidth", 0));
                c.drawPath(path(e), p);
            }
        };
    }
}
