// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.voice;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.projector.Family;
import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.home.HomeSearch;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.power.PowerActions;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.PanelHost;
import org.lumen.voice.VoiceHost;

/**
 * The projector side of the voice assistant (apps/core/lumen-voice) on every family that has it: what it is told goes the way
 * of the remote's keys and of the menu, with their checks.
 */
public final class AssistantHost implements VoiceHost {
    private final boolean lowPower;

    /** {@code lowPower}: a weak graphics chip draws the capsule. */
    public AssistantHost(boolean lowPower) { this.lowPower = lowPower; }

    @Override public boolean has(Context c, FeatureId row) { return ProjectorMenu.store(c).profile().has(row); }

    @Override public FeatureStore values(Context c) { return ProjectorMenu.store(c); }

    @Override public void autofocus(Context c) { Family.keys().autofocus(c); }

    @Override public void keystone(Context c) { Family.keys().keystone(c); }

    @Override public void sleep(Context c) { PowerActions.sleep("voice"); }

    @Override public void openMenu(Context c, String section) {
        if (section == null) QuickPanel.toggle(c); else QuickPanel.show(c, section);
    }

    @Override public boolean covered(Context c) { return Family.eyeCovered(c) || AkOverlay.isActive(); }

    @Override public boolean lowPower() { return lowPower; }

    @Override public PanelHost windows(Context c) {
        PanelHost own = Family.menu().windows(c);
        return own != null ? own : OverlayPanelHost.get(c);
    }

    @Override public boolean search(Context c, boolean voice, String why) { return HomeSearch.open(c, voice, why); }

    @Override public void searchUp(Context c) { HomeSearch.micUp(c); }
}
