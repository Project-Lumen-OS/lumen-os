// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.testkit.Check;

/**
 * GameOriginalFrame (the option Allow original frame rate in game mode) on a recording vendor that keeps the Original
 * frame rate per picture key, as the MT9681 vendor does (xgimipq.db settings_field_info: memc and frame_multix per
 * window-input-mode-videotype, the game picture 4 included): the user's own picture outside game mode and the game
 * picture in game mode each hold their own value, a game mode start loads the game picture's, its end the user's again.
 * Both row shapes of the families: the motion compensation list whose last value is the Original frame (4, off 0) and
 * a switch (on 1, off 0). A map store outlives the engine (an app restart, a reboot).
 * sh vendors/xgimi/modules/lumen-aipq/test/run.sh
 */
public final class GameOriginalFrameTest {
    private static final Check C = new Check("original frame in game mode");
    private static final int SKIPPED = PictureHold.SKIPPED, SAME = PictureHold.SAME, WRITTEN = PictureHold.WRITTEN,
            FAILED = PictureHold.FAILED;

    /** The vendor: one value per picture key (the user's picture, the game picture of an input and HDR type). */
    static final class Vendor {
        final int original, off;
        final Map<String, Integer> keys = new HashMap<>();
        String screen = "user";
        boolean ultra120, refuseOn, refuseOff, broken, wrongOn;
        final List<String> calls = new ArrayList<>();

        Vendor(int original, int off) {
            this.original = original;
            this.off = off;
        }

        int value() {
            Integer v = keys.get(screen);
            return v == null ? off : v;
        }

        ThreeDOriginalFrame.Frame frame() {
            return new ThreeDOriginalFrame.Frame(() -> {
                calls.add("read");
                if (broken) throw new IllegalStateException("vendor gone");
                return value();
            }, v -> {
                calls.add("write " + v);
                if (wrongOn && v == original) {                        // takes the write as something else
                    keys.put(screen, off);
                    return;
                }
                if (v == original ? !refuseOn : !refuseOff) keys.put(screen, v);
            }, off, original, () -> {
                calls.add("ultra120");
                return ultra120;
            });
        }

        boolean wrote() {
            for (String c : calls) if (c.startsWith("write")) return true;
            return false;
        }
    }

    static final class Store implements PictureHold.Store {
        final Map<String, Integer> m = new HashMap<>();
        boolean refuse, lies;
        String refuseKey;
        int puts;

        @Override public int get(String key, int none) {
            Integer v = m.get(key);
            return v == null ? none : v;
        }

        @Override public boolean put(String key, int value) {
            if (refuse || key.startsWith(refuseKey == null ? "\u0000" : refuseKey)) return false;
            puts++;
            if (!lies) m.put(key, value);                     // lies: says it took the value, keeps the old one
            return true;
        }
    }

    private static Store store;
    private static GameOriginalFrame t;
    private static final String HDMI2_SDR = GameOriginalFrame.where(2, 0), HDMI2_HDR10 = GameOriginalFrame.where(2, 1),
            HDMI1_SDR = GameOriginalFrame.where(1, 0);

    private static void fresh(boolean option) {
        store = new Store();
        t = new GameOriginalFrame(store);
        if (option) C.ok("option on stored", t.option(true));
    }

    /** The motion compensation list of the X50 line: off 0 .. high 3, the Original frame 4. */
    private static Vendor motion() { return new Vendor(4, 0); }

    /** The user's picture reads {@code v} outside game mode and the engine looks at it. */
    private static int outside(Vendor v, String where, int value) {
        v.screen = "user";
        v.keys.put("user", value);
        return t.look(false, where, v.frame());
    }

    /** Game mode on {@code where}: the vendor's game picture (its own key) is on screen, the engine looks. */
    private static int game(Vendor v, String where) {
        v.screen = "game " + where;
        return t.look(true, where, v.frame());
    }

