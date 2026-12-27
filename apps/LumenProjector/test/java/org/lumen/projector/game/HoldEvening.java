// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

import org.lumen.projector.panel.StockSteps;

/** An evening in front of a gmpf projector: its vendor, two HDMI inputs with what stands behind them, the disk, and a clock that the test turns. */
abstract class HoldEvening {
    static final long MINUTE = 60_000;
    static final int SIGNAL = 0, ALLM = 19;
    static final GamePeer PS5 = GamePeer.console("PlayStation 5", "PlayStation 5", "ps5", "a PlayStation 5"), PLAYER = GamePeer.none("[a player]");

    /** The preferences on the disk. */
    static final class Mem implements GameHold.Store {
        final Map<Integer, int[]> kept = new HashMap<>();
        final Set<Integer> marked = new HashSet<>();
        boolean consoles = true, fast, top = true, fullFrame = true, full, ultraFull, owed;

        @Override public boolean consoles() { return consoles; }
        @Override public boolean fastConsoles() { return fast; }
        @Override public boolean topSpeed() { return top; }
        @Override public boolean marked(int port) { return marked.contains(port); }
        @Override public boolean fullFrame() { return fullFrame; }
        @Override public boolean owesUltra() { return owed; }
        @Override public boolean oweUltra(boolean o) {
            if (o && ultraFull) return false;
            owed = o;
            return true;
        }

        @Override public GameHold.Kept load(int port) {
            int[] k = kept.get(port);
            return k == null ? null : new GameHold.Kept(k[0], k[1], k[2], k[3]);
        }

        @Override public boolean save(int port, GameHold.Kept k) {
            if (full && k != null) return false;
            if (k == null) kept.remove(port);
            else kept.put(port, new int[] {k.mode, k.option, k.set, k.tries});
            return true;
        }
    }

    final class App implements GameHold.Host {
        @Override public GamePeer peer(int port) {
            names++;
            return behind.getOrDefault(port, PLAYER);
        }

        @Override public boolean ready() { return setUp; }
        @Override public String before(GameHal h, int port) { return moved; }
        @Override public void topSpeed(int port, IntConsumer done) { writes.speed(from -> GameState.TOP_HFR, port, (h, back) -> done.accept(back)); }
        @Override public void started(GameHold.Cue c) { told.add(c.console + (c.rateCenti >= 11_000 ? " 120" : "") + (c.allm ? " ALLM" : "") + (c.topSpeed ? " top" : "")); }
        @Override public void over() { overs++; }
        @Override public void refused() { told.add("refused"); }
        @Override public void changed() { changes++; }
    }

    final GameVendor.Lane lane = new GameVendor.Lane();
    final GameVendor vendor = new GameVendor(lane);
    final Mem disk = new Mem();
    private final GameWrites writes = new GameWrites(lane, StockSteps.hidl(), GameVendor::styles);
    final Map<Integer, GamePeer> behind = new HashMap<>();
    final List<String> told = new ArrayList<>();
    boolean setUp = true;
    /** What the family did before the first read, for the log. */
    String moved;
    /** How often the CEC names were read, a cue was taken away, the menu was told of other values. */
    int names, overs, changes;
    GameHold hold = process();

    HoldEvening() {
        for (int port = 1; port <= 2; port++) input(port, GameState.AUTO, GameState.BASIC_HFR);
        vendor.shows(0);
    }

    GameHold process() { return new GameHold(lane, lane, disk, new App(), true); }

    /** What the vendor keeps for an input before the evening. */
    void input(int port, int mode, int speed) {
        vendor.shows(port);
        vendor.auto = mode == GameState.AUTO;
        vendor.runs = mode == GameState.ON;
        vendor.has.put("speed", speed);
    }

    /** {@code port} comes to the window, and {@code ms} pass. */
    List<String> shown(int port, long ms) {
        vendor.shows(port);
        hold.shown(port);
        return after(ms);
    }

    List<String> after(long ms) {
        lane.run(ms);
        return vendor.writes();
    }

    List<String> event(int type, String msg, long ms) {
        hold.onTvEvent(type, msg);
        return after(ms);
    }
}
