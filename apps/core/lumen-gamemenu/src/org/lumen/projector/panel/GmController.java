// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.menu.Arrow;
import org.lumen.projector.R;
import org.lumen.ui.KeySound;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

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
    private GmFocus.Place place = new GmFocus.Place(GmFocus.Zone.DOCK, 0, 0);
    GmItem popup;               // item whose popup is open, null = none
    int prow;                   // focused row of the popup (index into GmModel.options)
    GmFocus.AimRow aimRow;      // that of the crosshair's popup
    boolean moving;             // crosshair move mode
    boolean shifting;           // screen shift band (stock ScreenOffsetDialog)
    int[] shiftArea;            // last Io.shift answer {left, top, width, height, panel}, null = none yet
    int shiftTop = -1, shiftH;  // the band in UI lines (stock locationTop / locationHeight)
    private boolean shiftResetHeld;   // the long OK of this press already reset
    Runnable confirmOk;         // Turbo question open
    int confirmIdx;             // 0 = switch on, 1 = cancel
    /** Written, and not read back yet. */
    final Set<GmItem> pending = EnumSet.noneOf(GmItem.class);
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
        state.set(GmItem.THEME, menuTheme);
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

    List<GmItem> tiles() { return GameMenu.CAPS.tiles(); }

    /** The tile with the focus, null while a preset has it. */
    GmItem focusedTile() {
        List<GmItem> t = tiles();
        return place.zone() != GmFocus.Zone.DOCK || t.isEmpty() ? null : t.get(Math.min(place.at(), t.size() - 1));
    }

    /** The tile or the preset with the focus, null for nothing. */
    GmSpot focused() { return place.zone() == GmFocus.Zone.PRESETS ? GmPreset.values()[place.at()] : focusedTile(); }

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
        if (s.closed != null) GameMenu.CAPS.close(GmItem.of(s.closed));
        state.set(GmItem.LAT, GmModel.latOf(s.opt));
        state.set(GmItem.HFR, GmModel.hfrOf(s.opt));
        item(GmItem.SR, s.sr == 0 || s.sr == 1 ? s.sr : null);
        arRaw = s.ar;
        item(GmItem.AR, s.ar == GmModel.BAD ? null : s.ar);
        if (s.ar != GmModel.BAD) state.set(GmItem.AR, GmModel.arOf(s.ar));       // -1 for a frame of the HDMI page
        item(GmItem.VRR, s.vrr);
        item(GmItem.PIC, s.pic);
        item(GmItem.DARK, s.dark);
        item(GmItem.SND, s.snd);
        item(GmItem.CS, s.cs);
        item(GmItem.HDR, s.hdrMode);
        item(GmItem.FS, s.fs);
        state.width = s.width;
        state.height = s.height;
        state.hdr = s.hdr;
        updateTheme();
        if (overlays != null) {
            state.set(GmItem.AIM, overlays.aimOn() ? 1 : 0);
            state.set(GmItem.FPS, overlays.fpsPos());
        }
        clampFocus();
    }

    /** {@code raw} null: the vendor did not say it. */
    private void item(GmItem k, Integer raw) {
        if (raw != null) GameMenu.CAPS.onRead(k, raw);
        state.set(k, raw == null ? GmModel.BAD : GmModel.plain(k, raw));
    }

    /** An item may have gone with the read: the focus and the popup are on one that is there. */
    void clampFocus() {
        int last = Math.max(0, tiles().size() - 1);
        place = new GmFocus.Place(place.zone(), place.zone() == GmFocus.Zone.DOCK ? Math.min(place.at(), last) : place.at(), Math.min(place.lastDock(), last));
        if (popup != null && !GameMenu.CAPS.visible(popup)) popup = null;
        if (view != null) gmView().syncFocus(focused());
    }

    // ================================================================== keys
    private static boolean isOk(int code) {
        return KeySound.isOk(code) || code == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** Every key before the views; true = consumed. BACK goes to back() through the panel. */
    boolean key(KeyEvent ev) {
        int code = ev.getKeyCode();
        Arrow d = Arrow.of(code);
        boolean ok = isOk(code);
        if (d == null && !ok) return false;
        if (ev.getAction() != KeyEvent.ACTION_DOWN) {
            if (ok) shiftResetHeld = false;
            return true;
        }
        if (ev.getRepeatCount() > 0 && !moving && !shifting && popup == null && ok) return true;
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

    private void dockKey(Arrow d, boolean ok) {
        GmSpot before = focused();
        if (ok) {
            if (before instanceof GmPreset p) applyPreset(p);
            else if (before instanceof GmItem k) openPopup(k);
            return;
        }
        place = GmFocus.move(place, d, tiles().size(), GmPreset.COUNT);
        if (focused() != before) gmView().onFocusMoved(before, focused());
    }

    // ---- popups
    void openPopup(GmItem k) {
        GmRefusal no = GmModel.popupRefused(k, state);
        if (no != null) { toast(no.text); return; }
        if (k == GmItem.SO) { startShift(); return; }
        popup = k;
        aimRow = GmFocus.AimRow.TOGGLE;
        prow = Math.max(0, GmModel.options(k).indexOf(state.get(k)));
        gmView().onPopup();
        invalidate();
    }

    void closePopup() {
        setMoving(false);
        popup = null;
        gmView().onPopup();
        invalidate();
    }

    private void popupKey(Arrow d, boolean ok) {
        if (popup == GmItem.AIM) { aimKey(d, ok); return; }
        List<Integer> o = GmModel.options(popup);
        if (ok) {
            if (prow < o.size()) choose(popup, o.get(prow));
            return;
        }
        int was = prow;
        prow = GmFocus.popupMove(prow, d, o.size());
        if (prow != was) gmView().onPopupRow(was, prow);
    }

    private void aimKey(Arrow d, boolean ok) {
        GmOverlays ov = overlays;
        if (ov == null) return;
        if (moving) {
            if (ok) { setMoving(false); return; }
            int[] p = GmFocus.aimNudge(ov.aimX(), ov.aimY(), d);
            ov.setAimPos(p[0], p[1]);
            return;
        }
        if (ok) {
            ov.setAimOn(aimRow != GmFocus.AimRow.TOGGLE || !ov.aimOn());
            if (aimRow == GmFocus.AimRow.MOVE) setMoving(true);
        } else {
            GmFocus.Aim to = GmFocus.aimMove(new GmFocus.Aim(aimRow, ov.aimStyle(), ov.aimColour()), d);
            aimRow = to.row();
            if (to.style() == ov.aimStyle() && to.colour() == ov.aimColour()) return;
            ov.setAimStyle(to.style(), to.colour());
            ov.setAimOn(true);
        }
        state.set(GmItem.AIM, ov.aimOn() ? 1 : 0);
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
    private void shiftKey(Arrow d, boolean ok, boolean longOk) {
        if (shiftArea == null) return;
        if (ok) {
            if (longOk && !shiftResetHeld) {
                shiftResetHeld = true;
                io.shift(GmShift.RESET, port, 0, this::onShiftArea);
            }
            return;
        }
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

    private void confirmKey(Arrow d, boolean ok) {
        if (d != null && d.sideways()) confirmIdx = 1 - confirmIdx;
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
    void choose(GmItem k, int v) {
        if (k == GmItem.THEME) { chooseTheme(v); return; }
        if (k == GmItem.FPS) {
            if (overlays != null) overlays.setFps(v);
            state.set(k, v);
            return;
        }
        GmRefusal no = GmModel.refuse(k, v, state);
        if (no != null) { toast(no.text); return; }
        if (v == state.get(k) || pending.contains(k)) return;
        if (k == GmItem.LAT) chooseSpeed(v, state.get(GmItem.HFR), k);
        else if (k == GmItem.HFR) chooseSpeed(state.get(GmItem.LAT), v, k);
        else write(GmModel.Step.of(k, v), null);
    }

    /** Stock OtherViewModel.setMenuTheme: stored, the menu changes at once. */
    private void chooseTheme(int v) {
        if (!GmModel.offered(GmItem.THEME, v) || v == menuTheme) return;
        menuTheme = v;
        state.set(GmItem.THEME, v);
        GameMenu.sThemes.put(port, GmTheme.token(v));
        updateTheme();
        invalidate();
    }

    /** Speed and high frame rate, of which the user picked {@code k}: one 648 option, never two of them in flight. */
    private void chooseSpeed(int lat, int hfr, GmItem k) {
        if (pending.contains(GmItem.LAT) || pending.contains(GmItem.HFR)) return;
        if (lat == GmModel.BAD || hfr == GmModel.BAD) { toast(R.string.lumen_gm_failed_soft); return; }
        boolean toTurbo = lat == 1 && state.get(GmItem.LAT) != 1;
        // the quick panel's note after top speed (207 reset the keystone to the full frame)
        withQuestion(lat, () -> write(GmModel.Step.speed(lat, hfr, k),
                ok -> toast(!ok ? R.string.lumen_gm_failed_soft : toTurbo ? R.string.lumen_m_panel_speed_top_note : 0)));
    }

    /** {@code go} at once, or after the Turbo question where response speed {@code lat} is one the stock asks about. */
    private void withQuestion(int lat, Runnable go) {
        int now = state.get(GmItem.LAT);
        if (!GmModel.askTurbo(now, lat, null)) go.run();
        else io.fullFrame(full -> {
            if (GmModel.askTurbo(now, lat, full)) confirm(go);
            else go.run();
        });
    }

    /** One write; {@code after} (may be null) runs with true when the read-back agreed. */
    private void write(GmModel.Step step, Consumer<Boolean> after) {
        GmItem item = step.item();
        int before = state.get(item);
        state.set(item, step.value());
        pending.add(item);
        invalidate();
        io.apply(step.key(), step.sent(), port, (back, s) -> {
            pending.remove(item);
            boolean ok = step.took(back);
            applySnap(s);
            if (!ok) {
                boolean hidden = !GameMenu.CAPS.visible(item);
                Log.w(GameMenu.TAG, step + " not confirmed (read back " + back + "), was " + before
                        + (hidden ? ": item hidden this boot" : ""));
                if (after == null) toast(hidden ? R.string.lumen_gm_failed : R.string.lumen_gm_failed_soft);
                if (hidden && item == popup) closePopup();
            }
            if (after != null) after.accept(ok);
            invalidate();
        });
    }

    // ---- presets
    private void applyPreset(GmPreset p) {
        List<GmModel.Step> plan = GmModel.plan(p, state, GameMenu.CAPS);
        String name = app.getString(p.title);
        if (plan.isEmpty()) {
            toast(app.getString(R.string.lumen_gm_preset_on, name));
            return;
        }
        int lat = state.get(GmItem.LAT);
        for (GmModel.Step st : plan) if (st.item() == GmItem.LAT) lat = st.value();
        withQuestion(lat, () -> runSteps(plan, 0, name, 0));
    }

    private void runSteps(List<GmModel.Step> plan, int i, String name, int failed) {
        if (i >= plan.size()) {
            toast(app.getString(failed == 0 ? R.string.lumen_gm_preset_on : R.string.lumen_gm_preset_partly, name));
            return;
        }
        GmModel.Step st = plan.get(i);
        // closed by the projector after a step before it
        if (st.item().gated && !GameMenu.CAPS.visible(st.item())) runSteps(plan, i + 1, name, failed);
        else write(st, ok -> runSteps(plan, i + 1, name, failed + (ok ? 0 : 1)));
    }
}