    public static void main(String[] a) {
        // ---- off (the default) = stock: nothing read, nothing written
        fresh(false);
        Vendor v = motion();
        C.ok("off by default", !t.on());
        C.eq("off: outside game nothing read", SKIPPED, outside(v, HDMI2_SDR, 4));
        C.ok("off: no vendor call outside game", v.calls.isEmpty());
        C.eq("off: in game nothing read", SKIPPED, game(v, HDMI2_SDR));
        C.ok("off: no vendor call in game", v.calls.isEmpty());
        C.ok("off: not busy", !t.busy());
        C.ok("off: keeps nothing", !t.keeps(HDMI2_SDR));
        C.eq("off: the store untouched", 0, store.puts);
        C.ok("off read back from the store", t.option(false) && !t.on());

        // ---- the option row: stored and read back
        fresh(false);
        store.refuseKey = GameOriginalFrame.OPTION;
        C.ok("a store that refuses the option: not on", !t.option(true) && !t.on());
        store.refuseKey = null;
        store.lies = true;
        C.ok("a store that only says it took the option: not on", !t.option(true) && !t.on());
        store.lies = false;
        C.ok("option on", t.option(true) && t.on() && t.busy());
        C.ok("no engine store: off and takes nothing", !new GameOriginalFrame(null).option(true)
                && !new GameOriginalFrame(null).on());

        // ---- outside game: the user's value of the picture on screen is recorded, nothing written
        fresh(true);
        v = motion();
        C.eq("outside: original recorded", SAME, outside(v, HDMI2_SDR, 4));
        C.ok("outside: no write", !v.wrote());
        C.ok("outside: the user's original kept for that input and HDR type", t.keeps(HDMI2_SDR));
        C.ok("outside: another HDR type knows nothing", !t.keeps(HDMI2_HDR10));
        C.ok("outside: another input knows nothing", !t.keeps(HDMI1_SDR));
        int puts = store.puts;
        C.eq("outside again: same value", SAME, outside(v, HDMI2_SDR, 4));
        C.eq("outside again: the store not written again", puts, store.puts);
        C.eq("outside: a motion level is not the original", SAME, outside(v, HDMI2_SDR, 2));
        C.ok("outside: medium is no original to keep", !t.keeps(HDMI2_SDR));
        C.eq("outside: off recorded", SAME, outside(v, HDMI1_SDR, 0));
        C.ok("outside: off is no original", !t.keeps(HDMI1_SDR));
        store.refuse = true;
        C.eq("outside: a store that refuses", FAILED, outside(v, HDMI1_SDR, 4));
        store.refuse = false;

        // ---- game mode on: the user's original goes into the game picture, stored before the write
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        v.calls.clear();
        C.eq("game: the game picture reads off, the original written", WRITTEN, game(v, HDMI2_SDR));
        C.eq("game: the game picture reads the original", 4, v.value());
        C.eq("game: one write of the original", "[read, ultra120, write 4, read]", v.calls.toString());
        C.ok("game: owed back to the game picture", t.owes(HDMI2_SDR) && t.busy());
        C.eq("game: what the game picture had is kept", 0, store.get(GameOriginalFrame.LEFT + HDMI2_SDR, -9));
        v.calls.clear();
        C.eq("game again: already on, nothing written", SAME, game(v, HDMI2_SDR));
        C.ok("game again: no write", !v.wrote());
        // the vendor's game picture re-send loads its own motion level (the Sports game picture: 2)
        v.keys.put("game " + HDMI2_SDR, 2);
        C.eq("game: the vendor's re-send moved it, the original back", WRITTEN, game(v, HDMI2_SDR));
        C.eq("game: what the game picture had now is kept", 2, store.get(GameOriginalFrame.LEFT + HDMI2_SDR, -9));
        // game mode ends: the vendor loads the user's picture with its own value; nothing to write, still owed
        v.calls.clear();
        C.eq("game over: the user's picture is the user's", SAME, outside(v, HDMI2_SDR, 4));
        C.ok("game over: no write", !v.wrote());
        C.ok("game over: the game picture still owes its own value", t.owes(HDMI2_SDR));
        C.eq("game over: the user's picture untouched", 4, (int) v.keys.get("user"));
        C.ok("option off", t.option(false));
        C.eq("option off, game: given back once", WRITTEN, game(v, HDMI2_SDR));
        C.ok("one game picture owed once: nothing left after one give back", !t.busy());

        // ---- a picture whose user value is not the original: game mode stays stock
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 3);
        v.calls.clear();
        C.eq("game: the user had high, nothing kept", SKIPPED, game(v, HDMI2_SDR));
        C.ok("game: the other motion levels stay off (no write)", !v.wrote());
        C.eq("game: never seen outside game: nothing kept", SKIPPED, game(v, HDMI1_SDR));
        C.ok("game: unseen input, no write", !v.wrote() && !t.owes(HDMI1_SDR));

