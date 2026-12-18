// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.menu.KeyTools;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The shared tool key rule (org.lumen.menu.KeyTools) on the REAL window hosts (OverlayHost and Panel of
 * apps/LumenProjector/core, ActivityPanelHost, PanelActivity and ToolActivity of lumen-menu) over a fake screen that gives
 * the key focus as WindowManager does: to the topmost window that is drawn and focusable, overlay windows above every
 * activity window. Owner bugs of 2026-11-13: (1) quick menu open, focus key held (manual focus), LEFT: the menu moved
 * and the lens did not; (2) the gear on the fine corner adjustment opened the quick menu instead of the view switch.
 */
public final class KeyToolsTest {
    private static int fails, checks;

    private static void ok(String what, boolean cond) {
        checks++;
        if (cond) System.out.println("ok   " + what);
        else { fails++; System.out.println("FAIL " + what); }
    }

    // ------------------------------------------------------------------ the fake screen
    /** Windows bottom to top; activity windows go under every overlay window. */
    static final class Screen implements WindowManager {
        final List<View> wins = new ArrayList<>();
        /** The window flags as the window manager last got them (addView, updateViewLayout), never the live params. */
        final Map<View, Integer> flags = new HashMap<>();
        View focus;

        @Override public void addView(View v, ViewGroup.LayoutParams p) {
            v.setLayoutParams(p);
            flags.put(v, wmFlags(p));
            wins.add(v);
            v.attached = true;
            v.dispatchAttached(true);
            refocus();
        }

        @Override public void updateViewLayout(View v, ViewGroup.LayoutParams p) {
            v.setLayoutParams(p);
            flags.put(v, wmFlags(p));
            refocus();
        }

        @Override public void removeViewImmediate(View v) {
            if (!wins.remove(v)) throw new IllegalArgumentException("not added");
            v.dispatchAttached(false);
            v.attached = false;
            flags.remove(v);
            if (focus == v) { focus = null; v.windowFocus = false; v.dispatchWindowFocusChanged(false); }
            refocus();
        }

        /** An activity's window (its content view), above the other activity windows, below every overlay. */
        void addActivity(View root) {
            int i = 0;
            while (i < wins.size() && !overlay(wins.get(i))) i++;
            root.setLayoutParams(new WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION, 0, 0));
            flags.put(root, 0);
            wins.add(i, root);
            root.attached = true;
            root.dispatchAttached(true);
            refocus();
        }

        void remove(View root) { removeViewImmediate(root); }

        static boolean overlay(View v) {
            return ((WindowManager.LayoutParams) v.getLayoutParams()).type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        }

        static int wmFlags(ViewGroup.LayoutParams p) {
            return p instanceof WindowManager.LayoutParams ? ((WindowManager.LayoutParams) p).flags : 0;
        }

        boolean focusable(View v) {
            return v.getVisibility() == View.VISIBLE
                    && (flags.getOrDefault(v, 0) & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0;
        }

        void refocus() {
            View top = null;
            for (int i = wins.size() - 1; i >= 0; i--) if (focusable(wins.get(i))) { top = wins.get(i); break; }
            if (top == focus) return;
            View old = focus;
            focus = top;
            if (old != null) { old.windowFocus = false; old.dispatchWindowFocusChanged(false); }
            if (top != null) { top.windowFocus = true; top.dispatchWindowFocusChanged(true); }
        }

        /** A remote key: DOWN and UP to the window that has the focus now. */
        void press(int code) {
            long t = Looper.now;
            if (focus != null) focus.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
            if (focus != null) focus.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        }
    }

    /** A content view that records the keys its window gets. */
    static final class Keys extends FrameLayout {
        final List<String> got = new ArrayList<>();

        Keys(Context c) { super(c); }

        @Override public boolean dispatchKeyEvent(KeyEvent e) { got.add(e.toString()); return true; }
    }

    /** A menu panel (the quick menu): its page state lives in the object, so "the same place" is the same object. */
    static class TestPanel extends Panel {
        final List<String> keys = new ArrayList<>();
        int created, dismissed;
        String page = "keystone";

