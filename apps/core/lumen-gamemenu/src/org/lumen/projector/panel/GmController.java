// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.projector.R;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * State and keys of one shown game menu (GameMenu.MenuPanel); GmView draws it, GameMenu.Io talks to the projector.
 * Main thread only. Every value on screen comes from a HAL read (or the read-back after a write); a chosen value is
 * shown at once and replaced by the read-back when it arrives.
 */
final class GmController {
    final Context app;
    final GameMenu.Io io;
    final int port;
    final boolean first;
    /** What the CEC list says about the device behind the port; replaced while the menu is open (onSource). */
    GmTheme.Source source;
    /** The user marked this input as a console (GamePrefs, Projector settings). */
    final boolean consolePort;
    /**
     * Name on the card (GmTheme.shownName, null = the port), the device's own picture (autoTheme, from source and the
     * ALLM read) and the picture shown (theme: autoTheme unless the menu theme row names another).
     */
    String cecName, theme, autoTheme;
    /** The menu theme row (GmTheme.THEMES index), kept per HDMI port (GameMenu.sThemes); Auto unless picked. */
    int menuTheme;
    GmOverlays overlays;

    final GmModel.State state = new GmModel.State();
    GameMenu.Snap snap;
    boolean loaded;
    int arRaw = GmModel.BAD;

    // ---- focus
    int zone = GmFocus.Z_DOCK, idx, lastDock, preset;
    String popup;               // item whose popup is open, null = none
    int prow;                   // focused row of the popup (index into GmModel.options or AIM_ROW_*)
    int aimRow;
    boolean moving;             // crosshair move mode
    boolean shifting;           // screen shift band (stock ScreenOffsetDialog)
    int[] shiftArea;            // last Io.shift answer {left, top, width, height, panel}, null = none yet
    int shiftTop = -1, shiftH;  // the band in UI lines (stock locationTop / locationHeight)
    private boolean shiftResetHeld;   // the long OK of this press already reset
    Runnable confirmOk;         // Turbo question open
    int confirmIdx;             // 0 = switch on, 1 = cancel
    final Set<String> pending = new HashSet<>();
    String toast;
    long toastUntil;
    long shownAt;

    private GmView view;
    /** The window content: the stage with the real-time model, or the view alone (GmStage.wrap). */
    private View root;

    GmController(Context app, GameMenu.Io io, int port, boolean first, GmTheme.Source source, boolean consolePort) {
        this.app = app;
        this.io = io;
        this.port = port;
        this.first = first;
        this.source = source == null ? GmTheme.Source.NONE : source;
        this.consolePort = consolePort;
        menuTheme = GmTheme.index(GameMenu.sThemes.get(port));
        state.set(GmModel.TH, menuTheme);
        updateTheme();
    }

    /**
     * Theme and card name from the CEC source, the user's console mark and ALLM (a device that asks for game mode
     * itself is a console even when it names nothing). Called on every source or HAL update while the menu is open,
     * so a name that arrives after the menu opened (PS5: "Playback_1" first) still turns the picture into its pad.
     */
    private void updateTheme() {
        boolean hint = consolePort || (snap != null && Boolean.TRUE.equals(snap.allm));
        String a = GmTheme.theme(source, hint);
        String t = GmTheme.picture(menuTheme, a);
        if (!t.equals(theme) || !a.equals(autoTheme)) {
            Log.i(GameMenu.TAG, "HDMI " + port + " device " + source + (hint ? " (console hint)" : "") + ": " + a
                    + (t.equals(a) ? "" : ", menu theme " + GmTheme.token(menuTheme) + ": " + t));
        }
        autoTheme = a;
        theme = t;
        cecName = GmTheme.shownName(source);
    }

    /** A fresh CEC read of the port (GameMenu.Watch). Main thread. */
    void onSource(GmTheme.Source s) {
        if (s == null || s.same(source)) return;
        source = s;
        updateTheme();
        invalidate();
    }

    View view() {
        if (root == null) {
            view = new GmView(app, this);
            // The menu is one drawn view with no focusable child. A host whose window hands keys down the focus chain
            // (ActivityPanelHost) gives a key only to a focused view, so the menu
            // takes the focus itself; without it the D-pad and OK reach nothing and only BACK works.
            view.setFocusableInTouchMode(true);              // focusable, also after a mouse or touch input
            view.setDefaultFocusHighlightEnabled(false);
            view.setSoundEffectsEnabled(false);              // as before: the host's OK click never sounded here
            root = GmStage.wrap(app, view);
        }
        return root;
    }

