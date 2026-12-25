// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.Family;
import org.lumen.projector.R;
import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.home.HomeSearch;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.ui.PanelHost;
import org.lumen.voice.Commands;
import org.lumen.voice.VoiceHost;

/**
 * The MT9681 side of the voice assistant (apps/core/lumen-voice). What it is told goes the way of the remote's key or of
 * the menu's row, with their checks and their calls. The capsule is a layer of the menu's host, which takes it off the
 * screen while LumenEyeGuard's cover is in front.
 */
final class X50VoiceHost implements VoiceHost {
    @Override public void autofocus(Context c) { KeyReceiver.autoFocus(c, true); }

    @Override public void keystone(Context c) {
        ProjectorMenu.store(c).run(FeatureId.KEYSTONE_AK_NOW, FeatureStore.Origin.KEY, a -> {
            if (!a.done()) X50Menu.host(c).toast(text(c, a.note));
        });
    }

    /** The reason of a refusal, which is a short note on this row. */
    private static int text(Context c, Note why) {
        int id = why == null || why.res == null ? 0 : c.getResources().getIdentifier(why.res, "string", c.getPackageName());
        return id != 0 ? id : R.string.lumen_m_toast_failed;
    }

    @Override public void openMenu(Context c, String section) {
        if (Commands.SEC_INPUT.equals(section)) SourceReceiver.press(c, "voice");
        else KeyReceiver.openMenu(c, null, section);
    }

    @Override public boolean covered(Context c) { return Family.eyeCovered(c) || AkScreen.isActive(); }

    @Override public boolean lowPower() { return false; }

    @Override public PanelHost windows(Context c) { return X50Menu.host(c); }

    @Override public boolean search(Context c, boolean voice, String why) { return HomeSearch.open(c, voice, why); }

    @Override public void searchUp(Context c) { HomeSearch.micUp(c); }
}
