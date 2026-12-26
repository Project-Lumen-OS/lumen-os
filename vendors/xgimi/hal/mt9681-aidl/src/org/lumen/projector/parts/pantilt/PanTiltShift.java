// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

import org.lumen.menu.PictureSpot;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometrySession;
import org.lumen.projector.geometry.HeldMotor;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo;

import java.util.function.Consumer;

/**
 * The screen shift of the RS30 (menu row zoom.move), as the stock OnlyDisplacementView: the arrows move the picture in the panel, and past
 * its edge the head turns the projector while the arrow is held ({@link PanTiltMove}). Plain Java, on the thread of the cards; one for the
 * process, because a head whose stop got lost outlives the screen.
 *
 * <p>The picture is drawn where the vendor has it, read at the opening and after each move. The head has no position, so its turning is a
 * word and never a moved frame.
 */
final class PanTiltShift implements ZoomIo, ShiftIo {
    /** The next look while an arrow is held. */
    private static final long EVERY_MS = 300;

    private final PanTiltMove move;
    private final GeometryHal corners;
    private final int inAGame;
    private final Consumer<String> log;
    /** Sets the timer of the head anew, after every call that touched it. */
    private Runnable timer = () -> { };
    private PictureSpot last = PictureSpot.UNKNOWN;
    /** Since the last look: the vendor took a step; the last arrow met the edge. */
    private boolean stepped, edge;

    /**
     * {@code pan}: the head turns left and right too, as every RS30's (support_pantilt_type 1; the stock leaves it out for type 3 only).
     * {@code inAGame}: the text of the refusal while a game runs at top speed.
     */
    PanTiltShift(PanTiltHal h, GeometryHal corners, boolean pan, int inAGame, Consumer<String> log) {
        this.inAGame = inAGame;
        this.move = new PanTiltMove(h, pan);
        this.corners = corners;
        this.log = log;
    }

    HeldMotor motor() { return move.head(); }

    void timer(Runnable set) { timer = set; }

    @Override public int refusal() { return GeometrySession.gameFast(corners) ? inAGame : 0; }

    @Override public boolean open(String who) {
        last = PictureSpot.UNKNOWN;
        stepped = edge = false;
        try {
            move.open();
        } catch (Exception e) {
            log.accept(who + " open: " + e);
        }
        return true;
    }

    @Override public boolean close(String who, boolean moved) {
        try {
            move.close();
            return true;
        } catch (Exception e) {
            log.accept(who + " close: " + e);
            return false;
        } finally {
            timer.run();
        }
    }

    @Override public boolean badReply(Throwable t) { return false; }

    @Override public ShiftIo shift() { return this; }

    @Override public Place press(Way way, boolean repeat) throws Exception {
        PanTiltStep s;
        try {
            s = move.down(way);
        } finally {
            timer.run();
        }
        if (s == PanTiltStep.HEAD) log.accept("the head turns " + way);
        if (s == PanTiltStep.SHIFTED) stepped = true;
        edge = s == PanTiltStep.EDGE;
        return (move.turning() ? Place.SAME.says(Says.TURNS) : Place.SAME).again(EVERY_MS);
    }

    @Override public Place release(Way way) throws Exception {
        try {
            if (way == null) move.stopHead();
            else move.up(way);
        } finally {
            timer.run();
        }
        return Place.SAME.again(0);
    }

    /** While the head turns nothing is read; its timer may stop it, so the next look comes all the same. */
    @Override public Place look() {
        if (move.turning()) return Place.SAME.again(EVERY_MS);
        PictureSpot now = move.spot(corners);
        boolean stood = stepped && now.samePlace(last);
        stepped = false;
        last = now;
        return Place.of(now).says(stood ? Says.REFUSED : edge ? Says.EDGE : Says.NOTHING);
    }
}
