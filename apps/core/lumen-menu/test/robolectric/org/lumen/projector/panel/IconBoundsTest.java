// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.graphics.Path;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.w3c.dom.Element;

/**
 * Every moving icon of the menu stays inside of its own box at every moment of its motion. Android cuts what leaves it: the two screens of the
 * 3D icon were cut on both sides while the tile took the focus.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public final class IconBoundsTest {
    /** How far the values of an animator go, from 0 to 1 with what its curve overshoots. */
    private static float[] reach(String interpolator) {
        String name = interpolator.substring(interpolator.lastIndexOf('/') + 1);
        if (!interpolator.startsWith("@interpolator/")) return new float[] {0, 1};
        Element curve = Vectors.xml("interpolator", name);
        float y1 = Vectors.number(curve, "controlY1", 0), y2 = Vectors.number(curve, "controlY2", 1), lo = 0, hi = 1;
        for (int i = 0; i <= 200; i++) {
            float t = i / 200f, y = 3 * (1 - t) * (1 - t) * t * y1 + 3 * (1 - t) * t * t * y2 + t * t * t;
            lo = Math.min(lo, y);
            hi = Math.max(hi, y);
        }
        return new float[] {lo, hi};
    }

    /** {least, most} of every property that an animator of the icon moves, by "group property". */
    private static Map<String, float[]> motion(Element icon) {
        Map<String, float[]> out = new HashMap<>();
        for (Element target : Vectors.all(icon, "target")) {
            for (Element a : Vectors.all(target, "objectAnimator")) {
                String property = a.getAttribute("android:propertyName");
                if (!property.matches("translate[XY]|scale[XY]|rotation") || a.getAttribute("android:valueFrom").isEmpty()) continue;
                float from = Vectors.number(a, "valueFrom", 0), to = Vectors.number(a, "valueTo", 0);
                float[] r = out.computeIfAbsent(target.getAttribute("android:name") + " " + property, k -> new float[] {from, from});
                for (float part : reach(a.getAttribute("android:interpolator"))) {
                    r[0] = Math.min(r[0], Math.min(to, from + (to - from) * part));
                    r[1] = Math.max(r[1], Math.max(to, from + (to - from) * part));
                }
            }
        }
        return out;
    }

    /** Whether the points of {@code at} between {@code from} and {@code to}, grown from {@code pivot}, moved and {@code half} a line wide, stay in 0..size. */
    private static boolean inside(float at, float pivot, float[] scale, float[] move, float half, float size) {
        for (float s : scale) for (float m : move) {
            float p = pivot + (at - pivot) * s + m;
            if (p - half < -0.01f || p + half > size + 0.01f) return false;
        }
        return true;
    }

    @Test
    public void noMovingIconIsCut() {
        int moving = 0;
        for (String file : Vectors.RES.toPath().resolve("drawable").toFile().list((d, name) -> name.startsWith("lumen_qpd_ic_"))) {
            String name = file.replace(".xml", "");
            Element icon = Vectors.xml("drawable", name);
            if (!icon.getTagName().equals("animated-vector")) continue;
            moving++;
            Element vector = Vectors.all(icon, "vector").get(0);
            float w = Vectors.number(vector, "viewportWidth", 0), h = Vectors.number(vector, "viewportHeight", 0);
            Map<String, float[]> motion = motion(icon);
            float[] still = {0, 0}, own = {1, 1};
            for (Element g : Vectors.all(vector, "group")) {
                String group = g.getAttribute("android:name");
                float[] mx = motion.getOrDefault(group + " translateX", still), my = motion.getOrDefault(group + " translateY", still);
                float[] sx = motion.getOrDefault(group + " scaleX", own), sy = motion.getOrDefault(group + " scaleY", own);
                boolean turns = motion.containsKey(group + " rotation");
                float px = Vectors.number(g, "pivotX", 0), py = Vectors.number(g, "pivotY", 0);
                for (Element p : (List<Element>) Vectors.all(g, "path")) {
                    float half = p.getAttribute("android:strokeColor").isEmpty() ? 0 : Vectors.number(p, "strokeWidth", 0) / 2;
                    Path path = Vectors.path(p);
                    float[] points = path.approximate(0.05f);
                    for (int i = 0; i < points.length; i += 3) {
                        float x = points[i + 1], y = points[i + 2];
                        if (turns) {                               // any angle: as far as it is from the pivot
                            float far = (float) Math.hypot(x - px, y - py) * Math.max(Math.max(sx[0], sx[1]), Math.max(sy[0], sy[1])) + half;
                            assertWithMessage(name + " " + group + " turns out of its box").that(px - far >= -0.01f && px + far <= w + 0.01f && py - far >= -0.01f && py + far <= h + 0.01f).isTrue();
                        } else {
                            assertWithMessage(name + " " + group + " at " + x + ", " + y).that(inside(x, px, sx, mx, half, w) && inside(y, py, sy, my, half, h)).isTrue();
                        }
                    }
                }
            }
        }
        assertThat(moving).isAtLeast(20);
    }
}
