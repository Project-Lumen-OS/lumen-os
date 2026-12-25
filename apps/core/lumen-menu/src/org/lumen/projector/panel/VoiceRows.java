// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;

/**
 * The rows of the voice assistant (voice.language, voice.speak, voice.key): module rows (ModuleScreens) whose values the
 * assistant keeps (apps/core/lumen-voice). The menu does not depend on that module: the assistant names itself here when
 * the app starts, and in an app without it the rows are not there.
 */
public final class VoiceRows {
    /** Who keeps the values. {@link #openKey} on the main thread, the rest on any. */
    public interface Owner {
        /** There is a speech recogniser, so there is an assistant to set up. */
        boolean available(Context c);

        /** The row's value: a token, on / off, or the text of the key row. */
        String get(Context c, FeatureId f);

        /** Stores a value; true when it is what is read back. */
        boolean set(Context c, FeatureId f, String value);

        /** Opens the text field of the voice key. */
        boolean openKey(Context c);
    }

    private static volatile Owner sOwner;

    private VoiceRows() {}

    public static void install(Owner o) { sOwner = o; }

    static boolean available(Context c) {
        Owner o = sOwner;
        return o != null && o.available(c);
    }

    static String get(Context c, FeatureId f) {
        Owner o = sOwner;
        return o == null ? null : o.get(c, f);
    }

    static boolean set(Context c, FeatureId f, String value) {
        Owner o = sOwner;
        return o != null && o.set(c, f, value);
    }

    static boolean openKey(Context c) {
        Owner o = sOwner;
        return o != null && o.openKey(c);
    }
}
