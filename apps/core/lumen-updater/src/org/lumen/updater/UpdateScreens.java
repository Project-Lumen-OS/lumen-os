// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONException;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme.Space;

import java.util.Locale;

/**
 * What stands on the left side of the update screen in each state of an update, drawn with {@link UpdatePage}. Every method returns the view
 * that takes the focus. It changes nothing: what a button asks for is done by {@link Actions}.
 */
final class UpdateScreens {
    interface Actions {
        void check();

        /** The user's word for the package that is shown. */
        void install();

        void retry();

        void reboot();

        void consent(boolean given);

        /** Lumen OS Live: this version, through the stock system. */
        void liveNext(String version);
    }

    private final Activity a;
    private final UpdatePage page;
    private final boolean live;
    private final Actions act;

    UpdateScreens(Activity a, UpdatePage page, boolean live, Actions act) {
        this.a = a;
        this.page = page;
        this.live = live;
        this.act = act;
    }

    private UpdateManifest manifest() {
        try {
            String j = Store.get(a).manifestJson();
            return j.isEmpty() ? null : new UpdateManifest(j);
        } catch (JSONException e) {
            return null;
        }
    }

    /** The package of the offer, null when there is none. */
    static UpdateManifest.Pkg offered(Store st) {
        try {
            String j = st.packageJson();
            return j.isEmpty() ? null : UpdateManifest.Pkg.parse(j);
        } catch (JSONException e) {
            return null;
        }
    }

    private String str(String res, String arg) {
        int id = a.getResources().getIdentifier(res, "string", a.getPackageName());
        if (id == 0) return res;
        String s = a.getString(id);
        if (!s.contains("%1$")) return s;
        // a text with a second placeholder takes the stored argument split in two (Preflight.formatArgs)
        return String.format(Locale.getDefault(), s.replace("%1$d", "%1$s"), Preflight.formatArgs(arg, s.contains("%2$") ? 2 : 1));
    }

    /** The explanation under a block title: the string &lt;res&gt;_body when the app has one (blk_merge, blk_vendor). */
    private boolean hasBody(String res) {
        return a.getResources().getIdentifier(res + "_body", "string", a.getPackageName()) != 0;
    }

    /** The state of the update; what is returned takes the focus. {@code nextFailed}: Lumen OS Live could not leave its request (LiveNext). */
    View main(Store st, UpdateState s, boolean nextFailed) {
        page.brand();
        UpdateManifest m = manifest();
        UpdateManifest.Pkg p = offered(st);
        String ver = m != null ? m.version : "";
        LinearLayout row;
        if (live) {
            LiveScreen v = LiveScreen.of(s);
            if (v == LiveScreen.NEWER || v == LiveScreen.CURRENT) return renderLive(st, v, m, nextFailed);
        }
        // the install job's last check and preparation: the install, never the offer it passes through (Shown)
        if (Shown.preparing(s, st.installQueued())) return renderInstalling(st, ver);
        switch (s) {
            case CHECKING:
                page.title(a.getString(R.string.status_checking));
                page.addProgress(false);
                return null;
            case AVAILABLE:
            case PAUSED:
            case DOWNLOADED: {
                page.title(a.getString(R.string.avail_title, ver));
                if (p != null) {
                    String size = Formatter.formatShortFileSize(a, p.size);
                    page.body(a.getString(p.isDelta() ? R.string.avail_size_delta : R.string.avail_size_full, size), Ui.DIM);
                    // the whole system after the small update failed here: say why it is that big now
                    if (!p.isDelta() && m != null
                            && DeltaRule.refusedFits(m, Ota.buildId(), Ota.currentVersionCode(), st.refusedDeltas())) {
                        page.body(a.getString(R.string.avail_full_after_delta), Ui.DIM);
                    }
                    // the file's sha256 before the button (version, what is new and the hash first)
                    page.body(a.getString(R.string.avail_sha256, p.sha256), Ui.DIM);
                }
                if (s == UpdateState.PAUSED) {
                    page.addProgress(true);
                    page.progressSays(R.string.dl_paused);
                }
                if (m != null && Preflight.blobsMissing(m)) page.body(a.getString(R.string.warn_blobs), Ui.WARN);
                // the buttons before the notes: a long changelog never pushes them off the screen
                row = page.buttons();
                if (s == UpdateState.PAUSED) {
                    page.addButton(row, R.string.btn_resume, PillButton.Role.PRIMARY, R.drawable.lumen_ic_play,
                            v -> UpdateService.start(a, UpdateService.ACTION_DOWNLOAD, false));
                    page.addButton(row, R.string.btn_cancel, PillButton.Role.DESTRUCTIVE,
                            v -> UpdateService.start(a, UpdateService.ACTION_CANCEL, false));
                } else {
                    page.addButton(row, s == UpdateState.DOWNLOADED ? R.string.btn_install : R.string.btn_download_install,
                            PillButton.Role.PRIMARY, R.drawable.lumen_ic_install, v -> act.install());
                    page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, v -> a.finish());
                }
                View first = page.firstFocus();
                if (m != null) page.changelog(m);
                return first;
            }
            case DOWNLOADING:
                page.title(a.getString(R.string.dl_title, ver));
                page.addProgress(true);
                row = page.buttons();
                page.addButton(row, R.string.btn_pause, PillButton.Role.SECONDARY, R.drawable.lumen_ic_pause,
                        v -> UpdateService.start(a, UpdateService.ACTION_PAUSE, false));
                page.addButton(row, R.string.btn_cancel, PillButton.Role.DESTRUCTIVE,
                        v -> UpdateService.start(a, UpdateService.ACTION_CANCEL, false));
                View f = page.firstFocus();
                if (m != null) page.changelog(m);
                return f;
            case INSTALLING:
                return renderInstalling(st, ver);
            case READY:
                if (Ota.T.install.installsAfterRestart) {
                    // READY lasts only the seconds between the BCB and the restart into the recovery, which
                    // installs the update: nothing to press (a plain restart here would skip the install)
                    page.title(a.getString(R.string.ready_title_recovery));
                    page.body(a.getString(R.string.ready_body_recovery, ver), Ui.TEXT);
                    return null;
                }
                page.title(a.getString(R.string.ready_title));
                page.body(a.getString(R.string.ready_body, ver), Ui.TEXT);
                page.body(a.getString(R.string.ready_later_note), Ui.DIM);
                row = page.buttons();
                page.addButton(row, R.string.btn_restart_now, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> act.reboot());
                page.addButton(row, R.string.btn_restart_later, PillButton.Role.SECONDARY, v -> a.finish());
                page.addButton(row, R.string.btn_cancel_update, PillButton.Role.DESTRUCTIVE,
                        v -> UpdateService.start(a, UpdateService.ACTION_REVERT, false));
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
        page.title(a.getString(R.string.inst_title, ver));
        page.addProgress(true);
        UpdateManifest.Pkg p = offered(st);
        if (p != null && st.applyFailures(p.sha256) > 0) page.body(a.getString(R.string.inst_retry), Ui.TEXT);
        page.body(a.getString(R.string.inst_hint), Ui.DIM);
        LinearLayout row = page.buttons();
        page.addButton(row, R.string.btn_close, PillButton.Role.SECONDARY, v -> a.finish());
        page.addButton(row, R.string.btn_cancel, PillButton.Role.DESTRUCTIVE,
                v -> UpdateService.start(a, UpdateService.ACTION_CANCEL, false));
        return page.firstFocus();
    }

