// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.android.intentresolver;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The remote on the system share sheet / Open with chooser (tools/base_patch/intentresolver_focus): the sheet of the
 * LineageOS 21 IntentResolver as its layouts build it (chooser_grid_scrollable_preview: a scroll view holding the
 * preview with its actions and the profile pager; each page chooser_list_per_profile_wrap, which blocks the focus of
 * its descendants, holding the app grid), the pages added to ResolverViewPager. The window gives its first focus
 * before the app list is laid out: nothing in the sheet is on screen then, so the scroll view holds it itself (seen on
 * the emulator); then the list is laid out and the keys come. DOWN, UP, RIGHT and LEFT move the focus with
 * requestFocus to the view FocusFinder picks among the views the remote can reach at that moment: the first of the
 * sheet's ranked picks (EDGES, as measured on the emulator) that is one of them, else the next (DOWN, RIGHT) or
 * previous (UP, LEFT) one in layout order. ARRIVE lays the hidden target out inside its row (the people arrive) and lays
 * the window out again. OK clicks the focused view. Prints one line per sheet; run.sh compares the LineageOS 21 class
 * and the fix with expected_chooser_*.txt.
 */
public final class ChooserPagesTest {
    static final List<String> opened = new ArrayList<>();
    /** "view KEY" -> the views FocusFinder picks there on the real sheet, best first ("-": none), "|" between */
    static final Map<String, String> EDGES = new HashMap<>();
    static final Map<String, Integer> KEYS = Map.of("DOWN", View.FOCUS_DOWN, "UP", View.FOCUS_UP,
            "RIGHT", View.FOCUS_RIGHT, "LEFT", View.FOCUS_LEFT);

    /** an app or a preview action: a LinearLayout / FrameLayout, as on the sheet */
    static View app(String label) {
        View v = new ViewGroup().named(label);
        v.setFocusable(true);
        v.setClickable(true);
        v.onClick = () -> opened.add(label);
        return v;
    }

    /** chooser_list_per_profile_wrap (or another page layout): the app grid in a page with the given focusability */
    static ViewGroup page(int focusability, String... apps) {
        ViewGroup page = new ViewGroup();
        page.named("page");
        page.setDescendantFocusability(focusability);
        ViewGroup grid = new ViewGroup();
        grid.named("grid");
        grid.setFocusable(true);
        grid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        for (String a : apps) grid.addView(app(a));
        page.addView(grid);
        return page;
    }

    /**
     * The share sheet's page with the row of direct share targets that has none to show, after the apps: its text
     * across the row (900 wide) and its first, empty target focusable beyond the row's right edge (left edge in a
     * right-to-left language), as ChooserGridAdapter binds it. RIGHT on the last app reaches it.
     */
    static ViewGroup pageNoPeople(boolean rtl, String... apps) {
        ViewGroup page = page(ViewGroup.FOCUS_BLOCK_DESCENDANTS, apps);
        ViewGroup row = new ViewGroup();
        row.named("people row").at(0, 900);
        hidden = app("empty target").at(rtl ? -180 : 900, rtl ? 0 : 1080);
        row.addView(hidden);
        ((ViewGroup) page.getChildAt(0)).addView(row);
        return page;
    }

    static View hidden;

