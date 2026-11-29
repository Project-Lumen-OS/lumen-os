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
 * size and weight of its name, the white and black ladders the alpha scale over white and black.
 */
public final class ThemeApiTest {
    private static Check c;

    public static void main(String[] args) throws Exception {
        c = new Check("lumen-ui ThemeApiTest");
        shape();
        values();
        textRoles();
        ladders();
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

    /** Text.X = (Type.X, Weight.X) for every role. */
    static void textRoles() throws Exception {
        Field[] roles = Theme.Text.class.getFields();
        c.ok("text roles (" + roles.length + ")", roles.length >= 12);
        for (Field f : roles) {
            TextStyle s = (TextStyle) f.get(null);
            c.eq("Text." + f.getName() + " size", Theme.Type.class.getField(f.getName()).getInt(null), s.size);
            c.eq("Text." + f.getName() + " weight", Theme.Weight.class.getField(f.getName()).getInt(null), s.weight);
        }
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

    private static boolean has(Class<?> g, String name) {
        try {
            g.getField(name);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }
}