        // ---- the stock refusal of the original (Ultra 120 Hz on): nothing written, nothing owed
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        v.ultra120 = true;
        v.calls.clear();
        C.eq("game: Ultra 120 Hz on, stock refuses it", SKIPPED, game(v, HDMI2_SDR));
        C.ok("game: refused, no write, nothing owed", !v.wrote() && !t.owes(HDMI2_SDR));

        // ---- the vendor does not take it
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        v.refuseOn = true;
        C.eq("game: the vendor refuses the original", FAILED, game(v, HDMI2_SDR));
        C.ok("game: refused, nothing owed", !t.owes(HDMI2_SDR));
        C.eq("game: the game picture as it was", 0, v.value());
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        v.screen = "game " + HDMI2_SDR;
        v.keys.put(v.screen, 2);
        v.wrongOn = true;                                            // the write lands on off, not on the original
        v.calls.clear();
        C.eq("game: the vendor took the write as off", FAILED, t.look(true, HDMI2_SDR, v.frame()));
        C.eq("game: the game picture's own level put back", 2, v.value());
        C.ok("game: nothing owed after the failed write", !t.owes(HDMI2_SDR));
        C.eq("game: the level put back with the row's setter", "[read, ultra120, write 4, read, write 2]",
                v.calls.toString());
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        store.refuseKey = GameOriginalFrame.OWED;
        v.calls.clear();
        C.eq("game: the store does not take the debt: not written", FAILED, game(v, HDMI2_SDR));
        C.ok("game: no write without the debt stored", !v.wrote());
        store.refuseKey = null;

        // ---- the option goes off: the game picture gets its own value back at the next game look (stock again)
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        game(v, HDMI2_SDR);
        C.ok("option off", t.option(false) && !t.on());
        C.ok("option off: still busy while owed", t.busy());
        C.ok("option off: nothing kept", !t.keeps(HDMI2_SDR));
        v.calls.clear();
        C.eq("option off, game: the game picture's own value back", WRITTEN, game(v, HDMI2_SDR));
        C.eq("option off, game: the game picture reads off again", 0, v.value());
        C.eq("option off, game: one write of its own value", "[read, write 0, read]", v.calls.toString());
        C.ok("option off, game: nothing owed any more", !t.owes(HDMI2_SDR) && !t.busy());
        v.calls.clear();
        C.eq("option off, game again: stock, nothing read", SKIPPED, game(v, HDMI2_SDR));
        C.ok("option off, game again: no vendor call", v.calls.isEmpty());
        // a level the game picture had (Sports 2) comes back as it was
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        v.keys.put("game " + HDMI2_SDR, 2);
        game(v, HDMI2_SDR);
        t.option(false);
        C.eq("option off: the game picture's level back", WRITTEN, game(v, HDMI2_SDR));
        C.eq("option off: it reads 2 again", 2, v.value());