    /** a page whose app is not laid out yet (no width) in its row */
    static ViewGroup pageUnlaid(String label) {
        ViewGroup page = page(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        ViewGroup row = new ViewGroup();
        row.named("row").at(0, 900);
        row.addView(app(label).at(0, 0));
        ((ViewGroup) page.getChildAt(0)).addView(row);
        return page;
    }

    /** a page with a row scrolled sideways by 900: its app lies at 900..1080 in the row, so it is in view */
    static ViewGroup pageScrolled(String label) {
        ViewGroup page = page(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        ViewGroup row = new ViewGroup();
        row.named("row").at(0, 900);
        row.scrolledTo(900);
        row.addView(app(label).at(900, 1080));
        ((ViewGroup) page.getChildAt(0)).addView(row);
        return page;
    }

    /**
     * Builds the sheet, gives the first focus to the view named first ("sheet": the scroll view itself, "pager": the
     * pager itself), lays the list out, presses the keys and prints what the user gets.
     */
    static String sheet(String name, boolean touch, String first, String[] actions, String keys, ViewGroup... pages) {
        opened.clear();
        View.sObserver = new ViewTreeObserver();
        View.sTouchMode = touch;
        ViewGroup scroll = new ViewGroup();
        scroll.named("sheet");
        scroll.setFocusable(true);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        ViewGroup column = new ViewGroup();
        column.named("column");
        if (actions.length > 0) {
            ViewGroup preview = new ViewGroup();
            preview.named("preview").at(0, 900);
            // an action named with a trailing * lies beyond the action row's edge, until the row scrolls it in
            for (String a : actions) {
                preview.addView(a.endsWith("*") ? app(a.substring(0, a.length() - 1)).at(900, 1080) : app(a));
            }
            column.addView(preview);
        }
        ResolverViewPager pager = new ResolverViewPager(new Context(), null);  // as the layout inflater makes it
        pager.named("pager");
        for (ViewGroup p : pages) pager.addView(p);
        column.addView(pager);
        scroll.addView(column);

        ArrayList<View> stops = new ArrayList<>();
        scroll.addFocusables(stops, View.FOCUS_DOWN);
        StringBuilder out = new StringBuilder(name).append(touch ? " (touch)" : "");
        if (first.equals("sheet")) scroll.takeFocusItself();
        if (first.equals("pager")) pager.takeFocusItself();
        for (View s : stops) {
            if (s.name.equals(first)) s.takeFocusItself();
        }
        View.sObserver.dispatchOnGlobalLayout();
        stops.clear();
        scroll.addFocusables(stops, View.FOCUS_DOWN);
        View focus = scroll.findFocus();
        out.append(": stops");
        for (View s : stops) out.append(' ').append(s.name);
        out.append(" | open on ").append(first).append(" -> ").append(focus == null ? "-" : focus.name);
        for (String k : keys.split(" ")) {
            View f = scroll.findFocus();
            if (KEYS.containsKey(k)) {
                View next = pick(scroll, f, k);
                if (next != null) next.requestFocus(KEYS.get(k));
            } else if (k.equals("ARRIVE")) {
                hidden.at(0, 180);
                View.sObserver.dispatchOnGlobalLayout();
            } else if (k.equals("OK") && reach(scroll).contains(f)) {
                f.pressOk();
            }
        }
        View end = scroll.findFocus();
        out.append(" | ").append(keys).append(" -> ").append(reach(scroll).contains(end) ? end.name : "-")
                .append(opened.isEmpty() ? ", nothing opens" : ", opens " + opened);
        out.append(" | pages");
        for (int i = 0; i < pager.getChildCount(); i++) {
            out.append(' ').append(ViewGroup.focusName(((ViewGroup) pager.getChildAt(i)).getDescendantFocusability()));
        }
        return out.toString();
    }

    /** the view FocusFinder picks from 'from' for key k among the views the remote can reach now */
    static View pick(ViewGroup sheet, View from, String k) {
        ArrayList<View> now = reach(sheet);
        String e = from == null ? null : EDGES.get(from.name + " " + k);
        for (String c : e == null ? new String[0] : e.split("\\|")) {
            if (c.equals("-")) return null;
            for (View v : now) {
                if (v.name.equals(c)) return v;
            }
        }
        boolean fwd = k.equals("DOWN") || k.equals("RIGHT");
        int i = now.indexOf(from) < 0 ? (fwd ? 0 : -1) : now.indexOf(from) + (fwd ? 1 : -1);
        return i >= 0 && i < now.size() ? now.get(i) : null;
    }

    /** the views the remote can reach on the sheet now (FocusFinder's candidates) */
    static ArrayList<View> reach(ViewGroup sheet) {
        ArrayList<View> now = new ArrayList<>();
        sheet.addFocusables(now, View.FOCUS_DOWN);
        return now;
    }

    static void edges(String... pairs) {
        EDGES.clear();
        for (int i = 0; i + 1 < pairs.length; i += 2) EDGES.put(pairs[i], pairs[i + 1]);
    }

    public static void main(String[] a) {
        int block = ViewGroup.FOCUS_BLOCK_DESCENDANTS;
        String[] none = {};
        // Open with for a video (no preview): the sheet opens, OK
        System.out.println(sheet("open with video", false, "sheet", none, "OK", page(block, "Lumen Play", "VLC")));
        // a share of text: the first focus is on the preview text (it is on screen), DOWN to the second app, OK
        System.out.println(sheet("share text", false, "Text", new String[] {"Text", "Copy"}, "DOWN DOWN DOWN OK",
                page(block, "Probe notes", "Probe target", "VLC")));
        // a share of an image: Copy and Edit in the preview, the sheet holds the first focus, the remote goes down
        System.out.println(sheet("share image", false, "sheet", new String[] {"Copy", "Edit"}, "DOWN OK",
                page(block, "Probe target", "Gallery")));
        // personal and work profile tabs: both pages come from the same layout
        System.out.println(sheet("two profiles", false, "sheet", none, "DOWN OK", page(block, "VLC", "Lumen Play"),
                page(block, "Work VLC")));
        // the pager took the first focus before it had pages: the first app gets it once the list is there
        System.out.println(sheet("list late", false, "pager", none, "OK", page(block, "Lumen Play", "VLC")));
        // no app at all: nothing to open
        System.out.println(sheet("no app", false, "sheet", none, "OK", page(block)));
        // a mouse (touch mode): the first focus stays where it is
        System.out.println(sheet("open with video", true, "sheet", none, "", page(block, "Lumen Play", "VLC")));
        // focus already on a preview action or an app when the list is laid out again: it stays there
        System.out.println(sheet("relayout on Copy", false, "Copy", new String[] {"Copy"}, "", page(block, "VLC")));
        System.out.println(sheet("relayout on VLC", false, "VLC", none, "OK", page(block, "Lumen Play", "VLC")));
        // pages that do not block (resolver_list_per_profile, a page set to after) stay as they are
        System.out.println(sheet("resolver pages", false, "sheet", none, "OK",
                page(ViewGroup.FOCUS_BEFORE_DESCENDANTS, "VLC"), page(ViewGroup.FOCUS_AFTER_DESCENDANTS, "Lumen Play")));
        // a share with no direct share target, FocusFinder as on the emulator: DOWN from the text preview and RIGHT on
        // the last app of the first row (LEFT in a right-to-left language) pick the empty target out of view first
        String[] text = {"Text", "Copy"};
        edges("Text DOWN", "empty target|VLC", "VLC RIGHT", "empty target|-", "VLC UP", "empty target|Copy",
                "VLC DOWN", "-");
        System.out.println(sheet("share, no people", false, "Text", text, "DOWN RIGHT OK",
                pageNoPeople(false, "Lumen Play", "VLC")));
        System.out.println(sheet("share, no people, up", false, "Text", text, "DOWN UP OK",
                pageNoPeople(false, "Lumen Play", "VLC")));
        edges("Text DOWN", "empty target|VLC", "VLC LEFT", "empty target|-", "VLC DOWN", "-");
        System.out.println(sheet("share, no people, rtl", false, "Text", text, "DOWN LEFT OK",
                pageNoPeople(true, "Lumen Play", "VLC")));
        // the people arrive: the target is in its row again and the remote reaches it
        edges("Text DOWN", "empty target|VLC");
        System.out.println(sheet("share, people arrive", false, "Text", text, "ARRIVE DOWN OK",
                pageNoPeople(false, "Lumen Play", "VLC")));
        edges();
        // an app not laid out yet keeps its focus
        System.out.println(sheet("app not laid out", false, "sheet", none, "OK", pageUnlaid("Lumen Play")));
        // a preview action beyond the edge of its action row keeps the focus: that row scrolls it in itself
        System.out.println(sheet("action row", false, "Copy", new String[] {"Copy", "Edit*"}, "RIGHT OK",
                page(block, "VLC")));
        // a row scrolled sideways: its app in view keeps the focus
        System.out.println(sheet("scrolled row", false, "sheet", none, "OK", pageScrolled("Lumen Play")));
    }
}
