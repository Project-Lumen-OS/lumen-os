// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.qr.QrView;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;

/** The right side of the update screen: the settings of the updates, and what this system is and who made it. */
final class UpdateSide {
    interface Actions {
        void toggleBeta();

        void checkUsb();

        void showLicenses();
    }

    private UpdateSide() {}

    /** Fills {@code right}. @return the row of the beta updates, null when this projector shows none */
    static View fill(Activity a, LinearLayout right, Store st, Actions actions) {
        LinearLayout set = Ui.card(a);
        // Notify only, Download automatically, Install automatically (2026-12-16); Off only as an old saved choice
        int[] autoNames = {R.string.auto_off, R.string.auto_notify, R.string.auto_download, R.string.auto_install};
        int mode = AutoMode.shown(st.autoMode());
        set.addView(Ui.row(a, a.getString(R.string.row_auto), a.getString(autoNames[mode]), v -> {
            st.setAutoMode(AutoMode.next(st.autoMode()));
            if (AutoMode.checks(st.autoMode())) CheckJob.schedule(a);
            if (AutoMode.installsAlone(st.autoMode(), Ota.T.install.installsAfterRestart)) IdleInstall.schedule(a);
            else IdleInstall.cancel(a);
        }, true), Ui.match());
        // only an edition with a beta channel shows the switch, only while it is on or a beta is published, and
        // not while an update is under way
        boolean beta = Ota.betaAvailable() && (Ota.betaOn() || st.betaPublished()) && !channelLocked(st.state());
        View betaRow = null;
        if (beta) {
            betaRow = Ui.row(a, a.getString(R.string.row_beta),
                    a.getString(Ota.betaOn() ? R.string.beta_on : R.string.beta_off), v -> actions.toggleBeta());
            set.addView(betaRow, Ui.match());
        }
        set.addView(Ui.row(a, a.getString(R.string.row_usb), "", v -> actions.checkUsb()), Ui.match());
        int p = Ui.px(a, Space.PAGE_PAD_H_UPDATER_SIDE);
        boolean stats = Stats.configured();
        int autoHint = AutoMode.installsAlone(mode, Ota.T.install.installsAfterRestart) ? R.string.auto_hint_install
                : R.string.auto_hint;
        int[] hints = beta ? (stats ? new int[] {autoHint, R.string.beta_hint, R.string.stats_hint}
                        : new int[] {autoHint, R.string.beta_hint})
                : (stats ? new int[] {autoHint, R.string.stats_hint} : new int[] {autoHint});
        for (int i = 0; i < hints.length; i++) {
            TextView hint = Ui.text(a, a.getString(hints[i]), Ui.HINT, Ui.QUIET);
            hint.setPadding(p, Ui.px(a, Space.ROW_PAD_V_UPDATER_SIDE), p, Ui.px(a, i == hints.length - 1 ? Space.ROW_PAD_V : Space.ROW_PAD_V_UPDATER_SIDE));
            set.addView(hint);
        }
        right.addView(set, Ui.match());

        TextView h = Ui.text(a, a.getString(R.string.about_header), Ui.HEAD, Ui.DIM);
        right.addView(h, Ui.margins(Ui.wrap(), Ui.px(a, Space.ICON_GAP_UPDATER_SIDE), Ui.px(a, Space.TEXT_GAP_UPDATER_SIDE), 0, Ui.px(a, Space.TEXT_GAP)));
        LinearLayout ab = Ui.card(a);
        ab.addView(Ui.row(a, a.getString(R.string.about_version), "Lumen OS " + Ota.currentVersion(), null), Ui.match());
        String build = Ota.buildId().isEmpty() ? Ota.prop("ro.build.display.id") : Ota.buildId();
        ab.addView(Ui.row(a, a.getString(R.string.about_build), build, null, true), Ui.match());
        ab.addView(Ui.row(a, a.getString(R.string.about_author), Ota.AUTHOR, null), Ui.match());
        ab.addView(Ui.row(a, a.getString(R.string.about_project), "github.com/" + Ota.REPO, null, true), Ui.match());
        LinearLayout qrRow = new LinearLayout(a);
        qrRow.setOrientation(LinearLayout.HORIZONTAL);
        qrRow.setGravity(Gravity.CENTER_VERTICAL);
        qrRow.setPadding(p, Ui.px(a, Space.ROW_PAD_V_UPDATER_QR_ROW), p, Ui.px(a, Space.ROW_PAD_V));
        int qs = Ui.px(a, Size.QR_SIDE);
        qrRow.addView(new QrView(a, Ota.PROJECT_URL).corner(org.lumen.ui.theme.Ui.pxf(a, org.lumen.ui.theme.Theme.Radius.CARD)), new LinearLayout.LayoutParams(qs, qs));
        TextView scan = Ui.text(a, a.getString(R.string.about_scan), Ui.HINT, Ui.DIM);
        qrRow.addView(scan, Ui.margins(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                Ui.px(a, Space.SECTION_GAP_UPDATER_SIDE), 0, 0, 0));
        ab.addView(qrRow, Ui.match());
        ab.addView(Ui.link(a, a.getString(R.string.about_licenses), v -> actions.showLicenses()), Ui.match());
        right.addView(ab, Ui.match());
        return betaRow;
    }

    /** While an update is downloaded, installed or waits for the restart the channel stays (the row is hidden). */
    static boolean channelLocked(UpdateState s) {
        return s == UpdateState.DOWNLOADING || s == UpdateState.PAUSED || s == UpdateState.DOWNLOADED
                || s == UpdateState.INSTALLING || s == UpdateState.READY;
    }
}
