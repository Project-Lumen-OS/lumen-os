// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * What the game mode gets back after the vendor has put its own values on, whoever started it. Stock sends VRR and the style of
 * the game picture again {@value #AFTER_MS} ms after a start of its own (GameModeApi.afterGameModeApi). Lumen does so after every
 * vendor event that may have changed them ({@link AutoRule#restyles}) and after a start of its own, in one order: VRR and the style
 * where the family sends them again ({@link GameSteps#restyles}), what the family keeps beside them ({@link Step}), and the user's HDR
 * pick last, over the tone mapping that the vendor forces ({@link GameHdr}).
 *
 * One pass at a time: a newer event takes the place of one that still waits, and the events of the pass's own writes are dropped.
 * With nothing to keep nothing is read. Plain Java.
 */
public final class GameKeep {
    static final long AFTER_MS = 200;
    /** An event this soon after the last write is its echo. */
    static final long ECHO_MS = 1_000;
    /** A pass with all its read-backs is over by then: until it says so itself, every event is its echo. */
    private static final long PASS_MS = 8_000;

    /** One more thing that a family keeps, on the HAL thread with an HDMI input on the window. A line for the log. */
    public interface Step {
        String run(GameHal h) throws Exception;
    }

    private final GameWrites writes;
    private final GameLane lane;
    private final Step[] steps;
    /** HAL thread: the newest event, and the end of the echoes. */
    private int newest;
    private long echoUntil;

    public GameKeep(GameWrites writes, Step... steps) {
        this.writes = writes;
        this.lane = writes.lane();
        this.steps = steps;
    }

    /** An event of the vendor's TV service. Any thread. */
    public void onTvEvent(int type, String msg) {
        if (AutoRule.restyles(type, msg)) again("event " + type + " " + msg);
    }

    /** Lumen has started the game mode. Any thread. */
    public void started() { again("game mode start"); }

    private void again(String why) {
        if (!writes.steps().restyles && !GameHdr.picked() && !GamePicture.busy()) return;
        lane.post("game picture", 0, h -> {
            if (lane.now() < echoUntil) return;
            final int mine = ++newest;
            lane.post("game picture", AFTER_MS, h2 -> {
                if (mine == newest) pass(h2, why);
            }, () -> { });
        }, () -> { });
    }

    private void pass(GameHal h, String why) throws Exception {
        final int port = h.currentInputSource();
        if (!writes.steps().port(port)) return;
        echoUntil = lane.now() + PASS_MS;
        String head = "HDMI " + port + " game picture (" + why + "): ";
        if (writes.steps().restyles) writes.reassert(port, r -> rest(port, head + r));
        else rest(port, head);
    }

    private void rest(int port, String head) {
        lane.post("game picture", 0, h -> {
            StringBuilder line = new StringBuilder(head);
            for (Step s : steps) {
                try {
                    line.append("; ").append(s.run(h));
                } catch (Exception e) {
                    line.append("nothing sent: ").append(e);
                }
            }
            writes.hdrKeep(port, hdr -> {
                echoUntil = lane.now() + ECHO_MS;
                lane.log(line + "; HDR pick: " + hdr);
            });
        }, () -> { });
    }
}
