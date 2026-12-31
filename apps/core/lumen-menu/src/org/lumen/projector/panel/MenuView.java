// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.lumen.menu.Arrow;
import org.lumen.menu.KeyEntry;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.EqBandsRow;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.Stay;
import org.lumen.ui.KeySound;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The view of the menu in its window. The card (tiles, slider) sits top left; every page the controller pushes
 * (section pages, their sub-pages, confirmations) opens in a popup card beside the tile it belongs to. It is a
 * stack of pages for the controller (push / pop / currentPage / refreshPage): the root page is the card, pages above it are the popup. The rows themselves are the controller's, and
 * {@link MenuRowFrame} draws them; {@link PopupCard} and {@link AllSettingsView} are the two places for a page. This class holds the stack,
 * hears the keys and moves from one page to the next.
 *
 * All settings (the round gear button): the card gives way to the screen of All settings, a rail of round
 * category buttons (the section pages), the list of the chosen page and a hint card for a row that has a stock hint
 * picture. On the stack that is [root, category page, pages pushed from it...]; moving on the rail swaps the category
 * page.
 *
 * Keys: the controller sees every key first (Boost, 3D, game gates). On the card the arrows follow the
 * focus map (MenuLayout.move, RIGHT on the last cell opens its popup); in a popup UP / DOWN move between rows, LEFT
 * closes it (unless the row steps with LEFT / RIGHT), BACK goes up one level. All settings: UP / DOWN on the rail
 * change the category, RIGHT or OK go into the list, LEFT or BACK in the list go back to the rail, LEFT or BACK on
 * the rail close All settings. The user can have LEFT and RIGHT change a value only after OK (MenuLook): then they lead out of a
 * slider and a choice too, until OK opens the picture strip on it or takes it ({@link #steps}).
 */
final class MenuView extends Panel {
    private static final String TAG = "LumenPanel";
    private static final long OPEN_MS = 320, CLOSE_MS = 160;

    interface Host {
        boolean onKey(KeyEvent ev);
        void onClosed(MenuView p);
        /** The shared theme changed while this window shows: re-style card and popup in {@code p} (under the fade). */
        void onTheme(Palette p);
        /** Hint block for a popup page, or null (no picture for that item). */
        View tipFor(Page p);
        /** Hint block of a row in the All settings list (the popup hint of the same item), or null. */
        View tipForRow(View row);
        /** Tile key the popup of this section page opens beside. */
        String anchorFor(Page sectionPage);
        boolean hasPopup(String key);
        void openPopup(String key);
        /** The icon of a page's panel header (its tile's icon). */
        TileIcon iconFor(Page p);
        /** The value line under a page's panel title (its tile's value), or null. */
        CharSequence valueFor(Page p);
        /** BACK while the pencil editor shows: its own step back (true), false when it is not shown. */
        boolean onSideBack();
    }

    /** One All settings category: a section page with its rail label and icon. */
    record Cat(String key, CharSequence label, int icon, Page page) {}

    /** The first frame of the window says in the log how long it took from here (tools/kt, kt measure). */
    private final long begun = SystemClock.uptimeMillis();
    private final Host host;
    private final QuickCardView card;
    private final boolean bar;
    private final ArrayDeque<Page> stack = new ArrayDeque<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Context ctx;
    private FrameLayout root;
    /** Darkens the video towards the panel, behind everything else of the window. Null in the slim bar. */
    private View scrim;
    /** Follows the shared theme live while the window shows (lumen-ui ThemeFade cross fade). */
    private ThemeFade fade;
    private PopupCard popup;
    /**
     * Set when the side panel starts its fade out (hidePopup), cleared when it is shown again (showPopup). A key action
     * that takes the menu back to the card and pushes a page in the same turn (the remote's 3D action over the
     * Professional settings page) finds the panel still VISIBLE: that page must bring it back in, else the fade out
     * ends at alpha 0 and the page stays unseen while it has the keys.
     */
    private boolean popupLeaving;
    /**
     * The page a remote key opened (MenuWindow.showByKey): BACK on it closes the window at once, as stock newsettings
     * closes a page an outside caller opened; a page opened from there goes back to it first (KeyEntry).
     */
    private final KeyEntry keyEntry = new KeyEntry();
    private OutputSheet sheet;
    /** The pencil editor's sheet in the panel's place (showSide), or null. */
    private View side;
    private AllSettingsView all;
    private View accentRow;
    private CardTile held;
    private final Paint accent = new Paint();
    // All settings
    private List<Cat> cats;
    private int cat = -1;
    private String allAnchor;
    private boolean allFocusList;
    private View allFocusRow;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            card.tick();
            main.postDelayed(this, 10_000);
        }
    };
    private final ViewTreeObserver.OnGlobalFocusChangeListener focusWatch = (o, n) -> onFocusMoved(n);

    MenuView(Page rootPage, QuickCardView card, Host host, boolean bar) {
        this.card = card;
        this.host = host;
        this.bar = bar;
        stack.push(rootPage);
        // focused row of a type MenuRowFrame does not draw (equalizer bands, extension rows): the shared rows draw a
        // white pill with dark text; this maps white to the accent and dark to white (one hardware layer, that row)
        float r = (59 - 255) / 255f, g = (120 - 255) / 255f, b = (231 - 255) / 255f;
        accent.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                r, 0, 0, 0, 255,
                0, g, 0, 0, 255,
                0, 0, b, 0, 255,
                0, 0, 0, 1, 0})));
    }

    boolean isBar() { return bar; }

    /** The menu sits on the right side (MenuLook, read when the view is built). */
    private boolean right;

    /** LEFT and RIGHT change a value only after OK (MenuLook, read when the view is built). */
    private boolean afterOk;
    /** The slider or the choice that OK has taken then, null: none. It is marked as activated, which MenuRowFrame draws. */
    private View taken;
    private long okDown = -1;

    /** A child placed {@code design} px in from the menu's side: the left edge, or the right one (MenuLook). */
    private void side(FrameLayout.LayoutParams lp, float design) {
        lp.gravity = Gravity.TOP | (right ? Gravity.RIGHT : Gravity.LEFT);
        if (right) lp.rightMargin = px(design);
        else lp.leftMargin = px(design);
    }

    /** True when the menu sits on the right side (MenuLook): the panes, slides and hint card are mirrored. */
    boolean isRight() { return right; }

    /** {@code d} px towards the screen edge the menu sits on (a slide in or out starts there). */
    private float edge(float d) { return right ? d : -d; }

    /** A page level change slides in from the deeper side: right of the menu, left of a mirrored one. */
    private int deeper(int direction) { return right ? -direction : direction; }

    /** True while All settings is shown (or about to be), also under a sheet that it opened. */
    boolean isAllMode() { return cats != null && stack.size() > 1; }

    /** What the window shows for the page on top. */
    private enum Shows {
        /** the light level alone in a slim bar */
        BAR,
        CARD,
        /** a page in the panel beside the card */
        POPUP,
        /** a page that brings its own surface (the sound output) */
        SHEET,
        ALL_SETTINGS
    }

    private Shows shows() {
        if (bar) return Shows.BAR;
        if (stack.size() <= 1) return Shows.CARD;
        if (stack.peek() instanceof SheetPage) return Shows.SHEET;
        return isAllMode() ? Shows.ALL_SETTINGS : Shows.POPUP;
    }

    /** Key of the All settings category shown, or null. */
    String allCategory() { return isAllMode() && cat >= 0 ? cats.get(cat).key() : null; }

    // ------------------------------------------------------------------ the pages
    Page currentPage() { return stack.peek(); }

    /** The picture adjustment strip shown now (AdjustMode), or null. */
    private View strip;

    /**
     * The picture adjustment (AdjustMode): a strip hides the menu, panes and scrim, so the film is seen at full
     * brightness, and sits at the bottom centre of the screen; null brings the menu back. The rows stay where they
     * are (only their drawing is hidden), so the window keeps the keys and the focus.
     */
    void showStrip(View s) {
        if (root == null) return;
        if (strip != null) root.removeView(strip);
        strip = s;
        boolean on = s != null;
        for (int i = 0; i < root.getChildCount(); i++) root.getChildAt(i).setAlpha(on ? 0f : 1f);   // the scrim is one of them
        if (!on) return;
        int w = px(AdjustStrip.W);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, px(AdjustStrip.H), Gravity.BOTTOM | Gravity.LEFT);
        lp.bottomMargin = px(AdjustStrip.BOTTOM);
        root.addView(s, lp);
        root.post(() -> {                                     // the window sits on the menu's side: centre on the screen
            int[] at = new int[2];
            root.getLocationOnScreen(at);
            s.setTranslationX(root.getResources().getDisplayMetrics().widthPixels / 2f - at[0] - w / 2f);
        });
    }

    int depth() { return stack.size(); }

    /** The pages above the card, the lowest first. In All settings the first of them is the category. */
    List<Page> pages() {
        List<Page> out = new ArrayList<>();
        stack.descendingIterator().forEachRemaining(out::add);
        out.remove(0);
        return out;
    }

    void push(Page p) {
        Page cur = stack.peek();
        if (cur != null && cur != p) {
            if (stack.size() > 1) cur.setInitialFocus(focusedIndex());
            cur.hidden();
        }
        stack.push(p);
        if (isAllMode()) allFocusList = true;
        allFocusRow = null;                                      // a row of the page that is under this one now
        if (root != null) render(1);
    }

    /** Pushes {@code p}, and the page under it keeps its row for BACK: {@link #push} stores the focus that the window shows, and there is none before that page was ever shown. */
    void pushOver(Page p) {
        Page under = stack.peek();
        int row = under.getInitialFocus();
        push(p);
        under.setInitialFocus(row);
    }

    /** The page now on top is the one a remote key opened: BACK on it closes the window (KeyEntry). */
    void keyOpened() { keyEntry.opened(stack.size()); }

    boolean pop() {
        if (stack.size() <= 1) return false;
        Page top = stack.pop();
        keyEntry.popped(stack.size());
        top.hidden();
        if (stack.size() <= 1) cats = null;              // leaving All settings
        else if (isAllMode()) allFocusList = true;
        if (root != null) render(-1);
        return true;
    }

    void refreshPage() { refreshPage(-1); }

    /** Repaints the shown page with the focus on row {@code focusIndex}, or where it is now (-1). */
    void refreshPage(int focusIndex) {
        if (root == null || stack.size() <= 1) return;
        int f = focusIndex >= 0 ? focusIndex : focusedIndex();
        if (f >= 0) stack.peek().setInitialFocus(f);    // nothing focused yet (BACK into a page): keep its row
        render(0);
    }

    @Override
    protected boolean onBack() {
        if (side != null && host.onSideBack()) return true;
        boolean inList = isAllMode() && root != null && all.inList(root.findFocus());
        if (keyEntry.backCloses(stack.size(), inList)) return false;     // a remote key's page: BACK closes, as stock
        if (stack.peek() instanceof SheetPage || !isAllMode() || root == null) return pop();
        switch (MenuLayout.backStep(stack.size(), inList)) {
            case PAGE: return pop();
            case RAIL: focusRail(); return true;
            default: closeAll(); return true;
        }
    }

    @Override
    protected Stay stay() { return bar ? Stay.KEY_BAR : Stay.MENU; }

    @Override
    protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
        int w = Math.min(c.getResources().getDisplayMetrics().widthPixels, Ui.px(c, MenuLayout.WINDOW_W));
        int side = MenuLookPrefs.right(c) ? Gravity.RIGHT : Gravity.LEFT;     // the user's side (MenuLook)
        return OverlayHost.params(w, ViewGroup.LayoutParams.MATCH_PARENT, side | Gravity.TOP);
    }

    // ------------------------------------------------------------------ All settings
    /**
     * Opens All settings on category {@code index} (the window may not exist yet: a direct open). Focus on the rail,
     * or on {@code focusRow} in that category's list when given (BACK from a screen the list opened).
     */
    void openAll(List<Cat> categories, int index, String anchorKey, View focusRow) {
        if (categories == null || categories.isEmpty()) return;
        while (stack.size() > 1) stack.pop().hidden();
        keyEntry.popped(stack.size());
        cats = new ArrayList<>(categories);
        cat = Math.max(0, Math.min(cats.size() - 1, index));
        allAnchor = anchorKey;
        if (anchorKey != null) card.remember(anchorKey);
        Page p = cats.get(cat).page();
        int fi = focusRow == null ? -1 : p.rows().indexOf(focusRow);
        allFocusList = fi >= 0;
        allFocusRow = fi >= 0 ? focusRow : null;
        p.setInitialFocus(fi);
        stack.push(p);
        if (root != null) render(1);
    }

    private void selectCategory(int index) {
        if (!isAllMode() || index == cat || index < 0 || index >= cats.size()) return;
        while (stack.size() > 2) stack.pop().hidden();
        stack.pop().hidden();
        cat = index;
        Page p = cats.get(cat).page();
        p.setInitialFocus(-1);
        stack.push(p);
        allFocusList = false;
        render(0);
    }

    private void closeAll() {
        while (stack.size() > 1) stack.pop().hidden();
        keyEntry.popped(stack.size());                           // on the card: the menu is the user's own
        cats = null;
        render(-1);
    }

    private void focusRail() {
        allFocusList = false;
        if (all != null) all.focusRail(cat);
    }

    /** Rail OK / RIGHT: into the list (first row, or the row remembered for this page). */
    void enterList() {
        if (!isAllMode() || all == null) return;
        keyEntry.entered();                                      // BACK leads from this list to the rail again
        allFocusList = true;
        all.focusList(stack.peek().getInitialFocus());
    }

    // ------------------------------------------------------------------ views
    private int px(float d) { return Ui.px(ctx, d); }

    @Override
    protected View onCreateView(Context c) {
        ctx = c;
        right = MenuLookPrefs.right(c);
        afterOk = MenuLookPrefs.afterOk(c);
        root = new FrameLayout(c);
        root.setClipChildren(false);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (!bar) scrim = scrim(c);
        fade = ThemeFade.follow(root, bar ? root : scrim, host::onTheme);
        root.getViewTreeObserver().registerFrameCommitCallback(() -> Log.i(TAG, "drawn " + (SystemClock.uptimeMillis() - begun) + " ms after it was begun"));
        if (!bar) {
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(px(MenuLayout.SCRIM_W), ViewGroup.LayoutParams.MATCH_PARENT);
            side(sp, 0);
            root.addView(scrim, sp);
        }
        detach(card);
        card.setBar(bar);
        // a direct open into All settings (the settings button set to Picture, an outside address) never shows the
        // card, which would stand at full alpha and fade out under All settings: a flash of the quick menu
        boolean direct = isAllMode();
        card.setVisibility(direct ? View.INVISIBLE : View.VISIBLE);
        card.setAlpha(direct ? 0f : 1f);
        card.setTranslationX(0f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        side(lp, MenuLayout.CARD_X);
        lp.topMargin = px(MenuLayout.CARD_Y);
        root.addView(card, lp);
        popup = new PopupCard(c);
        popup.setVisibility(View.GONE);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        side(pp, MenuLayout.SIDE_X);
        pp.topMargin = px(MenuLayout.MARGIN);
        root.addView(popup, pp);
        if (!bar) {
            all = new AllSettingsView(c, this);
            all.setVisibility(View.GONE);
            FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            side(ap, MenuLayout.ALL_X);
            ap.topMargin = px(MenuLayout.ALL_Y);
            ap.bottomMargin = px(MenuLayout.ALL_Y);
            root.addView(all, ap);
        }
        root.getViewTreeObserver().addOnGlobalFocusChangeListener(focusWatch);
        render(0);
        float scale = MenuLookPrefs.scale(c);
        return scale < 1f ? new CompactFrame(c, root, scale, right) : root;
    }

    /**
     * The scrim: half dark at the menu's edge, nothing at 60 % of the screen. The window is drawn anew for every step of a focus, and this gradient
     * with its dither was most of that work: 64 ms a frame on a Play 6, 13 without it. So it is drawn once, into a layer, and the frames copy that.
     */
    private View scrim(Context c) {
        ShapeDrawable sd = new ShapeDrawable(new RectShape());
        sd.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int w, int h) {
                float from = right ? w : 0, to = right ? 0 : w;       // darker towards the menu's side
                return new LinearGradient(from, 0, to, 0, MenuLayout.scrimColors(), MenuLayout.scrimStops(),
                        Shader.TileMode.CLAMP);                       // eased to nothing: no line where it ends (MenuLayout.scrimAlpha)
            }
        });
        sd.getPaint().setDither(true);                                // no bands in the dark picture of a projector
        View v = new View(c);
        v.setBackground(sd);
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        return v;
    }

    @Override
    protected void onShown(View v) {
        if (!isAllMode()) {
            card.setPivotX(right ? card.getWidth() : 0f);
            card.setAlpha(0f);
            card.setTranslationX(edge(Ui.pxf(ctx, 30)));
            // in a hardware layer, as the close: the card's rows are drawn once, not again with alpha on every frame
            // while the full-screen shade fades in under it (else the opening stutters)
            card.animate().alpha(1f).translationX(0f).setDuration(OPEN_MS).setInterpolator(Curves.EASE_OUT).withLayer().start();
        }
        if (scrim != null) {
            scrim.setAlpha(0f);
            scrim.animate().alpha(1f).setDuration(Theme.Motion.MS300).start();
        }
        main.removeCallbacks(tick);
        main.postDelayed(tick, 10_000);
    }

    @Override
    protected void animateOut(View v, Runnable end) {
        v.animate().cancel();
        v.animate().alpha(0f).translationX(edge(Ui.pxf(v.getContext(), 30))).setDuration(CLOSE_MS)
                .setInterpolator(Curves.EXIT)
                .withLayer().withEndAction(end).start();
    }

    @Override
    protected void onDismissed() {
        main.removeCallbacks(tick);
        if (root != null) root.getViewTreeObserver().removeOnGlobalFocusChangeListener(focusWatch);
        clearAccent();
        take(null);                                              // the next window has the same rows
        Page cur = stack.peek();
        if (cur != null) cur.hidden();
        if (popup != null) popup.clear();
        hideSheet();
        if (all != null) all.clear();
        hold(null);
        if (card.getParent() == root && root != null) root.removeView(card);
        card.setVisibility(View.VISIBLE);
        card.setAlpha(1f);
        card.setTranslationX(0f);
        try { host.onClosed(this); } catch (Throwable t) { Log.w(TAG, "closed: " + t); }
    }

    // ------------------------------------------------------------------ keys
    @Override
    protected boolean onKeyEvent(KeyEvent ev) {
        try {
            if (host.onKey(ev)) return true;
        } catch (Throwable t) {
            Log.w(TAG, "key: " + t);
        }
        Arrow dir = Arrow.of(ev.getKeyCode());
        if (dir == null) return takes(ev);
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        if (down && !dir.sideways()) take(null);
        Arrow pane = dir.toward(right);                          // between the panes a mirrored menu swaps LEFT / RIGHT
        switch (shows()) {
            case BAR: return !dir.sideways();                     // LEFT / RIGHT go to the slider
            case SHEET:                                           // UP / DOWN: its rows, LEFT: back
                if (pane == Arrow.LEFT && first) pop();
                return dir.sideways();
            case ALL_SETTINGS: return allKey(pane, down, first);
            case POPUP:                                           // UP / DOWN: its rows
                if (!dir.sideways() || stepsItself(popup.findFocus())) return false;
                if (pane == Arrow.LEFT && first) pop();
                return true;
            default: return cardKey(dir, down, first);
        }
    }

    private boolean cardKey(Arrow dir, boolean down, boolean first) {
        int[] cell = card.focusedCell();
        if (cell == null) {
            if (down) card.focusRemembered();
            return true;
        }
        List<List<String>> rows = card.rows();
        String key = rows.get(cell[0]).get(cell[1]);
        if (card.isSlider(key) && dir.sideways()) return false;
        MenuLayout.Step to = !down ? null : MenuLayout.move(rows, cell[0], cell[1], dir, host::hasPopup, card::isSlider, right, card::span);
        if (to == null) return true;
        if (to.opens()) {
            if (first) host.openPopup(key);
            return true;
        }
        View v = card.cell(rows.get(to.row()).get(to.col()));
        if (v != null) v.requestFocus();
        return true;
    }

    /** The equalizer keeps LEFT and RIGHT always: they go from band to band and change nothing. */
    private boolean stepsItself(View f) {
        return f instanceof EqBandsRow || (f instanceof ChoiceRow || f instanceof SliderRow) && steps(f);
    }

    /** LEFT and RIGHT change the value of {@code row} now: always, or only in the picture strip, on the card and on the row that OK has taken. */
    boolean steps(View row) { return !afterOk || strip != null || stack.size() <= 1 || row == taken; }

    /**
     * After OK: OK takes a slider or a choice that has no strip and no list, and OK or BACK let it go again. What the row itself does on OK
     * (the sleep timer starts) comes with the OK that lets it go. True: the key was that. A press counts when it began here, as everywhere.
     */
    private boolean takes(KeyEvent ev) {
        if (!afterOk || shows() != Shows.POPUP && shows() != Shows.ALL_SETTINGS) return false;
        int k = ev.getKeyCode();
        View f = root.findFocus();
        boolean ok = KeySound.isOk(k), held = f != null && f == taken;
        if (ok ? !AdjustMode.adjustableKind(f) || !((Row) f).isRowEnabled() : !held || k != KeyEvent.KEYCODE_BACK && k != KeyEvent.KEYCODE_ESCAPE) return false;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            if (ev.getRepeatCount() == 0) okDown = ev.getDownTime();
            return true;
        }
        boolean ours = okDown == ev.getDownTime() && !ev.isCanceled();
        okDown = -1;
        if (ours) take(held ? null : f);
        if (ours && held && ok) ((Row) f).activate();
        return true;
    }

    private void take(View row) {
        if (taken == row) return;
        if (taken != null) taken.setActivated(false);
        taken = row;
        if (row != null) row.setActivated(true);
    }

    /** All settings: UP / DOWN go along the rail or the list, RIGHT into the list, LEFT out of it and off the rail. */
    private boolean allKey(Arrow dir, boolean down, boolean first) {
        View f = root.findFocus();
        if (f instanceof EqBandsRow bands && bands.isEditing()) return false;   // its own UP / DOWN while editing
        if (f instanceof PinRow) return false;                 // the child lock password: every arrow is a key of it
        if (all.inList(f)) {
            if (!dir.sideways()) {
                if (down) all.moveInList(f, dir == Arrow.DOWN);
                return true;
            }
            if (stepsItself(f)) return false;
            if (dir == Arrow.LEFT && first) {
                if (stack.size() > 2) pop();
                else focusRail();
            }
            return true;
        }
        if (!dir.sideways()) {
            int to = down ? MenuLayout.railMove(cat, cats.size(), dir == Arrow.DOWN) : -1;
            if (to >= 0) {
                selectCategory(to);
                all.focusRail(cat);
            }
        } else if (first) {
            if (dir == Arrow.RIGHT) enterList();
            else if (MenuLayout.backStep(stack.size(), false) == MenuLayout.Back.PAGE) pop();      // off the rail: as BACK there, one level
            else closeAll();
        }
        return true;
    }

    // ------------------------------------------------------------------ the pencil editor's sheet
    /** Puts {@code v} (the pencil editor's sheet) in the side panel's place; the card stays and keeps its focus map. */
    void showSide(View v) {
        if (root == null || v == null) return;
        if (side != null && side != v) hideSide();
        hidePopup();
        if (v.getParent() != root) detach(v);
        if (v.getParent() == null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(MenuLayout.SIDE_W), px(MenuLayout.SIDE_H));
            side(lp, MenuLayout.SIDE_X);
            lp.topMargin = px(MenuLayout.MARGIN);
            root.addView(v, lp);
            slideIn(v, 1);
        }
        side = v;
        card.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    void hideSide() {
        if (side == null) return;
        View v = side;
        side = null;
        v.animate().cancel();
        detach(v);
    }

    private static void detach(View v) { if (v.getParent() instanceof ViewGroup parent) parent.removeView(v); }

    /** A surface beside the card comes in from the menu's side, or from the other one ({@code from} -1). */
    private void slideIn(View v, int from) {
        v.setAlpha(0f);
        v.setTranslationX(edge(Ui.pxf(ctx, MenuLayout.POP_SHIFT)) * from);
        v.animate().alpha(1f).translationX(0f).setDuration(MenuLayout.POP_GROW_MS).setInterpolator(Curves.EASE_OUT).start();
    }

    boolean hasSide() { return side != null; }

    /** The pencil editor's sheet is in this window on screen (not a sheet left in a window that went). */
    boolean sideSeen() {
        return side != null && root != null && side.getParent() == root && root.isAttachedToWindow();
    }

    /** This window holds the card (the quick menu's tiles are pressed in it). */
    boolean holdsCard() { return root != null && card.getParent() == root; }

    /** This window's theme follower (null before the window exists): a theme that the user chooses here comes through it. */
    ThemeFade fade() { return fade; }

    /** The theme changed while the panel shows: the card, the popup and their rows redraw in the new colours. */
    void retheme() {
        card.retheme();
        if (popup != null) popup.retheme();
        if (all != null) all.retheme();                  // All settings of the same window
        if (root != null) root.invalidate();
    }

    // ------------------------------------------------------------------ render
    private int focusedIndex() {
        LinearLayout l = isAllMode() && all != null ? all.list() : popup == null ? null : popup.list;
        if (l == null) return -1;
        View f = l.getFocusedChild();
        return f == null ? -1 : l.indexOfChild(f);
    }

    private void render(int direction) {
        Page top = stack.peek();
        Shows now = shows();
        if (now != Shows.SHEET) hideSheet();
        if (direction != 0) take(null);                          // another page; the same one drawn anew leaves the row with the user
        switch (now) {
            case BAR, CARD -> renderCard(top);
            case POPUP -> renderPopup(top, direction);
            case SHEET -> renderSheet((SheetPage) top, direction);
            case ALL_SETTINGS -> renderAll(top, direction);
        }
    }

    private void renderCard(Page top) {
        hideAll();
        hidePopup();
        card.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        View focusTo = bar ? card.lamp() : null;
        if (focusTo != null) focusTo.post(() -> { if (focusTo.isAttachedToWindow()) focusTo.requestFocus(); });
        else {
            // before the window is attached requestFocus does nothing: try now and again once laid out
            if (card.isAttachedToWindow()) card.focusRemembered();
            card.post(() -> { if (stack.size() <= 1 && card.isAttachedToWindow()) card.focusRemembered(); });
        }
        hold(null);                       // focus is back on the tile first, so letting go of its held look does not blink it
        safeShown(top);
    }

    /** The tile whose popup is open keeps its focused look; null: none is. */
    private void hold(CardTile t) {
        if (held == t) return;
        if (held != null) held.setHeld(false);
        held = t;
        if (t != null) t.setHeld(true);
    }

    private void renderPopup(Page top, int direction) {
        hideAll();
        Iterator<Page> pages = stack.descendingIterator();
        pages.next();                                          // the card
        String anchorKey = host.anchorFor(pages.next());       // the section page is the one right above it
        CardTile anchor = anchorKey == null ? null : card.tile(anchorKey);
        if (anchor != null) card.remember(anchorKey);
        hold(anchor);
        card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        boolean wasOpen = popup.getVisibility() == View.VISIBLE && !popupLeaving;   // on its way out: comes back in
        clearAccent();
        popup.fill(top, host.tipFor(top), host.iconFor(top), host.valueFor(top));
        place(anchor);
        // a popup pushed before the window was laid out (direct opens: KEYSTONE key, restorer, BACK from zoom) would
        // stay at the top margin: place it again beside its tile once the card has its layout
        if (!card.isLaidOut() || (anchor != null && !anchor.isLaidOut())) {
            card.post(() -> { if (stack.size() > 1 && !isAllMode() && popup.getVisibility() == View.VISIBLE) place(anchor); });
        }
        // the page's shown hook first (it may enable / disable rows), then the focus, picked when it is applied
        safeShown(top);
        final int want = top.getInitialFocus();
        popup.post(() -> {
            if (!popup.isAttachedToWindow() || stack.peek() != top || isAllMode()) return;
            View t = popup.target(want);
            if (t != null) t.requestFocus();
        });
        if (!wasOpen) showPopup();
        else if (direction != 0) {
            float dx = Ui.pxf(ctx, 40) * deeper(direction);
            popup.body.setTranslationX(dx);
            popup.body.setAlpha(0f);
            popup.body.animate().translationX(0f).alpha(1f).setDuration(Theme.Motion.STOCK_PAGE_SWITCH)
                    .setInterpolator(Curves.EASE_OUT).start();
        }
    }

    /** A sheet page (the sound output page): its own surface beside the card, the popup and All settings put away. */
    private void renderSheet(SheetPage top, int direction) {
        clearAccent();
        if (popup.getVisibility() == View.VISIBLE) {                // gone at once: BACK shows it again with its own entry
            popup.animate().cancel();
            popup.setVisibility(View.GONE);
        }
        if (all.getVisibility() == View.VISIBLE) all.setVisibility(View.INVISIBLE);
        card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        OutputSheet v = top.sheet;
        boolean fresh = v != sheet || v.getParent() != root;
        if (fresh) {
            hideSheet();
            detach(v);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            side(lp, isAllMode() ? MenuLayout.ALL_X : MenuLayout.SIDE_X);
            lp.topMargin = px(MenuLayout.MARGIN);
            root.addView(v, lp);
            sheet = v;
            slideIn(v, direction < 0 ? -1 : 1);
        }
        safeShown(top);
        v.post(() -> { if (v.isAttachedToWindow() && stack.peek() == top && !v.hasFocus()) v.focusFirst(); });
    }

    private void hideSheet() {
        if (sheet == null) return;
        OutputSheet v = sheet;
        sheet = null;
        v.animate().cancel();
        detach(v);
    }

    private void renderAll(Page top, int direction) {
        hidePopup();
        hold(null);
        card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        boolean category = stack.size() == 2;
        all.setRail(cats, cat);
        boolean wasShown = all.getVisibility() == View.VISIBLE;
        all.fill(category ? cats.get(cat).label() : top.getTitle(), top, wasShown && direction != 0 ? direction : 0);
        if (!wasShown) showAll();
        safeShown(top);
        View row = allFocusRow;
        allFocusRow = null;
        if (allFocusList) {
            int idx = row != null ? top.rows().indexOf(row) : top.getInitialFocus();
            all.focusList(idx);
        } else {
            all.focusRail(cat);
        }
    }

    private void showAll() {
        card.animate().cancel();
        card.animate().alpha(0f).translationX(edge(Ui.pxf(ctx, 30))).setDuration(MenuLayout.POP_FADE_MS)
                .setInterpolator(Curves.EASE_OUT).withEndAction(() -> {
                    if (isAllMode()) card.setVisibility(View.INVISIBLE);
                }).start();
        all.animate().cancel();
        all.setVisibility(View.VISIBLE);
        all.setAlpha(0f);
        all.setTranslationX(edge(Ui.pxf(ctx, 30)));
        all.animate().alpha(1f).translationX(0f).setDuration(OPEN_MS).setInterpolator(Curves.EASE_OUT).withLayer().start();
    }

    private void hideAll() {
        if (all == null || all.getVisibility() != View.VISIBLE) return;
        all.animate().cancel();
        all.animate().alpha(0f).translationX(edge(Ui.pxf(ctx, 30))).setDuration(MenuLayout.POP_FADE_MS)
                .setInterpolator(Curves.EASE_OUT).withEndAction(() -> {
                    if (!isAllMode()) {
                        all.setVisibility(View.GONE);
                        all.clear();
                    }
                }).start();
        if (allAnchor != null) card.remember(allAnchor);
        card.animate().cancel();
        card.setVisibility(View.VISIBLE);
        card.animate().alpha(1f).translationX(0f).setDuration(OPEN_MS).setInterpolator(Curves.EASE_OUT).withLayer().start();
    }

    private void safeShown(Page p) {
        try {
            p.shown();
        } catch (Throwable t) {
            Log.w(TAG, "page shown hook: " + t);
        }
    }

    private void place(CardTile anchor) {
        int screenH = root.getHeight() > 0 ? root.getHeight() : ctx.getResources().getDisplayMetrics().heightPixels;
        int maxH = Math.min(px(MenuLayout.popupMaxH()), screenH - 2 * px(MenuLayout.MARGIN));
        popup.setMaxHeight(maxH);
        popup.measure(View.MeasureSpec.makeMeasureSpec(px(MenuLayout.SIDE_W), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
        int h = popup.getMeasuredHeight();
        int top = px(MenuLayout.MARGIN);                  // the full height side panel: always at the top margin
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) popup.getLayoutParams();
        if (lp.topMargin != top) {
            lp.topMargin = top;
            popup.setLayoutParams(lp);
        }
        // grows out of its tile: pivot on the edge next to the card, at the tile's centre
        float tileMid = anchor == null ? 0f : px(MenuLayout.CARD_Y) + anchor.getTop() + anchor.getHeight() / 2f;
        popup.setPivotX(right ? px(MenuLayout.SIDE_W) : 0f);
        popup.setPivotY(MenuLayout.popupPivotY(tileMid, top, h, anchor != null));
    }

    private void showPopup() {
        popup.animate().cancel();                        // a running fade out ends here, its end action never runs
        popupLeaving = false;
        popup.setVisibility(View.VISIBLE);
        popup.setAlpha(0f);
        popup.setTranslationX(edge(Ui.pxf(ctx, MenuLayout.POP_SHIFT)));
        popup.setScaleX(MenuLayout.POP_SCALE_FROM);
        popup.setScaleY(MenuLayout.POP_SCALE_FROM);
        popup.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(MenuLayout.POP_GROW_MS)
                .setInterpolator(Curves.EASE_OUT).start();
        android.animation.ObjectAnimator fade = android.animation.ObjectAnimator.ofFloat(popup, View.ALPHA, 0f, 1f);
        fade.setDuration(MenuLayout.POP_FADE_MS);
        fade.setInterpolator(Curves.EASE_OUT);
        fade.start();
        popup.staggerRows(right);
    }

    private void hidePopup() {
        if (popup == null) return;
        clearAccent();
        if (popup.getVisibility() != View.VISIBLE) return;
        popup.animate().cancel();
        popupLeaving = true;
        popup.animate().alpha(0f).translationX(edge(Ui.pxf(ctx, MenuLayout.POP_SHIFT))).setDuration(CLOSE_MS)
                .withEndAction(() -> {
                    if (stack.size() <= 1 || isAllMode()) {
                        popup.setVisibility(View.GONE);
                        popup.clear();
                    }
                }).start();
    }

    // ------------------------------------------------------------------ focus watch
    private void onFocusMoved(View now) {
        View row = now != null && now.getParent() instanceof MenuRowFrame frame && frame.kind == MenuRowFrame.Kind.NATIVE ? now : null;
        if (row != accentRow) {
            clearAccent();
            if (row instanceof Row) {
                row.setLayerType(View.LAYER_TYPE_HARDWARE, accent);
                accentRow = row;
            }
        }
        if (isAllMode() && all != null) {
            boolean inList = all.inList(now);
            all.setListFocused(inList);
            all.showTip(inList ? host.tipForRow(now) : null, inList && now instanceof Row on ? on.getTitle() : null);
        }
    }

    private void clearAccent() {
        if (accentRow != null) {
            accentRow.setLayerType(View.LAYER_TYPE_NONE, null);
            accentRow = null;
        }
    }
}
