// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.projector.ak.AkScreen;
import org.lumen.projector.geometry.FocusPanel;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.HalThread;

/**
 * The MT9681 app's side of the one autofocus card (core AfCardOverlay, AfCardHost): the three card sends on the
 * lumen-hal thread (GeometrySequences.afCardOpen / afCardClosed / afStop) and the manual focus (FocusPanel) around it;
 * the card's window is the core's default (AfCardWindow). The auto keystone screen is the core's (AkScreen, Mt9681AkHost):
 * no card over it. The app has no notification cards and no quick panel of its own: those parts answer "none".
 */
public final class Mt9681AfCardHost implements AfCardHost {
    private final Context app;

    public Mt9681AfCardHost(Context app) {
        this.app = app.getApplicationContext();
    }

    @Override public Context appContext() { return app; }

    @Override public void hal(Runnable r) { HalThread.post("af card", g -> r.run()); }

    @Override public void sendUiOpen() throws Exception { GeometrySequences.afCardOpen(new GeometryGmpf()); }

    @Override public void sendCardClosed() throws Exception { GeometrySequences.afCardClosed(new GeometryGmpf()); }

    @Override public void sendStop() throws Exception { GeometrySequences.afStop(new GeometryGmpf()); }

    @Override public void noteAfEnded() { }

    @Override public boolean akActive() { return AkScreen.isActive(); }

    @Override public boolean screenTaken() { return AkScreen.isActive(); }

    @Override public void holdNotices(boolean held) { }

    @Override public Runnable panelRestorer() { return null; }

    @Override public void closeManualFocus() { FocusPanel.closeForAutofocus(); }

    @Override public void openManualFocus(Context c) { FocusPanel.open(c, null); }
}
