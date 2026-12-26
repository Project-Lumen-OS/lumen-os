// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * What the Store knows of each entry (plain Java, host tested; the showcase is Shelf, drawn by StoreActivity): the
 * entries in two groups, installed first, each with its state line, and for one entry its actions in order. An entry
 * the unit may not see (HIDDEN) is not listed; a running operation (download, install, removal) replaces the line and
 * leaves only Back.
 */
final class StoreView {
    /** What a running operation of one package shows. */
    static final class Op {
        enum Kind { DOWNLOADING, INSTALLING, REMOVING, FAILED }

        /**
         * Where a FAILED operation stopped (the page says why): the download (no connection, a file larger than its
         * row), the check of the file against its catalog row, Android's install, Android's removal; NONE otherwise.
         */
        enum Why { NONE, DOWNLOAD, CHECK, INSTALL, REMOVE }

        final Kind kind;
        /** DOWNLOADING: 0..100. */
        final int percent;
        final Why why;

        Op(Kind kind, int percent) {
            this(kind, percent, Why.NONE);
        }

        Op(Kind kind, int percent, Why why) {
            this.kind = kind;
            this.percent = Math.max(0, Math.min(100, percent));
            this.why = kind == Kind.FAILED ? why : Why.NONE;
        }

        /** A failed operation and where it stopped. */
        static Op failed(Why why) {
            return new Op(Kind.FAILED, 0, why);
        }

        boolean running() { return kind != Kind.FAILED; }
    }

    /**
     * NEEDS_OS: greyed, "Needs Lumen OS x or newer" (the version in {@link Item#version}). NEEDS_CORE: "Needs a Lumen
     * Core update first". RESTART: a Core update staged, "Ready, takes effect after the next restart".
     */
    enum Line { INSTALLED, UPDATE, AVAILABLE, REFUSED, DOWNLOADING, INSTALLING, REMOVING, FAILED, NEEDS_OS, NEEDS_CORE, RESTART }

    /** KEPT: not a button, the line that says why the module stays (Access.Kept). UPDATE_CORE: the Core update first. */
    enum Action { INSTALL, UPDATE, UPDATE_CORE, REMOVE, KEPT, CANCEL, BACK }

    /** One entry of the list. */
    static final class Item {
        final Access.Offer offer;
        final Line line;
        /** The version the line names (installed, offered), or "". */
        final String version;
        final int percent;
        /** FAILED: where the operation stopped. */
        final Op.Why why;
        /** The installed package's version name ("" when not installed): an update's page names both. */
        final String have;

        Item(Access.Offer offer, Line line, String version, int percent) {
            this(offer, line, version, percent, Op.Why.NONE, "");
        }

        Item(Access.Offer offer, Line line, String version, int percent, Op.Why why) {
            this(offer, line, version, percent, why, "");
        }

        Item(Access.Offer offer, Line line, String version, int percent, Op.Why why, String have) {
            this.offer = offer;
            this.line = line;
            this.version = version;
            this.percent = percent;
            this.why = why;
            this.have = have == null ? "" : have;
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
                it = new Item(o, l, o.build != null ? o.build.versionName : have, op.percent, op.why, have);
            } else {
                switch (o.state) {
                    case UPDATE: it = new Item(o, Line.UPDATE, o.build.versionName, 0, Op.Why.NONE, have); break;
                    case INSTALL: it = new Item(o, Line.AVAILABLE, o.build.versionName, 0); break;
                    case REFUSED: it = new Item(o, Line.REFUSED, "", 0); break;
                    case NEEDS_OS: it = new Item(o, Line.NEEDS_OS, o.build.minOs, 0); break;
                    case NEEDS_CORE: it = new Item(o, Line.NEEDS_CORE, o.build.versionName, 0); break;
                    case RESTART: it = new Item(o, Line.RESTART, o.build == null ? "" : o.build.versionName, 0, Op.Why.NONE, have); break;
                    default: it = new Item(o, Line.INSTALLED, have, 0, Op.Why.NONE, have); break;
                }
            }
            boolean available = o.state == Access.State.INSTALL || o.state == Access.State.NEEDS_OS
                    || o.state == Access.State.NEEDS_CORE;
            (available ? av : in).add(it);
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
            if (it.offer.state == Access.State.NEEDS_CORE) a.add(Action.UPDATE_CORE);
            if (it.offer.removable && it.offer.state != Access.State.REFUSED) a.add(Action.REMOVE);
            boolean installed = it.offer.state == Access.State.INSTALLED || it.offer.state == Access.State.UPDATE
                    || it.offer.state == Access.State.RESTART;
            if (installed && !it.offer.removable && it.offer.kept != Access.Kept.NONE) a.add(Action.KEPT);
        }
        a.add(Action.BACK);
        if (it.line == Line.DOWNLOADING) a.add(Action.CANCEL);      // not the first one: it would come under the thumb that has just pressed Install
        return a;
    }
}
