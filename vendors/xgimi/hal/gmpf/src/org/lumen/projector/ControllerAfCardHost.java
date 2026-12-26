// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.view.View;
import android.view.WindowManager;

import org.lumen.projector.ak.AkOverlay;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;

/**
 * The HalController apps' side of the autofocus card (Z9X, HB): HalController's "lumen-hal" thread and its client for
 * the three sends, OverlayHost for the window (every quick panel goes first, no panel over the card), Notify, the AK overlay,
 * the quick panel restorer and ManualFocusWindow. Installed by HalController when it is created.
 */
final class ControllerAfCardHost implements AfCardHost {
    private final HalController hc;

    ControllerAfCardHost(HalController hc) {
        this.hc = hc;
    }

    @Override public Context appContext() { return hc.appContext(); }

    @Override public void hal(Runnable r) { hc.halHandler().post(r); }

    @Override public void sendUiOpen() throws Exception { hc.client().sendAfUiOpen(); }

    @Override public void sendCardClosed() throws Exception { hc.client().sendAfCardClosed(); }

    @Override public void sendStop() throws Exception { hc.client().sendAfStop(); }

    @Override public void noteAfEnded() { hc.focus().noteAfEnded(); }

    @Override public boolean akActive() { return AkOverlay.isActive(); }

    @Override public boolean screenTaken() {
        return AkOverlay.isActive() || OverlayHost.get(hc.appContext()).current() != null;
    }

    @Override public boolean addCard(View card, String title) {
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        lp.setTitle(title);
        OverlayHost host = OverlayHost.get(hc.appContext());
        host.dismissAll(false);                               // no panel over the card (camera)
        return host.addStatic(card, lp);
    }

    @Override public void removeCard(View card) { OverlayHost.get(hc.appContext()).removeStatic(card); }

    @Override public void holdNotices(boolean held) { Notify.setHeld(held); }

    @Override public Runnable panelRestorer() { return org.lumen.projector.panel.QuickPanel.restorer(); }

    @Override public void closeManualFocus() { ManualFocusWindow.closeForAutofocus(); }

    @Override public void openManualFocus(Context c) { ManualFocusWindow.open(c); }
}