    /**
     * Lumen OS Live (LiveScreen): a newer version and the way it comes (through the stock system: Restart and reinstall
     * leaves the request there, LiveNext), or the version it runs with the check button; "Install permanently" beside
     * it. No download or install button.
     */
    private View renderLive(Store st, LiveScreen v, UpdateManifest m, boolean nextFailed) {
        LinearLayout row;
        if (v == LiveScreen.NEWER) {
            String nv = m != null ? m.version : "";
            page.title(a.getString(R.string.avail_title, nv));
            // the version this Lumen OS Live runs, beside the newer one (users ask: "show the
            // current version a unit has")
            page.body(a.getString(R.string.status_version, Ota.currentVersion()), Ui.DIM);
            // one button: the request for the stock system and the restart; the Lumen OS Live app there prepares that
            // build in place of this one (apps and settings kept when the projector can). The way by hand stays below
            // (an app older than 1.0.16 does not read the request)
            boolean next = LiveNext.ok(nv);
            if (next) page.body(a.getString(R.string.live_next_body, nv), Ui.TEXT);
            if (next && nextFailed) page.body(a.getString(R.string.live_next_failed), Ui.WARN);
            page.body(a.getString(R.string.live_newer_body), next ? Ui.DIM : Ui.TEXT);
            row = page.buttons();
            if (next) page.addButton(row, a.getString(R.string.btn_live_next, nv), PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, b -> act.liveNext(nv));
            liveInstall(row);
            page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, b -> a.finish());
            if (next) page.stack(row);                        // a long label with the version
            View first = page.firstFocus();
            if (m != null) page.changelog(m);
            return first;
        }
        page.title(a.getString(R.string.status_up_to_date));
        page.body(a.getString(R.string.status_version, Ota.currentVersion()), Ui.TEXT);
        page.body(a.getString(R.string.live_note), Ui.TEXT);
        lastCheck(st);
        row = page.buttons();
        page.addButton(row, R.string.btn_check, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, b -> act.check());
        liveInstall(row);
        return page.firstFocus();
    }

    private void lastCheck(Store st) {
        long at = st.lastCheck();
        page.body(at > 0 ? a.getString(R.string.status_checked, DateUtils.formatSameDayTime(at, System.currentTimeMillis(),
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)) : a.getString(R.string.status_never_checked), Ui.DIM);
    }

    /** "Install permanently": the in-Live installer, when the image has it */
    private void liveInstall(LinearLayout row) {
        if (Dsu.installer(a)) {
            page.addButton(row, R.string.btn_live_install, PillButton.Role.SECONDARY, R.drawable.lumen_ic_install, v -> Dsu.openInstaller(a));
        }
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
            page.title(a.getString(R.string.done_ok_title, res.substring(3)));
        } else if (res.startsWith("rollback:")) {
            page.title(a.getString(R.string.done_rollback_title));
            page.body(a.getString(R.string.done_rollback_body, res.substring(9)), Ui.TEXT);
        } else {
            page.title(a.getString(R.string.status_up_to_date));
        }
        page.body(a.getString(R.string.status_version, Ota.currentVersion()), Ui.TEXT);
        lastCheck(st);
        LinearLayout row = page.buttons();
        page.addButton(row, R.string.btn_check, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> act.check());
        return page.firstFocus();
    }

    /**
     * The update runs, but the boot gate's check after it failed (lumen_ota.sh: unhealthy, no rollback
     * possible any more): what was found in plain words, the rescue hint with a QR code to the guide, and
     * the gate's own words for support.
     */
    private void renderProblem(String version, String why) {
        page.title(a.getString(R.string.done_unhealthy_title, version));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(a, a.getString(R.string.done_unhealthy_body, BootReceiver.problemText(a, why)),
                Ui.BODY, Ui.TEXT), Ui.match());
        col.addView(Ui.text(a, a.getString(R.string.done_rescue_scan), Ui.BODY, Ui.DIM),
                Ui.margins(Ui.match(), 0, Ui.px(a, Space.SECTION_GAP_UPDATER_PROBLEM), 0, 0));
        GateReason kind = Outcome.why(why);
        if (kind != GateReason.NONE && kind != GateReason.OTHER) {   // OTHER: already in the sentence
            col.addView(Ui.text(a, a.getString(R.string.done_details, why.trim()), Ui.BODY, Ui.DIM),
                    Ui.margins(Ui.match(), 0, Ui.px(a, Space.SECTION_GAP_UPDATER_PROBLEM), 0, 0));
        }
        page.withCode(col, "ru".equals(Locale.getDefault().getLanguage()) ? Ota.GUIDE_RESCUE_RU : Ota.GUIDE_RESCUE_EN, Ui.px(a, Space.ROW_GAP_UPDATER_PROBLEM));
    }

    private View renderError(Store st) {
        String res = st.errorRes(), arg = st.errorArg();
        LinearLayout row;
        if ("blk_vbmeta_title".equals(res)) {
            page.title(a.getString(R.string.blk_vbmeta_title));
            page.withCode(Ui.text(a, a.getString(R.string.blk_vbmeta_body), Ui.BODY, Ui.TEXT),
                    "ru".equals(Locale.getDefault().getLanguage()) ? Ota.GUIDE_VBMETA_RU : Ota.GUIDE_VBMETA_EN, 0);
            row = page.buttons();
            page.addButton(row, R.string.btn_retry, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> act.retry());
            page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, v -> a.finish());
            return page.firstFocus();
        }
        page.title(str(res, arg));
        if (hasBody(res)) page.body(str(res + "_body", arg), Ui.DIM);
        row = page.buttons();
        page.addButton(row, R.string.btn_retry, PillButton.Role.PRIMARY, R.drawable.lumen_ic_refresh, v -> act.retry());
        page.addButton(row, R.string.btn_later, PillButton.Role.SECONDARY, v -> a.finish());
        return page.firstFocus();
    }

    /** The one question before the first install. */
    View consent() {
        page.brand();
        if (Ota.T.install.installsAfterRestart) {
            page.title(a.getString(R.string.consent_title_recovery));
            page.body(a.getString(R.string.consent_body_recovery), Ui.TEXT);
        } else {
            page.title(a.getString(R.string.consent_title));
            page.body(a.getString(R.string.consent_body), Ui.TEXT);
        }
        LinearLayout row = page.buttons();
        // the user asked to install a moment ago: the main button first and focused (the focus on
        // Not now beside a blue Allow looked like Allow was chosen, and OK said Not now)
        page.addButton(row, R.string.consent_allow, PillButton.Role.PRIMARY, R.drawable.lumen_ic_install, v -> act.consent(true));
        page.addButton(row, R.string.consent_deny, PillButton.Role.SECONDARY, v -> act.consent(false));
        return page.firstFocus();
    }

    View licenses() {
        page.brand();
        page.title(a.getString(R.string.about_licenses));
        // Google's terms only where Google apps are installed (Lumen OS without Google has none)
        boolean gms = false;
        try {
            a.getPackageManager().getPackageInfo("com.google.android.gms",
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            gms = true;
        } catch (PackageManager.NameNotFoundException ignored) {
            // an image without Google
        }
        int[] ids = gms ? new int[] {R.string.lic_lumen, R.string.lic_aosp, R.string.lic_gapps, R.string.lic_thirdparty,
                R.string.lic_icons, R.string.lic_full, R.string.lic_disclaimer}
                : new int[] {R.string.lic_lumen, R.string.lic_aosp, R.string.lic_thirdparty, R.string.lic_icons,
                R.string.lic_full, R.string.lic_disclaimer};
        for (int id : ids) page.body(a.getString(id), id == R.string.lic_disclaimer ? Ui.DIM : Ui.TEXT);
        page.toTop();
        return null;   // BACK returns; focus stays on the Licenses row
    }
}