    GmView gmView() {
        view();
        return view;
    }

    List<String> tiles() { return GmModel.visibleOrder(GameMenu.CAPS); }

    String focusedTile() {
        List<String> t = tiles();
        return t.isEmpty() ? null : t.get(Math.max(0, Math.min(idx, t.size() - 1)));
    }

    // ================================================================== lifecycle
    void onShown() {
        shownAt = SystemClock.uptimeMillis();
        gmView().requestFocus();
        gmView().enter();
        refresh();
    }

    void refresh() {
        io.read(port, s -> {
            applySnap(s);
            loaded = true;
            invalidate();
        });
    }

    void animateOut(Runnable end) { gmView().exit(end); }

    void onDismissed() {
        moving = false;
        shifting = false;
        if (overlays != null) overlays.setMoving(false);
        gmView().release();
    }

    void invalidate() { if (view != null) view.invalidate(); }

    // ================================================================== reads
    void applySnap(GameMenu.Snap s) {
        snap = s;
        if (s.closed != null) GameMenu.CAPS.close(s.closed);
        state.set(GmModel.LAT, GmModel.latOf(s.opt));
        state.set(GmModel.HFR, GmModel.hfrOf(s.opt));
        item(GmModel.SR, s.sr == 0 || s.sr == 1 ? s.sr : null);
        arRaw = s.ar;
        item(GmModel.AR, s.ar == GmModel.BAD ? null : s.ar);
        if (s.ar != GmModel.BAD) state.set(GmModel.AR, GmModel.arOf(s.ar));       // -1 for a frame of the HDMI page
        item(GmModel.VRR, s.vrr);
        item(GmModel.PIC, s.pic);
        item(GmModel.DARK, s.dark);
        item(GmModel.SND, s.snd);
        item(GmModel.CS, s.cs);
        item(GmModel.HDR, s.hdrMode);
        item(GmModel.FS, s.fs);
        state.width = s.width;
        state.height = s.height;
        state.hdr = s.hdr;
        updateTheme();
        if (overlays != null) {
            state.set(GmModel.AIM, overlays.aimOn() ? 1 : 0);
            state.set(GmModel.FPS, overlays.fpsPos());
        }
        clampFocus();
    }

    /** {@code raw} null: the vendor did not say it. */
    private void item(String k, Integer raw) {
        if (raw != null) GameMenu.CAPS.onRead(k, raw);
        state.set(k, raw == null ? GmModel.BAD : GmModel.plain(k, raw));
    }

    void clampFocus() {
        int n = tiles().size();
        if (idx >= n) idx = Math.max(0, n - 1);
        if (lastDock >= n) lastDock = Math.max(0, n - 1);
        if (popup != null && !GameMenu.CAPS.visible(popup)) popup = null;
        if (view != null) gmView().syncFocus(focusId());
    }

    // ================================================================== keys
    private static int dir(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return GmFocus.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return GmFocus.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return GmFocus.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return GmFocus.RIGHT;
            default: return -1;
        }
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** Every key before the views; true = consumed. BACK goes to back() through the panel. */
    boolean key(KeyEvent ev) {
        int code = ev.getKeyCode();
        int d = dir(code);
        boolean ok = isOk(code);
        if (d < 0 && !ok) return false;
        if (ev.getAction() != KeyEvent.ACTION_DOWN) {
            if (ok) shiftResetHeld = false;
            return true;
        }
        if (ev.getRepeatCount() > 0 && !moving && !shifting && popup == null && d < 0) return true;
        try {
            if (shifting) shiftKey(d, ok, ev.isLongPress());       // stock: event.isLongPress() && DPAD_CENTER
            else if (confirmOk != null) confirmKey(d, ok);
            else if (popup != null) popupKey(d, ok);
            else dockKey(d, ok);
        } catch (Throwable t) {
            Log.w(GameMenu.TAG, "key " + code + ": " + t);
        }
        // every handled key redraws: nothing else repaints a popup on a computer or a console without ALLM (the
        // focused row would stay where it was while UP / DOWN move the hidden focus)
        invalidate();
        return true;
    }

