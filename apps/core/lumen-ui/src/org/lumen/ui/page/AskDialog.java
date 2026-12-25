// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.app.Activity;
import android.app.Dialog;
import android.view.ViewGroup;
import android.view.WindowManager;

/** The question card in a window of its own over an activity, for a screen whose views belong to somebody else. */
public final class AskDialog {
    private AskDialog() {}

    /** Shows a card that already has its question; the window goes with the card. */
    public static void show(Activity a, Ask ask) {
        Dialog d = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        ask.host(d::dismiss, false);
        d.setContentView(ask, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        d.setOnDismissListener(x -> ask.hide());
        d.show();
        ask.focus();
    }
}
