// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.voice;

import android.content.Context;

import org.lumen.projector.Family;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.home.HomeSearch;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;
import org.lumen.voice.VoiceHost;

/** The projector side of the voice assistant (apps/core/lumen-voice): focus, keystone, menu pages, windows, Lumen Home's search. */
public final class AssistantHost implements VoiceHost {
    @Override public void autofocus(Context c) { org.lumen.projector.Hal.requestAutofocus(c); }

    @Override public void keystone(Context c) { Family.assistKeystone(c); }

    @Override public void openMenu(Context c, String section) {
        if (section == null) QuickPanel.toggle(c); else QuickPanel.show(c, section);
    }

    @Override public boolean covered(Context c) { return Family.eyeCovered(c) || AkOverlay.isActive(); }

    @Override public boolean lowPower() { return Family.ASSIST_LOW_POWER; }

    @Override public PanelHost windows(Context c) { return OverlayPanelHost.get(c); }

    @Override public boolean search(Context c, boolean voice, String why) { return HomeSearch.open(c, voice, why); }

    @Override public void searchUp(Context c) { HomeSearch.micUp(c); }
}