    /** BACK: question, move mode, popup, then the menu (false = close). */
    boolean back() {
        if (confirmOk != null) { confirmOk = null; invalidate(); return true; }
        if (moving) { setMoving(false); invalidate(); return true; }
        if (shifting) { shifting = false; invalidate(); return true; }
        if (popup != null) { closePopup(); return true; }
        return false;
    }

    private void dockKey(int d, boolean ok) {
        int nTiles = tiles().size();
        if (ok) {
            if (zone == GmFocus.Z_PRESETS) applyPreset(preset);
            else if (focusedTile() != null) openPopup(focusedTile());
            return;
        }
        int[] m = GmFocus.move(zone, zone == GmFocus.Z_DOCK ? idx : preset, lastDock, d, nTiles, GmModel.PRESETS);
        int oldZone = zone;
        String oldFocus = focusId();
        zone = m[0];
        if (zone == GmFocus.Z_DOCK) idx = m[1]; else preset = m[1];
        lastDock = m[2];
        if (oldZone == GmFocus.Z_DOCK && zone == GmFocus.Z_DOCK) lastDock = idx;
        String now = focusId();
        if (!now.equals(oldFocus)) gmView().onFocusMoved(oldFocus, now);
    }

    /** Id of the focused dock element: "t:<item>" or "p:<preset>". */
    String focusId() {
        if (zone == GmFocus.Z_PRESETS) return "p:" + preset;
        String t = focusedTile();
        return t == null ? "none" : "t:" + t;
    }

    // ---- popups
    void openPopup(String k) {
        int r = GmModel.popupRefused(k, state);
        if (r != GmModel.OK) { toast(ruleText(r)); return; }
        if (GmModel.SO.equals(k)) { startShift(); return; }
        popup = k;
        if (GmModel.AIM.equals(k)) {
            aimRow = GmFocus.AIM_ROW_TOGGLE;
            prow = 0;
        } else {
            List<Integer> o = GmModel.options(k);
            int cur = state.get(k);
            int at = o.indexOf(cur);
            prow = at < 0 ? 0 : at;
        }
        gmView().onPopup();
        invalidate();
    }

    void closePopup() {
        setMoving(false);
        popup = null;
        gmView().onPopup();
        invalidate();
    }

    private void popupKey(int d, boolean ok) {
        String k = popup;
        if (GmModel.AIM.equals(k)) { aimKey(d, ok); return; }
        List<Integer> o = GmModel.options(k);
        if (ok) {
            if (prow >= 0 && prow < o.size()) choose(k, o.get(prow));
            return;
        }
        if (d == GmFocus.UP || d == GmFocus.DOWN) {
            int was = prow;
            prow = GmFocus.popupMove(prow, d, o.size());
            if (prow != was) gmView().onPopupRow(was, prow);
        }
    }

    private void aimKey(int d, boolean ok) {
        GmOverlays ov = overlays;
        if (ov == null) return;
        if (moving) {
            if (ok) { setMoving(false); return; }
            if (d >= 0) {
                int[] p = GmFocus.aimNudge(ov.aimX(), ov.aimY(), d);
                ov.setAimPos(p[0], p[1]);
            }
            return;
        }
        if (ok) {
            switch (aimRow) {
                case GmFocus.AIM_ROW_TOGGLE: ov.setAimOn(!ov.aimOn()); break;
                case GmFocus.AIM_ROW_MOVE: ov.setAimOn(true); setMoving(true); break;
                default: ov.setAimOn(true); break;
            }
            state.set(GmModel.AIM, ov.aimOn() ? 1 : 0);
            return;
        }
        if (d < 0) return;
        int[] m = GmFocus.aimMove(aimRow, ov.aimStyle(), ov.aimColour(), d);
        boolean changed = m[1] != ov.aimStyle() || m[2] != ov.aimColour();
        aimRow = m[0];
        if (changed) {
            ov.setAimStyle(m[1], m[2]);
            ov.setAimOn(true);
            state.set(GmModel.AIM, 1);
        }
    }

    // ---- screen shift (stock ScreenOffsetDialog)
    private void startShift() {
        shifting = true;
        shiftArea = null;
        shiftTop = -1;
        shiftResetHeld = false;
        io.shift(GmShift.READ, port, 0, this::onShiftArea);
        invalidate();
    }

