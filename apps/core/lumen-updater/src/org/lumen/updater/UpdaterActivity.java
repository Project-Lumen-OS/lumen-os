// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONException;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.theme.Theme.Space;

import java.io.File;
import java.util.Locale;

/**
 * "Lumen OS update" (TvSettings > About, android.settings.SYSTEM_UPDATE_SETTINGS). Left: the update
 * itself, one screen per state; right: settings and the About block (version, build, author,
 * project page with QR, licenses). Views are rebuilt only when the screen changes; progress is
 * updated in place. The Lumen theme on screen (Песок or dark, followed live) and one focus language
 * (PillButton): the main button comes first, rests as an accent outline and takes the focus when the screen
 * opens; only the focused button or row is filled. What stands there in each state is {@link UpdateScreens}; this class does what is pressed.
 */
public final class UpdaterActivity extends Activity {
    private UpdaterScreen screen = UpdaterScreen.MAIN;
    private LinearLayout left, right;
    private String renderedKey = "";
    private UpdatePage page;
    private UpdateScreens screens;
    private View betaRow, wantFocus;
    private LinearLayout root;
    private ThemeFade theme;
    private final Runnable onChange = this::refresh;
    private boolean working;
    /** What was pressed while it works. */
    private Runnable waiting;
    /** Lumen OS Live's request for the stock system (LiveNext) was refused or not answered: said on the NEWER screen */
    private volatile boolean nextFailed;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        UpdateNotices.channel(this);
        Ui.init(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        int ph = Ui.px(this, Space.PAGE_PAD_H), pv = Ui.px(this, Space.PAGE_PAD_V_UPDATER);
        root.setPadding(ph, pv, ph, pv);
        left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        ScrollView ls = new ScrollView(this);
        int pad = Ui.px(this, Space.PAGE_PAD_H_UPDATER_A);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        left.setPadding(pad, pad, pad, pad);
        ls.setClipToPadding(false);
        ls.addView(left, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView rs = new ScrollView(this);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        right.setPadding(pad, pad, pad, pad);
        rs.setClipToPadding(false);
        rs.addView(right, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.4f);
        lp.setMarginEnd(Ui.px(this, Space.PAGE_PAD_H));
        root.addView(ls, lp);
        root.addView(rs, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.setBackground(Ui.page());
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.BG));
        setContentView(root);
        page = new UpdatePage(this, left);
        // Lumen OS Live: the check runs, a download or an install never does (LiveScreen)
        screens = new UpdateScreens(this, page, Ota.T.dsuHandover && Dsu.running(), new Presses());
        theme = ThemeFade.activity(this, this::restyle);
        handleIntent(getIntent());
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (theme != null) theme.start();
    }

    @Override
    protected void onStop() {
        if (theme != null) theme.stop();
        super.onStop();
    }

