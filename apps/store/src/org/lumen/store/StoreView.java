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

    enum Line { INSTALLED, UPDATE, AVAILABLE, REFUSED, DOWNLOADING, INSTALLING, REMOVING, FAILED }

    enum Action { INSTALL, UPDATE, REMOVE, BACK }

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
                    default: it = new Item(o, Line.INSTALLED, have, 0); break;
                }
            }
            (o.state == Access.State.INSTALL ? av : in).add(it);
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
        }
        a.add(Action.BACK);
        return a;
    }
}