    /** An Io.shift answer: the band follows the area read (null: refused or no answer, the shift closes). */
    void onShiftArea(int[] a) {
        if (!shifting) return;
        if (a == null || a.length < 5) {
            shifting = false;
            toast(R.string.lumen_gm_failed_soft);
            return;
        }
        shiftArea = a;
        int[] b = GmShift.band(a);
        shiftTop = b[0];
        shiftH = b[1];
        invalidate();
    }

    /** UP / DOWN move the band and send its panel line at once; a long OK restores the frame; short OK does nothing. */
    private void shiftKey(int d, boolean ok, boolean longOk) {
        if (shiftArea == null) return;
        if (ok) {
            if (longOk && !shiftResetHeld) {
                shiftResetHeld = true;
                io.shift(GmShift.RESET, port, 0, this::onShiftArea);
            }
            return;
        }
        if (d != GmFocus.UP && d != GmFocus.DOWN) return;
        int top = GmShift.nudge(shiftTop, shiftH, d);
        if (top == shiftTop) return;
        shiftTop = top;
        io.shift(GmShift.MOVE, port, GmShift.wire(top, shiftArea[4]), a -> {
            if (a == null) onShiftArea(null); else shiftArea = a;      // the band stays where the user put it
        });
    }

    private void setMoving(boolean on) {
        moving = on;
        if (overlays != null) overlays.setMoving(on);
    }

    // ---- the Turbo question
    void confirm(Runnable ok) {
        confirmOk = ok;
        confirmIdx = 0;
        invalidate();
    }

    private void confirmKey(int d, boolean ok) {
        if (d == GmFocus.LEFT || d == GmFocus.RIGHT) confirmIdx = 1 - confirmIdx;
        else if (ok) {
            Runnable r = confirmOk;
            confirmOk = null;
            if (confirmIdx == 0 && r != null) r.run();
        }
        invalidate();
    }

    void toast(int res) { if (res != 0) toast(app.getString(res)); }

    void toast(String t) {
        toast = t;
        toastUntil = SystemClock.uptimeMillis() + 2_400;
        invalidate();
    }

    // ================================================================== writes
    /** A value picked in a popup: stock rules, the Turbo question, then the write and its read-back. */
    void choose(String k, int v) {
        if (GmModel.TH.equals(k)) {               // stock OtherViewModel.setMenuTheme: stored, the menu changes at once
            if (!GmModel.optionOffered(k, v) || v == menuTheme) return;
            menuTheme = v;
            state.set(k, v);
            GameMenu.sThemes.put(port, GmTheme.token(v));
            updateTheme();
            invalidate();
            return;
        }
        if (GmModel.FPS.equals(k)) {
            if (overlays != null) overlays.setFps(v);
            state.set(k, v);
            return;
        }
        int r = GmModel.refuse(k, v, state);
        if (r != GmModel.OK) { toast(ruleText(r)); return; }
        if (v == state.get(k) || pending.contains(k)) return;
        if (GmModel.LAT.equals(k) || GmModel.HFR.equals(k)) {
            // speed and HFR are one 648 option: never two of them in flight
            if (pending.contains(GmModel.LAT) || pending.contains(GmModel.HFR)) return;
            int lat = GmModel.LAT.equals(k) ? v : state.get(GmModel.LAT);
            int hfr = GmModel.HFR.equals(k) ? v : state.get(GmModel.HFR);
            if (lat == GmModel.BAD || hfr == GmModel.BAD) { toast(R.string.lumen_gm_failed_soft); return; }
            final int opt = GmModel.option(lat, hfr);
            final boolean toTurbo = lat == 1 && state.get(GmModel.LAT) != 1;
            // the quick panel's note after top speed (207 reset the keystone to the full frame)
            Runnable go = () -> write(GmModel.SPEED, opt, k, v,
                    ok -> toast(!ok ? R.string.lumen_gm_failed_soft : toTurbo ? R.string.lumen_m_panel_speed_top_note : 0));
            int curLat = state.get(GmModel.LAT);
            if (GmModel.LAT.equals(k) && GmModel.askTurbo(curLat, v, null)) {
                io.fullFrame(full -> {
                    if (GmModel.askTurbo(curLat, v, full)) confirm(go); else go.run();
                });
            } else {
                go.run();
            }
            return;
        }
        write(k, v, k, v, null);
    }

