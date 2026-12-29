// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import androidx.test.platform.app.InstrumentationRegistry;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowResources;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * The resources of an app in a Robolectric test without an Android SDK: a test has no resource table, so an id of the
 * generated R class (build-logic ResourceNames) answers with its name, a text with "eye_title", a picture with an
 * empty one. Android's own resources stay the real ones.
 *
 * <pre>{@code @Config(sdk = 34, shadows = NamedResources.class)}, then {@code NamedResources.use(R.class)} before each test.</pre>
 */
@Implements(Resources.class)
public class NamedResources extends ShadowResources {
    private static final Map<Integer, String> NAMES = new HashMap<>();
    private static final Map<String, Integer> IDS = new HashMap<>();
    private static final Map<String, String> TEXTS = new HashMap<>();
    private static final Map<String, Supplier<Drawable>> PICTURES = new HashMap<>();

    private static final int TOUCHED = Resources.getSystem().getIdentifier("config_defaultInTouchMode", "bool", "android");

    @RealObject private Resources real;

    /** The names behind the ids of {@code r}, a generated R class. */
    public static void use(Class<?> r) {
        TEXTS.clear();
        PICTURES.clear();
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);      // the windows, as getBoolean says it to the views
        try {
            for (Class<?> type : r.getClasses()) {
                if (type.getSimpleName().equals("styleable")) continue;     // places in a list, and no ids
                for (Field f : type.getFields()) {
                    NAMES.put(f.getInt(null), f.getName());
                    IDS.put(type.getSimpleName() + "/" + f.getName(), f.getInt(null));
                }
            }
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException(r + " is no R class", e);
        }
    }

    /** The texts behind these names until the next {@link #use}, for a test that reads the strings of a language itself. */
    public static void texts(Map<String, String> texts) { TEXTS.putAll(texts); }

    /** The picture behind this name until the next {@link #use}, for a test that looks at what is drawn. */
    public static void picture(String name, Supplier<Drawable> drawn) { PICTURES.put(name, drawn); }

    /** Nobody touches a projector: its Android says so to every view, also to one in no window, and that one takes the focus then. */
    @Implementation
    protected boolean getBoolean(int id) {
        if (id == TOUCHED) return false;
        return Shadow.directlyOn(real, Resources.class, "getBoolean", ClassParameter.from(int.class, id));
    }

    @Implementation
    protected CharSequence getText(int id) {
        String name = NAMES.get(id);
        return name != null ? TEXTS.getOrDefault(name, name) : Shadow.directlyOn(real, Resources.class, "getText", ClassParameter.from(int.class, id));
    }

    @Implementation
    protected String getResourceEntryName(int id) {
        String name = NAMES.get(id);
        return name != null ? name : Shadow.directlyOn(real, Resources.class, "getResourceEntryName", ClassParameter.from(int.class, id));
    }

    @Implementation
    protected Drawable getDrawable(int id, Resources.Theme theme) {
        if (NAMES.containsKey(id)) return PICTURES.getOrDefault(NAMES.get(id), ColorDrawable::new).get();
        return Shadow.directlyOn(real, Resources.class, "getDrawable", ClassParameter.from(int.class, id),
                ClassParameter.from(Resources.Theme.class, theme));
    }

    @Implementation
    protected int getIdentifier(String name, String type, String pkg) {
        Integer id = IDS.get(type + "/" + name);
        return id != null ? id : Shadow.directlyOn(real, Resources.class, "getIdentifier", ClassParameter.from(String.class, name),
                ClassParameter.from(String.class, type), ClassParameter.from(String.class, pkg));
    }
}
