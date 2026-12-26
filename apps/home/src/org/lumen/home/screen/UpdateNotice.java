// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.os.Handler;

import org.lumen.home.App;
import org.lumen.home.Prefs;
import org.lumen.home.R;
import org.lumen.home.model.UpdateOffer;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.ui.UpdateChip;

import java.util.function.Consumer;

/** The update that waits, on its chip in the corner: what the updater offers, unless the user has hidden that version. */
public final class UpdateNotice {
    private final Context mContext;
    private final App mApp;
    private final Handler mMain;
    private final UpdateChip mChip;
    private final Consumer<Boolean> mShown;
    private UpdateOffer mOffer = UpdateOffer.HIDDEN;

    /** {@code shown} hears whether the chip is there. */
    public UpdateNotice(Context c, App app, Handler main, UpdateChip chip, Consumer<Boolean> shown) {
        mContext = c;
        mApp = app;
        mMain = main;
        mChip = chip;
        mShown = shown;
    }

    public UpdateOffer offer() {
        return mOffer;
    }

    /** What the chip says, "" without an offer. */
    public String text() {
        switch (mOffer.kind) {
            case UpdateOffer.OFFER: return mContext.getString(R.string.update_chip, mOffer.version);
            case UpdateOffer.BUSY: return mContext.getString(R.string.update_chip_busy, mOffer.version);
            case UpdateOffer.RESTART: return mContext.getString(R.string.update_chip_restart);
            default: return "";
        }
    }

    /**
     * Reads the updater's state on the io lane (Home started, the updater's nudge). Before the unlock Home's prefs are
     * closed: nothing until then.
     */
    public void refresh() {
        if (!mApp.gate().unlocked()) return;
        final Context c = mContext.getApplicationContext();
        mApp.io().post(() -> {
            String[] st = ProjectorBridge.updateState(c);
            String hidden = mApp.prefs().str(Prefs.K_UPDATE_HIDDEN, "");
            UpdateOffer o = UpdateOffer.of(st == null ? null : st[0], st == null ? null : st[1], hidden);
            mMain.post(() -> show(o));
        });
    }

    /** The user wants to hear of the next version only. */
    public void hide(UpdateOffer o) {
        mApp.prefs().putStr(Prefs.K_UPDATE_HIDDEN, o.version);
        show(UpdateOffer.HIDDEN);
    }

    private void show(UpdateOffer o) {
        if (o.same(mOffer)) return;
        mOffer = o;
        mChip.show(o, text());
        mShown.accept(o.shown());
    }
}
