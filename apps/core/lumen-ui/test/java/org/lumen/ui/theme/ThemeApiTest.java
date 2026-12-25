// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import static com.google.common.truth.Truth.assertWithMessage;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import org.junit.jupiter.api.Test;
import org.lumen.ui.Palette;

/**
 * The theme (org.lumen.ui.theme.Theme, written from tools/theme/tokens.json) in plain Java: every token a constant of its kind and range,
 * every text role with a named weight, white and black at a named opacity, and text that follows the text size of the user.
 */
final class ThemeApiTest {
    private static void ok(String what, boolean v) {
        assertWithMessage(what).that(v).isTrue();
    }

    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    /** Every group a final class nobody builds, every token public static final. */
    @Test void everyTokenIsAConstant() throws Exception {
        Class<?>[] groups = Theme.class.getDeclaredClasses();
        ok("Theme has its groups (" + groups.length + ")", groups.length >= 12);
        for (Class<?> g : groups) {
            ok(g.getSimpleName() + ": final", Modifier.isFinal(g.getModifiers()));
            Constructor<?>[] k = g.getDeclaredConstructors();
            ok(g.getSimpleName() + ": no instance", k.length == 1 && Modifier.isPrivate(k[0].getModifiers()));
            for (Field f : g.getDeclaredFields()) {
                int m = f.getModifiers();
                ok(g.getSimpleName() + "." + f.getName() + ": public static final",
                        Modifier.isPublic(m) && Modifier.isStatic(m) && Modifier.isFinal(m));
            }
        }
    }

    @Test void everyTokenIsInItsRange() throws Exception {
        for (Field f : Theme.Alpha.class.getFields()) {
            float a = f.getFloat(null);
            ok("Alpha." + f.getName() + " in 0..1", a >= 0f && a <= 1f);
        }
        for (Field f : Theme.Weight.class.getFields()) {
            int w = f.getInt(null);
            ok("Weight." + f.getName() + " is an Inter weight", w >= 100 && w <= 900 && w % 10 == 0);
        }
        for (Class<?> g : new Class<?>[] {Theme.Type.class, Theme.Radius.class, Theme.Stroke.class, Theme.Space.class,
                Theme.Size.class, Theme.Elevation.class}) {
            for (Field f : g.getFields()) {
                if (f.getType() == String.class) continue;
                double v = f.getType() == int.class ? f.getInt(null) : f.getFloat(null);
                ok(g.getSimpleName() + "." + f.getName() + " is a design size", v >= 0 && v <= 1920);
            }
        }
        for (Field f : Theme.Motion.class.getFields()) {
            int ms = f.getInt(null);
            ok("Motion." + f.getName() + " is a duration", ms > 0 && ms <= 10_000);
        }
        for (Field f : Theme.Focus.class.getFields()) {
            float s = f.getFloat(null);
            ok("Focus." + f.getName() + " is a scale near 1", s >= 0.5f && s <= 1.5f);
        }
        ok("Type.FAMILY is the Inter asset", Theme.Type.FAMILY.equals("fonts/InterVariable.ttf"));
        ok("the overlay card is a little see-through", Theme.Alpha.CARD_OVER_VIDEO == 0.95f);
    }

    /** Every text role has a named weight and a size that can be read. */
    @Test void everyTextRoleCanBeRead() throws Exception {
        Field[] roles = Theme.Text.class.getFields();
        ok("text roles (" + roles.length + ")", roles.length >= 12);
        for (Field f : roles) {
            TextStyle s = (TextStyle) f.get(null);
            String n = "Text." + f.getName();
            ok(n + " size " + s.size, s.size >= 12 && s.size <= 300);
            ok(n + " weight " + s.weight + " is a Weight", stepOf(Theme.Weight.class, s.weight));
            ok(n + " line spacing is its line, or the font's own (1) when it names none",
                    s.lineSpacing() == (s.line == 0f ? 1f : s.line));
        }
    }

    /** True when a public static field of the group holds the value. */
    private static boolean stepOf(Class<?> g, float v) throws Exception {
        for (Field f : g.getFields()) {
            Class<?> t = f.getType();
            if (t == int.class && f.getInt(null) == v) return true;
            if (t == float.class && f.getFloat(null) == v) return true;
        }
        return false;
    }

    /** White and black at a named opacity are Palette.alpha of that opacity. */
    @Test void whiteAndBlackAtANamedOpacity() throws Exception {
        int n = 0;
        for (Field f : Theme.Alpha.class.getFields()) {
            for (String base : new String[] {"WHITE", "BLACK"}) {
                if (!has(Theme.Color.class, base + "_" + f.getName())) continue;
                eq(base + "_" + f.getName(), Palette.alpha(base.equals("WHITE") ? 0xFFFFFFFF : 0xFF000000, f.getFloat(null)),
                        Theme.Color.class.getField(base + "_" + f.getName()).getInt(null));
                n++;
            }
        }
        ok("white and black at the opacities of roles (" + n + ")", n >= 20);
    }

    /**
     * Text that follows the user's text size: a design size handed over in sp (TextStyle.sp) is the real px of Ui.text
     * at font scale 1 on every screen, so only the user's font scale moves it.
     */
    @Test void textInSpIsItsRealSizeAtScale1() throws Exception {
        float[][] screens = {{1f, 1f}, {1f, 2f}, {2f, 4f}, {2f, 2f}, {1.5f, 2.625f}}; // real px per design px, density
        int bad = 0, n = 0;
        for (float[] s : screens) {
            for (Field f : Theme.Text.class.getFields()) {
                int size = ((TextStyle) f.get(null)).size;
                if (Math.abs(TextStyle.sp(size, s[0], s[1]) * s[1] - size * s[0]) > 1e-3f) bad++;
                n++;
            }
        }
        ok("every text role in sp is its real px at font scale 1 (" + n + " role x screen pairs)", bad == 0 && n > 0);
        eq("26 px = 13 sp on the 1080p UI (1 dp = 2 design px)", 13f, TextStyle.sp(26, 1f, 2f));
        eq("26 px = 13 sp at the 4K default", 13f, TextStyle.sp(26, 2f, 4f));
    }

    private static boolean has(Class<?> g, String name) {
        try {
            g.getField(name);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }
}
