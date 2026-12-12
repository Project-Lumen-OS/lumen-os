// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * What the Store screen shows (plain Java, host tested; the look is StoreActivity's lumen-ui TwoPane): the list of
 * modules in two groups, installed first, each with the line under its name, and for one module its actions in order.
 * A module the unit may not see (HIDDEN) is not listed; a running operation (download, install, removal) replaces the
 * line and leaves only Back.
 */
final class StoreView {
    /** What a running operation of one package shows. */
    static final class Op {
        enum Kind { DOWNLOADING, INSTALLING, REMOVING, FAILED }

        final Kind kind;
        /** DOWNLOADING: 0..100. */
        final int percent;

        Op(Kind kind, int percent) {
            this.kind = kind;
            this.percent = Math.max(0, Math.min(100, percent));
        }

        boolean running() { return kind != Kind.FAILED; }
    }

    /** NEEDS_OS: greyed, "Needs Lumen OS x or newer" (the version in {@link Item#version}). */
    enum Line { INSTALLED, UPDATE, AVAILABLE, REFUSED, DOWNLOADING, INSTALLING, REMOVING, FAILED, NEEDS_OS }

    /** KEPT: not a button, the line that says why the module stays (Access.Kept). */
    enum Action { INSTALL, UPDATE, REMOVE, KEPT, BACK }

    /** Where {@link #fill} puts the list: a section title, then one row per module. */
    interface Page<V> {
        void section(boolean installed);

        V item(Item i);
    }

    /**
     * The list on {@code page}: the installed section and every installed module, then the available section and every
     * available one, in catalog order. Returns the first row (the focus), null when the list is empty. Every row is
     * added: Lumen 1.0.10-beta32 added only the first installed one (a conditional expression around the add), so the
     * Store showed AirPlay and nothing else.
     */
    static <V> V fill(StoreView v, Page<V> page) {
        V first = null;
        if (!v.installed.isEmpty()) {
            page.section(true);
            for (Item i : v.installed) {
                V r = page.item(i);
                if (first == null) first = r;
            }
        }
        if (!v.available.isEmpty()) {
            page.section(false);
            for (Item i : v.available) {
                V r = page.item(i);
                if (first == null) first = r;
            }
        }
        return first;
    }

    /** One row of the list. */
    static final class Item {
        final Access.Offer offer;
        final Line line;
        /** The version the line names (installed, offered), or "". */
        final String version;
        final int percent;

        Item(Access.Offer offer, Line line, String version, int percent) {
            this.offer = offer;
            this.line = line;
            this.version = version;
            this.percent = percent;
        }
    }

    final List<Item> installed, available;

    private StoreView(List<Item> installed, List<Item> available) {
        this.installed = Collections.unmodifiableList(installed);
        this.available = Collections.unmodifiableList(available);
    }

    boolean empty() { return installed.isEmpty() && available.isEmpty(); }

    /**
     * @param offers         the catalog's offers in catalog order
     * @param installedNames versionName of each installed package (by package name)
     * @param ops            running or failed operations by package name
     */
    static StoreView of(List<Access.Offer> offers, Map<String, String> installedNames, Map<String, Op> ops) {
        List<Item> in = new ArrayList<>(), av = new ArrayList<>();
        for (Access.Offer o : offers) {
            if (o.state == Access.State.HIDDEN) continue;
            String pkg = o.module.pkg;
            Op op = ops.get(pkg);
            String have = installedNames.getOrDefault(pkg, "");
            Item it;
            if (op != null) {
                Line l = op.kind == Op.Kind.DOWNLOADING ? Line.DOWNLOADING : op.kind == Op.Kind.INSTALLING ? Line.INSTALLING
                        : op.kind == Op.Kind.REMOVING ? Line.REMOVING : Line.FAILED;
                it = new Item(o, l, o.build != null ? o.build.versionName : have, op.percent);
            } else {
                switch (o.state) {
                    case UPDATE: it = new Item(o, Line.UPDATE, o.build.versionName, 0); break;
                    case INSTALL: it = new Item(o, Line.AVAILABLE, o.build.versionName, 0); break;
                    case REFUSED: it = new Item(o, Line.REFUSED, "", 0); break;
                    case NEEDS_OS: it = new Item(o, Line.NEEDS_OS, o.build.minOs, 0); break;
                    default: it = new Item(o, Line.INSTALLED, have, 0); break;
                }
            }
            (o.state == Access.State.INSTALL || o.state == Access.State.NEEDS_OS ? av : in).add(it);
        }
        return new StoreView(in, av);
    }

    /** The actions of one module's page, in order; the first one has the focus. */
    static List<Action> actions(Item it) {
        List<Action> a = new ArrayList<>();
        boolean running = it.line == Line.DOWNLOADING || it.line == Line.INSTALLING || it.line == Line.REMOVING;
        if (!running) {
            if (it.offer.state == Access.State.INSTALL) a.add(Action.INSTALL);
            if (it.offer.state == Access.State.UPDATE) a.add(Action.UPDATE);
            if (it.offer.removable && it.offer.state != Access.State.REFUSED) a.add(Action.REMOVE);
            boolean installed = it.offer.state == Access.State.INSTALLED || it.offer.state == Access.State.UPDATE;
            if (installed && !it.offer.removable && it.offer.kept != Access.Kept.NONE) a.add(Action.KEPT);
        }
        a.add(Action.BACK);
        return a;
    }
}
