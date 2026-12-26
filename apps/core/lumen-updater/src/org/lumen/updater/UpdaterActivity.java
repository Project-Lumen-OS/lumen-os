// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.os.Bundle;
import android.os.PowerManager;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONException;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme.Space;

import java.io.File;
import java.util.Locale;

/**
 * "Lumen OS update" (TvSettings > About, android.settings.SYSTEM_UPDATE_SETTINGS). Left: the update
 * itself, one screen per state; right: settings and the About block (version, build, author,
 * project page with QR, licenses). Views are rebuilt only when the screen changes; progress is
 * updated in place. The Lumen theme on screen (Песок or dark, followed live) and one focus language
 * ({@link PillButton}): the main button comes first, rests as an accent outline and takes the focus when the screen
 * opens; only the focused button or row is filled.
 */
public final class UpdaterActivity extends Activity {
    private UpdaterScreen screen = UpdaterScreen.MAIN;
    private LinearLayout left, right;
    private String renderedKey = "";
    private UpdatePage page;
    private View betaRow, wantFocus;
    private LinearLayout root;
    private ThemeFade theme;
    private final Runnable onChange = this::refresh;
    private volatile boolean working;
    /** Lumen OS Live's request for the stock system (LiveNext) was refused or not answered: said on the NEWER screen */
    private volatile boolean nextFailed;
    /** Lumen OS Live (LiveScreen): the check runs, a download or an install never does */
    private boolean live;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        live = Ota.T.dsuHandover && Dsu.running();   // Lumen OS Live: the check, never a download (LiveScreen)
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
        } else if (s != UpdateState.READY && s != UpdateState.CHECKING && !Shown.preparing(s, st.installQueued())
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
    private void bg(Runnable r) {
        if (working) return;
        working = true;
        new Thread(() -> {
            try {
                r.run();
            } finally {
                working = false;
                runOnUiThread(this::refresh);
            }
        }, "updater-ui").start();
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
        UpdateManifest.Pkg shown = pkg();
        Store.get(this).setConfirmedSha(shown != null ? shown.sha256 : "");
        bg(() -> {
            Store st = Store.get(this);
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
        if (working) return;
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

    // ------------------------------------------------------------------ rendering
    private UpdateManifest manifest() {
        try {
            String j = Store.get(this).manifestJson();
            return j.isEmpty() ? null : new UpdateManifest(j);
        } catch (JSONException e) {
            return null;
        }
    }

    private UpdateManifest.Pkg pkg() {
        try {
            String j = Store.get(this).packageJson();
            return j.isEmpty() ? null : UpdateManifest.Pkg.parse(j);
        } catch (JSONException e) {
            return null;
        }
    }

    private String str(String res, String arg) {
        int id = getResources().getIdentifier(res, "string", getPackageName());
        if (id == 0) return res;
        String s = getString(id);
        if (!s.contains("%1$")) return s;
        // a text with a second placeholder takes the stored argument split in two (Preflight.formatArgs)
        return String.format(Locale.getDefault(), s.replace("%1$d", "%1$s"), Preflight.formatArgs(arg, s.contains("%2$") ? 2 : 1));
    }

    /** The explanation under a block title: the string &lt;res&gt;_body when the app has one (blk_merge, blk_vendor). */
    private boolean hasBody(String res) {
        return getResources().getIdentifier(res + "_body", "string", getPackageName()) != 0;
    }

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
            case CONSENT: focus = renderConsent(); break;
            case LICENSES: focus = renderLicenses(); break;
            default: focus = renderMain(st, s);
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

    private View renderMain(Store st, UpdateState s) {
        page.brand();
        UpdateManifest m = manifest();
        UpdateManifest.Pkg p = pkg();
        String ver = m != null ? m.version : "";
        LinearLayout row;
        if (live) {
            LiveScreen v = LiveScreen.of(s);
            if (v == LiveScreen.NEWER || v == LiveScreen.CURRENT) return renderLive(st, v, m);
        }
        // the install job's last check and preparation: the install, never the offer it passes through (Shown)
        if (Shown.preparing(s, st.installQueued())) return renderInstalling(st, ver);
        switch (s) {
            case CHECKING:
                page.title(getString(R.string.status_checking));
                page.addProgress(false);
                return null;
            case AVAILABLE:
            case PAUSED:
            case DOWNLOADED: {
                page.title(getString(R.string.avail_title, ver));
                if (p != null) {
                    String size = Formatter.formatShortFileSize(this, p.size);
                    page.body(getString(p.isDelta() ? R.string.avail_size_delta : R.string.avail_size_full, size), Ui.DIM);
                    // the whole system after the small update failed here: say why it is that big now
                    if (!p.isDelta() && m != null
                            && DeltaRule.refusedFits(m, Ota.buildId(), Ota.currentVersionCode(), st.refusedDeltas())) {
                        page.body(getString(R.string.avail_full_after_delta), Ui.DIM);
                    }
                    // the file's sha256 before the button (version, what is new and the hash first)
                    page.body(getString(R.string.avail_sha256, p.sha256), Ui.DIM);
                }
                if (s == UpdateState.PAUSED) {
                    page.addProgress(true);
                    page.progressSays(R.string.dl_paused);
                }
                if (m != null && Preflight.blobsMissing(m)) page.body(getString(R.string.warn_blobs), Ui.WARN);
                // the buttons before the notes: a long changelog never pushes them off the screen
                row = page.buttons();
                if (s == UpdateState.PAUSED) {
                    page.addButton(row, R.string.btn_resume, PillButton.Role.PRIMARY, R.drawable.lumen_ic_play,
                            v -> UpdateService.start(this, UpdateService.ACTION_DOWNLOAD, false));
                    page.addButton(row, R.string.btn_cancel, PillButton.Role.DESTRUCTIVE,
                            v -> UpdateService.start(this, UpdateService.ACTION_CANCEL, false));
                } else {
                    page.addButton(row, s == UpdateState.DOWNLOADED ? R.string.btn_install : R.string.btn_download_install,
                            PillButton.Role.PRIMARY, R.drawable.lumen_ic_install, v -> install());
                    page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, v -> finish());
                }
                View first = page.firstFocus();
                if (m != null) page.changelog(m);
                return first;
            }
            case DOWNLOADING:
                page.title(getString(R.string.dl_title, ver));
                page.addProgress(true);
                row = page.buttons();
                page.addButton(row, R.string.btn_pause, PillButton.Role.SECONDARY, R.drawable.lumen_ic_pause,
                        v -> UpdateService.start(this, UpdateService.ACTION_PAUSE, false));
                page.addButton(row, R.string.btn_cancel, PillButton.Role.DESTRUCTIVE,
                        v -> UpdateService.start(this, UpdateService.ACTION_CANCEL, false));
                View f = page.firstFocus();
                if (m != null) page.changelog(m);
                return f;
            case INSTALLING:
                return renderInstalling(st, ver);
            case READY:
                if (Ota.T.install.installsAfterRestart) {
                    // READY lasts only the seconds between the BCB and the restart into the recovery, which
                    // installs the update: nothing to press (a plain restart here would skip the install)
                    page.title(getString(R.string.ready_title_recovery));
                    page.body(getString(R.string.ready_body_recovery, ver), Ui.TEXT);
                    return null;
                }
                page.title(getString(R.string.ready_title));
                page.body(getString(R.string.ready_body, ver), Ui.TEXT);
                page.body(getString(R.string.ready_later_note), Ui.DIM);
                row = page.buttons();
                page.addButton(row, R.string.btn_restart_now, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> reboot());
                page.addButton(row, R.string.btn_restart_later, PillButton.Role.SECONDARY, v -> finish());
                page.addButton(row, R.string.btn_cancel_update, PillButton.Role.DESTRUCTIVE,
                        v -> UpdateService.start(this, UpdateService.ACTION_REVERT, false));
                page.stack(row);                              // three actions
                return page.firstFocus();
            case ERROR:
                return renderError(st);
            default:
                return renderIdle(st);
        }
    }

    /**
     * The install, also while it prepares (Shown.preparing; updateDynamic lets the bar glide with its own words): the
     * progress, the note of a second try (ApplyEnd), the hint, then Close and Cancel. The install goes on with the
     * screen closed; Cancel throws it away and never has the focus first.
     */
    private View renderInstalling(Store st, String ver) {
        page.title(getString(R.string.inst_title, ver));
        page.addProgress(true);
        UpdateManifest.Pkg p = pkg();
        if (p != null && st.applyFailures(p.sha256) > 0) page.body(getString(R.string.inst_retry), Ui.TEXT);
        page.body(getString(R.string.inst_hint), Ui.DIM);
        LinearLayout row = page.buttons();
        page.addButton(row, R.string.btn_close, PillButton.Role.SECONDARY, v -> finish());
        page.addButton(row, R.string.btn_cancel, PillButton.Role.DESTRUCTIVE,
                v -> UpdateService.start(this, UpdateService.ACTION_CANCEL, false));
        return page.firstFocus();
    }

    /**
     * Lumen OS Live (LiveScreen): a newer version and the way it comes (through the stock system: Restart and reinstall
     * leaves the request there, LiveNext), or the version it runs with the check button; "Install permanently" beside
     * it. No download or install button.
     */
    private View renderLive(Store st, LiveScreen v, UpdateManifest m) {
        LinearLayout row;
        if (v == LiveScreen.NEWER) {
            String nv = m != null ? m.version : "";
            page.title(getString(R.string.avail_title, nv));
            // the version this Lumen OS Live runs, beside the newer one (users ask: "show the
            // current version a unit has")
            page.body(getString(R.string.status_version, Ota.currentVersion()), Ui.DIM);
            // one button: the request for the stock system and the restart; the Lumen OS Live app there prepares that
            // build in place of this one (apps and settings kept when the projector can). The way by hand stays below
            // (an app older than 1.0.16 does not read the request)
            boolean next = LiveNext.ok(nv);
            if (next) page.body(getString(R.string.live_next_body, nv), Ui.TEXT);
            if (next && nextFailed) page.body(getString(R.string.live_next_failed), Ui.WARN);
            page.body(getString(R.string.live_newer_body), next ? Ui.DIM : Ui.TEXT);
            row = page.buttons();
            if (next) page.addButton(row, getString(R.string.btn_live_next, nv), PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, b -> liveNext(nv));
            liveInstall(row);
            page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, b -> finish());
            if (next) page.stack(row);                        // a long label with the version
            View first = page.firstFocus();
            if (m != null) page.changelog(m);
            return first;
        }
        page.title(getString(R.string.status_up_to_date));
        page.body(getString(R.string.status_version, Ota.currentVersion()), Ui.TEXT);
        page.body(getString(R.string.live_note), Ui.TEXT);
        lastCheck(st);
        row = page.buttons();
        page.addButton(row, R.string.btn_check, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, b -> check());
        liveInstall(row);
        return page.firstFocus();
    }

    private void lastCheck(Store st) {
        long at = st.lastCheck();
        page.body(at > 0 ? getString(R.string.status_checked, DateUtils.formatSameDayTime(at, System.currentTimeMillis(),
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)) : getString(R.string.status_never_checked), Ui.DIM);
    }

    /** "Install permanently": the in-Live installer, when the image has it */
    private void liveInstall(LinearLayout row) {
        if (Dsu.installer(this)) {
            page.addButton(row, R.string.btn_live_install, PillButton.Role.SECONDARY, R.drawable.lumen_ic_install, b -> Dsu.openInstaller(this));
        }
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

    /** The result after the last restart, "" when there is none or it was recorded on another build. */
    private static String result(Store st) {
        String res = st.lastResult();
        return Outcome.resultStale(res, st.lastResultBuild(), Ota.buildId()) ? "" : res;   // BootReceiver drops it too
    }

    private View renderIdle(Store st) {
        String res = result(st);
        if (res.startsWith("unhealthy:")) {
            renderProblem(res.substring(10), st.lastWhy());
        } else if ("unhealthy".equals(Ota.prop("sys.lumen.ota"))) {
            // the gate's verdict came before CheckJob's look (or the result was dismissed): say it anyway
            renderProblem(Ota.currentVersion(), Ota.prop("sys.lumen.ota.why"));
        } else if (res.startsWith("ok:")) {
            page.title(getString(R.string.done_ok_title, res.substring(3)));
        } else if (res.startsWith("rollback:")) {
            page.title(getString(R.string.done_rollback_title));
            page.body(getString(R.string.done_rollback_body, res.substring(9)), Ui.TEXT);
        } else {
            page.title(getString(R.string.status_up_to_date));
        }
        page.body(getString(R.string.status_version, Ota.currentVersion()), Ui.TEXT);
        lastCheck(st);
        LinearLayout row = page.buttons();
        page.addButton(row, R.string.btn_check, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> check());
        return page.firstFocus();
    }

    /**
     * The update runs, but the boot gate's check after it failed (lumen_ota.sh: unhealthy, no rollback
     * possible any more): what was found in plain words, the rescue hint with a QR code to the guide, and
     * the gate's own words for support.
     */
    private void renderProblem(String version, String why) {
        page.title(getString(R.string.done_unhealthy_title, version));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, getString(R.string.done_unhealthy_body, BootReceiver.problemText(this, why)),
                Ui.BODY, Ui.TEXT), Ui.match());
        col.addView(Ui.text(this, getString(R.string.done_rescue_scan), Ui.BODY, Ui.DIM),
                Ui.margins(Ui.match(), 0, Ui.px(this, Space.SECTION_GAP_UPDATER_PROBLEM), 0, 0));
        GateReason kind = Outcome.why(why);
        if (kind != GateReason.NONE && kind != GateReason.OTHER) {   // OTHER: already in the sentence
            col.addView(Ui.text(this, getString(R.string.done_details, why.trim()), Ui.BODY, Ui.DIM),
                    Ui.margins(Ui.match(), 0, Ui.px(this, Space.SECTION_GAP_UPDATER_PROBLEM), 0, 0));
        }
        page.withCode(col, "ru".equals(Locale.getDefault().getLanguage()) ? Ota.GUIDE_RESCUE_RU : Ota.GUIDE_RESCUE_EN, Ui.px(this, Space.ROW_GAP_UPDATER_PROBLEM));
    }

    private View renderError(Store st) {
        String res = st.errorRes(), arg = st.errorArg();
        LinearLayout row;
        if ("blk_vbmeta_title".equals(res)) {
            page.title(getString(R.string.blk_vbmeta_title));
            page.withCode(Ui.text(this, getString(R.string.blk_vbmeta_body), Ui.BODY, Ui.TEXT),
                    "ru".equals(Locale.getDefault().getLanguage()) ? Ota.GUIDE_VBMETA_RU : Ota.GUIDE_VBMETA_EN, 0);
            row = page.buttons();
            page.addButton(row, R.string.btn_retry, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> retry());
            page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, v -> finish());
            return page.firstFocus();
        }
        page.title(str(res, arg));
        if (hasBody(res)) page.body(str(res + "_body", arg), Ui.DIM);
        row = page.buttons();
        page.addButton(row, R.string.btn_retry, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> retry());
        page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, v -> finish());
        return page.firstFocus();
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

    private View renderConsent() {
        page.brand();
        if (Ota.T.install.installsAfterRestart) {
            page.title(getString(R.string.consent_title_recovery));
            page.body(getString(R.string.consent_body_recovery), Ui.TEXT);
        } else {
            page.title(getString(R.string.consent_title));
            page.body(getString(R.string.consent_body), Ui.TEXT);
        }
        LinearLayout row = page.buttons();
        // the user asked to install a moment ago: the main button first and focused (the focus on
        // Not now beside a blue Allow looked like Allow was chosen, and OK said Not now)
        page.addButton(row, R.string.consent_allow, PillButton.Role.PRIMARY, R.drawable.lumen_ic_install, v -> {
            Store st = Store.get(this);
            st.setFirmwareConsent(true);
            screen = UpdaterScreen.MAIN;
            startInstall(st.state());
            refresh();
        });
        page.addButton(row, R.string.consent_deny, PillButton.Role.SECONDARY, v -> {
            screen = UpdaterScreen.MAIN;
            refresh();
        });
        return page.firstFocus();
    }

    private View renderLicenses() {
        page.brand();
        page.title(getString(R.string.about_licenses));
        // Google's terms only where Google apps are installed (Lumen OS without Google has none)
        boolean gms = false;
        try {
            getPackageManager().getPackageInfo("com.google.android.gms",
                    android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
            gms = true;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // an image without Google
        }
        int[] ids = gms ? new int[] {R.string.lic_lumen, R.string.lic_aosp, R.string.lic_gapps, R.string.lic_thirdparty,
                R.string.lic_icons, R.string.lic_full, R.string.lic_disclaimer}
                : new int[] {R.string.lic_lumen, R.string.lic_aosp, R.string.lic_thirdparty, R.string.lic_icons,
                R.string.lic_full, R.string.lic_disclaimer};
        for (int id : ids) page.body(getString(id), id == R.string.lic_disclaimer ? Ui.DIM : Ui.TEXT);
        if (left.getParent() instanceof ScrollView) ((ScrollView) left.getParent()).scrollTo(0, 0);
        return null;   // BACK returns; focus stays on the Licenses row
    }

}