    /** The theme changed (lumen-ui ThemeFade): the palette is read again, the screen built anew, the focus kept. */
    private void restyle(org.lumen.ui.Palette p) {
        Ui.use(p);
        root.setBackground(Ui.page());
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.BG));
        int[] path = ThemeFade.focusPath(root);
        renderedKey = "";
        refresh();
        root.post(() -> ThemeFade.refocus(root, path));
    }

    @Override
    protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        handleIntent(i);
    }

    /** adb: am start -n org.lumen.updater/.UpdaterActivity --ez verify_only true  (test, read-only) */
    private void handleIntent(android.content.Intent i) {
        if (i != null && i.getBooleanExtra("verify_only", false)) {
            UpdateService.start(this, UpdateService.ACTION_VERIFY_ONLY, false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Store.listen(onChange);
        renderedKey = "";
        refresh();
        Store st = Store.get(this);
        UpdateState s = st.state();
        if (s == UpdateState.INSTALLING) {
            UpdateService.start(this, UpdateService.ACTION_WATCH, false);
        } else if (!working && s != UpdateState.READY && s != UpdateState.CHECKING && !Shown.preparing(s, st.installQueued())
                && autoCheckDue()) {
            // every opening reads the manifests again, also with an offer found, downloading, paused or downloaded,
            // so the screen never shows an older build than the newest published one; a result after a restart stays;
            // an install that prepares checks right before it starts by itself (Newest.beforeInstall)
            bg(() -> Checker.check(this));
        }
    }

    /** At most one automatic check a minute (monotonic clock: the network time may still be wrong right after boot). */
    private static long sAutoCheck = -1;

    private static boolean autoCheckDue() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (sAutoCheck >= 0 && now - sAutoCheck < 60 * 1000L) return false;
        sAutoCheck = now;
        return true;
    }

    @Override
    protected void onPause() {
        Store.unlisten(onChange);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (screen != UpdaterScreen.MAIN) {
            screen = UpdaterScreen.MAIN;
            refresh();
            return;
        }
        Store st = Store.get(this);
        if (!st.lastResult().isEmpty()) st.setLastResult("");
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ actions
    /** Work off the main thread, one after the other: a press during the check of the opening screen waits for its end, the newest press alone. */
    private void bg(Runnable r) {
        if (working) {
            waiting = () -> bg(r);
            return;
        }
        working = true;
        new Thread(() -> {
            try {
                r.run();
            } finally {
                runOnUiThread(this::worked);
            }
        }, "updater-ui").start();
    }

    private void worked() {
        working = false;
        Runnable next = waiting;
        waiting = null;
        if (next != null && !isFinishing()) next.run();
        refresh();
    }

    private void check() {
        Store.get(this).setLastResult("");
        bg(() -> Checker.check(this));
    }

    private void checkUsb() {
        bg(() -> {
            CheckResult r = Checker.checkUsb(this);
            if (r.outcome == CheckOutcome.ERROR && "usb_none".equals(r.res)) {
                Store.get(this).setError("usb_none", "");
            }
        });
    }

    /**
     * "Download and install" / "Install now": the user's word for the package this screen shows (its version, notes and
     * sha256; UpdateService installs nothing else, Newest.confirmed), preflight first, then the one-time consent.
     */
    private void install() {
        UpdateManifest.Pkg shown = UpdateScreens.offered(Store.get(this));
        Store.get(this).setConfirmedSha(shown != null ? shown.sha256 : "");
        bg(() -> {
            Store st = Store.get(this);
            if (st.packageJson().isEmpty()) return;          // the check that ran at the press has taken the offer away
            UpdateState before = st.state();
            Preflight.Block b = Preflight.install(this);
            if (b != null) {
                st.setError(b.res, b.arg);
                return;
            }
            if (!st.firmwareConsent()) {
                runOnUiThread(() -> {
                    screen = UpdaterScreen.CONSENT;
                    refresh();
                });
                return;
            }
            startInstall(before);
        });
    }

    private void startInstall(UpdateState before) {
        if (before == UpdateState.DOWNLOADED) {
            UpdateService.start(this, UpdateService.ACTION_INSTALL, false);
        } else {
            UpdateService.start(this, UpdateService.ACTION_DOWNLOAD, true);
        }
    }

    private void retry() {
        Store st = Store.get(this);
        if (st.packageJson().isEmpty()) {
            check();
            return;
        }
        try {
            UpdateManifest.Pkg p = UpdateManifest.Pkg.parse(st.packageJson());
            File src = Ota.payload(this, st, p);
            boolean have = src.isFile() && src.length() == p.size
                    && (!Ota.T.install.needsMetadata(p) || Ota.metadata(this, p).isFile());
            st.setState(have ? UpdateState.DOWNLOADED : UpdateState.AVAILABLE);
        } catch (JSONException e) {
            check();
        }
    }

    /**
     * "Beta updates" on or off: drop an offer that is not downloaded yet and check again. On reads the stable and
     * the beta manifest and offers the higher version (Channels), so stable updates keep coming while no beta is
     * published. Turning it off never downgrades: the stable channel is offered only once its version_code is
     * above the installed one (Preflight.applicable), until then the check says up to date.
     */
    private void toggleBeta() {
        if (working) {
            waiting = this::toggleBeta;
            return;
        }
        Store st = Store.get(this);
        if (UpdateSide.channelLocked(st.state())) return;
        st.setBeta(!Ota.betaOn());
        Ota.deleteFiles(this);
        st.clearOffer();
        st.setState(UpdateState.IDLE);
        check();
    }

    private void reboot() {
        PowerManager pm = getSystemService(PowerManager.class);
        pm.reboot(Ota.REBOOT_REASON);
    }

    /** "Restart and reinstall with VERSION" (LiveNext): the request for the stock system, then the restart only after
     *  the gate's ok; otherwise the screen says it failed and the way by hand stays */
    private void liveNext(String version) {
        bg(() -> {
            LiveNext.Result r = LiveNext.ask(Ota.PROPS, Ota.CLOCK, version);
            nextFailed = r != LiveNext.Result.OK;
            if (r == LiveNext.Result.OK) reboot();
        });
    }

    // ------------------------------------------------------------------ rendering
    private void refresh() {
        Store st = Store.get(this);
        UpdateState s = st.state();
        String key = screen + "|" + s + "|" + Shown.preparing(s, st.installQueued()) + "|" + st.errorRes() + "|"
                + st.errorArg() + "|" + st.lastResult() + "|" + st.autoMode() + "|" + Ota.betaOn()
                + "|" + working + "|" + nextFailed + "|" + Locale.getDefault();
        if (key.equals(renderedKey)) {
            page.showProgress(st);
            return;
        }
        renderedKey = key;
        // a toggle keeps the focus on its row, also when the next rebuild comes before the posted requestFocus
        boolean betaFocus = betaRow != null && (betaRow.hasFocus() || wantFocus == betaRow);
        page.clear();
        View focus;
        switch (screen) {
            case CONSENT: focus = screens.consent(); break;
            case LICENSES: focus = screens.licenses(); break;
            default: focus = screens.main(st, s, nextFailed);
        }
        renderSide(st);
        page.showProgress(st);
        if (betaFocus && betaRow != null) focus = betaRow;
        View f = wantFocus = focus;
        if (f != null) f.post(() -> {
            f.requestFocus();
            if (wantFocus == f) wantFocus = null;
        });
    }

    /** Settings and About, on the right; what they ask for is done here. */
    private void renderSide(Store st) {
        right.removeAllViews();
        betaRow = UpdateSide.fill(this, right, st, new UpdateSide.Actions() {
            @Override public void toggleBeta() { UpdaterActivity.this.toggleBeta(); }

            @Override public void checkUsb() { UpdaterActivity.this.checkUsb(); }

            @Override public void showLicenses() {
                screen = UpdaterScreen.LICENSES;
                refresh();
            }
        });
    }

    /** What the buttons of the left side do. */
    private final class Presses implements UpdateScreens.Actions {
        @Override public void check() { UpdaterActivity.this.check(); }

        @Override public void install() { UpdaterActivity.this.install(); }

        @Override public void retry() { UpdaterActivity.this.retry(); }

        @Override public void reboot() { UpdaterActivity.this.reboot(); }

        @Override public void liveNext(String version) { UpdaterActivity.this.liveNext(version); }

        @Override public void consent(boolean given) {
            screen = UpdaterScreen.MAIN;
            if (given) {
                Store st = Store.get(UpdaterActivity.this);
                st.setFirmwareConsent(true);
                startInstall(st.state());
            }
            refresh();
        }
    }
}
