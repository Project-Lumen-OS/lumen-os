// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.RowPlan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Everything one Home screen shows, built on the data lane by {@link HomeLoader}. */
public final class HomeData {
    /** Visible apps in the user's order (Card.APP). */
    public final List<Card> apps = new ArrayList<>();
    /** The top level of the dock and the Apps page: apps and folders (Card.FOLDER) in the user's order. */
    public final List<Card> dock = new ArrayList<>();
    /** Apps the user hid (to show again). */
    public final List<Card> hidden = new ArrayList<>();
    /** "Continue watching": one per series, texts ready (meta = season line, left = status line, desc). */
    public final List<Card> cont = new ArrayList<>();
    /** Showcase items (TMDB trending, up to 5): title, meta, desc, image = backdrop. */
    public final List<Card> hero = new ArrayList<>();
    /** Inputs for the source menu and the calm screen: HDMI ports, screen mirroring, USB drives. */
    public final List<Card> inputs = new ArrayList<>();
    public boolean online;
    public RowPlan plan;

    /** The apps of a folder card, in the folder's order (only visible ones are in its members). */
    public List<Card> members(Card folder) {
        ArrayList<Card> out = new ArrayList<>();
        if (folder.members == null || folder.members.isEmpty()) return out;
        HashMap<String, Card> by = new HashMap<>();
        for (Card a : apps) by.put(a.pkg, a);
        for (String pkg : folder.members.split("\n")) {
            Card a = by.get(pkg);
            if (a != null) out.add(a);
        }
        return out;
    }

    /** The card of the folder {@code id}, null when it is gone (its last app hidden or removed). */
    public Card folder(String id) {
        for (Card k : dock) if (k.kind == Card.FOLDER && k.id.equals(HomeLayout.FOLDER + id)) return k;
        return null;
    }

    /** The top level as the user sees it now: packages and folder tokens. */
    public List<String> dockTokens() {
        ArrayList<String> t = new ArrayList<>();
        for (Card k : dock) t.add(k.kind == Card.FOLDER ? k.id : k.pkg);
        return t;
    }

    /** HDMI ports among the inputs (the TV input list's ports come first). */
    public int ports() {
        int n = 0;
        for (Card k : inputs) if (k.kind == Card.INPUT) n++;
        return n;
    }

    /** What the hero turns through: the Continue items that the plan gives it, then TMDB; without both the first Continue item. */
    public List<Card> heroPages() {
        ArrayList<Card> p = new ArrayList<>();
        for (int i = 0; i < plan.heroContinue && i < cont.size(); i++) p.add(cont.get(i));
        p.addAll(hero);
        if (p.isEmpty() && !cont.isEmpty()) p.add(cont.get(0));
        return p;
    }

    /** True when Continue watching has the card {@code id}. */
    public boolean hasContinue(String id) {
        for (Card k : cont) if (k.id.equals(id)) return true;
        return false;
    }

    /** The same screen without the Continue card {@code id} (Delete in its menu); the plan stays the one shown. */
    public HomeData withoutContinue(String id) {
        HomeData d = copy(plan);
        d.cont.removeIf(k -> k.id.equals(id));
        return d;
    }

    /** The plan is the one the counts call for (a Continue row deleted down to the hero's share is not). */
    public boolean planned() {
        RowPlan p = RowPlan.of(hero.size(), cont.size(), dock.size());
        return plan != null && plan.calm == p.calm && plan.heroContinue == p.heroContinue && plan.rows.equals(p.rows);
    }

    /** The same cards laid out by the plan their counts call for. */
    public HomeData replanned() {
        return copy(RowPlan.of(hero.size(), cont.size(), dock.size()));
    }

    private HomeData copy(RowPlan p) {
        HomeData d = new HomeData();
        d.apps.addAll(apps);
        d.dock.addAll(dock);
        d.hidden.addAll(hidden);
        d.cont.addAll(cont);
        d.hero.addAll(hero);
        d.inputs.addAll(inputs);
        d.online = online;
        d.plan = p;
        return d;
    }
}
