// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.steps;

import android.accounts.Account;
import android.accounts.AccountManager;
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
import org.lumen.setup.SetupState;
import org.lumen.setup.Sys;
import org.lumen.setup.net.TimeZones;
import org.lumen.setup.ui.Field;
import org.lumen.setup.ui.ScrollBox;
import org.lumen.setup.ui.Ui;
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
 * home screen) and [Start], which runs the finish. The projector's own names are XGIMI Z9X / Z9X unless
 * the projector app names its device in the ping reply ("names", 1 to 4 clean names, the first one is
 * the default). Shows the "protected video components missing" line when sys.lumen.blobs is set and not
 * ok, and the offline hint when there was no internet.
 */
public class DoneStep extends Step {
    public static final String ID = "done";
    /** The projector's own names when the bridge sends none (the first one is the default name). */
    private static final String[] DEFAULT_NAMES = {"XGIMI Z9X", "Z9X"};

    private PaneRow mTz;
    private PaneRow mName;
    private PillButton mStart;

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
        // the design notes: the summary from y 206 and Start right under it; only a list taller than the column scrolls
        FrameLayout root = new FrameLayout(ctx());
        root.setClipChildren(false);
        LinearLayout v = Ui.vbox(ctx());
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollBox box = new ScrollBox(ctx(), 40);
        LinearLayout list = box.list;

        Locale loc = host.getResources().getConfiguration().getLocales().get(0);
        info(list, R.string.done_language, Langs.nativeName(loc));

        boolean online = host.net != null && host.net.online();
        String net;
        if (!online) net = s(R.string.done_no_network);
        else if (host.net.defaultIsEthernet()) net = s(R.string.net_ethernet);
        else {
            String n = host.net.currentName();
            net = n == null ? "Wi-Fi" : n;
        }
        info(list, R.string.done_network, net);

        boolean remote = host.remoteConnected || host.state.remoteSeen();
        info(list, R.string.done_remote, remote ? s(R.string.done_remote_ok) : s(R.string.done_remote_none));

        if (Sys.installed(host, Sys.PKG_GMS)) {
            String acc = null;
            try {
                Account[] a = AccountManager.get(host).getAccountsByType("com.google");
                if (a.length > 0) acc = a[0].name;
            } catch (RuntimeException ignored) {
            }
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

        if (Sys.hasLumenHome(host) || Sys.hasClassic(host)) {
            String l = host.state.launcher();
            if (l == null) l = Sys.defaultLauncher(host);
            PaneRow home = Ui.fact(ctx(), s(R.string.done_home),
                    SetupState.LAUNCHER_CLASSIC.equals(l) ? s(R.string.launcher_classic) : s(R.string.launcher_lumen));
            if (Sys.hasLumenHome(host) && Sys.hasClassic(host)) {
                home.withMark(Ui.chevron(ctx()));
                home.setOnClickListener(x -> host.goTo(LauncherStep.ID));
            } else {
                home.setFocusable(false);
            }
            list.addView(home, rowLp());
        }

        String blobs = Sys.prop("sys.lumen.blobs", "");
        if (!blobs.isEmpty() && !"ok".equals(blobs)) {
            list.addView(note(s(R.string.done_blobs_missing)), rowLp());
        }
        if (!online) {
            list.addView(note(s(Sys.installed(host, Sys.PKG_GMS) ? R.string.done_offline_hint
                    : R.string.done_offline_hint_nogms)), rowLp());
        }

        v.addView(box, ScrollBox.lp(ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mStart = Ui.button(ctx(), s(R.string.done_start), false).icon(R.drawable.lumen_ic_play);
        mStart.setOnClickListener(x -> host.finishSetup());
        LinearLayout btns = Ui.hbox(ctx());
        btns.setPaddingRelative(Ui.px(Theme.Space.BUTTON_PAD_H_SETUP_START), 0, 0, 0);
        btns.addView(mStart);
        v.addView(btns, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.ROW_GAP_SETUP_B));
        return root;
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

    // ------------------------------------------------------------------ projector name (C12)

    private String currentName() {
        String n = null;
        try {
            n = Settings.Global.getString(host.getContentResolver(), Settings.Global.DEVICE_NAME);
        } catch (RuntimeException ignored) {
        }
        return n == null || n.trim().isEmpty() ? ownNames()[0] : n;
    }

    /**
     * The projector's own names: the ping reply's "names" when the projector app sends them (1 to 4
     * entries, each already a clean name, see Bridge.cleanName), else {@link #DEFAULT_NAMES}.
     */
    private String[] ownNames() {
        Bundle info = host.bridgeInfo;
        String[] n = info == null ? null : info.getStringArray("names");
        if (n == null || n.length < 1 || n.length > 4) return DEFAULT_NAMES;
        for (String x : n) {
            if (x == null || !x.equals(Bridge.cleanName(x))) return DEFAULT_NAMES;
        }
        return n;
    }

    private void bindName() {
        if (mName != null) mName.setSecond(currentName());
    }

    private void pickName() {
        String cur = currentName();
        List<String> options = new ArrayList<>(Arrays.asList(ownNames()));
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