        @Override protected View onCreateView(Context c) { created++; return new FrameLayout(c); }

        @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
            return OverlayHost.params(600, ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.END);
        }

        @Override protected boolean onKeyEvent(KeyEvent e) { keys.add(e.toString()); return true; }

        @Override protected void onShown(View root) { }

        @Override protected void animateOut(View root, Runnable end) { end.run(); }

        @Override protected void onDismissed() { dismissed++; }
    }

    /** The fine corner adjustment: a tool panel whose MENU switches the view, the held gear its pixel steps. */
    static final class CornerPanel extends TestPanel {
        int view, held;

        @Override protected boolean takesMenuKey() { return true; }

        @Override protected void onMenuHeld() { held++; }

        @Override protected boolean onKeyEvent(KeyEvent e) {
            keys.add(e.toString());
            if (e.getKeyCode() == KeyEvent.KEYCODE_MENU && e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) view = (view + 1) % 3;
            return true;
        }
    }

    /** Manual focus: a tool screen (the real ToolActivity base) whose window records its keys. */
    static final class FocusTool extends ToolActivity {
        final Keys window;
        final List<Boolean> menuKeys = new ArrayList<>();

        FocusTool(Context c) { window = new Keys(c); setContentView(window); }

        @Override public void onMenuKey(boolean held) { menuKeys.add(held); finish(); }
    }

    /** The X50 subtitle mask editor: a tool screen stock shows without its menu (KeyTools.Tool.hidesMenu). */
    static final class MaskTool extends ToolActivity {
        final Keys window;

        MaskTool(Context c) { window = new Keys(c); setContentView(window); }

        @Override public void onMenuKey(boolean held) { finish(); }

        @Override public boolean hidesMenu() { return true; }
    }

    /**
     * Manual focus as the overlay host apps show it since a user report: the REAL ToolWindow base (an overlay window of the
     * host, no activity), whose window records its keys; any other key than LEFT / RIGHT / OK closes it at its DOWN.
     */
    static final class FocusWin extends ToolWindow {
        final List<String> keys = new ArrayList<>();
        final List<Boolean> menuKeys = new ArrayList<>(), focus = new ArrayList<>();
        int opened, closed;
        /** The family refuses it once on screen (Family.focusResumeRefused: the HAL feature is off). */
        boolean refuse;

        @Override protected View onCreateView(Context c) { return new FrameLayout(c); }

        @Override protected boolean onOpened() { opened++; return !refuse; }

        @Override protected void onClosed() { closed++; }

        @Override protected boolean onKey(KeyEvent e) {
            keys.add(e.toString());
            int k = e.getKeyCode();
            boolean stays = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_CENTER;
            if (!stays && e.getAction() == KeyEvent.ACTION_DOWN) close();
            return true;
        }

        @Override protected void onFocus(boolean has) { focus.add(has); }

        @Override public void onMenuKey(boolean held) { menuKeys.add(held); close(); }
    }

    /** The app in front, a player: an activity whose lifecycle only the test drives (paused = it got onPause). */
    static final class Player extends Activity {
        final Keys window;
        int paused;

        Player(Context c) { window = new Keys(c); setContentView(window); }

        @Override protected void onPause() { paused++; }
    }

    /** The gear's short press in KeyReceiver: the tool rule first, else the quick menu toggles. */
    static int toggles;

    static void gearShort() { if (!KeyTools.menuKey(false)) toggles++; }

    static void gearLong() { KeyTools.menuKey(true); }

    // ------------------------------------------------------------------ the rule alone
    static final class RecHost implements KeyTools.Host {
        boolean on, tool, panel;
        final List<Boolean> asides = new ArrayList<>();
        final List<Boolean> menu = new ArrayList<>();

        @Override public void aside(boolean a) { if (on) asides.add(a); }

        @Override public boolean panelOnScreen() { return on && panel; }

        @Override public boolean menuKey(boolean held) { if (on && tool) { menu.add(held); return true; } return false; }
    }

    static final class Rec implements KeyTools.Tool {
        final List<Boolean> got = new ArrayList<>();

        @Override public void onMenuKey(boolean held) { got.add(held); }
    }

    private static void rule() {
        ok("rule: no tool, the gear does what it always did", !KeyTools.menuKey(false) && !KeyTools.menuKey(true) && KeyTools.front() == null);
        RecHost h = new RecHost();
        h.on = true;
        KeyTools.addHost(h);
        Rec a = new Rec(), b = new Rec();
        KeyTools.shown(a);
        ok("rule: the first tool screen sends the panels aside once", h.asides.equals(List.of(true)));
        KeyTools.shown(a);
        ok("rule: a second onResume of the same tool sends nothing again", h.asides.equals(List.of(true)));
        ok("rule: the gear short and held go to the tool in front", KeyTools.menuKey(false) && KeyTools.menuKey(true)
                && a.got.equals(List.of(false, true)));
        KeyTools.shown(b);
        ok("rule: a tool over a tool takes the key, no second aside", KeyTools.menuKey(false) && b.got.equals(List.of(false))
                && a.got.size() == 2 && h.asides.equals(List.of(true)));
        KeyTools.gone(a);
        ok("rule: the lower tool leaving keeps the panels aside", KeyTools.front() == b && h.asides.equals(List.of(true)));
        KeyTools.gone(new Rec());
        ok("rule: a tool that never came changes nothing", KeyTools.front() == b && h.asides.equals(List.of(true)));
        h.panel = true;
        ok("rule: a menu opened over the tool screen keeps the gear (it closes that menu)", !KeyTools.menuKey(false) && b.got.size() == 1);
        h.panel = false;
        h.tool = true;
        ok("rule: a tool panel on screen takes the gear before the tool screen", KeyTools.menuKey(true) && h.menu.equals(List.of(true))
                && b.got.size() == 1);
        h.tool = false;
        KeyTools.gone(b);
        ok("rule: the last tool leaving brings the panels back once", KeyTools.front() == null && h.asides.equals(List.of(true, false)));
        ok("rule: no tool left, the gear opens the menu again", !KeyTools.menuKey(false));
        h.on = false;
    }

    // ------------------------------------------------------------------ overlay host (Z9X, HB, Play 6)
    private static void overlay(Context app, Screen scr) {
        OverlayHost host = OverlayHost.get(app);
        TestPanel menu = new TestPanel();
        host.show(menu);
        Looper.advance(10);
        View menuWin = menu.rootView();
        ok("overlay: the quick menu has the keys", scr.focus == menuWin);
        scr.press(KeyEvent.KEYCODE_DPAD_DOWN);
        ok("overlay: DOWN moves the menu", menu.keys.size() == 2);
        menu.page = "focus";                                       // the user went to the focus page
        menu.keys.clear();

        // the focus key held: KeyReceiver opens manual focus, its onResume runs before its window is on screen
        FocusTool tool = new FocusTool(app);
        tool.performResume();
        scr.addActivity(tool.window);
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) menuWin.getLayoutParams();
        ok("overlay: manual focus in front takes the key focus", scr.focus == tool.window);
        ok("overlay: the menu window is not focusable while it is in front (the window manager got the flag)",
                (lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0
                        && (scr.flags.get(menuWin) & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0);
        ok("overlay: the menu is not seen while manual focus is in front", menuWin.getVisibility() == View.INVISIBLE);
        scr.press(KeyEvent.KEYCODE_DPAD_LEFT);
        scr.press(KeyEvent.KEYCODE_DPAD_CENTER);
        scr.press(KeyEvent.KEYCODE_BACK);
        ok("overlay: LEFT, OK and BACK reach manual focus only", tool.window.got.size() == 6 && menu.keys.isEmpty());
        Looper.advance(120_000);
        ok("overlay: neither the focus loss nor the auto-hide closes the menu under manual focus", menu.isShowing()
                && host.current() == menu && menu.dismissed == 0);
        ok("overlay: the menu under a tool counts as no panel on screen", !host.panelOnScreen() && !host.menuKey(false));

        // the gear while manual focus is in front: its menu key (closes it), never the quick menu
        toggles = 0;
        gearShort();
        ok("overlay: the gear goes to manual focus, the quick menu does not toggle", toggles == 0
                && tool.menuKeys.equals(List.of(false)) && menu.isShowing());
        gearLong();
        ok("overlay: the held gear goes to manual focus too", tool.menuKeys.equals(List.of(false, true)));

        // manual focus ends (its onPause, then the window goes)
        tool.performPause();
        scr.remove(tool.window);
        ok("overlay: the menu is back with the keys", scr.focus == menuWin && menuWin.getVisibility() == View.VISIBLE
                && (lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0);
        scr.press(KeyEvent.KEYCODE_DPAD_LEFT);
        Looper.advance(OverlayHost.BACK_FOCUS_MS + 100);
        ok("overlay: in the same place: the same panel and page, never rebuilt, LEFT moves it", menu.isShowing()
                && menu.created == 1 && menu.dismissed == 0 && "focus".equals(menu.page) && menu.keys.size() == 2);
        host.dismissAll(false);

        // no key after manual focus: the menu's own timer runs again from the moment it is back
        TestPanel idle = new TestPanel();
        host.show(idle);
        FocusTool t1 = new FocusTool(app);
        t1.performResume();
        scr.addActivity(t1.window);
        Looper.advance(5_000);
        t1.performPause();
        scr.remove(t1.window);
        Looper.advance(Panel.DEFAULT_AUTO_HIDE_MS - 1_000);
        ok("overlay: back from aside it waits its whole timer", idle.isShowing());
        ok("overlay: then its auto-hide closes it as before", advanceCloses(idle, 1_000));

        // back from aside while another window keeps the focus: it closes as on a focus loss
        TestPanel kept = new TestPanel();
        host.show(kept);
        FocusTool t3 = new FocusTool(app);
        t3.performResume();
        scr.addActivity(t3.window);
        View card = new FrameLayout(app);
        host.addStatic(card, OverlayHost.fullscreenParams());
        Looper.advance(1_000);                                     // manual focus stays in front a while
        ok("overlay: a menu aside stays open while the tool is in front", kept.isShowing());
        t3.performPause();
        scr.remove(t3.window);
        Looper.advance(OverlayHost.BACK_FOCUS_MS + 100);
        ok("overlay: back without the focus (a card on top keeps it), the menu closes", !kept.isShowing() && scr.focus == card);
        host.removeStatic(card);

        // a menu opened over manual focus keeps the gear (it toggles that menu)
        FocusTool t2 = new FocusTool(app);
        t2.performResume();
        scr.addActivity(t2.window);
        TestPanel over = new TestPanel();
        host.show(over);
        toggles = 0;
        gearShort();
        ok("overlay: a menu opened over manual focus has the keys and the gear toggles it", scr.focus == over.rootView()
                && toggles == 1 && t2.menuKeys.isEmpty());
        host.dismissAll(false);
        t2.performPause();
        scr.remove(t2.window);

        // the fine corner adjustment (a tool panel): the gear is its MENU
        CornerPanel corner = new CornerPanel();
        host.show(corner);
        toggles = 0;
        gearShort();
        ok("corner: a short gear is one MENU press of the panel, the quick menu does not open", toggles == 0
                && corner.keys.equals(List.of("DOWN 82", "UP 82")) && corner.view == 1 && host.current() == corner);
        gearShort();
        gearShort();
        ok("corner: grid, over the picture, test quad, grid again", corner.view == 0);
        corner.keys.clear();
        gearLong();
        ok("corner: a held gear is the panel's onMenuHeld once (pixel steps), no key, no game menu, no settings, no reset",
                corner.keys.isEmpty() && corner.held == 1 && corner.view == 0 && host.current() == corner);
        gearLong();
        ok("corner: a second held gear reaches it again (pixel steps off)", corner.held == 2 && corner.keys.isEmpty());
        host.dismissAll(false);
        toggles = 0;
        gearShort();
        ok("corner closed: the gear opens the quick menu again", toggles == 1);
        TestPanel plain = new TestPanel();
        host.show(plain);
        toggles = 0;
        gearShort();
        ok("a menu panel is no tool panel: the gear toggles it", toggles == 1 && plain.keys.isEmpty());
        host.dismissAll(false);
    }

    private static boolean advanceCloses(Panel p, long ms) {
        Looper.advance(ms + 10);
        return !p.isShowing();
    }

    // ------------------------------------------------------------------ tool window (Z9X, RS 20, HB, Play 6 manual focus)
    /**
     * a user report (Z9X HB, DRM Play Lite restarted when manual focus closed): the manual focus of the overlay host apps is
     * an overlay window (ToolWindow), never an activity, so the player in front is never paused; opened from the remote
     * with the player alone and over the quick menu, which steps aside and comes back as with the tool activity.
     */
    private static void toolWindow(Context app, Screen scr) {
        OverlayHost host = OverlayHost.get(app);
        host.dismissAll(false);
        Looper.advance(10);
        Context.STARTED.clear();
        Player player = new Player(app);
        player.performResume();
        scr.addActivity(player.window);
        ok("tool window: the player in front has the keys", scr.focus == player.window);

        // the focus key held while a film plays: no menu on screen
        FocusWin f = new FocusWin();
        ok("tool window: it opens and comes in front", f.show(app) && f.isOpen() && f.opened == 1
                && KeyTools.front() == f && host.tool() == f);
        View w = f.rootView();
        WindowManager.LayoutParams wlp = (WindowManager.LayoutParams) w.getLayoutParams();
        ok("tool window: no activity is started, the player is never paused", Context.STARTED.isEmpty() && player.paused == 0);
        ok("tool window: one full-screen focusable overlay window above the player", Screen.overlay(w)
                && wlp.width == ViewGroup.LayoutParams.MATCH_PARENT && wlp.height == ViewGroup.LayoutParams.MATCH_PARENT
                && (scr.flags.get(w) & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0
                && scr.wins.indexOf(w) > scr.wins.indexOf(player.window));
        ok("tool window: it has the keys, the player only lost the window focus", scr.focus == w
                && scr.wins.contains(player.window) && !player.window.windowFocus);
        int wins = scr.wins.size();
        ok("tool window: a second open of the open tool adds nothing", f.show(app) && f.opened == 1 && scr.wins.size() == wins);
        scr.press(KeyEvent.KEYCODE_DPAD_LEFT);
        scr.press(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("tool window: LEFT and OK reach the tool, never the player", f.keys.size() == 4 && player.window.got.isEmpty());
        toggles = 0;
        gearShort();
        Looper.advance(10);
        ok("tool window: the gear closes it, the quick menu does not toggle", toggles == 0
                && f.menuKeys.equals(List.of(false)) && !f.isOpen() && f.closed == 1);
        ok("tool window: closed, its window gone, the player has the keys again and was never paused",
                !scr.wins.contains(w) && scr.focus == player.window && player.paused == 0 && host.tool() == null
                        && KeyTools.front() == null && Context.STARTED.isEmpty());

        // the focus key held while the quick menu is open on the focus page: the menu steps aside and comes back
        TestPanel menu = new TestPanel();
        host.show(menu);
        Looper.advance(10);
        View menuWin = menu.rootView();
        menu.page = "focus";
        FocusWin g = new FocusWin();
        g.show(app);
        WindowManager.LayoutParams mlp = (WindowManager.LayoutParams) menuWin.getLayoutParams();
        ok("tool window: over the menu it takes the keys, the menu aside (not focusable, not seen)", scr.focus == g.rootView()
                && (scr.flags.get(menuWin) & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0
                && (mlp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0
                && menuWin.getVisibility() == View.INVISIBLE && Context.STARTED.isEmpty());
        scr.press(KeyEvent.KEYCODE_DPAD_LEFT);
        Looper.advance(120_000);
        ok("tool window: LEFT reaches the tool only; no timer closes the tool or the menu under it", g.keys.size() == 2
                && menu.keys.isEmpty() && g.isOpen() && menu.isShowing() && menu.dismissed == 0);
        ok("tool window: the menu under the tool counts as no panel on screen", !host.panelOnScreen() && !host.menuKey(false));

        // a panel shown over the tool (the source key) takes the keys while it is up; the tool has them again after
        TestPanel over = new TestPanel();
        host.show(over);
        Looper.advance(10);
        ok("tool window: a panel shown over it has the keys, the tool stays open", scr.focus == over.rootView() && g.isOpen()
                && g.focus.get(g.focus.size() - 1) == Boolean.FALSE);
        host.dismissAll(false);
        Looper.advance(400);
        ok("tool window: that panel gone, the tool has the keys again", scr.focus == g.rootView() && g.isOpen()
                && g.focus.get(g.focus.size() - 1) == Boolean.TRUE);
        g.close();
        Looper.advance(10);
        ok("tool window: closed by its own key, the player is in front again", scr.focus == player.window && !g.isOpen());

        // the menu waits under the tool and is back in the same place
        TestPanel back = new TestPanel();
        host.show(back);
        Looper.advance(10);
        back.page = "focus";
        FocusWin h = new FocusWin();
        h.show(app);
        scr.press(KeyEvent.KEYCODE_BACK);
        Looper.advance(10);
        View backWin = back.rootView();
        ok("tool window: the UP of the BACK that closed it never reaches the closed tool", h.keys.equals(List.of("DOWN 4")));
        ok("tool window: BACK closes the tool, the menu is back with the keys on the same page", !h.isOpen()
                && scr.focus == backWin && backWin.getVisibility() == View.VISIBLE && back.isShowing()
                && back.created == 1 && "focus".equals(back.page));
        Looper.advance(OverlayHost.BACK_FOCUS_MS + 100);
        ok("tool window: the menu stays after the tool (it got the focus back in time)", back.isShowing());
        host.dismissAll(false);
        Looper.advance(10);

        // HOME, recents, the assistant and sleep close it, as a tool activity closed at onPause
        FocusWin home = new FocusWin();
        home.show(app);
        View hw = home.rootView();
        host.onCloseSystemDialogs("homekey");
        Looper.advance(10);
        ok("tool window: HOME closes it", !home.isOpen() && home.closed == 1 && !scr.wins.contains(hw)
                && host.tool() == null && KeyTools.front() == null);
        FocusWin sleep = new FocusWin();
        sleep.show(app);
        View sw = sleep.rootView();
        host.onScreenOff();
        Looper.advance(10);
        ok("tool window: screen off closes it", !sleep.isOpen() && !scr.wins.contains(sw) && KeyTools.front() == null);
        FocusWin refused = new FocusWin();
        refused.refuse = true;
        boolean shown = refused.show(app);
        View rw = refused.rootView();
        Looper.advance(10);
        ok("tool window: refused once on screen, it closes at once and leaves nothing", !shown && !refused.isOpen()
                && refused.closed == 1 && rw == null && host.tool() == null && KeyTools.front() == null
                && scr.focus == player.window);
        FocusWin first = new FocusWin(), second = new FocusWin();
        first.show(app);
        second.show(app);
        Looper.advance(10);
        ok("tool window: one tool window at a time (another one closes the first)", !first.isOpen() && second.isOpen()
                && host.tool() == second && KeyTools.front() == second);
        second.close();
        Looper.advance(10);
        ok("tool window: none left, nothing in front, no activity ever started", host.tool() == null && KeyTools.front() == null
                && Context.STARTED.isEmpty() && player.paused == 0);
        scr.remove(player.window);
    }

    // ------------------------------------------------------------------ activity host (X50)
    private static void activity(Context app, Screen scr) {
        ActivityPanelHost host = ActivityPanelHost.install(app, (c, t) -> { });
        TestPanel menu = new TestPanel();
        host.show(menu);
        PanelActivity pa = new PanelActivity();
        pa.performCreate();
        pa.performStart();
        pa.performResume();
        scr.addActivity(pa.contentView());
        Looper.advance(10);
        ok("activity host: the quick menu has the keys", scr.focus == pa.contentView() && menu.isShowing());
        menu.page = "focus";
        FocusTool tool = new FocusTool(app);
        pa.performPause();
        tool.performResume();
        scr.addActivity(tool.window);
        ok("activity host: manual focus in front takes the key focus", scr.focus == tool.window);
        scr.press(KeyEvent.KEYCODE_DPAD_LEFT);
        Looper.advance(120_000);
        ok("activity host: LEFT reaches manual focus only, the menu waits under it", tool.window.got.size() == 2
                && menu.keys.isEmpty() && menu.isShowing() && menu.dismissed == 0 && !pa.isFinishing());
        ok("activity host: the menu stays seen under manual focus (the stock X50 menu under its focus bar)",
                menu.root.getAlpha() == 1f && !KeyTools.frontHidesMenu());
        toggles = 0;
        gearShort();
        ok("activity host: the gear goes to manual focus", toggles == 0 && tool.menuKeys.equals(List.of(false)));
        tool.performPause();
        scr.remove(tool.window);
        pa.performResume();
        scr.press(KeyEvent.KEYCODE_DPAD_LEFT);
        Looper.advance(ActivityPanelHost.BACK_FOCUS_MS + 100);
        ok("activity host: the menu is back in the same place with the keys", scr.focus == pa.contentView()
                && menu.isShowing() && menu.created == 1 && "focus".equals(menu.page) && menu.keys.size() == 2);
        menu.page = "dynamic black";
        MaskTool mask = new MaskTool(app);
        pa.performPause();
        mask.performResume();
        scr.addActivity(mask.window);
        scr.press(KeyEvent.KEYCODE_DPAD_UP);
        Looper.advance(120_000);
        ok("activity host: the mask editor has the keys, the menu waits unseen under it (stock hides its menu), still VISIBLE so its row keeps the focus",
                scr.focus == mask.window && mask.window.got.size() == 2 && menu.keys.size() == 2 && menu.isShowing()
                        && menu.dismissed == 0 && menu.root.getAlpha() == 0f && menu.root.getVisibility() == View.VISIBLE
                        && KeyTools.frontHidesMenu());
        toggles = 0;
        gearShort();
        ok("activity host: the gear goes to the mask editor, never the quick menu", toggles == 0 && mask.isFinishing());
        mask.performPause();
        scr.remove(mask.window);
        pa.performResume();
        scr.press(KeyEvent.KEYCODE_BACK);
        Looper.advance(ActivityPanelHost.BACK_FOCUS_MS + 100);
        ok("activity host: after the mask editor the menu is seen again on the same page with the keys",
                menu.root.getAlpha() == 1f && scr.focus == pa.contentView() && menu.isShowing()
                        && menu.created == 1 && "dynamic black".equals(menu.page) && menu.keys.size() == 4 && !KeyTools.frontHidesMenu());
        host.dismissAll();
        Looper.advance(10);
        CornerPanel corner = new CornerPanel();
        host.show(corner);
        PanelActivity pb = new PanelActivity();
        pb.performCreate();
        pb.performStart();
        toggles = 0;
        gearShort();
        ok("activity host: a tool panel gets the gear as its MENU", toggles == 0 && corner.view == 1);
        host.dismissAll();
    }

    /**
     * A panel that waits for its activity and never gets a window closes for its owner too (onDismissed). TITAN Noir
     * Max user, beta25: the quick menu was closed while its window waited (and when the activity did not come); the
     * menu never heard it, kept that window as its own and its tiles did nothing until a restart.
     */
    private static void waiting(Context app) {
        ActivityPanelHost host = ActivityPanelHost.install(app, (c, t) -> { });
        Looper.advance(10);
        TestPanel menu = new TestPanel();
        ok("waiting: no usable activity, the menu waits for one", host.show(menu) && menu.isShowing() && host.current() == menu);
        host.dismiss(menu);
        ok("waiting: closed while it waited, its owner hears the close once", !menu.isShowing() && menu.dismissed == 1
                && host.current() == null);
        Looper.advance(ActivityPanelHost.ATTACH_TIMEOUT_MS + 100);
        ok("waiting: no second close after the timeout", menu.dismissed == 1);
        TestPanel late = new TestPanel();
        host.show(late);
        Looper.advance(ActivityPanelHost.ATTACH_TIMEOUT_MS + 100);
        ok("waiting: the activity never came, its owner hears the close", !late.isShowing() && late.dismissed == 1
                && late.created == 0 && host.current() == null);
        TestPanel first = new TestPanel(), second = new TestPanel();
        host.show(first);
        host.show(second);
        ok("waiting: a newer show replaces the waiting one, which closes for its owner", first.dismissed == 1
                && second.isShowing() && second.dismissed == 0 && host.current() == second);
        host.dismissAll();
        ok("waiting: dismissAll closes the waiting one for its owner", second.dismissed == 1 && host.current() == null);
        TestPanel gone = new TestPanel();
        host.show(gone);
        gone.showing = false;                                   // already closed for its owner while it waited
        host.dismissAll();
        ok("waiting: a waiting window already closed is not closed twice", gone.dismissed == 0 && host.current() == null);
    }

    public static void main(String[] a) {
        Context app = new Context();
        Screen scr = new Screen();
        Context.SERVICES.put(WindowManager.class, scr);
        rule();
        overlay(app, scr);
        toolWindow(app, scr);
        activity(app, scr);
        waiting(app);
        sounds(app, scr);
        System.out.println(fails == 0 ? "keytools: " + checks + " checks, all green" : "keytools: " + fails + " of " + checks + " FAILED");
        if (fails != 0) System.exit(1);
    }
    // ------------------------------------------------------------------ key sounds
    /** Two rows; DOWN in our code moves the focus to the second, UP is left to the views (Android's focus search). */
    static final class SoundPanel extends TestPanel {
        View a, b;
        @Override protected View onCreateView(Context c) {
            FrameLayout f = new FrameLayout(c);
            a = new Row(c, "a"); b = new Row(c, "b");
            f.addView(a, new ViewGroup.LayoutParams(-1, -2));
            f.addView(b, new ViewGroup.LayoutParams(-1, -2));
            a.requestFocus();
            return f;
        }
        @Override protected boolean onKeyEvent(KeyEvent e) {
            keys.add(e.toString());
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) { if (e.getAction() == KeyEvent.ACTION_DOWN) b.requestFocus(); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) return true;            // a slider step: the focus stays
            return false;                                                 // UP, OK: the views
        }
    }
    /** A row that clicks on its own OK, as Row.onKeyUp or a clickable view's performClick. */
    static final class Row extends View {
        Row(Context c, String n) { super(c); name = n; }
        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (findFocus() != this) return false;                       // keys go to the focused view
            if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER && e.getAction() == KeyEvent.ACTION_UP) {
                playSoundEffect(android.view.SoundEffectConstants.CLICK);
                return true;
            }
            return false;
        }
    }

    static void sounds(Context app, Screen scr) {
        OverlayHost host = OverlayHost.get(app);
        host.dismissAll(false);
        SoundPanel p = new SoundPanel();
        host.show(p);
        View.SOUNDS.clear();
        scr.press(KeyEvent.KEYCODE_DPAD_DOWN);
        ok("sound: DOWN that moved the focus in our code plays NAVIGATION_DOWN once", View.SOUNDS.equals(List.of("4@b")));
        View.SOUNDS.clear();
        scr.press(KeyEvent.KEYCODE_DPAD_RIGHT);
        ok("sound: a step that keeps the focus is silent", View.SOUNDS.isEmpty());
        scr.press(KeyEvent.KEYCODE_DPAD_UP);
        ok("sound: UP left to Android's focus search adds no sound of ours (Android plays its own)", View.SOUNDS.isEmpty());
        scr.press(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("sound: OK clicks once, the row's own click muted for that key " + View.SOUNDS, View.SOUNDS.equals(List.of("0@b")));
        ok("sound: the row clicks by itself again after the key", p.b.isSoundEffectsEnabled());
        View.SOUNDS.clear();
        long t = Looper.now;
        scr.focus.dispatchKeyEvent(new KeyEvent(t - 5, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        ok("sound: the OK release of a press begun in another window is silent", View.SOUNDS.isEmpty());
        host.dismissAll(false);
    }
}
