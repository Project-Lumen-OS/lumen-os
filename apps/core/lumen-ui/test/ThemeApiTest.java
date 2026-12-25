// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import org.lumen.testkit.Check;
import org.lumen.ui.Palette;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Host checks of the theme API (org.lumen.ui.theme.Theme, generated from tools/theme/tokens.json): plain Java (this
 * suite compiles it without the Android classes), every token a constant of its kind and range, every text role the
 * size and weight of its name, the white and black ladders the alpha scale over white and black, and text that follows
 * the user's text size (Ui.textSp). Argument: the gsi tree (for the wiring of Ui.textSp and its screens).
 */
public final class ThemeApiTest {
    private static Check c;

    public static void main(String[] args) throws Exception {
        c = new Check("lumen-ui ThemeApiTest");
        shape();
        values();
        textRoles();
        ladders();
        fontScale();
        c.done();
    }

    /** Every group a final class nobody builds, every token public static final. */
    static void shape() throws Exception {
        Class<?>[] groups = Theme.class.getDeclaredClasses();
        c.ok("Theme has its groups (" + groups.length + ")", groups.length >= 12);
        for (Class<?> g : groups) {
            c.ok(g.getSimpleName() + ": final", Modifier.isFinal(g.getModifiers()));
            Constructor<?>[] k = g.getDeclaredConstructors();
            c.ok(g.getSimpleName() + ": no instance", k.length == 1 && Modifier.isPrivate(k[0].getModifiers()));
            for (Field f : g.getDeclaredFields()) {
                int m = f.getModifiers();
                c.ok(g.getSimpleName() + "." + f.getName() + ": public static final",
                        Modifier.isPublic(m) && Modifier.isStatic(m) && Modifier.isFinal(m));
            }
        }
    }

    static void values() throws Exception {
        for (Field f : Theme.Alpha.class.getFields()) {
            float a = f.getFloat(null);
            c.ok("Alpha." + f.getName() + " in 0..1", a >= 0f && a <= 1f);
        }
        for (Field f : Theme.Weight.class.getFields()) {
            int w = f.getInt(null);
            c.ok("Weight." + f.getName() + " is an Inter weight", w >= 100 && w <= 900 && w % 10 == 0);
        }
        for (Class<?> g : new Class<?>[] {Theme.Type.class, Theme.Radius.class, Theme.Stroke.class, Theme.Space.class,
                Theme.Size.class, Theme.Elevation.class}) {
            for (Field f : g.getFields()) {
                if (f.getType() == String.class) continue;
                double v = f.getType() == int.class ? f.getInt(null) : f.getFloat(null);
                c.ok(g.getSimpleName() + "." + f.getName() + " is a design size", v >= 0 && v <= 1920);
            }
        }
        for (Field f : Theme.Motion.class.getFields()) {
            int ms = f.getInt(null);
            c.ok("Motion." + f.getName() + " is a duration", ms > 0 && ms <= 10_000);
        }
        for (Field f : Theme.Focus.class.getFields()) {
            float s = f.getFloat(null);
            c.ok("Focus." + f.getName() + " is a scale near 1", s >= 0.5f && s <= 1.5f);
        }
        c.ok("Type.FAMILY is the Inter asset", Theme.Type.FAMILY.equals("fonts/InterVariable.ttf"));
        c.ok("one role, one step: Radius.CARD on the radius scale", has(Theme.Radius.class, "R" + Theme.Radius.CARD));
        c.ok("the overlay card is a little see-through", Theme.Alpha.CARD_OVER_VIDEO == 0.95f);
    }

    /** Every Text role is made of steps: a Type size, a named Weight, a Type.L line height (or none), an opsz step. */
    static void textRoles() throws Exception {
        Field[] roles = Theme.Text.class.getFields();
        c.ok("text roles (" + roles.length + ")", roles.length >= 12);
        for (Field f : roles) {
            TextStyle s = (TextStyle) f.get(null);
            String n = "Text." + f.getName();
            c.ok(n + " size " + s.size + " is a Type step", has(Theme.Type.class, "T" + s.size));
            c.ok(n + " weight " + s.weight + " is a Weight", stepOf(Theme.Weight.class, s.weight));
            c.ok(n + " line " + s.line + " is 0 or a Type.L step", s.line == 0f || stepOf(Theme.Type.class, s.line));
            c.ok(n + " opsz " + s.opsz + " is 0 or a Type step", s.opsz == 0 || has(Theme.Type.class, "T" + s.opsz));
            c.ok(n + " line spacing is its line, or the font's own (1) when it names none",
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

    /** WHITE_Ann / BLACK_Ann are Palette.alpha(white or black, Alpha.Ann) for every alpha step. */
    static void ladders() throws Exception {
        int n = 0;
        for (Field f : Theme.Alpha.class.getFields()) {
            if (!f.getName().matches("A\\d\\d")) continue;
            float a = f.getFloat(null);
            c.eq("WHITE_" + f.getName(), Palette.alpha(0xFFFFFFFF, a),
                    Theme.Color.class.getField("WHITE_" + f.getName()).getInt(null));
            c.eq("BLACK_" + f.getName(), Palette.alpha(0xFF000000, a),
                    Theme.Color.class.getField("BLACK_" + f.getName()).getInt(null));
            n++;
        }
        c.ok("ladders cover the alpha scale (" + n + " steps)", n >= 20);
    }

    /**
     * Text that follows the user's text size: a design size handed over in sp (TextStyle.sp) is the real px of Ui.text
     * at font scale 1 on every screen, so only the user's font scale moves it.
     */
    static void fontScale() throws Exception {
        float[][] screens = {{1f, 1f}, {1f, 2f}, {2f, 4f}, {2f, 2f}, {1.5f, 2.625f}}; // real px per design px, density
        int bad = 0, n = 0;
        for (float[] s : screens) {
            for (Field f : Theme.Text.class.getFields()) {
                int size = ((TextStyle) f.get(null)).size;
                if (Math.abs(TextStyle.sp(size, s[0], s[1]) * s[1] - size * s[0]) > 1e-3f) bad++;
                n++;
            }
        }
        c.ok("every text role in sp is its real px at font scale 1 (" + n + " role x screen pairs)", bad == 0 && n > 0);
        c.eq("T26 = 13 sp on the 1080p UI (1 dp = 2 design px)", 13f, TextStyle.sp(Theme.Type.T26, 1f, 2f));
        c.eq("T26 = 13 sp at the 4K default", 13f, TextStyle.sp(Theme.Type.T26, 2f, 4f));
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
