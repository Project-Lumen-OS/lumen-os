// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.projector.R;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;

/**
 * Licences (settings.licences, General on every model): the credits that the works in this app require, one readable row per
 * work in the menu's own page, so the D-pad walks and scrolls them and BACK returns. The credit lines stay in English as
 * their authors published them. A module that only some models have brings its own credits ({@link #credit}).
 */
final class LicencesPage {
    /**
     * The written offer of the GPL-3.0 AirPlay receiver (org.lumen.airplay, UxPlay based), an app of Lumen Store that
     * the images carried before: its Corresponding Source is attached to every Lumen OS release
     * (tools/devices/airplay_source.py), and its licence texts are in the app (Screen casting, Licences).
     */
    private static final String AIRPLAY_SOURCE = "The AirPlay receiver (org.lumen.airplay) is free software under the GNU General "
            + "Public License version 3 (GPL-3.0). It is built on UxPlay (https://github.com/FDH2/UxPlay, GPL-3.0) and "
            + "android-airplay-server (GPL-3.0), with libplist (LGPL-2.1), BoringSSL and ALAC (Apache-2.0). Its complete "
            + "source code is attached to every Lumen OS release as lumen-os-<version>-airplay-source.zip at "
            + "https://github.com/Project-Lumen-OS/lumen-os/releases, next to the image, and stays there for at least "
            + "three years. The full licence texts are in Screen casting, Licences.";

    /** The works in the app of every model. */
    private static final String CREDITS =
            "Inter typeface by Rasmus Andersson, SIL Open Font License 1.1.\n\n"
            + AIRPLAY_SOURCE + "\n\n"
            + "The home screen preview in Lumen Setup shows stills from the Blender open movies Cosmos Laundromat, Spring, "
            + "Big Buck Bunny, Sintel, Caminandes, Sprite Fright, Tears of Steel and Coffee Run, (c) Blender Foundation, "
            + "https://www.blender.org, CC BY 3.0 (https://creativecommons.org/licenses/by/3.0/) and "
            + "CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/).";

    /** The credits of a module, with the text that stands above them. */
    private static int sIntro;
    private static String sCredits;

    private LicencesPage() {}

    /** App start: the works of a module that is not in every app come first, below the text {@code intro}. Main thread. */
    static void credit(int intro, String credits) {
        sIntro = intro;
        sCredits = credits;
    }

    static Page build(Context app) {
        Page page = new Page(app.getString(R.string.lumen_licenses));
        if (sCredits != null) page.add(new TextRow(app, app.getString(sIntro)));
        for (String work : works()) page.add(new TextRow(app, work).readable());
        page.setInitialFocus(sCredits != null ? 1 : 0);
        return page;
    }

    /** The credit of every work in this app, one text each. */
    static String[] works() { return (sCredits != null ? sCredits + "\n\n" + CREDITS : CREDITS).split("\n\n"); }
}
