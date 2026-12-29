// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

/**
 * One entry of the catalog as its card and its page show it: what the unit is offered ({@link Access.Offer}), what runs just now, and the versions that they name. Plain Java.
 */
final class Card {
    /** What the card says under the name (its icon and colour follow, Looks). */
    enum State {
        /** Installed, not part of the image: "Installed". */
        INSTALLED,
        /** Installed with the image and kept (a Lumen app, Core, a required module): "Part of the system". */
        BUILT_IN,
        /** A module that is installed and switched off: "Off". */
        OFF,
        /** A newer build waits: "Update". */
        UPDATE,
        /** Not installed, a build fits: "Not installed". */
        AVAILABLE,
        /** Only a newer Lumen OS than the unit's gets a build: "Update Lumen OS". */
        NEEDS_OS,
        /** The build needs a newer Lumen Core, which the Store updates first: "Update Lumen Core". */
        NEEDS_CORE,
        /** A Core update is staged: "After a restart". */
        RESTART,
        /** A package of that name signed by someone else: "Name taken", never touched. */
        REFUSED,
        DOWNLOADING, INSTALLING, REMOVING,
        /** The last operation did not finish ({@link Card#why} says where). */
        FAILED;

        /** An operation runs: the card shows it, the page shows its steps and only Back. */
        boolean running() { return this == DOWNLOADING || this == INSTALLING || this == REMOVING; }
    }

    /**
     * Where a FAILED operation stopped (the page says why): the download (no connection, a file larger than its
     * row), the same with the list of a USB stick that has no intact copy of the file, no room
     * for the file on the projector, the check of the file against its
     * catalog row, Android's install, Android's removal; NONE otherwise.
     */
    enum Why { NONE, DOWNLOAD, STICK, SPACE, CHECK, INSTALL, REMOVE, SWITCH }

    /** An operation on one package, running or failed. The card shows it in place of the offer. */
    static final class Op {
        final State state;
        /** DOWNLOADING: 0..100. */
        final int percent;
        final Why why;

        private Op(State state, int percent, Why why) {
            this.state = state;
            this.percent = percent;
            this.why = why;
        }

        static Op downloading(int percent) { return new Op(State.DOWNLOADING, Math.max(0, Math.min(100, percent)), Why.NONE); }

        static Op installing() { return new Op(State.INSTALLING, 0, Why.NONE); }

        /** Android did not switch it. */
        static Op notSwitched() { return new Op(State.FAILED, 0, Why.SWITCH); }

        static Op removing() { return new Op(State.REMOVING, 0, Why.NONE); }

        static Op failed(Why why) { return new Op(State.FAILED, 0, why); }
    }

    final Access.Offer offer;
    final State state;
    final int percent;
    final Why why;
    /** The installed package's version name ("" when not installed): an update's page names both. */
    final String have;
    /** The version that the state line names (offered, needed, installed), or "". */
    final String version;

    /** {@code op}: what runs or has failed for the package, null for nothing. */
    Card(Access.Offer offer, String have, Op op) {
        this.offer = offer;
        this.have = have;
        state = op == null ? state(offer) : op.state;
        percent = op == null ? 0 : op.percent;
        why = op == null ? Why.NONE : op.why;
        Catalog.Build b = offer.build;
        version = switch (state) {
            case NEEDS_OS -> b.minOs;
            case REFUSED -> "";
            case RESTART -> b == null ? "" : b.versionName;
            default -> b == null ? have : b.versionName;
        };
    }

    private static State state(Access.Offer offer) {
        return switch (offer.state) {
            case INSTALL -> State.AVAILABLE;
            case UPDATE -> State.UPDATE;
            case REFUSED -> State.REFUSED;
            case NEEDS_OS -> State.NEEDS_OS;
            case NEEDS_CORE -> State.NEEDS_CORE;
            case RESTART -> State.RESTART;
            case INSTALLED -> offer.off ? State.OFF : offer.kept == Access.Kept.NONE ? State.INSTALLED : State.BUILT_IN;
            case HIDDEN -> throw new IllegalArgumentException(offer.module.id + " has no card");
        };
    }

    Catalog.Module module() { return offer.module; }

    String pkg() { return offer.module.pkg; }

    /** The package itself is there to be asked for its rows, and none of its updates waits for a restart. */
    boolean installed() { return offer.state == Access.State.INSTALLED || offer.state == Access.State.UPDATE; }
}
