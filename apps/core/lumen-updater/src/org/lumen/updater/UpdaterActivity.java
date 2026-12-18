// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.os.Bundle;
import android.os.PowerManager;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;
import org.lumen.qr.QrView;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Space;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.lumen.ui.theme.Theme.Size;

/**
 * "Lumen OS update" (TvSettings > About, android.settings.SYSTEM_UPDATE_SETTINGS). Left: the update
 * itself, one screen per state; right: settings and the About block (version, build, author,
 * project page with QR, licenses). Views are rebuilt only when the screen changes; progress is
 * updated in place. The Lumen theme on screen (Песок or dark, followed live) and one focus language
 * ({@link ButtonLook}): the main button comes first, rests as an accent outline and takes the focus when the screen
 * opens; only the focused button or row is filled.
 */
public final class UpdaterActivity extends Activity {
    private UpdaterScreen screen = UpdaterScreen.MAIN;
    private LinearLayout left, right;
    private String renderedKey = "";
    private Ui.ProgressLine progress;
    private View betaRow, wantFocus;
    private TextView progressText, etaText, figure;
    private LinearLayout root;
    private ThemeFade theme;
    /** The buttons of the screen being built, in their order, with their roles (ButtonLook.defaultFocus). */
    private final List<View> rowButtons = new ArrayList<>();
    private final List<ButtonLook.Role> rowRoles = new ArrayList<>();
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
        UpdateService.channel(this);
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
            File src = UpdateService.payloadSource(this, st, p);
            boolean have = src.isFile() && src.length() == p.size
                    && (!Ota.T.install.needsMetadata(p) || UpdateService.metaFile(this, p).isFile());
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
        if (betaLocked(st.state())) return;
        st.setBeta(!Ota.betaOn());
        UpdateService.deleteFiles(this);
        st.clearOffer();
        st.setState(UpdateState.IDLE);
        check();
    }

    /** While an update is downloaded, installed or waits for the restart the channel stays (the row is hidden). */
    private static boolean betaLocked(UpdateState s) {
        return s == UpdateState.DOWNLOADING || s == UpdateState.PAUSED || s == UpdateState.DOWNLOADED
                || s == UpdateState.INSTALLING || s == UpdateState.READY;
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
            updateDynamic(st);
            return;
        }
        renderedKey = key;
        // a toggle keeps the focus on its row, also when the next rebuild comes before the posted requestFocus
        boolean betaFocus = betaRow != null && (betaRow.hasFocus() || wantFocus == betaRow);
        left.removeAllViews();
        progress = null;
        progressText = null;
        etaText = null;
        figure = null;
        View focus;
        switch (screen) {
            case CONSENT: focus = renderConsent(); break;
            case LICENSES: focus = renderLicenses(); break;
            default: focus = renderMain(st, s);
        }
        renderSide(st);
        updateDynamic(st);
        if (betaFocus && betaRow != null) focus = betaRow;
        View f = wantFocus = focus;
        if (f != null) f.post(() -> {
            f.requestFocus();
            if (wantFocus == f) wantFocus = null;
        });
    }

    private void brand() {
        left.addView(Ui.brand(this), Ui.margins(Ui.wrap(), 0, 0, 0, Ui.px(this, Space.TEXT_GAP_UPDATER_BRAND)));
    }

    private TextView title(CharSequence s) {
        TextView t = Ui.text(this, s, Ui.TITLE, Ui.TEXT);
        left.addView(t, Ui.margins(Ui.match(), 0, 0, 0, Ui.px(this, Space.TEXT_GAP_UPDATER_TITLE)));
        return t;
    }

    private TextView body(CharSequence s, int color) {
        TextView t = Ui.text(this, s, Ui.BODY, color);
        left.addView(t, Ui.margins(Ui.match(), 0, 0, 0, Ui.px(this, Space.TEXT_GAP_UPDATER_BODY)));
        return t;
    }

    private LinearLayout buttons() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        int p = Ui.px(this, Space.BUTTON_PAD_H_UPDATER_BUTTONS);
        row.setPadding(0, p, 0, p);
        left.addView(row, Ui.margins(Ui.match(), 0, Ui.px(this, Space.ROW_GAP), 0, 0));
        rowButtons.clear();
        rowRoles.clear();
        return row;
    }

    private TextView addButton(LinearLayout row, int label, ButtonLook.Role role, View.OnClickListener l) {
        return addButton(row, label, role, 0, l);
    }

    /** A button of the row (one focus language, ButtonLook); {@code icon} 0 = none. */
    private TextView addButton(LinearLayout row, int label, ButtonLook.Role role, int icon, View.OnClickListener l) {
        return addButton(row, getString(label), role, icon, l);
    }

    private TextView addButton(LinearLayout row, String label, ButtonLook.Role role, int icon, View.OnClickListener l) {
        TextView b = Ui.button(this, label, role, icon, l);
        row.addView(b, Ui.margins(Ui.wrap(), 0, 0, Ui.px(this, Space.ITEM_GAP_UPDATER_BUTTON), 0));
        rowButtons.add(b);
        rowRoles.add(role);
        return b;
    }

    /** The button that takes the focus when the screen opens (ButtonLook.defaultFocus: never a destructive one). */
    private View firstFocus() {
        int i = ButtonLook.defaultFocus(rowRoles.toArray(new ButtonLook.Role[0]));
        return i < 0 ? null : rowButtons.get(i);
    }

    /**
     * The progress block: the big figure (per cent) beside the bytes and speed over the time left, then the bar. While
     * checking only the gliding bar.
     */
    private void addProgress(boolean withFigure) {
        if (withFigure) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.BOTTOM);
            figure = Ui.text(this, "", Ui.FIGURE, Ui.TEXT);
            figure.setTextDirection(View.TEXT_DIRECTION_LTR);   // digits and the per cent sign stay in reading order
            line.addView(figure, Ui.wrap());
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            progressText = Ui.text(this, "", Ui.BODY, Ui.DIM);
            etaText = Ui.text(this, "", Ui.BODY, Ui.TEXT);
            col.addView(progressText, Ui.match());
            col.addView(etaText, Ui.match());
            line.addView(col, Ui.margins(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    Ui.px(this, Space.ITEM_GAP_UPDATER_BUTTON), 0, 0, 0));
            left.addView(line, Ui.margins(Ui.match(), 0, Ui.px(this, Space.ROW_GAP_UPDATER_CHANGELOG), 0, 0));
        }
        progress = new Ui.ProgressLine(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(this, Space.SECTION_GAP));
        left.addView(progress, Ui.margins(lp, 0, Ui.px(this, withFigure ? Space.ROW_GAP_UPDATER_PROGRESS : Space.ROW_GAP), 0, 0));
    }

    private View renderMain(Store st, UpdateState s) {
        brand();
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
                title(getString(R.string.status_checking));
                addProgress(false);
                return null;
            case AVAILABLE:
            case PAUSED:
            case DOWNLOADED: {
                title(getString(R.string.avail_title, ver));
                if (p != null) {
                    String size = Formatter.formatShortFileSize(this, p.size);
                    body(getString(p.isDelta() ? R.string.avail_size_delta : R.string.avail_size_full, size), Ui.DIM);
                    // the whole system after the small update failed here: say why it is that big now
                    if (!p.isDelta() && m != null
                            && DeltaRule.refusedFits(m, Ota.buildId(), Ota.currentVersionCode(), st.refusedDeltas())) {
                        body(getString(R.string.avail_full_after_delta), Ui.DIM);
                    }
                    // the file's sha256 before the button (2026-12-15: version, what is new and the hash first)
                    body(getString(R.string.avail_sha256, p.sha256), Ui.DIM);
                }
                if (s == UpdateState.PAUSED) {
                    addProgress(true);
                    progressText.setText(R.string.dl_paused);
                }
                if (m != null && Preflight.blobsMissing(m)) body(getString(R.string.warn_blobs), Ui.WARN);
                // the buttons before the notes: a long changelog never pushes them off the screen
                row = buttons();
                if (s == UpdateState.PAUSED) {
                    addButton(row, R.string.btn_resume, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_play,
                            v -> UpdateService.start(this, UpdateService.ACTION_DOWNLOAD, false));
                    addButton(row, R.string.btn_cancel, ButtonLook.Role.DESTRUCTIVE,
                            v -> UpdateService.start(this, UpdateService.ACTION_CANCEL, false));
                } else {
                    addButton(row, s == UpdateState.DOWNLOADED ? R.string.btn_install : R.string.btn_download_install,
                            ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_install, v -> install());
                    addButton(row, R.string.btn_later, ButtonLook.Role.SECONDARY, v -> finish());
                }
                View first = firstFocus();
                if (m != null) changelog(m);
                return first;
            }
            case DOWNLOADING:
                title(getString(R.string.dl_title, ver));
                addProgress(true);
                row = buttons();
                addButton(row, R.string.btn_pause, ButtonLook.Role.SECONDARY, R.drawable.lumen_ic_pause,
                        v -> UpdateService.start(this, UpdateService.ACTION_PAUSE, false));
                addButton(row, R.string.btn_cancel, ButtonLook.Role.DESTRUCTIVE,
                        v -> UpdateService.start(this, UpdateService.ACTION_CANCEL, false));
                View f = firstFocus();
                if (m != null) changelog(m);
                return f;
            case INSTALLING:
                return renderInstalling(st, ver);
            case READY:
                if (Ota.T.install.installsAfterRestart) {
                    // READY lasts only the seconds between the BCB and the restart into the recovery, which
                    // installs the update: nothing to press (a plain restart here would skip the install)
                    title(getString(R.string.ready_title_recovery));
                    body(getString(R.string.ready_body_recovery, ver), Ui.TEXT);
                    return null;
                }
                title(getString(R.string.ready_title));
                body(getString(R.string.ready_body, ver), Ui.TEXT);
                body(getString(R.string.ready_later_note), Ui.DIM);
                row = buttons();
                row.setOrientation(LinearLayout.VERTICAL);    // three actions: stacked, any language fits
                row.setGravity(Gravity.START);
                addButton(row, R.string.btn_restart_now, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> reboot());
                addButton(row, R.string.btn_restart_later, ButtonLook.Role.SECONDARY, v -> finish());
                addButton(row, R.string.btn_cancel_update, ButtonLook.Role.DESTRUCTIVE,
                        v -> UpdateService.start(this, UpdateService.ACTION_REVERT, false));
                for (int i = 0; i < row.getChildCount(); i++) {
                    ((LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams()).bottomMargin = Ui.px(this, Space.SECTION_GAP_UPDATER_MAIN);
                }
                return firstFocus();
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
        title(getString(R.string.inst_title, ver));
        addProgress(true);
        UpdateManifest.Pkg p = pkg();
        if (p != null && st.applyFailures(p.sha256) > 0) body(getString(R.string.inst_retry), Ui.TEXT);
        body(getString(R.string.inst_hint), Ui.DIM);
        LinearLayout row = buttons();
        addButton(row, R.string.btn_close, ButtonLook.Role.SECONDARY, v -> finish());
        addButton(row, R.string.btn_cancel, ButtonLook.Role.DESTRUCTIVE,
                v -> UpdateService.start(this, UpdateService.ACTION_CANCEL, false));
        return firstFocus();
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
            title(getString(R.string.avail_title, nv));
            // the version this Lumen OS Live runs, beside the newer one (Discord TITAN 2026-12-13: "show the
            // current version a unit has")
            body(getString(R.string.status_version, Ota.currentVersion()), Ui.DIM);
            // one button: the request for the stock system and the restart; the Lumen OS Live app there prepares that
            // build in place of this one (apps and settings kept when the projector can). The way by hand stays below
            // (an app older than 1.0.16 does not read the request)
            boolean next = LiveNext.ok(nv);
            if (next) body(getString(R.string.live_next_body, nv), Ui.TEXT);
            if (next && nextFailed) body(getString(R.string.live_next_failed), Ui.WARN);
            body(getString(R.string.live_newer_body), next ? Ui.DIM : Ui.TEXT);
            row = buttons();
            if (next) {
                row.setOrientation(LinearLayout.VERTICAL);    // a long label with the version: stacked, any language fits
                row.setGravity(Gravity.START);
                addButton(row, getString(R.string.btn_live_next, nv), ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_refresh,
                        b -> liveNext(nv));
            }
            liveInstall(row);
            addButton(row, R.string.btn_later, ButtonLook.Role.SECONDARY, b -> finish());
            if (next) {
                for (int i = 0; i < row.getChildCount(); i++) {
                    ((LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams()).bottomMargin = Ui.px(this, Space.SECTION_GAP_UPDATER_MAIN);
                }
            }
            View first = firstFocus();
            if (m != null) changelog(m);
            return first;
        }
        title(getString(R.string.status_up_to_date));
        body(getString(R.string.status_version, Ota.currentVersion()), Ui.TEXT);
        body(getString(R.string.live_note), Ui.TEXT);
        long lc = st.lastCheck();
        body(lc > 0 ? getString(R.string.status_checked, DateUtils.formatSameDayTime(lc, System.currentTimeMillis(),
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)) : getString(R.string.status_never_checked), Ui.DIM);
        row = buttons();
        addButton(row, R.string.btn_check, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_refresh, b -> check());
        liveInstall(row);
        return firstFocus();
    }

    /** "Install permanently": the in-Live installer, when the image has it */
    private void liveInstall(LinearLayout row) {
        if (Dsu.installer(this)) {
            addButton(row, R.string.btn_live_install, ButtonLook.Role.SECONDARY, R.drawable.lumen_ic_install, b -> Dsu.openInstaller(this));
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
            title(getString(R.string.done_ok_title, res.substring(3)));
        } else if (res.startsWith("rollback:")) {
            title(getString(R.string.done_rollback_title));
            body(getString(R.string.done_rollback_body, res.substring(9)), Ui.TEXT);
        } else {
            title(getString(R.string.status_up_to_date));
        }
        body(getString(R.string.status_version, Ota.currentVersion()), Ui.TEXT);
        long lc = st.lastCheck();
        body(lc > 0 ? getString(R.string.status_checked, DateUtils.formatSameDayTime(lc, System.currentTimeMillis(),
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)) : getString(R.string.status_never_checked), Ui.DIM);
        LinearLayout row = buttons();
        addButton(row, R.string.btn_check, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> check());
        return firstFocus();
    }

    /**
     * The update runs, but the boot gate's check after it failed (lumen_ota_v1.sh: unhealthy, no rollback
     * possible any more): what was found in plain words, the rescue hint with a QR code to the guide, and
     * the gate's own words for support.
     */
    private void renderProblem(String version, String why) {
        title(getString(R.string.done_unhealthy_title, version));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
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
        box.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String url = "ru".equals(Locale.getDefault().getLanguage()) ? Ota.GUIDE_RESCUE_RU : Ota.GUIDE_RESCUE_EN;
        int s = Ui.px(this, Size.QR);
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(s, s);
        qp.setMarginStart(Ui.px(this, Space.ITEM_GAP_UPDATER_PROBLEM));     // the gap stays between text and code in RTL (Arabic)
        box.addView(new QrView(this, url).corner(org.lumen.ui.theme.Ui.pxf(this, org.lumen.ui.theme.Theme.Radius.CARD)), qp);
        left.addView(box, Ui.margins(Ui.match(), 0, 0, 0, Ui.px(this, Space.ROW_GAP_UPDATER_PROBLEM)));
    }

    private View renderError(Store st) {
        String res = st.errorRes(), arg = st.errorArg();
        LinearLayout row;
        if ("blk_vbmeta_title".equals(res)) {
            title(getString(R.string.blk_vbmeta_title));
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.HORIZONTAL);
            TextView t = Ui.text(this, getString(R.string.blk_vbmeta_body), Ui.BODY, Ui.TEXT);
            box.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String url = "ru".equals(Locale.getDefault().getLanguage()) ? Ota.GUIDE_VBMETA_RU : Ota.GUIDE_VBMETA_EN;
            QrView q = new QrView(this, url).corner(org.lumen.ui.theme.Ui.pxf(this, org.lumen.ui.theme.Theme.Radius.CARD));
            int s = Ui.px(this, Size.QR);
            box.addView(q, Ui.margins(new LinearLayout.LayoutParams(s, s), Ui.px(this, Space.ITEM_GAP_UPDATER_PROBLEM), 0, 0, 0));
            left.addView(box, Ui.match());
            row = buttons();
            addButton(row, R.string.btn_retry, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> retry());
            addButton(row, R.string.btn_later, ButtonLook.Role.SECONDARY, v -> finish());
            return firstFocus();
        }
        title(str(res, arg));
        if (hasBody(res)) body(str(res + "_body", arg), Ui.DIM);
        row = buttons();
        addButton(row, R.string.btn_retry, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> retry());
        addButton(row, R.string.btn_later, ButtonLook.Role.SECONDARY, v -> finish());
        return firstFocus();
    }

    /** The notes of the offer under the buttons: a card with its head; lines of the notes become a list. */
    private void changelog(UpdateManifest m) {
        String text = m.changelogFor(Locale.getDefault());
        if (text.isEmpty()) return;
        LinearLayout c = Ui.card(this);
        int p = Ui.px(this, Space.PAGE_PAD_H_UPDATER_CHANGELOG);
        TextView h = Ui.text(this, getString(R.string.avail_whats_new), Ui.HEAD, Ui.DIM);
        h.setPaddingRelative(p, p, p, 0);
        c.addView(h);
        List<String> lines = Changelog.lines(text);
        int n = Math.min(lines.size(), Changelog.MAX_LINES);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        for (int i = 0; i < n; i++) {
            int start = sb.length();
            sb.append(lines.get(i));
            if (i == n - 1 && lines.size() > n) sb.append(" \u2026");
            if (i < n - 1) sb.append('\n');
            if (lines.size() > 1) {
                sb.setSpan(new android.text.style.BulletSpan(Ui.px(this, Space.ICON_GAP), Ui.ACCENT),
                        start, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        TextView t = Ui.text(this, sb, Ui.BODY, Ui.TEXT);   // the page's one body size
        t.setLineSpacing(Ui.px(this, Space.TEXT_GAP_UPDATER_NOTES), 1f);
        t.setPaddingRelative(p, p / 2, p, p);
        c.addView(t);
        left.addView(c, Ui.margins(Ui.match(), 0, Ui.px(this, Space.ROW_GAP_UPDATER_CHANGELOG), 0, 0));
    }

    private View renderConsent() {
        brand();
        if (Ota.T.install.installsAfterRestart) {
            title(getString(R.string.consent_title_recovery));
            body(getString(R.string.consent_body_recovery), Ui.TEXT);
        } else {
            title(getString(R.string.consent_title));
            body(getString(R.string.consent_body), Ui.TEXT);
        }
        LinearLayout row = buttons();
        // the user asked to install a moment ago: the main button first and focused (2026-11-30: the focus on
        // Not now beside a blue Allow looked like Allow was chosen, and OK said Not now)
        addButton(row, R.string.consent_allow, ButtonLook.Role.PRIMARY, R.drawable.lumen_ic_install, v -> {
            Store st = Store.get(this);
            st.setFirmwareConsent(true);
            screen = UpdaterScreen.MAIN;
            startInstall(st.state());
            refresh();
        });
        addButton(row, R.string.consent_deny, ButtonLook.Role.SECONDARY, v -> {
            screen = UpdaterScreen.MAIN;
            refresh();
        });
        return firstFocus();
    }

    private View renderLicenses() {
        brand();
        title(getString(R.string.about_licenses));
        // Google's terms only where Google apps are installed (Lumen OS without Google has none)
        boolean gms = false;
        try {
            getPackageManager().getPackageInfo("com.google.android.gms",
                    android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
            gms = true;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
        }
        int[] ids = gms ? new int[] {R.string.lic_lumen, R.string.lic_aosp, R.string.lic_gapps, R.string.lic_thirdparty,
                R.string.lic_icons, R.string.lic_full, R.string.lic_disclaimer}
                : new int[] {R.string.lic_lumen, R.string.lic_aosp, R.string.lic_thirdparty, R.string.lic_icons,
                R.string.lic_full, R.string.lic_disclaimer};
        for (int id : ids) body(getString(id), id == R.string.lic_disclaimer ? Ui.DIM : Ui.TEXT);
        if (left.getParent() instanceof ScrollView) ((ScrollView) left.getParent()).scrollTo(0, 0);
        return null;   // BACK returns; focus stays on the Licenses row
    }

    private void renderSide(Store st) {
        right.removeAllViews();
        LinearLayout set = Ui.card(this);
        // Notify only, Download automatically, Install automatically (2026-12-16); Off only as an old saved choice
        int[] autoNames = {R.string.auto_off, R.string.auto_notify, R.string.auto_download, R.string.auto_install};
        int mode = AutoMode.shown(st.autoMode());
        set.addView(Ui.row(this, getString(R.string.row_auto), getString(autoNames[mode]), v -> {
            st.setAutoMode(AutoMode.next(st.autoMode()));
            if (AutoMode.checks(st.autoMode())) CheckJob.schedule(this);
            if (AutoMode.installsAlone(st.autoMode(), Ota.T.install.installsAfterRestart)) IdleInstall.schedule(this);
            else IdleInstall.cancel(this);
        }, true), Ui.match());
        // only an edition with a beta channel shows the switch, only while it is on or a beta is published, and
        // not while an update is under way
        boolean beta = Ota.betaAvailable() && (Ota.betaOn() || st.betaPublished()) && !betaLocked(st.state());
        betaRow = null;
        if (beta) {
            betaRow = Ui.row(this, getString(R.string.row_beta),
                    getString(Ota.betaOn() ? R.string.beta_on : R.string.beta_off), v -> toggleBeta());
            set.addView(betaRow, Ui.match());
        }
        set.addView(Ui.row(this, getString(R.string.row_usb), "", v -> checkUsb()), Ui.match());
        int p = Ui.px(this, Space.PAGE_PAD_H_UPDATER_SIDE);
        boolean stats = Stats.configured();
        int autoHint = AutoMode.installsAlone(mode, Ota.T.install.installsAfterRestart) ? R.string.auto_hint_install
                : R.string.auto_hint;
        int[] hints = beta ? (stats ? new int[] {autoHint, R.string.beta_hint, R.string.stats_hint}
                        : new int[] {autoHint, R.string.beta_hint})
                : (stats ? new int[] {autoHint, R.string.stats_hint} : new int[] {autoHint});
        for (int i = 0; i < hints.length; i++) {
            TextView hint = Ui.text(this, getString(hints[i]), Ui.HINT, Ui.QUIET);
            hint.setPadding(p, Ui.px(this, Space.ROW_PAD_V_UPDATER_SIDE), p, Ui.px(this, i == hints.length - 1 ? Space.ROW_PAD_V : Space.ROW_PAD_V_UPDATER_SIDE));
            set.addView(hint);
        }
        right.addView(set, Ui.match());

        TextView h = Ui.text(this, getString(R.string.about_header), Ui.HEAD, Ui.DIM);
        right.addView(h, Ui.margins(Ui.wrap(), Ui.px(this, Space.ICON_GAP_UPDATER_SIDE), Ui.px(this, Space.TEXT_GAP_UPDATER_SIDE), 0, Ui.px(this, Space.TEXT_GAP)));
        LinearLayout ab = Ui.card(this);
        ab.addView(Ui.row(this, getString(R.string.about_version), "Lumen OS " + Ota.currentVersion(), null), Ui.match());
        String build = Ota.buildId().isEmpty() ? Ota.prop("ro.build.display.id") : Ota.buildId();
        ab.addView(Ui.row(this, getString(R.string.about_build), build, null, true), Ui.match());
        ab.addView(Ui.row(this, getString(R.string.about_author), Ota.AUTHOR, null), Ui.match());
        ab.addView(Ui.row(this, getString(R.string.about_project), "github.com/" + Ota.REPO, null, true), Ui.match());
        LinearLayout qrRow = new LinearLayout(this);
        qrRow.setOrientation(LinearLayout.HORIZONTAL);
        qrRow.setGravity(Gravity.CENTER_VERTICAL);
        qrRow.setPadding(p, Ui.px(this, Space.ROW_PAD_V_UPDATER_QR_ROW), p, Ui.px(this, Space.ROW_PAD_V));
        int qs = Ui.px(this, Size.QR_SIDE);
        qrRow.addView(new QrView(this, Ota.PROJECT_URL).corner(org.lumen.ui.theme.Ui.pxf(this, org.lumen.ui.theme.Theme.Radius.CARD)), new LinearLayout.LayoutParams(qs, qs));
        TextView scan = Ui.text(this, getString(R.string.about_scan), Ui.HINT, Ui.DIM);
        qrRow.addView(scan, Ui.margins(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                Ui.px(this, Space.SECTION_GAP_UPDATER_SIDE), 0, 0, 0));
        ab.addView(qrRow, Ui.match());
        ab.addView(Ui.link(this, getString(R.string.about_licenses), v -> {
            screen = UpdaterScreen.LICENSES;
            refresh();
        }), Ui.match());
        right.addView(ab, Ui.match());
    }

    private void updateDynamic(Store st) {
        if (progress == null) return;
        boolean preparing = Shown.preparing(st.state(), st.installQueued());
        UpdateState s = preparing ? UpdateState.INSTALLING : st.state();
        if (s == UpdateState.DOWNLOADING || s == UpdateState.PAUSED) {
            long b = st.dlBytes(), t = st.dlTotal();
            float f = t > 0 ? (float) b / t : -1f;
            progress.set(f);
            if (figure != null) figure.setText(f >= 0 ? percent(f) : "");
            if (s == UpdateState.DOWNLOADING && t > 0) {
                long sp = st.dlSpeed();
                progressText.setText(getString(R.string.dl_progress, Formatter.formatShortFileSize(this, b),
                        Formatter.formatShortFileSize(this, t), Formatter.formatShortFileSize(this, sp)));
                if (sp > 0) {
                    int min = (int) Math.max(1, (t - b) / sp / 60);
                    etaText.setText(getResources().getQuantityString(R.plurals.dl_eta, min, min));
                } else {
                    etaText.setText(R.string.dl_waiting_network);
                }
            }
        } else if (s == UpdateState.INSTALLING) {
            // preparing: no per cent yet (the stored one is of the last install), the bar glides
            float f = st.progress();
            progress.set(preparing ? -1f : f);
            if (figure != null) figure.setText(preparing ? "" : percent(f));
            if (progressText != null) progressText.setText(preparing ? getString(R.string.inst_preparing) : "");
            if (etaText != null) etaText.setText("");
        } else if (s == UpdateState.CHECKING) {
            progress.set(-1f);
        }
    }

    /** The share done as the figure: a whole per cent in this language's digits and sign. */
    private static String percent(float f) {
        return java.text.NumberFormat.getPercentInstance(Locale.getDefault()).format(Math.max(0f, Math.min(1f, f)));
    }
}