        // ---- the user's own value no longer the original (option on): the game picture's back too
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        game(v, HDMI2_SDR);
        outside(v, HDMI2_SDR, 1);                                     // the user picked low in his picture
        C.ok("the user moved off the original: nothing kept", !t.keeps(HDMI2_SDR));
        C.eq("game: the game picture's own value back", WRITTEN, game(v, HDMI2_SDR));
        C.eq("game: off again", 0, v.value());

        // ---- what is owed is left alone once it no longer reads the original (the vendor's or the user's change)
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        game(v, HDMI2_SDR);
        t.option(false);
        v.keys.put("game " + HDMI2_SDR, 3);
        v.calls.clear();
        C.eq("owed, but the game picture moved: theirs stands", SAME, game(v, HDMI2_SDR));
        C.ok("moved: no write", !v.wrote());
        C.ok("moved: nothing owed", !t.owes(HDMI2_SDR) && !t.busy());

        // ---- a give back the vendor refuses: still owed, the next look tries again
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        game(v, HDMI2_SDR);
        t.option(false);
        v.refuseOff = true;
        C.eq("give back refused", FAILED, game(v, HDMI2_SDR));
        C.ok("refused: still owed", t.owes(HDMI2_SDR));
        v.refuseOff = false;
        C.eq("give back on the next look", WRITTEN, game(v, HDMI2_SDR));
        C.ok("then nothing owed", !t.owes(HDMI2_SDR));

        // ---- per picture key: an owed game picture of one input is not given back on another
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        outside(v, HDMI1_SDR, 4);
        game(v, HDMI2_SDR);
        game(v, HDMI1_SDR);
        t.option(false);
        C.eq("two game pictures owed", WRITTEN, game(v, HDMI1_SDR));
        C.ok("the other input still owed", t.owes(HDMI2_SDR) && !t.owes(HDMI1_SDR) && t.busy());
        C.eq("the other input on its own game look", WRITTEN, game(v, HDMI2_SDR));
        C.ok("all given back", !t.busy());

        // ---- the store outlives the engine (restart, reboot)
        fresh(true);
        v = motion();
        outside(v, HDMI2_SDR, 4);
        game(v, HDMI2_SDR);
        GameOriginalFrame again = new GameOriginalFrame(store);
        C.ok("restart: option, the user's value and the debt kept", again.on() && again.keeps(HDMI2_SDR)
                && again.owes(HDMI2_SDR) && again.busy());

        // ---- the switch shape (on 1, off 0)
        fresh(true);
        Vendor sw = new Vendor(1, 0);
        outside(sw, HDMI2_SDR, 1);
        C.eq("switch: kept in game", WRITTEN, game(sw, HDMI2_SDR));
        C.eq("switch: on in game", 1, sw.value());
        t.option(false);
        C.eq("switch: given back", WRITTEN, game(sw, HDMI2_SDR));
        C.eq("switch: off in game", 0, sw.value());

        // ---- unread or broken: nothing written, the caller never breaks
        fresh(true);
        v = motion();
        C.eq("game state unread", SKIPPED, t.look(null, HDMI2_SDR, v.frame()));
        C.eq("no picture key", SKIPPED, t.look(true, null, v.frame()));
        C.eq("no picture key outside game", SKIPPED, t.look(false, null, v.frame()));
        C.eq("no row", SKIPPED, t.look(true, HDMI2_SDR, null));
        C.ok("unread: no vendor call", v.calls.isEmpty());
        v.broken = true;
        C.eq("a vendor that throws outside game", FAILED, outside(v, HDMI2_SDR, 4));
        v.broken = false;
        outside(v, HDMI2_SDR, 4);
        v.broken = true;
        C.eq("a vendor that throws in game", FAILED, game(v, HDMI2_SDR));
        C.ok("thrown: nothing owed", !t.owes(HDMI2_SDR));

        C.done();
    }
}
