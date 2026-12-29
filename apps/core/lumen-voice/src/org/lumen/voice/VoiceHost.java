// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.projector.ui.PanelHost;

/** What the assistant and the mic key ask of the projector app they are in. Main thread. */
public interface VoiceHost {
    /** The menu of this projector has the row. Words for one that it lacks are no command here, but something to look for. */
    boolean has(Context c, FeatureId row);

    /** The values of the projector and the one way to change them: a command keeps the rules and the questions of the menu. */
    FeatureStore values(Context c);

    void autofocus(Context c);

    void keystone(Context c);

    /** The sleep of the power key. */
    void sleep(Context c);

    /** Opens the projector menu at {@code section} (Commands.SEC_*), or the quick menu for null. */
    void openMenu(Context c, String section);

    /**
     * The picture belongs to something else now, the window of the eye protection or the pattern of an auto keystone: the key
     * does nothing, and what was said before is not carried out.
     */
    boolean covered(Context c);

    /** A weak graphics chip: the capsule is drawn with fewer frames and simpler waves. */
    boolean lowPower();

    /** Where the capsule lives: the app's own layer over the picture, under whatever this app keeps on top. */
    PanelHost windows(Context c);

    /** Opens Lumen Home's search; {@code voice}: it listens while the key is held. False: there is none. */
    boolean search(Context c, boolean voice, String why);

    /** The key went up: Lumen Home's search stops listening. */
    void searchUp(Context c);
}
