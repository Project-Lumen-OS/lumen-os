/*
 * Screen casting: the one casting page of every
 * model. Home shows it as a tile (LEANBACK_LAUNCHER), the menu's All settings row opens it (action
 * org.lumen.cast.SCREEN, lumen-menu ModuleScreens) and so does the screen mirroring popup.
 *
 * Left: the name phones and computers list, then the rows, named and ordered as the cards on the right (one text
 * each, cast_airplay / cast_miracast): AirPlay, Miracast, the code on the screen, ask before connecting, the device
 * name, then the AirPlay and Miracast picture rows and the licences with the source offer. This page is the settings
 * page of both receivers: the addresses org.lumen.airplay.SETTINGS and MAIN + INFO are this activity's, and the page of
 * the Miracast receiver (org.lumen.miracast SettingsActivity) sends the user here where this app is installed.
 * Right: one card per receiver with a short how-to and its state:
 * AirPlay (this app), screen mirroring (org.lumen.miracast, read and switched through its control provider, only where
 * the image has the sink and the unit has Wi-Fi Direct) and DLNA (Lumen Play is the renderer). The decisions are
 * cast/CastRules (host tested), the model data cast/CastModels, what the other two receivers say OtherReceivers, how a card and
 * a row look CastViews; this class puts them together.
 *
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.Manifest;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.airplay.cast.CardState;
import org.lumen.airplay.cast.CastRules;
import org.lumen.airplay.cast.Receiver;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;

import java.util.Arrays;
import java.util.List;

public final class CastActivity extends Activity implements AirPlayService.Listener {
    static final String TAG = "LumenCast";
    /** The extra of the old Miracast settings address: "name" opens the name field. */
    static final String EDIT = "edit";

    private SharedPreferences prefs;
    private AirPlayDialogs dialogs;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** The receivers beside AirPlay. */
    private OtherReceivers others;
    private CastViews views;
    private LinearLayout cards, rows;
    private TextView nameView, headline;
    private View firstRow;
    /** What stands on the screen. */
    private List<Object> shown;
    /** The label of the focused row, so a rebuilt row set keeps the focus on the same row. */
    private String focusedLabel;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Prefs.get(this);
        dialogs = new AirPlayDialogs(this, e -> { e.commit(); AirPlayService.reload(this); refresh(); });
        others = new OtherReceivers(this, main, this::refresh);
        askNotificationPermission();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    /** Once: the status notification (another way back here) needs POST_NOTIFICATIONS. */
    private void askNotificationPermission() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                || prefs.getBoolean(Prefs.NOTIF_ASKED, false)) {
            return;
        }
        prefs.edit().putBoolean(Prefs.NOTIF_ASKED, true).apply();
        try {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        } catch (Throwable ignored) {
            // no permission UI on this image: the receiver works without the notification
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        views = new CastViews(this, LumenTheme.palette(this));
        if (prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED)) AirPlayService.reload(this);
        AirPlayService.addListener(this);
        build();
        others.open();
        // the old Miracast address asks for the name field (Home's rename): open it at once, once
        if ("name".equals(getIntent().getStringExtra(EDIT))) {
            getIntent().removeExtra(EDIT);
            dialogs.editName(this::saveName);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        AirPlayService.removeListener(this);
        others.close();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        others.end();
    }

    @Override
    public void onAirPlayStateChanged() {
        refresh();
    }

    // ------------------------------------------------------------------ state

    private CardState airplayState() {
        AirPlayService s = AirPlayService.instance();
        boolean on = prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED);
        String server = s == null ? null : s.serverState.name();
        return CastRules.airplay(on, server, s != null && s.session.active(), s != null && s.notVisible());
    }

    // ------------------------------------------------------------------ views

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(views.pal.bg);
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        cols.setPadding(views.px(Theme.Space.MARGIN), views.px(Theme.Space.PAGE_PAD_V_CAST_COLS_TOP), views.px(Theme.Space.MARGIN), views.px(Theme.Space.PAGE_PAD_V_CAST_COLS));
        root.addView(cols, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        cols.addView(left, new LinearLayout.LayoutParams(views.px(720), -1));
        left.addView(views.text(getString(R.string.cast_title), Theme.Text.HEADLINE, views.pal.text1));
        TextView sub = views.text(getString(R.string.cast_subtitle), Theme.Text.BODY, views.pal.text2);
        sub.setPadding(0, views.px(Theme.Space.TEXT_GAP_CAST_SUB), 0, 0);
        left.addView(sub);
        TextView cap = views.text(getString(R.string.cast_name_caption), Theme.Text.CAPTION, views.pal.text3);
        cap.setPadding(0, views.px(Theme.Space.TEXT_GAP_CAST_CAP), 0, 0);
        left.addView(cap);
        nameView = views.text("", Theme.Text.HEADLINE, views.pal.text1);
        left.addView(nameView);
        headline = views.text("", Theme.Text.BODY, views.pal.text2);
        headline.setPadding(0, views.px(Theme.Space.PAGE_PAD_V_CAST_HEADLINE), 0, views.px(Theme.Space.PAGE_PAD_V_CAST_HEADLINE_BOTTOM));
        left.addView(headline);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);           // the rows under the edge fade, never a cut line
        scroll.setFadingEdgeLength(views.px(56));
        scroll.setClipToPadding(false);
        scroll.addView(rows, new FrameLayout.LayoutParams(-1, -2));
        left.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -1, 1f);
        cl.leftMargin = views.px(Theme.Space.ITEM_GAP_CAST_START);
        cols.addView(cards, cl);
        setContentView(root);
        shown = null;
        refresh();
        if (firstRow != null) firstRow.requestFocus();
    }

    /** Every value read again; what stands on the screen is built anew when one of them has changed. */
    private void refresh() {
        if (rows == null) return;
        CardState air = airplayState(), mira = others.miracast(), dlna = others.dlna();
        String name = Prefs.name(this);
        AirPlayService s = AirPlayService.instance();
        if (s != null && s.serverState == ServerState.RUNNING && !s.advertisedName.isEmpty()) name = s.advertisedName;
        // rows that are built anew lose a press that is under way, so only when there is something new on them
        List<Object> now = Arrays.asList(name, Prefs.name(this), air, mira, dlna, others.sink.all(), others.player.all(), prefs.getAll());
        if (now.equals(shown)) return;
        shown = now;
        nameView.setText(name);
        Receiver busy = CastRules.inUse(air, mira);
        headline.setText(busy == Receiver.AIRPLAY ? getString(R.string.cast_busy_airplay)
                : busy == Receiver.MIRACAST ? getString(R.string.cast_busy_mirroring)
                : CastRules.allOff(air, mira) ? getString(R.string.cast_none_ready) : getString(R.string.cast_pick_hint));
        buildCards(name, air, mira, dlna);
        buildRows(mira);
    }

    private void buildCards(String name, CardState air, CardState mira, CardState dlna) {
        OtherReceivers.Sink sink = others.sink;
        OtherReceivers.Player player = others.player;
        cards.removeAllViews();
        for (Receiver r : CastRules.cards(mira, dlna)) {
            switch (r) {
                case AIRPLAY:
                    views.card(cards, R.drawable.ic_airplay, R.string.cast_airplay, R.string.cast_airplay_title,
                            getString(R.string.cast_airplay_how, name), air);
                    break;
                case MIRACAST:
                    String sinkName = sink.name == null || sink.name.isEmpty() ? name : sink.name;
                    // the sink names why it is not ready (Wi-Fi Direct restarting, not answering, connections that
                    // cannot finish on this system) instead of starting forever
                    views.card(cards, org.lumen.icons.R.drawable.lumen_ic_tiles, R.string.cast_miracast, R.string.cast_mirroring_title,
                            CastRules.mirroringBody(mira, sink.detail, getString(R.string.cast_mirroring_how, sinkName)), mira);
                    break;
                default:
                    String playName = player.name == null ? name : player.name;
                    views.card(cards, org.lumen.icons.R.drawable.lumen_ic_play, R.string.cast_dlna, R.string.cast_dlna_title,
                            dlna == CardState.OFF ? getString(R.string.cast_dlna_off) : getString(R.string.cast_dlna_how, playName),
                            dlna);
            }
        }
    }

    /**
     * The rows, in the order of the cards: AirPlay, Miracast (where the image has the sink), the code on the screen,
     * ask before connecting, the device name; then the AirPlay picture rows, the Miracast picture row and the licences.
     */
    private void buildRows(CardState mira) {
        OtherReceivers.Sink sink = others.sink;
        View had = getCurrentFocus();
        if (had != null && had.getTag() instanceof String) focusedLabel = (String) had.getTag();
        rows.removeAllViews();
        boolean sinkRows = CastRules.mirroringRows(mira);
        boolean on = prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED);
        int pm = new Prefs.Config(this).pinMode;
        firstRow = views.row(rows, getString(R.string.cast_airplay), null, CastViews.End.of(on), v -> { toggleAirPlay(this); refresh(); });
        if (sinkRows) views.row(rows, getString(R.string.cast_miracast), null, CastViews.End.of(sink.enabled), v -> others.set("set_enabled", !sink.enabled));
        views.choice(rows, getString(R.string.cast_row_code), getString(pm == NativeBridge.PIN_RANDOM ? R.string.access_pin
                : pm == NativeBridge.PIN_FIXED ? R.string.access_fixed : R.string.access_off), this::stepCode);
        if (pm == NativeBridge.PIN_FIXED) {
            String fp = prefs.getString(Prefs.FIXED_PIN, "");
            views.row(rows, getString(R.string.access_fixed), Prefs.validPin(fp) ? fp : "", CastViews.End.NONE, v -> dialogs.editFixedPin(false));
        }
        if (sinkRows) views.row(rows, getString(R.string.cast_row_ask), null, CastViews.End.of(sink.ask), v -> others.set("set_ask", !sink.ask));
        views.row(rows, getString(R.string.set_name), Prefs.name(this), CastViews.End.NONE, v -> dialogs.editName(this::saveName));
        views.header(rows, getString(R.string.cast_airplay));
        boolean k4 = prefs.getBoolean(Prefs.QUALITY_4K, Prefs.DEF_QUALITY_4K);
        if (ModelData.get(this).mirror4k) {                   // the model data: only where the chip decodes 4K HEVC
            views.choice(rows, getString(R.string.set_quality), getString(k4 ? R.string.quality_4k : R.string.quality_1080),
                    d -> save(prefs.edit().putBoolean(Prefs.QUALITY_4K, !k4)));
        }
        int lat = latencyIndex();
        views.choice(rows, getString(R.string.set_latency), getString(LATENCY_TEXT[lat]),
                d -> save(prefs.edit().putInt(Prefs.LATENCY_MS, Prefs.LATENCIES[Math.floorMod(lat + d, LATENCY_TEXT.length)])));
        flag(R.string.set_takeover, Prefs.NOHOLD, Prefs.DEF_NOHOLD);
        flag(R.string.set_video_links, Prefs.VIDEO_URL, Prefs.DEF_VIDEO_URL);
        flag(R.string.set_music_screen, Prefs.MUSIC_SCREEN, Prefs.DEF_MUSIC_SCREEN);
        if (pm != NativeBridge.PIN_OFF || !Prefs.trusted(prefs).isEmpty()) {   // trusted devices exist only with a code
            views.row(rows, getString(R.string.set_forget), getString(R.string.trusted_count, Prefs.trusted(prefs).size()), CastViews.End.NONE, v -> {
                TvFocus.toast(this, AirPlayService.forgetTrusted(this) ? R.string.forget_done : R.string.forget_failed, false);
                refresh();
            });
        }
        if (sinkRows) {
            views.header(rows, getString(R.string.cast_miracast));
            views.choice(rows, getString(R.string.set_quality), sink.quality == null ? "" : sink.quality,
                    d -> others.set("set_quality", d > 0 ? "1" : "-1"));
        }
        views.row(rows, getString(R.string.cast_row_licences), null, CastViews.End.PAGE, v -> dialogs.showLicences());
        View f = focusedLabel == null ? null : rows.findViewWithTag(focusedLabel);
        if (f != null && f.isFocusable()) f.requestFocus();
    }

    private static final int[] LATENCY_TEXT = {R.string.latency_low, R.string.latency_normal, R.string.latency_smooth};

    /** Prefs.LATENCIES index of the saved delay (normal when it is none of them). */
    private int latencyIndex() {
        int lat = Prefs.latencyMs(prefs);
        for (int i = 0; i < Prefs.LATENCIES.length; i++) if (Prefs.LATENCIES[i] == lat) return i;
        return 1;
    }

    /** The code on the screen: off, a code on first connection, a fixed code (asked for when none is saved yet). */
    private void stepCode(int dir) {
        int next = Math.floorMod(new Prefs.Config(this).pinMode + dir, 3);
        if (next == NativeBridge.PIN_FIXED && !Prefs.validPin(prefs.getString(Prefs.FIXED_PIN, null))) {
            dialogs.editFixedPin(true);
        } else {
            save(prefs.edit().putInt(Prefs.PIN_MODE, next));
        }
    }

    private void flag(int label, String key, boolean def) {
        boolean v = prefs.getBoolean(key, def);
        views.row(rows, getString(label), null, CastViews.End.of(v), x -> save(prefs.edit().putBoolean(key, !v)));
    }

    /** Saved at once, then the receiver picks the change up. */
    private void save(SharedPreferences.Editor e) {
        e.commit();
        AirPlayService.reload(this);
        refresh();
    }

    // ------------------------------------------------------------------ the name

    /**
     * The projector's name (Settings.Global device_name, as Android Settings writes it): AirPlay and screen mirroring
     * both follow it, so one name shows on every phone and computer. The AirPlay-only name is dropped; if the system
     * refuses the write, the name stays an AirPlay-only one (the old behaviour of the AirPlay settings).
     */
    private void saveName(String n) {
        if (n.isEmpty()) return;
        SharedPreferences.Editor e = prefs.edit();
        try {
            if (!Settings.Global.putString(getContentResolver(), Settings.Global.DEVICE_NAME, n)) throw new SecurityException("not taken");
            e.remove(Prefs.NAME);
            // one name everywhere: the Miracast receiver drops a name of its own and lists this one
            others.set("follow_name", (String) null);
        } catch (SecurityException se) {
            Log.w(TAG, "device name: " + se);
            e.putString(Prefs.NAME, n);
        }
        e.commit();
        AirPlayService.reload(this);
        refresh();
    }

    /** The AirPlay switch: saved at once, the receiver starts or stops. */
    static boolean toggleAirPlay(Context c) {
        SharedPreferences p = Prefs.get(c);
        boolean on = !p.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED);
        p.edit().putBoolean(Prefs.ENABLED, on).commit();
        AirPlayService.reload(c);
        return on;
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
