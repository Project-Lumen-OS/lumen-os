// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import org.lumen.projector.ui.KeyTools;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/**
 * Who has the motors and the picture of the projector: a screen that adjusts them, a move without a screen, or the
 * vendor's auto keystone, which runs the focus and the zoom by itself. The screens, the vendor probes and the steps of the
 * network API ask here. A screen always gets them, the one that was open is replaced; a move without a screen
 * ({@link #take}) gets them only when they are free. Any thread.
 */
public final class GeometryOwner {
    private GeometryOwner() {}

    public enum Tool {
        ZOOM, CORNERS, ROTATION,
        /** The picture moved inside the panel, and the head that turns the projector past the edge. */
        SHIFT,
        FOCUS,
        /** Without a screen: an auto keystone that we started. */
        KEYSTONE,
        /** Without a screen: a stored lens position is put back. */
        MEMORY,
        /** Without a screen: steps of the network API. */
        STEPS
    }

    /** Why no screen may open now. */
    public enum Refusal { KEYSTONE, LENS_MOVES }

    private static final class Open {
        final Tool tool;
        final Object card;

        Open(Tool tool, Object card) {
            this.tool = tool;
            this.card = card;
        }
    }

    private static volatile Open sOpen;
    private static volatile BooleanSupplier sKeystone;
    private static final List<HeldMotor> MOTORS = new CopyOnWriteArrayList<>();

    /** The window of {@code card} is up, its session with the vendor begins. A card that was open is replaced. */
    public static synchronized void opened(Tool tool, Object card) { sOpen = new Open(tool, card); }

    /** {@code card} is gone and its closing calls went out; nothing when another one took its place. */
    public static synchronized void closed(Object card) {
        if (holds(card)) sOpen = null;
    }

    /** The motors for a move without a screen, until {@link #closed}. False: somebody has them. */
    public static synchronized boolean take(Tool tool, Object move) {
        if (busy() || keystoneRuns() || stopLost()) return false;
        opened(tool, move);
        return true;
    }

    public static boolean holds(Object card) {
        Open o = sOpen;
        return o != null && o.card == card;
    }

    public static boolean isOpen(Tool tool) {
        Open o = sOpen;
        return o != null && o.tool == tool;
    }

    public static boolean busy() { return sOpen != null; }

    /** App start: how this family sees that an auto keystone runs, also one that the vendor started; null: it does not see it. */
    public static void keystone(BooleanSupplier runs) { sKeystone = runs; }

    public static boolean keystoneRuns() {
        BooleanSupplier runs = sKeystone;
        return isOpen(Tool.KEYSTONE) || runs != null && runs.getAsBoolean();
    }

    /** Null = a screen may open. Another screen is no refusal: it closes. */
    public static Refusal refusal() {
        if (keystoneRuns()) return Refusal.KEYSTONE;
        return isOpen(Tool.MEMORY) || isOpen(Tool.STEPS) ? Refusal.LENS_MOVES : null;
    }

    /** A motor of this process: while its stop did not go through nobody else may move anything. */
    static void add(HeldMotor motor) { MOTORS.add(motor); }

    /** Main thread: somebody has the remote, the picture or a motor, so whoever has no screen waits. */
    public static boolean taken() {
        return KeyTools.front() != null || busy() || keystoneRuns() || stopLost();
    }

    private static boolean stopLost() {
        for (HeldMotor m : MOTORS) if (m.stopLost() > 0) return true;
        return false;
    }
}
