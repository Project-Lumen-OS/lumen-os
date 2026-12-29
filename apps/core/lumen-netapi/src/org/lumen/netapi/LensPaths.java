// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import static org.lumen.netapi.Answers.badValue;
import static org.lumen.netapi.Answers.body;
import static org.lumen.netapi.Answers.notReady;
import static org.lumen.netapi.Answers.notSupported;
import static org.lumen.netapi.Answers.number;
import static org.lumen.netapi.Answers.outcome;
import static org.lumen.netapi.Answers.unknown;
import static org.lumen.netapi.Http.fields;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.lumen.control.Projector;

/** The lens: its stored positions and the steps of its motors; and the four corners of the picture. One move at a time ({@link LensMoves}). */
final class LensPaths {
    /** The most steps one lens step call takes. */
    static final int MAX_STEPS = 10;
    /** The most pixels one corner step call takes. */
    static final int MAX_PIXELS = 100;
    /** The corner commands: a corner and a direction, e.g. top_left_up. */
    static final List<String> CORNER_WORDS = Projector.CORNERS.stream().flatMap(c -> Stream.of("up", "down", "left", "right").map(d -> c + "_" + d)).toList();

    /**
     * How long a lens move call waits for the lens before it answers 202 (the move goes on): below the 3 s after which
     * HTWebRemote gives up on an HTTP command, so a controller sees a success, not a timeout.
     */
    static final long WAIT_MS = 2_500;

    private final Projector projector;
    private final LensMoves moves;
    private final long waitMs;

    LensPaths(Projector projector, long waitMs) {
        this.projector = projector;
        this.moves = new LensMoves(projector);
        this.waitMs = waitMs;
    }

    /** The stored lens positions now: 501 where the unit keeps none, 503 when they could not be read. */
    private Projector.LensMemory stored() throws Http.Bad {
        if (!projector.hasLensMemory()) throw notSupported("lens memory");
        Projector.LensMemory m = projector.lensMemory();
        if (m == null) throw new Http.Bad(503, "not_ready", "the lens memory could not be read now");
        return m;
    }

    /** GET lens/memory: the slots, where the lens stands, whether it moves, this API's last move. */
    Map<String, Object> memory() throws Http.Bad {
        Projector.LensMemory m = stored();
        List<Object> slots = new ArrayList<>();
        for (Projector.LensSlot s : m.slots) slots.add(fields("id", s.id, "name", s.name));
        return fields("slots", slots, "current", m.current >= 0 ? m.current : null, "moving", m.moving || moves.running(), "recall", moves.last());
    }

    /**
     * POST lens/memory/{id}/recall: a slot of the list (else 404), refused while a move runs or a lens screen holds the
     * motors, then the move: 200 when the lens stopped within the wait, 202 while it still moves.
     */
    Http.Response recall(String slot) throws Http.Bad {
        Projector.LensMemory m = stored();
        Projector.LensSlot hit = null;
        for (Projector.LensSlot s : m.slots) if (Integer.toString(s.id).equals(slot)) hit = s;
        if (hit == null) throw new Http.Bad(404, "not_found", "no lens memory slot " + slot);
        int id = hit.id;
        if (m.moving) return outcome(Projector.Outcome.refused(LensMoves.BUSY), null);
        String busy = projector.lensBusy();
        if (busy != null) return outcome(Projector.Outcome.refused(busy), null);
        Projector.Outcome o = moves.move(id, waitMs);
        if (o == null) return Http.json(202, fields("slot", id, "moving", true));
        return outcome(o, fields("slot", id, "done", true));
    }

    /**
     * POST focus/near ... lens/shift/right: {@code steps} short steps of one motor with no screen (query {@code steps}
     * or the body's), one lens move at a time; 200 when the motor stopped within the wait, 202 while it still moves.
     */
    Http.Response step(Http.Request r, String motor, String dir) throws Http.Bad {
        if (!projector.lensMotors().contains(motor)) throw notSupported(motor + " steps");
        int n = steps(r, MAX_STEPS);
        return move(() -> projector.lensStep(motor, dir, n), fields("motor", motor, "direction", dir, "steps", n));
    }

    /** GET keystone/corners: the panel and where each corner of the picture stands on it. */
    Map<String, Object> corners() throws Http.Bad {
        if (!projector.hasCorners()) throw notSupported("the corners");
        Projector.Corners c = projector.corners();
        if (c == null) throw notReady("the corners");
        Map<String, Object> at = fields();
        for (int k = 0; k < Projector.CORNERS.size(); k++) at.put(Projector.CORNERS.get(k), fields("x", c.x[k], "y", c.y[k]));
        return fields("width", c.width, "height", c.height, "corners", at);
    }

    /** POST keystone/corner/{id}: one corner {@code steps} pixels one way with no screen, one move at a time with the lens; the answers of {@link #step}. */
    Http.Response corner(Http.Request r, String word) throws Http.Bad {
        if (!projector.hasCorners()) throw notSupported("the corners");
        if (!CORNER_WORDS.contains(word)) throw unknown("corner", String.join(", ", CORNER_WORDS));
        String corner = word.substring(0, word.lastIndexOf('_')), dir = word.substring(corner.length() + 1);
        int n = steps(r, MAX_PIXELS);
        return move(() -> projector.cornerStep(corner, dir, n), fields("corner", corner, "direction", dir, "steps", n));
    }

    /** {@code job} while nothing else moves and the projector lets it: 200 when it ended within the wait, 202 while it goes on. */
    private Http.Response move(Supplier<Projector.Outcome> job, Map<String, Object> what) throws Http.Bad {
        if (moves.running()) return outcome(Projector.Outcome.refused(LensMoves.BUSY), null);
        String busy = projector.lensBusy();
        if (busy != null) return outcome(Projector.Outcome.refused(busy), null);
        Projector.Outcome o = moves.step(job, waitMs);
        what.put(o == null ? "moving" : "done", true);
        return o == null ? Http.json(202, what) : outcome(o, what);
    }

    /** The steps of a call: the query's, else the body's, else 1; 1 to {@code most}. */
    static int steps(Http.Request r, int most) throws Http.Bad {
        Object v = r.param("steps");
        if (v == null) v = body(r).get("steps");
        if (v == null) return 1;
        int n = number(v, "steps");
        if (n < 1 || n > most) throw badValue("steps", "1.." + most);
        return n;
    }
}
