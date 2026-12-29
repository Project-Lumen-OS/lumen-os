// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.Bridge;
import org.lumen.setup.L;
import org.lumen.setup.Langs;
import org.lumen.setup.R;
import org.lumen.setup.SetupActivity;
import org.lumen.setup.Sys;
import org.lumen.setup.net.TimeZones;
import org.lumen.setup.ui.Field;
import org.lumen.setup.ui.ScrollBox;
import org.lumen.setup.ui.Ui;
import org.lumen.system.HomeApp;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Done: "Lumen OS is ready", a summary (language, network, remote, Google,
 * time zone [Change], projector name [Change: the projector's own names / Projector / rooms / Other…],
 * home screen), the question about the anonymous statistics and [Start], which runs the finish. Shows the "protected video components
 * missing" line when sys.lumen.blobs is set and not ok, and the offline hint when there was no internet.
 */
public class DoneStep extends Step {
    public static final String ID = "done";
    private static final long STATS_AGAIN_MS = 2_000;

    private PaneRow mTz;
    private PaneRow mName;
    private PillButton mStart;
    /** The question about the statistics: outside of the list, which scrolls, so that nobody passes it unseen. Null once the step is left. */
    private PaneRow mStats;

    public DoneStep(SetupActivity h) {
        super(h);
    }

    @Override
    public String id() { return ID; }

    @Override
    public CharSequence title() { return s(R.string.done_title); }

    @Override
    public CharSequence subtitle() { return s(R.string.done_subtitle); }


    @Override
    public View createContent() {
        // the summary from y 206 and Start right under it; only a list taller than the column scrolls
        FrameLayout root = new FrameLayout(ctx());
        root.setClipChildren(false);
        LinearLayout v = Ui.vbox(ctx());
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollBox box = new ScrollBox(ctx(), 40);
        LinearLayout list = box.list;

        Locale loc = host.getResources().getConfiguration().getLocales().get(0);
        info(list, R.string.done_language, Langs.nativeName(loc));

        boolean online = host.net != null && host.net.online();
        info(list, R.string.done_network, online ? network() : s(R.string.done_no_network));

        boolean remote = host.unit.remoteConnected || host.state.remoteSeen();
        info(list, R.string.done_remote, remote ? s(R.string.done_remote_ok) : s(R.string.done_remote_none));

        if (Sys.installed(host, Sys.PKG_GMS)) {
            String acc = account();
            info(list, R.string.done_google, acc != null ? acc : s(R.string.done_not_signed_in));
        }

        mTz = Ui.fact(ctx(), s(R.string.done_timezone), null).withMark(Ui.chevron(ctx()));
        mTz.setOnClickListener(x -> pickTimeZone());
        list.addView(mTz, rowLp());
        bindTz();

        mName = Ui.fact(ctx(), s(R.string.done_name), null).withMark(Ui.chevron(ctx()));
        mName.setOnClickListener(x -> pickName());
        list.addView(mName, rowLp());
        bindName();

        PaneRow home = home();
        if (home != null) list.addView(home, rowLp());

        String blobs = Sys.prop("sys.lumen.blobs", "");
        if (!blobs.isEmpty() && !"ok".equals(blobs)) {
            list.addView(note(s(R.string.done_blobs_missing)), rowLp());
        }
        if (!online) {
            list.addView(note(s(Sys.installed(host, Sys.PKG_GMS) ? R.string.done_offline_hint
                    : R.string.done_offline_hint_nogms)), rowLp());
        }

        v.addView(box, ScrollBox.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        PaneRow stats = Ui.row(ctx(), 0, s(R.string.done_stats), s(R.string.done_stats_what)).secondLines(5).withSwitch(false);
        stats.setVisibility(View.GONE);
        stats.setOnClickListener(x -> answerStats(stats));
        mStats = stats;
        v.addView(stats, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP_SETUP_BOTTOM));
        askStats(stats);
        mStart = Ui.button(ctx(), s(R.string.done_start), false).icon(R.drawable.lumen_ic_play);
        mStart.setOnClickListener(x -> host.finishSetup());
        LinearLayout btns = Ui.hbox(ctx());
        btns.setPaddingRelative(Ui.px(Theme.Space.BUTTON_PAD_H_SETUP_START), 0, 0, 0);
        btns.addView(mStart);
        v.addView(btns, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_B));
        return root;
    }

    // ------------------------------------------------------------------ statistics

    /**
     * What is on now. The row shows when the projector app has said it, and not where the statistics cannot be sent. An app that is busy or just
     * being restarted is asked until it answers, as long as the step is there: without the question the statistics would go unasked.
     */
    private void askStats(PaneRow row) {
        if (row != mStats) return;                             // the step is gone, or built anew
        Bridge.stats(host, r -> {
            if (row != mStats) return;
            if (Bridge.ok(r)) showStats(row, r);
            else if (!"unsupported".equals(Bridge.err(r))) host.main.postDelayed(() -> askStats(row), STATS_AGAIN_MS);
        });
    }

    /** The answer that the user has given here counts, whatever the projector app has read. */
    private void showStats(PaneRow row, Bundle r) {
        if (!r.getBoolean("available")) return;
        Boolean answer = host.state.statistics();
        row.setOn(answer != null ? answer : r.getBoolean("on"));
        row.setVisibility(View.VISIBLE);
    }

    /**
     * Only a press is an answer: without one the choice from before stays, or the default. One that cannot be stored now is stored by the end of
     * the setup ({@link org.lumen.setup.Finisher}).
     */
    private void answerStats(PaneRow row) {
        boolean on = !row.isOn();
        row.setOn(on);
        host.state.setStatistics(on);
        host.bg.execute(() -> {
            if (!host.state.storeStatistics(host)) L.w("the answer about the statistics is not stored yet");
        });
    }

    @Override
    public void onExit() { mStats = null; }

    private String network() {
        if (host.net.defaultIsEthernet()) return s(R.string.net_ethernet);
        String wifi = host.net.currentName();
        return wifi == null ? "Wi-Fi" : wifi;
    }

    /** The Google account that is signed in, null for none. */
    private String account() {
        try {
            Account[] a = AccountManager.get(host).getAccountsByType("com.google");
            return a.length > 0 ? a[0].name : null;
        } catch (RuntimeException e) {
            L.w("accounts", e);
            return null;
        }
    }

    /** The home screen, with a way to the other one where there are two; null when the image has none. */
    private PaneRow home() {
        HomeApp chosen = host.state.launcher() != null ? host.state.launcher() : HomeApp.first(host);
        if (chosen == null) return null;
        PaneRow r = Ui.fact(ctx(), s(R.string.done_home), s(chosen == HomeApp.CLASSIC ? R.string.launcher_classic : R.string.launcher_lumen));
        if (HomeApp.choice(host)) {
            r.withMark(Ui.chevron(ctx()));
            r.setOnClickListener(x -> host.goTo(LauncherStep.ID));
        } else {
            r.setFocusable(false);
        }
        return r;
    }

    @Override
    public int rightTop() { return 206; }

    private void info(LinearLayout list, int label, String value) {
        PaneRow r = Ui.fact(ctx(), s(label), value);
        r.setClickable(false);
        list.addView(r, rowLp());
    }

    private View note(String text) {
        LinearLayout n = Ui.hbox(ctx());
        n.setGravity(Gravity.TOP);
        n.setPadding(Ui.px(Theme.Space.PAGE_PAD_H_SETUP_NOTE), Ui.px(Theme.Space.PAGE_PAD_V_SETUP_NOTE_TOP), Ui.px(Theme.Space.PAGE_PAD_H_SETUP_NOTE), Ui.px(Theme.Space.PAGE_PAD_V_SETUP_NOTE));
        n.addView(new StateIcon(ctx(), R.drawable.lumen_ic_alert, Ui.TEXT_DIM), new LinearLayout.LayoutParams(Ui.px(30), Ui.px(30)));
        TextView t = Ui.body(ctx(), text, Theme.Text.BODY);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(Ui.px(Theme.Space.ICON_GAP));
        n.addView(t, lp);
        return n;
    }

    private static LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.px(Theme.Space.TEXT_GAP_SETUP_BOTTOM);
        return lp;
    }

    @Override
    public View initialFocus() { return mStart; }

    @Override
    public void onEnter() {

    }

    @Override
    public void onNetChanged() {
        bindTz(); // the IP time zone may arrive while the summary is open
    }

    // ------------------------------------------------------------------ time zone

    private void bindTz() {
        if (mTz == null) return;
        String id = TimeZone.getDefault().getID();
        String label = TimeZones.label(id);
        boolean detected = !"none".equals(host.state.tzSource()) && !host.state.tzManual();
        mTz.setSecond(detected ? s(R.string.done_tz_detected, label) : label);
    }

    private void pickTimeZone() {
        String cc = host.state.geoCountry();
        if (cc == null) cc = host.getResources().getConfiguration().getLocales().get(0).getCountry();
        final String country = cc;
        host.bg.execute(() -> {
            List<String> zones = TimeZones.forCountry(country);
            host.main.post(() -> {
                if (host.current() != this) return;
                if (zones.isEmpty()) {
                    pickRegion();
                    return;
                }
                showZones(zones, true);
            });
        });
    }

    private void showZones(List<String> zones, boolean withAll) {
        String cur = TimeZone.getDefault().getID();
        List<Ask.Choice> all = new ArrayList<>();
        for (String id : zones) {
            Ask.Choice c = new Ask.Choice(TimeZones.label(id)).mark(Ui.radio(ctx(), id.equals(cur)));
            all.add(id.equals(cur) ? c.current() : c);
        }
        if (withAll) all.add(new Ask.Choice(s(R.string.tz_all)).mark(Ui.chevron(ctx())));
        host.ask().choose(s(R.string.tz_pick_title), null, all, s(R.string.action_cancel), n -> {
            if (n < zones.size()) applyTz(zones.get(n));
            else pickRegion();
        });
    }

    private void pickRegion() {
        List<String> regions = TimeZones.regions();
        List<Ask.Choice> all = new ArrayList<>();
        for (String region : regions) all.add(new Ask.Choice(region).mark(Ui.chevron(ctx())));
        host.ask().choose(s(R.string.tz_all), null, all, s(R.string.action_cancel), n -> host.bg.execute(() -> {
            List<String> zones = TimeZones.forRegion(regions.get(n));
            host.main.post(() -> {
                if (host.current() == this) showZones(zones, false);
            });
        }));
    }

    private void applyTz(String id) {
        host.bg.execute(() -> {
            boolean ok = TimeZones.apply(host, id);
            host.main.post(() -> {
                if (ok) {
                    host.state.setTzManual(true);
                    host.state.setTzSource("manual");
                    L.i("tz source=manual id=" + id);
                }
                // TimeZone.getDefault() of this process follows ACTION_TIMEZONE_CHANGED; set it now
                TimeZone.setDefault(TimeZone.getTimeZone(id));
                bindTz();
            });
        });
    }

    // ------------------------------------------------------------------ projector name

    private String currentName() {
        String n = null;
        try {
            n = Settings.Global.getString(host.getContentResolver(), Settings.Global.DEVICE_NAME);
        } catch (RuntimeException ignored) {
            // the name of the model is shown
        }
        return n == null || n.trim().isEmpty() ? Build.MODEL : n;
    }

    /** The names of the model itself: as its image has it (XGIMI X50 Ultra), which is the default, and without the maker (X50 Ultra). */
    public static List<String> ownNames(String model) {
        List<String> names = new ArrayList<>();
        String full = Bridge.cleanName(model);
        if (full == null) return names;
        names.add(full);
        int maker = full.indexOf(' ');
        if (maker > 0) names.add(full.substring(maker + 1));
        return names;
    }

    private void bindName() {
        if (mName != null) mName.setSecond(currentName());
    }

    private void pickName() {
        String cur = currentName();
        List<String> options = ownNames(Build.MODEL);
        options.addAll(Arrays.asList(s(R.string.name_projector), s(R.string.name_living_room),
                s(R.string.name_bedroom), s(R.string.name_cinema), s(R.string.name_office)));
        boolean own = !options.contains(cur);
        List<Ask.Choice> all = new ArrayList<>();
        for (String o : options) {
            Ask.Choice c = new Ask.Choice(o).mark(Ui.radio(ctx(), o.equals(cur)));
            all.add(o.equals(cur) ? c.current() : c);
        }
        Ask.Choice other = new Ask.Choice(s(R.string.name_other)).second(own ? cur : null).mark(Ui.radio(ctx(), own));
        all.add(own ? other.current() : other);
        host.ask().choose(s(R.string.name_pick_title), null, all, s(R.string.action_cancel), n -> {
            if (n < options.size()) applyName(options.get(n));
            else nameField(cur);
        });
    }

    private void nameField(String cur) {
        Ask ask = host.ask();
        ask.form(s(R.string.name_pick_title), null, new Ask.Field[] {new Ask.Field(null, cur, s(R.string.name_hint)).max(32)},
                s(R.string.action_continue), s(R.string.action_cancel), typed -> {
                    String n = Bridge.cleanName(typed[0]);
                    if (n == null) return s(R.string.name_hint);
                    ask.hide();
                    applyName(n);
                    return null;
                });
        View field = ask.findFocus();
        ask.postDelayed(() -> {
            if (ask.shown() && field != null) host.getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        }, 300);
    }

    /** Through the bridge (device_name + Bluetooth name; Cast and AirPlay follow device_name). */
    private void applyName(String name) {
        String n = Bridge.cleanName(name);
        if (n == null) return;
        if (mName != null) mName.setSecond(n);
        host.bg.execute(() -> {
            Bundle r = Bridge.setDeviceNameSync(host, n);
            if (!Bridge.ok(r)) {
                // bridge missing: at least the Settings name (Cast/AirPlay); Bluetooth keeps its name
                try {
                    Settings.Global.putString(host.getContentResolver(), Settings.Global.DEVICE_NAME, n);
                } catch (RuntimeException e) {
                    L.w("device_name", e);
                }
                L.w("device name via bridge failed err=" + Bridge.err(r) + "; wrote device_name only");
            } else {
                L.i("device name set");
            }
            host.main.post(this::bindName);
        });
    }
}