    /** One write; {@code after} (may be null) runs with true when the read-back agreed. */
    void write(String key, int value, String item, int itemValue, java.util.function.Consumer<Boolean> after) {
        final int before = state.get(item);
        state.set(item, itemValue);
        pending.add(item);
        invalidate();
        io.apply(key, value, port, (back, s) -> {
            pending.remove(item);
            boolean ok = GmModel.SPEED.equals(key) ? back == value : GmModel.read(key, back) == value;
            applySnap(s);
            if (!ok) {
                boolean hidden = !GameMenu.CAPS.visible(item);
                Log.w(GameMenu.TAG, key + "=" + value + " not confirmed (read back " + back + "), was " + before
                        + (hidden ? ": item hidden this boot" : ""));
                if (after == null) toast(hidden ? R.string.lumen_gm_failed : R.string.lumen_gm_failed_soft);
                if (hidden && item.equals(popup)) closePopup();
            }
            if (after != null) after.accept(ok);
            invalidate();
        });
    }

    String ruleText(int r) {
        switch (r) {
            case GmModel.R_VRR_WIDE: return app.getString(R.string.lumen_gm_rule_vrr_wide);
            case GmModel.R_AR_VRR: return app.getString(R.string.lumen_gm_rule_ar_vrr);
            case GmModel.R_HFR_VRR: return app.getString(R.string.lumen_gm_rule_hfr_vrr);
            case GmModel.R_VRR_SPEED: return app.getString(R.string.lumen_gm_rule_vrr_speed);
            case GmModel.R_HDR_SIGNAL: return app.getString(R.string.lumen_gm_rule_hdr_signal);
            case GmModel.R_FS_SPEED: return app.getString(R.string.lumen_gm_rule_vrr_speed);
            case GmModel.R_FS_WIDE: return app.getString(R.string.lumen_gm_rule_vrr_wide);
            case GmModel.R_HFR_FS: return app.getString(R.string.lumen_gm_rule_hfr_fs);
            case GmModel.R_SO_RATIO: return app.getString(R.string.lumen_gm_rule_so_ratio);
            default: return app.getString(R.string.lumen_gm_failed_soft);
        }
    }

    // ---- presets
    void applyPreset(int p) {
        final List<GmModel.Step> plan = GmModel.plan(p, state, GameMenu.CAPS);
        final String name = presetName(p);
        if (plan.isEmpty()) {
            toast(app.getString(R.string.lumen_gm_preset_on, name));
            return;
        }
        boolean turbo = false;
        for (GmModel.Step st : plan) {
            if (GmModel.SPEED.equals(st.key) && GmModel.latOf(st.value) == 1) turbo = true;
        }
        final int curLat = state.get(GmModel.LAT);
        Runnable go = () -> runSteps(plan, 0, name, 0);
        if (turbo && GmModel.askTurbo(curLat, 1, null)) {
            io.fullFrame(full -> {
                if (GmModel.askTurbo(curLat, 1, full)) confirm(go); else go.run();
            });
        } else {
            go.run();
        }
    }

    private void runSteps(List<GmModel.Step> plan, int i, String name, int failed) {
        if (i >= plan.size()) {
            toast(failed == 0 ? app.getString(R.string.lumen_gm_preset_on, name) : app.getString(R.string.lumen_gm_preset_partly, name));
            return;
        }
        GmModel.Step st = plan.get(i);
        if (!GmModel.SPEED.equals(st.key) && GmModel.isGated(st.key) && !GameMenu.CAPS.visible(st.key)) {
            runSteps(plan, i + 1, name, failed);
            return;
        }
        String item = GmModel.SPEED.equals(st.key) ? GmModel.LAT : st.key;
        int itemValue = GmModel.SPEED.equals(st.key) ? GmModel.latOf(st.value) : st.value;
        write(st.key, st.value, item, itemValue, ok -> runSteps(plan, i + 1, name, failed + (ok ? 0 : 1)));
    }

    String presetName(int p) {
        return app.getString(p == GmModel.P_COMPETE ? R.string.lumen_gm_preset_compete
                : p == GmModel.P_BALANCE ? R.string.lumen_gm_preset_balance : R.string.lumen_gm_preset_story);
    }
}
