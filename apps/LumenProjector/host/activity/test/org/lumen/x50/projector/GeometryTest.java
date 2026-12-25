// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.ArgSpec;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.lens.LensSnapshot;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host checks of rs30-parity-projection: the stock window session of the corner and rotation pages (GeometrySession),
 * the stock game check, the picture rotation dial (ScreenRotation), the lens memory list (LensMemory) and the two new
 * ArgSpec words (a float range, a string), with recording fakes held to the allow list ranges; an earlier change's lens memory
 * restore without autofocus and fine lens shift steps (LensRecall). Argument: the app folder as run.sh lays it.
 */
public final class GeometryTest {
    private static final Check CHECK = new Check("GeometryTest");

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    static void eq(String what, Object want, Object got) {
        CHECK.eq(what, want, got);
    }

    /** A vendor with the geometry calls; every argument held to GmpfCall's range. */
    static final class FakeGeo implements GeometryHal {
        final List<String> log = HalTrace.list();
        boolean moveAk = true, takes = true;
        int option = 1, picture = 1;
        int[] prop = {1, 0, 0};
        float[] info = {-5f, 5f, 0f, 0f};
        /** a call name that throws once reached */
        String fails;
        int outOfRange;

        private void at(String s) throws Exception {
            log.add(s);
            if (fails != null && s.startsWith(fails)) throw new IllegalStateException("vendor died at " + s);
        }

        @Override public boolean pushPullScreenState(int state) throws Exception {
            if (state != 0 && state != 1) outOfRange++;
            at("147(" + state + ")");
            return true;
        }

        @Override public boolean kstPrepare(boolean enter, int type) throws Exception {
            if (type < 0 || type > 2) outOfRange++;
            at("185(" + enter + "," + type + ")");
            return true;
        }

        @Override public boolean moveAk() throws Exception {
            at("7");
            return moveAk;
        }

        @Override public boolean moveAkTriggerSet(boolean on) throws Exception {
            at("15(2," + on + ")");
            return true;
        }

        @Override public float[] rotationInfo() throws Exception {
            at("142");
            return info == null ? null : info.clone();
        }

        @Override public boolean rotate(int direction, float angle) throws Exception {
            int[] w = {direction, Float.floatToIntBits(angle)};
            if (!ArgSpec.matches("5..6,f:0.5..90", w) || angle / ROTATE_STEP != Math.round(angle / ROTATE_STEP)) outOfRange++;
            at("134(" + direction + "," + angle + ")");
            return takes;
        }

        @Override public int gameOption() throws Exception {
            at("77");
            return option;
        }

        @Override public int[] gameProp() throws Exception {
            at("148");
            return prop;
        }

        @Override public int pictureMode() throws Exception {
            at("34");
            return picture;
        }
    }

    /**
     * The geometry vendor of the GeometryOwed checks: a plain log, not the HAL trace (those calls are the recovery after
     * a dead process, not a stock sequence of test/golden/x50_hal.txt).
     */
    static final class PlainGeo implements GeometryHal {
        final List<String> log = new ArrayList<>();
        boolean moveAk = true;
        String fails;

        private boolean at(String s) {
            log.add(s);
            if (fails != null && s.startsWith(fails)) throw new IllegalStateException("vendor died at " + s);
            return true;
        }

        @Override public boolean pushPullScreenState(int state) { return at("147(" + state + ")"); }

        @Override public boolean kstPrepare(boolean enter, int type) { return at("185(" + enter + "," + type + ")"); }

        @Override public boolean moveAk() {
            at("7");
            return moveAk;
        }

        @Override public boolean moveAkTriggerSet(boolean on) { return at("15(2," + on + ")"); }

        @Override public float[] rotationInfo() { at("142"); return null; }

        @Override public boolean rotate(int direction, float angle) { return at("134"); }

        @Override public int gameOption() { at("77"); return 1; }

        @Override public int[] gameProp() { at("148"); return new int[] {1, 0, 0}; }

        @Override public int pictureMode() { at("34"); return 1; }
    }

    /**
     * The texts the stock vendor answers. v1.3.38 (libxgimi e1339920, X50 and TITAN: NimbleOpt_Process builds the list
     * with cJSON from std::to_string, so count and every id are JSON strings; the status streams isAtPosition as one raw
     * byte 0 or 1); the two empty answers were read live from an X50 on v1.3.38 (ProjectorFocusManager 111 and 121).
     * v1.2.64 (libxgimi e8ab917b) streams the list by hand with numbers.
     */
    static final String LIST_1338_EMPTY = "{\"count\":\"0\",\"memories\":[]}";
    static final String STATUS_1338_NONE = "{\"curID\":-1,\"isAtPosition\":\u0000}";
    static final String LIST_1338 = "{\"count\":\"2\",\"memories\":[{\"id\":\"1\",\"name\":\"Sofa\"},{\"id\":\"3\",\"name\":\"Bed\"}]}";
    static final String STATUS_1338_AT_3 = "{\"curID\":3,\"isAtPosition\":\u0001}";
    static final String LIST_1264 = "{\"count\":2,\"memories\":[{\"id\":1,\"name\":\"Sofa\"},{\"id\":3,\"name\":\"Bed\"}]}";

    /** A vendor with the lens memory calls: a stored list it keeps, ids and texts held to the ranges. */
    static final class FakeLens implements LensMemoryHal {
        final List<String> log = HalTrace.list();
        String list = LIST_1338;
        String status = STATUS_1338_AT_3;
        boolean takes = true;
        int outOfRange;
        /** Runs inside 107, while the lens moves (a second move, a page press, a vendor that dies). */
        Runnable during;

        private void id(int id) {
            if (id < ID_MIN || id > ID_MAX) outOfRange++;
        }

        private void text(String json) {
            if (json == null || json.length() > JSON_MAX) outOfRange++;
        }

        @Override public String lensList() { log.add("111"); return list; }
        @Override public String lensStatus() { log.add("121"); return status; }
        @Override public boolean lensCreate(int id, String json) { id(id); text(json); log.add("109(" + id + "," + json + ")"); return takes; }
        @Override public boolean lensUpdate(int id, String json) { id(id); text(json); log.add("108(" + id + "," + json + ")"); return takes; }
        @Override public boolean lensDelete(int id) { id(id); log.add("110(" + id + ")"); return takes; }
        @Override public boolean lensApply(int id) {
            id(id);
            log.add("107(" + id + ")");
            if (during != null) during.run();
            return takes;
        }
    }

    public static void main(String[] a) throws Exception {
        session();
        owed();
        game();
        rotation();
        lensMemory();
        argSpec();
        LensRecall.run(new File(a[0]));
        CHECK.done();
    }

    // ------------------------------------------------------------------ closes a dead process owed (GeometryOwed)

    static void owed() throws Exception {
        GeometryOwed.install(new OwedCalls(new OwedCalls.Memory()));
        PlainGeo g = new PlainGeo();
        ok("owed: nothing owed on a fresh store", !GeometryOwed.any());
        eq("owed: a settle with nothing owed sends nothing", 0, GeometryOwed.settle(g, GeometryOwed.owes()));
        ok("owed: ... and no call", g.log.isEmpty());
        // a full window round leaves nothing owed
        GeometrySession k = new GeometrySession(g, GeometrySession.Kind.KEYSTONE);
        k.open();
        ok("owed: an open window owes 147(0)", GeometryOwed.owed(GeometryOwed.SCREEN));
        ok("owed: ... and 15(2, true) for the paused move AK", GeometryOwed.owed(GeometryOwed.MOVE_AK));
        ok("owed: no 185 before a key", !GeometryOwed.owed(GeometryOwed.prepare(0)));
        k.key();
        ok("owed: the first key owes 185(false, 0)", GeometryOwed.owed(GeometryOwed.prepare(0)));
        k.close();
        ok("owed: a closed window owes nothing", !GeometryOwed.any());
        // the process dies with the corner page open after a key: the next start sends the stock hide order
        k = new GeometrySession(g, GeometrySession.Kind.KEYSTONE);
        k.open();
        k.key();
        g.log.clear();
        PlainGeo next = new PlainGeo();                              // the vendor as the next process finds it
        eq("owed: settle after a dead corner page: no failure", 0, GeometryOwed.settle(next, GeometryOwed.owes()));
        eq("owed: 185(false, 0), 15(2, true), 147(0) in the KeyStoneWind hide order",
                Arrays.asList("185(false,0)", "15(2,true)", "147(0)"), next.log);
        ok("owed: all paid after the settle", !GeometryOwed.any());
        next.log.clear();
        GeometryOwed.settle(next, GeometryOwed.owes());
        ok("owed: a second settle sends nothing", next.log.isEmpty());
        // a vendor that is not up yet: the failed close keeps its marker, the others are paid
        GeometryOwed.owe(GeometryOwed.prepare(2));
        GeometryOwed.owe(GeometryOwed.SCREEN);
        next.fails = "185(false,2)";
        eq("owed: one failed call counted", 1, GeometryOwed.settle(next, GeometryOwed.owes()));
        ok("owed: the failed 185(false, 2) stays owed", GeometryOwed.owed(GeometryOwed.prepare(2)));
        ok("owed: the 147(0) that went out is paid", !GeometryOwed.owed(GeometryOwed.SCREEN));
        next.fails = null;
        next.log.clear();
        GeometryOwed.settle(next, GeometryOwed.owes());
        eq("owed: the retry sends only what is still owed", Arrays.asList("185(false,2)"), next.log);
        // a page that opened after the settle was queued is left alone (its own close settles the vendor)
        int queued = GeometryOwed.owes();
        GeometrySession r = new GeometrySession(g, GeometrySession.Kind.ROTATION);
        r.open();
        next.log.clear();
        eq("owed: settle skipped while a newer page is open", 0, GeometryOwed.settle(next, queued));
        ok("owed: ... sends nothing", next.log.isEmpty());
        ok("owed: ... and the open page still owes its 147(0)", GeometryOwed.owed(GeometryOwed.SCREEN));
        r.close();
        ok("owed: the page's own close pays", !GeometryOwed.any());
        // a close that throws keeps exactly its own marker
        k = new GeometrySession(g, GeometrySession.Kind.KEYSTONE);
        k.open();
        k.key();
        g.fails = "15(2,true)";
        boolean threw = false;
        try {
            k.close();
        } catch (IllegalStateException e) {
            threw = true;
        }
        g.fails = null;
        ok("owed: the failed close is thrown", threw);
        ok("owed: 185(false, 0) went out: paid", !GeometryOwed.owed(GeometryOwed.prepare(0)));
        ok("owed: the failed 15(2, true) stays owed", GeometryOwed.owed(GeometryOwed.MOVE_AK));
        ok("owed: 147(0) went out: paid", !GeometryOwed.owed(GeometryOwed.SCREEN));
        GeometryOwed.settle(g, GeometryOwed.owes());
        ok("owed: settled", !GeometryOwed.any());
    }

    // ------------------------------------------------------------------ the window session (KeyStoneWind / RotateWind)

    static void session() throws Exception {
        FakeGeo g = new FakeGeo();
        GeometrySession k = new GeometrySession(g, GeometrySession.Kind.KEYSTONE);
        k.close();
        ok("session: a close before the open sends nothing", g.log.isEmpty());
        k.open();
        eq("keystone open: 147(1), 7 read, move AK paused", Arrays.asList("147(1)", "7", "15(2,false)"), g.log);
        k.open();
        eq("keystone open twice: nothing more", 3, g.log.size());
        g.log.clear();
        k.key();
        k.key();
        eq("the first key that is not BACK: 185(true, 0) once", Arrays.asList("185(true,0)"), g.log);
        g.log.clear();
        k.close();
        eq("keystone close (hideKstWind): 185 first, move AK back, 147(0)", Arrays.asList("185(false,0)", "15(2,true)", "147(0)"), g.log);
        g.log.clear();
        k.close();
        ok("keystone close twice: nothing more", g.log.isEmpty());
        // no key and the move AK off: only 147 both ways, no 15, no 185
        g.moveAk = false;
        k.open();
        k.close();
        eq("keystone without a key, move AK off: 147(1), 7, 147(0)", Arrays.asList("147(1)", "7", "147(0)"), g.log);
        ok("a session after a close starts again", k.isOpen() == false);
        // RotateWind.hide: 147(0) first, then the move AK, 185 last
        g.log.clear();
        g.moveAk = true;
        GeometrySession r = new GeometrySession(g, GeometrySession.Kind.ROTATION);
        r.open();
        r.key();
        r.close();
        eq("rotation: open, first key, hide in the RotateWind order", Arrays.asList("147(1)", "7", "15(2,false)", "185(true,0)",
                "147(0)", "15(2,true)", "185(false,0)"), g.log);
        // a dying vendor in the middle of the close: the other two still go out, the first failure is thrown after
        g.log.clear();
        r.open();
        r.key();
        g.fails = "147(0)";
        g.log.clear();
        boolean threw = false;
        try {
            r.close();
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("close: a failed 147(0) is thrown after the rest", threw);
        eq("close: 15 and 185 still sent after a failed 147(0)", Arrays.asList("147(0)", "15(2,true)", "185(false,0)"), g.log);
        ok("close after a failure: closed", !r.isOpen());
        g.fails = null;
        ok("session: every argument in range", g.outOfRange == 0);
    }

    // ------------------------------------------------------------------ DisplayHelper.isGameKeystoneMutex

    static void game() throws Exception {
        FakeGeo g = new FakeGeo();
        g.option = 1;
        ok("game: basic speed is never refused", !GeometrySession.gameFast(g));
        eq("game: below top speed only 77 is read", Arrays.asList("77"), g.log);
        for (int opt : new int[]{2, 3}) {
            g.option = opt;
            g.log.clear();
            g.picture = GeometryHal.PICTURE_GAME;
            ok("game: top speed " + opt + " with the game picture is refused", GeometrySession.gameFast(g));
            eq("game: the game picture decides, 148 not read", Arrays.asList("77", "34"), g.log);
            g.picture = 1;
            g.prop = new int[]{0, 1, opt};
            ok("game: top speed " + opt + " with the game mode on (148 state 0) is refused", GeometrySession.gameFast(g));
            g.prop = new int[]{1, 1, opt};
            ok("game: top speed " + opt + " with the game mode off is allowed", !GeometrySession.gameFast(g));
            g.prop = null;
            ok("game: top speed with no 148 answer is allowed", !GeometrySession.gameFast(g));
        }
        g.option = 0;
        g.picture = GeometryHal.PICTURE_GAME;
        ok("game: option 0 with the game picture is allowed", !GeometrySession.gameFast(g));
        g.option = 4;
        ok("game: option 4 is not top speed", !GeometrySession.gameFast(g));
        ok("Mt9681Features: the five refused entries", Mt9681Features.GAME_FAST_REFUSED.size() == 5
                && Mt9681Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.KEYSTONE_AK_NOW)
                && Mt9681Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.KEYSTONE_MANUAL)
                && Mt9681Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.ZOOM)
                && Mt9681Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.ZOOM_MOVE)
                && Mt9681Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.KEYSTONE_ROTATION));
        // the stock toast per entry (common.json gameModeFast: autoKeystone, manualKeystone, pictureZoom and
        // zoomDisplacement, screenRotation), none for an entry that is not refused
        ok("toast: auto keystone", "game_fast_ak".equals(Mt9681Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_AK_NOW)));
        ok("toast: manual keystone", "game_fast_keystone".equals(Mt9681Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_MANUAL)));
        ok("toast: zoom", "game_fast_zoom".equals(Mt9681Features.gameFastText(org.lumen.menu.FeatureId.ZOOM)));
        ok("toast: shift", "game_fast_zoom".equals(Mt9681Features.gameFastText(org.lumen.menu.FeatureId.ZOOM_MOVE)));
        ok("toast: rotation", "game_fast_rotation".equals(Mt9681Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_ROTATION)));
        ok("toast: none for the keystone reset", Mt9681Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_RESTORE) == null);
    }

    // ------------------------------------------------------------------ RotateWind

    static void rotation() throws Exception {
        FakeGeo g = new FakeGeo();
        ScreenRotation r = new ScreenRotation(g);
        ok("rotation: the vendor's angles load", r.load());
        ok("rotation: the dial starts at the vendor's angle", r.angle() == 0f && r.min() == -5f && r.max() == 5f);
        g.log.clear();
        for (int i = 0; i < 3; i++) eq("rotation: RIGHT turns", ScreenRotation.Step.DONE, r.right());
        eq("rotation: RIGHT = 134(5, 0.5)", Arrays.asList("134(5,0.5)", "134(5,0.5)", "134(5,0.5)"), g.log);
        ok("rotation: three steps clockwise", r.angle() == 1.5f && r.session() == 1.5f);
        g.log.clear();
        ok("rotation: the reset", r.reset());
        eq("rotation: the reset sends the session back in one call, then reads", Arrays.asList("134(6,1.5)", "142"), g.log);
        ok("rotation: after the reset the session is 0", r.session() == 0f);
        g.log.clear();
        r.left();
        r.left();
        eq("rotation: LEFT = 134(6, 0.5)", Arrays.asList("134(6,0.5)", "134(6,0.5)"), g.log);
        g.log.clear();
        r.reset();
        eq("rotation: a counter-clockwise session goes back clockwise", Arrays.asList("134(5,1.0)", "142"), g.log);
        g.log.clear();
        r.reset();
        eq("rotation: a reset with nothing turned only reads", Arrays.asList("142"), g.log);
        // the ends of the dial
        g.info = new float[]{-1f, 1f, -1f, 0f};
        r.load();
        g.log.clear();
        eq("rotation: LEFT at the smallest angle is the limit", ScreenRotation.Step.LIMIT, r.left());
        ok("rotation: nothing sent at the limit", g.log.isEmpty());
        for (int i = 0; i < 4; i++) r.right();
        g.log.clear();
        eq("rotation: RIGHT at the largest angle is the limit", ScreenRotation.Step.LIMIT, r.right());
        ok("rotation: nothing sent at the other limit", g.log.isEmpty());
        ok("rotation: the dial at its end", r.angle() == 1f);
        // a refusing vendor: the dial stays where it was
        g.takes = false;
        eq("rotation: a refused step", ScreenRotation.Step.REFUSED, r.left());
        ok("rotation: a refused step moves nothing", r.angle() == 1f && r.session() == 2f);
        ok("rotation: a refused reset says so", !r.reset());
        ok("rotation: a refused reset keeps the session", r.session() == 2f);
        g.takes = true;
        // the stock rounding: (cur - min) / step + 0.5, truncated
        g.info = new float[]{-5f, 5f, 0.3f, 0f};
        r.load();
        ok("rotation: the stock rounding of an odd angle", r.angle() == 0.5f);
        // what the page cannot use
        g.info = null;
        ok("rotation: no answer = not usable", !r.load());
        g.info = new float[]{-5f, 5f, 6f, 0f};
        ok("rotation: an angle outside the range = not usable", !r.load());
        g.info = new float[]{-50f, 50f, 0f, 0f};
        ok("rotation: a range wider than one call can send back = not usable", !r.load());
        g.info = new float[]{-45f, 45f, 45f, 0f};
        ok("rotation: the widest range that one call can send back", r.load());
        for (int i = 0; i < 180; i++) r.left();
        ok("rotation: the whole dial", r.angle() == -45f && r.session() == -90f);
        g.log.clear();
        r.reset();
        eq("rotation: the whole dial back in one call", Arrays.asList("134(5,90.0)", "142"), g.log);
        ok("rotation: every argument in range", g.outOfRange == 0);
    }

    // ------------------------------------------------------------------ lens_memory

    static void lensMemory() throws Exception {
        FakeLens h = new FakeLens();
        LensMemory m = new LensMemory(h);
        List<LensMemory.Entry> l = m.list();
        eq("lens: the v1.3.38 list (ids as strings)", "[1:Sofa, 3:Bed]", l.toString());
        eq("lens: the next id is the largest + 1", 4, LensMemory.newId(l));
        eq("lens: the first id", 1, LensMemory.newId(new ArrayList<>()));
        eq("lens: the v1.2.64 list (ids as numbers)", "[1:Sofa, 3:Bed]", LensMemory.parseList(LIST_1264).toString());
        ok("lens: the live empty v1.3.38 list", LensMemory.parseList(LIST_1338_EMPTY).isEmpty());
        eq("lens: a string id that is no number left out", "[2:b]", LensMemory.parseList(
                "{\"memories\":[{\"id\":\"x\",\"name\":\"a\"},{\"id\":\"2\",\"name\":\"b\"},{\"id\":\"\",\"name\":\"c\"}]}").toString());
        eq("lens: the position the lens is at (v1.3.38 raw byte 1)", 3, m.current());
        h.status = STATUS_1338_NONE;
        eq("lens: the live v1.3.38 status off any position", -1, m.current());
        h.status = "{\"curID\":3,\"isAtPosition\":\u0000}";
        eq("lens: v1.3.38 raw byte 0", -1, m.current());
        h.status = "{\"curID\":3,\"isAtPosition\":true}";
        eq("lens: a JSON true", 3, m.current());
        h.status = "{\"curID\":3,\"isAtPosition\":false}";
        eq("lens: not at a stored position", -1, m.current());
        h.status = "garbage";
        eq("lens: an unreadable status", -1, m.current());
        h.status = null;
        eq("lens: no status", -1, m.current());
        h.log.clear();
        eq("lens: an empty name", LensMemory.Save.EMPTY_NAME, m.create("   "));
        ok("lens: an empty name sends nothing", h.log.isEmpty());
        eq("lens: a taken name", LensMemory.Save.TAKEN_NAME, m.create(" Sofa "));
        eq("lens: a taken name only reads", Arrays.asList("111"), h.log);
        h.log.clear();
        eq("lens: save", LensMemory.Save.DONE, m.create("Wall"));
        eq("lens: save = 109 with the next id and the stock JSON", Arrays.asList("111", "109(4,{\"id\":4,\"name\":\"Wall\"})"), h.log);
        h.log.clear();
        LensMemory.Entry sofa = l.get(0);
        eq("lens: rename to a taken name", LensMemory.Save.TAKEN_NAME, m.rename(sofa, "Bed"));
        eq("lens: rename to its own name", LensMemory.Save.DONE, m.rename(sofa, "Sofa"));
        h.log.clear();
        eq("lens: rename", LensMemory.Save.DONE, m.rename(sofa, "Couch \"left\" \\1"));
        eq("lens: rename = 108 rename_only, no quote or backslash stored", Arrays.asList("111",
                "108(1,{\"id\":1,\"name\":\"Couch left 1\",\"option\":\"rename_only\"})"), h.log);
        eq("lens: the JSON escapes quotes and backslashes", "{\"id\":1,\"name\":\"a\\\"b\\\\c\"}",
                LensMemory.json(1, "a\"b\\c", null));
        h.log.clear();
        ok("lens: save again", m.update(sofa));
        ok("lens: delete", m.delete(l.get(1)));
        eq("lens: go there", LensMemory.Recall.DONE, m.recall(sofa.id));
        eq("lens: 108 update_all, 110, 107", Arrays.asList("108(1,{\"id\":1,\"name\":\"Sofa\",\"option\":\"update_all\"})",
                "110(3)", "107(1)"), h.log);
        h.takes = false;
        eq("lens: a refused save", LensMemory.Save.REFUSED, m.create("Desk"));
        eq("lens: a refused go", LensMemory.Recall.REFUSED, m.recall(sofa.id));
        h.takes = true;
        // a full id range
        h.list = "{\"count\":1,\"memories\":[{\"id\":999,\"name\":\"Last\"}]}";
        h.log.clear();
        eq("lens: no id left", LensMemory.Save.FULL, m.create("New"));
        eq("lens: no id left sends no save", Arrays.asList("111"), h.log);
        // the vendor keeps six positions (NimbleOpt_Process: "Cannot create new memory, max count 6 reached")
        StringBuilder six = new StringBuilder("{\"count\":\"6\",\"memories\":[");
        for (int i = 1; i <= LensMemoryHal.SLOTS; i++) six.append(i > 1 ? "," : "").append("{\"id\":\"").append(i).append("\",\"name\":\"P").append(i).append("\"}");
        h.list = six.append("]}").toString();
        ok("lens: six stored positions are all", LensMemory.full(m.list()));
        h.log.clear();
        eq("lens: a seventh save", LensMemory.Save.FULL, m.create("Seventh"));
        eq("lens: a full list sends no save", Arrays.asList("111"), h.log);
        h.list = six.toString().replace(",{\"id\":\"6\",\"name\":\"P6\"}", "");
        ok("lens: five stored positions are not all", !LensMemory.full(m.list()));
        h.log.clear();
        eq("lens: five stored positions take one more", LensMemory.Save.DONE, m.create("Sixth"));
        eq("lens: the sixth gets id 6", Arrays.asList("111", "109(6,{\"id\":6,\"name\":\"Sixth\"})"), h.log);
        // what the v1.3.38 bug left on a unit: every save went to id 1 until the vendor was full; all six show, each
        // delete takes one (the vendor deletes the first slot with the id)
        h.list = "{\"count\":\"6\",\"memories\":[" + String.join(",", java.util.Collections.nCopies(6,
                "{\"id\":\"1\",\"name\":\"Position 1\"}")) + "]}";
        List<LensMemory.Entry> dup = m.list();
        eq("lens: six saves under one id all show", 6, dup.size());
        h.log.clear();
        ok("lens: one of them deleted", m.delete(dup.get(5)));
        eq("lens: the delete sends their id", Arrays.asList("110(1)"), h.log);
        // what the list parser leaves out
        eq("lens: ids out of range and broken rows left out", "[2:]", LensMemory.parseList(
                "{\"memories\":[{\"id\":0,\"name\":\"z\"},{\"id\":1000,\"name\":\"y\"},{\"name\":\"x\"},5,{\"id\":2}]}").toString());
        ok("lens: an empty or broken list reads empty", LensMemory.parseList("").isEmpty() && LensMemory.parseList("[1]").isEmpty()
                && LensMemory.parseList("{\"count\":0}").isEmpty() && LensMemory.parseList("{").isEmpty());
        eq("lens: names are trimmed, cut and cleaned", "abcdefghijklmnopqrstuvwxyz012345",
                LensMemory.clean("  abcdefghijklmnopqrstuvwxyz0123456789 "));
        eq("lens: control characters dropped", "ab", LensMemory.clean("a\nb\u0007"));
        eq("lens: quotes and backslashes dropped (v1.2.64 writes the name into its list unescaped)", "ab",
                LensMemory.clean("a\"\\b"));
        String longest = LensMemory.json(LensMemoryHal.ID_MAX, LensMemory.clean(new String(new char[64]).replace('\0', '\u00e9')),
                LensMemory.UPDATE_ALL);
        ok("lens: the longest JSON fits the range", longest.length() <= LensMemoryHal.JSON_MAX);
        ok("lens: every argument in range", h.outOfRange == 0);
        recall();
    }

    /**
     * the move to a stored position by id (the network API without the page) is the 107 of OK on its
     * row and nothing else, and one move runs at a time, the page's and the API's, whatever object sends them.
     */
    static void recall() throws Exception {
        FakeLens h = new FakeLens(), pv = new FakeLens();
        LensMemory api = new LensMemory(h), page = new LensMemory(pv);
        ok("recall: no move before", !LensMemory.moving());
        eq("recall: done", LensMemory.Recall.DONE, api.recall(3));
        eq("recall: the one 107, no read before or after", Arrays.asList("107(3)"), h.log);
        ok("recall: no move after", !LensMemory.moving());
        h.takes = false;
        eq("recall: the vendor says no", LensMemory.Recall.REFUSED, api.recall(1));
        ok("recall: ... and the next move may start", !LensMemory.moving());
        h.takes = true;
        h.log.clear();
        List<Object> inside = new ArrayList<>();
        h.during = () -> {
            inside.add(LensMemory.moving());
            try {
                inside.add(api.recall(1));
                inside.add(page.recall(1));
            } catch (Exception e) {
                inside.add(e);
            }
        };
        eq("recall: a second move while 107 is out", LensMemory.Recall.DONE, api.recall(3));
        eq("recall: ... the lens moves, the API's second move and the page's OK are BUSY", Arrays.asList(true,
                LensMemory.Recall.BUSY, LensMemory.Recall.BUSY), inside);
        ok("recall: ... and neither sent anything", h.log.equals(Arrays.asList("107(3)")) && pv.log.isEmpty());
        h.during = () -> { throw new IllegalStateException("vendor died"); };
        boolean threw = false;
        try {
            api.recall(3);
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("recall: a vendor that dies inside 107 throws", threw);
        ok("recall: ... and frees the next move", !LensMemory.moving());
        h.during = null;
        eq("recall: the next move runs", LensMemory.Recall.DONE, api.recall(1));
        ok("recall: every argument in range", h.outOfRange == 0);
    }

    // ------------------------------------------------------------------ ArgSpec: f:A..B and s:N

    static int[] words(Object... args) {
        List<Integer> w = new ArrayList<>();
        for (Object o : args) {
            if (o instanceof Integer) w.add((Integer) o);
            else if (o instanceof Float) w.add(Float.floatToIntBits((Float) o));
            else {
                String s = (String) o;
                w.add(s.length());
                char[] c = (s + "\0").toCharArray();
                int n = (c.length * 2 + 3) / 4;
                for (int k = 0; k < n; k++) {
                    int lo = 2 * k < c.length ? c[2 * k] : 0, hi = 2 * k + 1 < c.length ? c[2 * k + 1] : 0;
                    w.add(lo | hi << 16);
                }
            }
        }
        int[] out = new int[w.size()];
        for (int i = 0; i < out.length; i++) out[i] = w.get(i);
        return out;
    }

    static void argSpec() {
        String rot = "5..6,f:0.5..90";
        ok("ArgSpec float range: well formed", ArgSpec.error(rot) == null);
        ok("ArgSpec float range: both ends", ArgSpec.matches(rot, words(5, 0.5f)) && ArgSpec.matches(rot, words(6, 90f)));
        ok("ArgSpec float range: inside", ArgSpec.matches(rot, words(6, 12.5f)));
        ok("ArgSpec float range: outside", !ArgSpec.matches(rot, words(5, 0.25f)) && !ArgSpec.matches(rot, words(5, 90.5f))
                && !ArgSpec.matches(rot, words(5, -1f)) && !ArgSpec.matches(rot, words(5, 0f)) && !ArgSpec.matches(rot, words(7, 1f))
                && !ArgSpec.matches(rot, words(5, Float.NaN)) && !ArgSpec.matches(rot, words(5)));
        // a lower bound below zero is compared by value (the lens memory restore's hall aims), not by bits
        ok("ArgSpec float range: reversed, -0.0 as the lower end or empty ends are malformed; below zero by value",
                ArgSpec.error("f:-1..2") == null && ArgSpec.matches("f:-1..2", words(-0.5f)) && !ArgSpec.matches("f:-1..2", words(-1.5f))
                && ArgSpec.error("f:2..1") != null && ArgSpec.error("f:-0.0..1") != null && ArgSpec.error("f:..1") != null
                && ArgSpec.error("f:1..") != null && ArgSpec.error("f:0..NaN") != null && ArgSpec.error("f:-1..-2") != null);
        ok("ArgSpec float literal still exact", ArgSpec.matches("1..5,f:0", words(3, 0f)) && !ArgSpec.matches("1..5,f:0", words(3, 0.5f)));
        String str = "1..999,s:512";
        ok("ArgSpec string: well formed", ArgSpec.error(str) == null);
        ok("ArgSpec string: odd and even lengths", ArgSpec.matches(str, words(4, "ab")) && ArgSpec.matches(str, words(4, "abc"))
                && ArgSpec.matches(str, words(1, "")) && ArgSpec.matches(str, words(999, "{\"id\":999,\"name\":\"Wall\"}")));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 513; i++) big.append('x');
        ok("ArgSpec string: too long", !ArgSpec.matches(str, words(4, big.toString())));
        ok("ArgSpec string: the longest", ArgSpec.matches(str, words(4, big.substring(1))));
        int[] nul = {4, -1};
        ok("ArgSpec string: a null string is refused", !ArgSpec.matches(str, nul));
        int[] extra = words(4, "ab", 7);
        ok("ArgSpec string: a word left over is refused", !ArgSpec.matches(str, extra));
        int[] cut = Arrays.copyOf(words(4, "abcdef"), 3);
        ok("ArgSpec string: a cut string is refused", !ArgSpec.matches(str, cut));
        ok("ArgSpec string: the id range still holds", !ArgSpec.matches(str, words(0, "a")) && !ArgSpec.matches(str, words(1000, "a")));
        ok("ArgSpec string: s:0 and s:x are malformed", ArgSpec.error("s:0") != null && ArgSpec.error("s:x") != null
                && ArgSpec.error("s:-1") != null);
        // x50-picture-stock: d:A..B, one Parcel.writeDouble (two words, the low half first), bounds may be negative
        String tune = "d:-0.02..0.02";
        ok("ArgSpec double range: well formed", ArgSpec.error(tune) == null);
        ok("ArgSpec double range: both ends, zero, the stock steps", ArgSpec.matches(tune, dwords(-0.02))
                && ArgSpec.matches(tune, dwords(0.02)) && ArgSpec.matches(tune, dwords(0.0)) && ArgSpec.matches(tune, dwords(-0.0))
                && ArgSpec.matches(tune, dwords(-12 / 2000.0)) && ArgSpec.matches(tune, dwords(7 / 2000.0)));
        ok("ArgSpec double range: outside, NaN, infinite, cut or extra words refused", !ArgSpec.matches(tune, dwords(0.0201))
                && !ArgSpec.matches(tune, dwords(-0.03)) && !ArgSpec.matches(tune, dwords(Double.NaN))
                && !ArgSpec.matches(tune, dwords(Double.POSITIVE_INFINITY)) && !ArgSpec.matches(tune, dwords(Double.NEGATIVE_INFINITY))
                && !ArgSpec.matches(tune, Arrays.copyOf(dwords(0.01), 1)) && !ArgSpec.matches(tune, Arrays.copyOf(dwords(0.01), 3))
                && !ArgSpec.matches(tune, new int[0]));
        int[] swapped = dwords(0.01);
        ok("ArgSpec double range: the halves in Parcel order (high half first = another double)",
                !ArgSpec.matches(tune, new int[] {swapped[1], swapped[0]}));
        ok("ArgSpec double range: reversed, open, one bound, NaN or infinite bounds are malformed", ArgSpec.error("d:0.02..-0.02") != null
                && ArgSpec.error("d:..1") != null && ArgSpec.error("d:1..") != null && ArgSpec.error("d:1") != null
                && ArgSpec.error("d:x..1") != null && ArgSpec.error("d:0..NaN") != null && ArgSpec.error("d:0..Infinity") != null);
    }

    /** The words of one Parcel.writeDouble(v): the low half of the bits first (little endian). */
    static int[] dwords(double v) {
        long b = Double.doubleToRawLongBits(v);
        return new int[] {(int) b, (int) (b >>> 32)};
    }

    // ------------------------------------------------------------------ lens memory restore, fine shift steps

    /**
     * an earlier change (AVS TITAN owners: the lens memory recall focuses even when only the shift changed; DeusJon and a tester:
     * finer lens shift). The lens memory's own restore without autofocus (LensSnapshot over ProjectorTest's fake
     * vendor, the per-position option of LensMemory, its store) and the shift page's fine presses (LensHold.nudge /
     * settle): every call in order, held to the vendor HAL's argument ranges, the stock recall (107) untouched while the
     * option is off.
     */
    static final class LensRecall {
        /** The waits' clock: a sleep moves it on at once. */
        static class Clock implements LensSnapshot.Clock {
            long t;
            int sleeps;

            @Override public long now() { return t; }

            @Override public void sleep(long ms) {
                t += ms;
                sleeps++;
            }
        }

        static void run(File app) throws Exception {
            texts();
            snapshot();
            option();
            restore();
            real();
            half();
            walks();
            fine();
            wiring(app);
        }

        // ------------------------------------------------------------------ the stored text and the 96 reply

        static void texts() {
            eq("96: both halls of the vendor's text", "[-120, 2400]",
                    Arrays.toString(LensSnapshot.halls("Hor hall -120, step 3480; ver hall 2400, step 3250")));
            ok("96: another text or a hall past the factory limits reads nothing", LensSnapshot.halls("no Tilt-Shift") == null
                    && LensSnapshot.halls(null) == null && LensSnapshot.halls("Hor hall 5001, step 1; ver hall 0, step 1") == null
                    && LensSnapshot.halls("Hor hall 0, step 1; ver hall -5001, step 1") == null);
            ok("96: the factory limits themselves read", LensSnapshot.halls("Hor hall -5000, step 0; ver hall 5000, step 9") != null);
            LensSnapshot s = new LensSnapshot(12, 3, -1, -120, 2400, 55, 6, new int[] {1, 2, 3, 4, 5, 6, 7, 8});
            eq("text: every value", "s1;12;3;-1;-120;2400;55;6;1,2,3,4,5,6,7,8", s.encode());
            eq("text: read back the same", s.encode(), LensSnapshot.decode(s.encode()).encode());
            LensSnapshot n = new LensSnapshot(4, LensSnapshot.NONE, LensSnapshot.NONE, 0, 0, LensSnapshot.NONE, 7, null);
            eq("text: values not read and no corners", "s1;4;-;-;0;0;-;7;-", n.encode());
            eq("text: ... read back the same", n.encode(), LensSnapshot.decode(n.encode()).encode());
            ok("text: another format, a broken one or a hall past the limits restores nothing", LensSnapshot.decode(null) == null
                    && LensSnapshot.decode("s2;1;2;3;4;5;6;7;-") == null && LensSnapshot.decode("s1;1;2;3") == null
                    && LensSnapshot.decode("s1;x;2;3;4;5;6;7;-") == null && LensSnapshot.decode("s1;1;2;3;4;5;6;7;1,2") == null
                    && LensSnapshot.decode("s1;1;2;3;9999;5;6;7;-") == null);
        }

        // ------------------------------------------------------------------ the read at a save

        static void snapshot() {
            ProjectorTest.Fake f = new ProjectorTest.Fake();
            f.opt = 7;
            f.dig = 2;
            f.hallH = -300;
            f.hallV = 1200;
            f.iris = 40;
            f.light = 5;
            f.grid.x[0] = 11;
            f.grid.y[0] = 12;
            f.grid.x[9] = 13;
            f.grid.y[9] = 14;
            LensSnapshot s = LensSnapshot.read(LensMemory.lens(f));
            eq("read: the stock reads in order, no write", Arrays.asList("getCurrentZoomStep2()", "GetCurrentZoomLimitStep()",
                    "getTiltShiftCurPositionInfo()", "GetIrisLevel()", "getDlpLumensLevel()", "getCorrectKeystoneFullPiont(0)"), f.log);
            eq("read: the values", "s1;7;2;0;-300;1200;40;5;11,12,0,0,0,0,13,14", s.encode());
            ProjectorTest.Fake g = new ProjectorTest.Fake();
            g.grid = new Keystone.Grid(1);
            eq("read: corners only in the four-point mode", "-", LensSnapshot.read(LensMemory.lens(g)).encode().substring(LensSnapshot.read(LensMemory.lens(g)).encode().lastIndexOf(';') + 1));
        }

        // ------------------------------------------------------------------ the option of a position

        static void option() throws Exception {
            GeometryTest.FakeLens v = new GeometryTest.FakeLens();
            ProjectorTest.Fake f = new ProjectorTest.Fake();
            LensMemory.MemoryStore store = new LensMemory.MemoryStore();
            LensMemory m = new LensMemory(v, f, store);
            ok("option: off for every position at first (stock recall)", !m.noAutofocus(1) && !m.noAutofocus(3));
            eq("option: on for a position Lumen has no copy of: refused", LensMemory.Option.NOT_KEPT, m.noAutofocus(3, true));
            ok("option: ... and stays off", !m.noAutofocus(3));
            eq("option: a save keeps Lumen's copy", LensMemory.Save.DONE, m.create("Wall"));
            ok("option: ... under the new id (4), after the vendor's 109", m.kept(4) && v.log.contains("109(4,{\"id\":4,\"name\":\"Wall\"})"));
            eq("option: now it turns on", LensMemory.Option.DONE, m.noAutofocus(4, true));
            ok("option: on", m.noAutofocus(4) && "1".equals(store.get(LensMemory.NO_AF + 4)));
            eq("option: off again", LensMemory.Option.DONE, m.noAutofocus(4, false));
            ok("option: off removes the key", !m.noAutofocus(4) && store.get(LensMemory.NO_AF + 4) == null);
            f.opt = 9;
            ok("option: save here again (108 update_all) refreshes the copy", m.update(new LensMemory.Entry(3, "Bed")) && m.kept(3)
                    && LensSnapshot.decode(store.get(LensMemory.SNAP + 3)).optical == 9);
            String before = store.get(LensMemory.SNAP + 3);
            f.opt = 2;
            ok("option: a rename keeps the copy", m.rename(new LensMemory.Entry(3, "Bed"), "Bedroom") == LensMemory.Save.DONE
                    && before.equals(store.get(LensMemory.SNAP + 3)));
            m.noAutofocus(3, true);
            ok("option: a delete removes the copy and the option", m.delete(new LensMemory.Entry(3, "Bed"))
                    && store.get(LensMemory.SNAP + 3) == null && store.get(LensMemory.NO_AF + 3) == null);
            v.takes = false;
            store.put(LensMemory.SNAP + 5, "keep");
            ok("option: a delete the vendor refuses keeps Lumen's values", !m.delete(new LensMemory.Entry(5, "x"))
                    && "keep".equals(store.get(LensMemory.SNAP + 5)));
            int before109 = v.log.size();
            String four = store.get(LensMemory.SNAP + 4);
            f.opt = 1;
            ok("option: a save the vendor refuses keeps nothing new", m.create("Desk") == LensMemory.Save.REFUSED
                    && four.equals(store.get(LensMemory.SNAP + 4)) && v.log.size() > before109);
            LensMemory stock = new LensMemory(v);
            ok("option: the stock page's list without the calls keeps nothing", !stock.kept(4)
                    && stock.noAutofocus(4, true) == LensMemory.Option.NOT_KEPT);
        }

        // ------------------------------------------------------------------ the recall

        static void restore() throws Exception {
            GeometryTest.FakeLens v = new GeometryTest.FakeLens();
            ProjectorTest.Fake f = new ProjectorTest.Fake();
            Clock clock = new Clock();
            LensMemory.MemoryStore store = new LensMemory.MemoryStore();
            LensMemory m = new LensMemory(v, f, store);
            m.clock(clock);
            // where the position was saved: zoom 6/1, shift -300 / 1200, iris 40, light 5, a top-left corner moved
            f.opt = 6;
            f.dig = 1;
            f.hallH = -300;
            f.hallV = 1200;
            f.iris = 40;
            f.light = 5;
            f.grid.x[0] = 20;
            m.update(new LensMemory.Entry(3, "Bed"));
            // the lens elsewhere now
            f.opt = 2;
            f.dig = 0;
            f.hallH = 900;
            f.hallV = -40;
            f.iris = 20;
            f.light = 8;
            f.grid.x[0] = 0;
            f.hallLag = 2;
            v.log.clear();
            f.log.clear();
            eq("recall: the option off is the stock 107", LensMemory.Recall.DONE, m.recall(3));
            ok("recall: ... and nothing of Lumen's", v.log.equals(List.of("107(3)")) && f.log.isEmpty());
            m.noAutofocus(3, true);
            v.log.clear();
            eq("recall: with the option the own restore", LensMemory.Recall.DONE, m.recall(3));
            ok("recall: ... no 107, so no vendor autofocus", v.log.isEmpty() && !f.log.contains("autoFocus(47)"));
            // the vendor moves one zoom step per call, so the zoom walks 2 -> 6 a step a call, each read back
            List<String> want = new ArrayList<>(Arrays.asList("zoomStart(0)", "getCurrentZoomStep2()", "GetCurrentZoomLimitStep()",
                    "getCurrentZoomStep2()", "setOpticalZoomStep(3)", "getCurrentZoomStep2()", "setOpticalZoomStep(4)",
                    "getCurrentZoomStep2()", "setOpticalZoomStep(5)", "getCurrentZoomStep2()", "setOpticalZoomStep(6)",
                    "getCurrentZoomStep2()", "getCurrentZoomStep2()", "setDigitalZoomStep(1)", "getCurrentZoomStep2()", "zoomFinish(0)",
                    "getTiltShiftCurPositionInfo()", "setTiltShiftMove(9,-300.0)", "setTiltShiftMove(10,1200.0)",
                    "getTiltShiftCurPositionInfo()", "getTiltShiftCurPositionInfo()", "getTiltShiftCurPositionInfo()",
                    "GetIrisLevel()", "SetIrisLevel(40)", "getDlpLumensLevel()", "setDlpLumensLevel(5)",
                    "getCorrectKeystoneFullPiont(0)", "checkTrapezoidCoordinate", "setCorrectKeystoneFullPiont(0)",
                    "getCorrectKeystoneFullPiont(0)"));
            eq("recall: the vendor's order: zoom in its session, the two hall aims, the wait, iris, light, corners", want, f.log);
            ok("recall: every value back", f.opt == 6 && f.dig == 1 && f.hallH == -300 && f.hallV == 1200 && f.iris == 40
                    && f.light == 5 && f.grid.x[0] == 20);
            eq("recall: the wait slept between the lagging reads", 2, clock.sleeps);
            f.log.clear();
            eq("recall: again where it stands: done", LensMemory.Recall.DONE, m.recall(3));
            eq("recall: ... only the reads, no move", Arrays.asList("zoomStart(0)", "getCurrentZoomStep2()", "GetCurrentZoomLimitStep()",
                    "getCurrentZoomStep2()", "getCurrentZoomStep2()", "zoomFinish(0)", "getTiltShiftCurPositionInfo()", "GetIrisLevel()", "getDlpLumensLevel()",
                    "getCorrectKeystoneFullPiont(0)"), f.log);
            f.hallLag = 1;
            // one move at a time also for the own restore: a recall during its wait for the lens is BUSY
            List<Object> inside = new ArrayList<>();
            Clock during = new Clock() {
                @Override public void sleep(long ms) {
                    super.sleep(ms);
                    inside.add(LensMemory.moving());
                    try {
                        inside.add(m.recall(3));
                    } catch (Exception e) {
                        inside.add(e);
                    }
                }
            };
            m.clock(during);
            f.hallH = 0;
            v.log.clear();
            eq("recall: the own restore with a second move during its wait", LensMemory.Recall.DONE, m.recall(3));
            eq("recall: ... the second is BUSY", Arrays.asList(true, LensMemory.Recall.BUSY), inside);
            ok("recall: ... and sent no 107", v.log.isEmpty());
            m.clock(clock);
            f.hallLag = 0;
            // an entry from another version restores nothing of its own: the stock 107
            store.put(LensMemory.SNAP + 3, "s0;broken");
            v.log.clear();
            eq("recall: a copy Lumen cannot read: the stock 107, and its autofocus is told", LensMemory.Recall.WITH_AUTOFOCUS, m.recall(3));
            ok("recall: ... the one 107", v.log.equals(List.of("107(3)")));
        }

        // ------------------------------------------------------------------ a projector as it is

        /** One projector with one stored position (id 3), its option on: the list's calls, the lens, the store, the clock. */
        static final class Unit {
            final GeometryTest.FakeLens v = new GeometryTest.FakeLens();
            final ProjectorTest.Fake f = new ProjectorTest.Fake();
            final Clock clock = new Clock();
            final LensMemory.MemoryStore store = new LensMemory.MemoryStore();
            final LensMemory m = new LensMemory(v, f, store);

            /** Saved here: the lens there, iris 40, light 5, a corner moved. The vendor's 107 brings all of it. */
            Unit(int opt, int dig, int hallH, int hallV) throws Exception {
                m.clock(clock);
                f.iris = 40;
                f.light = 5;
                f.grid.x[0] = 20;
                lens(opt, dig, hallH, hallV);
                m.update(new LensMemory.Entry(3, "Bed"));
                m.noAutofocus(3, true);
                v.during = () -> {
                    f.iris = 40;
                    f.light = 5;
                    f.grid.x[0] = 20;
                    lens(opt, dig, hallH, hallV);
                };
                f.zoomMovesCorners = true;
                f.shiftLimitStep = 3;                                // below it no bigger picture while the lens is shifted
                f.hallPace = 45;                                     // 800 steps a second, read every 200 ms
                clean();
            }

            void lens(int opt, int dig, int hallH, int hallV) {
                f.opt = opt;
                f.dig = dig;
                f.hallH = hallH;
                f.hallV = hallV;
            }

            void clean() {
                v.log.clear();
                f.log.clear();
                clock.t = 0;
                clock.sleeps = 0;
            }

            boolean stands(int opt, int dig, int hallH, int hallV) {
                return f.opt == opt && f.dig == dig && Math.abs(f.hallH - hallH) <= LensSnapshot.HALL_NEAR
                        && Math.abs(f.hallV - hallV) <= LensSnapshot.HALL_NEAR && f.iris == 40 && f.light == 5 && f.grid.x[0] == 20;
            }
        }

        /**
         * A user report (TITAN, beta26): the restore zoomed to the right size, did not shift the lens and said that the
         * projector had not done it. Over a projector that behaves as the real one: a zoom step a call that moves the
         * corners along, no bigger picture past the limit step while the lens is shifted, a lens shift that takes its time,
         * and a 15 that answers false for corners it took. Every start ends at the position, without a word and without a 107.
         */
        static void real() throws Exception {
            int[][] stored = {{6, 0, -300, 1200}, {1, 0, 0, 0}, {10, 4, -300, 1200}};
            int[][] from = {{2, 0, 0, 0}, {10, 3, 0, 0}, {9, 0, 900, -40}, {4, 0, 900, -40}, {6, 0, 900, -40}};
            for (int[] p : stored) {
                for (int[] s : from) {
                    Unit u = new Unit(p[0], p[1], p[2], p[3]);
                    u.lens(s[0], s[1], s[2], s[3]);
                    u.f.iris = 20;
                    u.f.light = 8;
                    String way = Arrays.toString(s) + " to " + Arrays.toString(p);
                    eq("real: " + way, LensMemory.Recall.DONE, u.m.recall(3));
                    ok("real: " + way + ": everything stands", u.stands(p[0], p[1], p[2], p[3]));
                    ok("real: " + way + ": no 107, no autofocus", u.v.log.isEmpty() && !u.f.log.contains("autoFocus(47)"));
                    int open = 0;
                    boolean apart = true;
                    for (String c : u.f.log) {
                        if (c.equals("zoomStart(0)")) open++;
                        if (c.equals("zoomFinish(0)")) open--;
                        if (c.startsWith("setTiltShiftMove(")) apart &= open == 0;
                    }
                    ok("real: " + way + ": every zoom session closed, no shift inside one", open == 0 && apart);
                }
            }
        }

        /**
         * What a restore does when it cannot finish: a lens that is not at its place is brought there by the vendor's own
         * recall, once, and the caller hears of its autofocus; a picture value that is not taken moves no lens again.
         */
        static void half() throws Exception {
            // the copy knows no lens shift (its reads failed at the save): nothing of Lumen's moves, the 107 brings it all
            Unit u = new Unit(6, 1, -300, 1200);
            u.f.noHalls = true;
            u.m.update(new LensMemory.Entry(3, "Bed"));
            u.f.noHalls = false;
            u.lens(2, 0, 0, 0);
            u.clean();
            ok("half: a copy without the shift is no copy, the option shows off", !u.m.kept(3) && !u.m.noAutofocus(3));
            eq("half: ... and cannot be turned on", LensMemory.Option.NOT_KEPT, u.m.noAutofocus(3, true));
            eq("half: ... the recall says that it focused", LensMemory.Recall.WITH_AUTOFOCUS, u.m.recall(3));
            ok("half: ... the one 107 and no move of Lumen's", u.v.log.equals(List.of("107(3)")) && u.f.log.isEmpty());
            ok("half: ... the whole position stands", u.stands(6, 1, -300, 1200));
            eq("half: the log text names what is missing", "s1;6;1;0;-;-;40;5;20,0,0,0,0,0,0,0", u.m.copyText(3));
            ok("half: no copy without the zoom either", !new LensSnapshot(LensSnapshot.NONE, 0, 0, 1, 2, 40, 5, null).whole()
                    && !new LensSnapshot(6, 0, 0, 1, LensSnapshot.NONE, 40, 5, null).whole() && new LensSnapshot(6, 0, 0, 1, 2,
                    LensSnapshot.NONE, LensSnapshot.NONE, null).whole());
            u.f.log.clear();
            eq("half: a restore of such a copy sends nothing", LensSnapshot.Outcome.LENS_AWAY, new LensSnapshot(6, 0, 0,
                    LensSnapshot.NONE, 2, 40, 5, null).restore(LensMemory.lens(u.f), u.clock));
            ok("half: ... not one call", u.f.log.isEmpty());
            // an aim the vendor refuses: no wait for it, the 107 at once, the iris and the rest left to it
            u = new Unit(6, 1, -300, 1200);
            u.lens(6, 1, 900, -40);
            u.f.aimTakes = false;
            eq("half: an aim refused", LensMemory.Recall.WITH_AUTOFOCUS, u.m.recall(3));
            ok("half: ... no wait, one 107, the position stands", u.clock.sleeps == 0 && u.v.log.equals(List.of("107(3)"))
                    && u.stands(6, 1, -300, 1200) && !u.f.log.contains("GetIrisLevel()"));
            // the vendor refuses the 107 too: said, and the next move may start
            u.lens(6, 1, 900, -40);
            u.v.takes = false;
            u.v.during = null;
            eq("half: the 107 refused too", LensMemory.Recall.REFUSED, u.m.recall(3));
            ok("half: ... and the next move may start", !LensMemory.moving());
            // a lens that stands short of its aim: given up after STILL_MS, not after the 30 s of a lens on its way
            u = new Unit(6, 1, -300, 1200);
            u.lens(6, 1, 900, -40);
            u.f.hallPace = 0;
            u.f.hallShort = 200;
            eq("half: a lens that stops short", LensMemory.Recall.WITH_AUTOFOCUS, u.m.recall(3));
            ok("half: ... given up once it stands", u.clock.t >= LensSnapshot.STILL_MS && u.clock.t <= LensSnapshot.STILL_MS
                    + 2 * LensSnapshot.POLL_MS && u.v.log.equals(List.of("107(3)")));
            // the slowest run of the vendor (200 steps a second) is no standstill
            u = new Unit(6, 1, -300, 1200);
            u.lens(6, 1, -300, 900);
            u.f.hallPace = 6;
            eq("half: a slow lens arrives", LensMemory.Recall.DONE, u.m.recall(3));
            ok("half: ... after more than STILL_MS, no 107", u.clock.t > 2 * LensSnapshot.STILL_MS && u.v.log.isEmpty());
            // a lens that never stops: WAIT_MS, as the vendor's own wait
            u = new Unit(6, 1, -300, 1200);
            u.lens(6, 1, -300, -5000);
            u.f.hallPace = 6;
            eq("half: a lens that is on its way for ever", LensMemory.Recall.WITH_AUTOFOCUS, u.m.recall(3));
            ok("half: ... 30 s and no more", u.clock.t >= LensSnapshot.WAIT_MS && u.clock.t < LensSnapshot.WAIT_MS + 2 * LensSnapshot.POLL_MS);
            // a zoom motor that answers and stays
            u = new Unit(6, 1, -300, 1200);
            u.lens(4, 0, 0, 0);
            u.f.zoomStuck = true;
            eq("half: a stuck zoom", LensMemory.Recall.WITH_AUTOFOCUS, u.m.recall(3));
            ok("half: ... one 107 after both tries", u.v.log.equals(List.of("107(3)")) && count(u.f.log, "setOpticalZoomStep(5)") == 2);
            // corners the vendor does not take, whatever it answers: said, the lens is not moved again for them
            u = new Unit(6, 1, -300, 1200);
            u.lens(2, 0, 0, 0);
            u.f.cornersTake = false;
            eq("half: corners that stay", LensMemory.Recall.REFUSED, u.m.recall(3));
            ok("half: ... the lens stands and no 107", u.v.log.isEmpty() && u.f.opt == 6 && Math.abs(u.f.hallV - 1200) <= LensSnapshot.HALL_NEAR);
            u.f.cornersTake = true;
            u.f.checkOk = false;
            u.f.log.clear();
            eq("half: corners the check refuses", LensMemory.Recall.REFUSED, u.m.recall(3));
            ok("half: ... none sent", !u.f.log.contains("setCorrectKeystoneFullPiont(0)"));
        }

        // ------------------------------------------------------------------ the zoom walks a step a call

        /** A position restored straight (no LensMemory around it): zoom, halls, nothing else. */
        static boolean back(ProjectorTest.Fake f, Clock clock, int opt, int dig, int lim, int hallH, int hallV) throws Exception {
            f.log.clear();
            return new LensSnapshot(opt, dig, lim, hallH, hallV, LensSnapshot.NONE, LensSnapshot.NONE, null)
                    .restore(LensMemory.lens(f), clock) == LensSnapshot.Outcome.DONE;
        }

        static int count(List<String> log, String call) {
            int n = 0;
            for (String c : log) if (c.equals(call)) n++;
            return n;
        }

        /**
         * a user report (TITAN Noir Pro beta25): the recall sent one setOpticalZoomStep(49) from 64, the vendor moved one step
         * and the page waited 30 s. Over the fake vendor that moves one step per call (as libxgimi does): every zoom axis
         * walks to its stored step along the stock dial, a refused step stops its walk at once, a step that never shows
         * ends after STEP_WAIT_MS, and a zoom the shifted lens refused walks again after the shift.
         */
        static void walks() throws Exception {
            ProjectorTest.Fake f = new ProjectorTest.Fake();
            Clock clock = new Clock();
            f.opt = 10;
            f.dig = 3;
            ok("walk: the whole way down in one recall (optical 10 -> 0, the limit zone -2)", back(f, clock, 0, 0, -2, 0, 0)
                    && f.opt == 0 && f.dig == 0 && f.lim == -2);
            ok("walk: ... the digital steps first (they sit at the optical maximum), one a call",
                    f.log.indexOf("setDigitalZoomStep(2)") >= 0 && f.log.indexOf("setDigitalZoomStep(0)") < f.log.indexOf("setOpticalZoomStep(9)")
                    && count(f.log, "setDigitalZoomStep(1)") == 1);
            ok("walk: ... then every optical step once, then the limit zone a step a call",
                    count(f.log, "setOpticalZoomStep(5)") == 1 && count(f.log, "setOpticalZoomStep(0)") == 1
                    && f.log.indexOf("setOpticalZoomStep(0)") < f.log.indexOf("SetOpticalZoomLimitStep(-1)")
                    && f.log.indexOf("SetOpticalZoomLimitStep(-1)") < f.log.indexOf("SetOpticalZoomLimitStep(-2)"));
            ok("walk: ... no sleep: every step stood at its first read", clock.sleeps == 0);
            ok("walk: the whole way up (out of the limit zone first, then optical, then digital)", back(f, clock, 10, 4, 0, 0, 0)
                    && f.opt == 10 && f.dig == 4 && f.lim == 0 && count(f.log, "SetOpticalZoomLimitStep(0)") == 1
                    && f.log.indexOf("SetOpticalZoomLimitStep(0)") < f.log.indexOf("setOpticalZoomStep(1)")
                    && f.log.indexOf("setOpticalZoomStep(10)") < f.log.indexOf("setDigitalZoomStep(1)"));
            // the vendor refuses a step below 3 while the lens is shifted: the zoom stops there, the shift goes, the zoom again
            f.dig = 0;
            f.opt = 5;
            f.hallH = 900;
            f.shiftLimitStep = 3;
            ok("walk: a zoom the shifted lens refused walks again after the shift", back(f, clock, 1, 0, 0, 0, 0) && f.opt == 1
                    && f.hallH == 0);
            ok("walk: ... the refused step sent once, no wait for it, then 2 and 1 after the aim", count(f.log, "setOpticalZoomStep(2)") == 2
                    && f.log.lastIndexOf("setOpticalZoomStep(2)") > f.log.indexOf("setTiltShiftMove(9,0.0)")
                    && f.log.indexOf("setOpticalZoomStep(1)") > f.log.indexOf("setTiltShiftMove(9,0.0)"));
            f.shiftLimitStep = 0;
            // a motor that answers and stays: each zoom pass gives up after STEP_WAIT_MS, one call of that step each
            f.zoomStuck = true;
            clock.t = 0;
            clock.sleeps = 0;
            ok("walk: a zoom step that never shows is a failed recall", !back(f, clock, 4, 0, 0, 0, 0) && f.opt == 1);
            ok("walk: ... one 95 per pass, given up after STEP_WAIT_MS each", count(f.log, "setOpticalZoomStep(2)") == 2
                    && clock.t >= 2 * LensSnapshot.STEP_WAIT_MS && clock.t < 2 * (LensSnapshot.STEP_WAIT_MS + 2 * LensSnapshot.POLL_MS));
            f.zoomStuck = false;
            // a step the vendor refuses outright (past its range): REFUSED at once, the rest still restored
            clock.t = 0;
            ok("walk: a refused step is no wait", !back(f, clock, 12, 0, 0, 0, 0) && f.opt == 10 && clock.t == 0
                    && count(f.log, "setOpticalZoomStep(11)") == 2);
            ok("walk: never more than MAX_STEPS calls", LensSnapshot.MAX_STEPS >= 2 * Zoom.MAX_OPTICAL);
        }

        // ------------------------------------------------------------------ the shift page's fine presses

        static void fine() throws Exception {
            ok("the counted twin: same axis, same way (held 1..4 + 17)", Hal.SHIFT_STEPS_OFFSET == 17
                    && Hal.SHIFT_STEPS_UP == 18 && Hal.SHIFT_STEPS_RIGHT == 21 && Hal.SHIFT_FINE_STEPS == 20);
            ProjectorTest.Fake f = new ProjectorTest.Fake();
            LensHold h = new LensHold(f);
            ok("fine: the first press sends the move", h.nudge(Way.UP));
            eq("fine: setKstPrepare(true, 1), the put mode, both position reads, then 18 with 20 steps",
                    Arrays.asList("setKstPrepare(true,1)", "getProjectorPutMode()", "getTiltShiftMovePositionPercentage(0)",
                            "getTiltShiftMovePositionPercentage(1)", "setTiltShiftMove(18,20.0)"), f.log);
            ok("fine: nothing held (no stop owed)", !h.moving());
            f.log.clear();
            h.nudge(Way.RIGHT);
            h.nudge(Way.DOWN);
            h.nudge(Way.LEFT);
            ok("fine: right 21, down 19, left 20", f.log.contains("setTiltShiftMove(21,20.0)") && f.log.contains("setTiltShiftMove(19,20.0)")
                    && f.log.contains("setTiltShiftMove(20,20.0)") && !f.log.contains("setTiltShiftCompensation()"));
            f.log.clear();
            ok("fine: the settle sends 105 once", h.settle() && f.log.equals(List.of("setTiltShiftCompensation()")));
            f.log.clear();
            ok("fine: a second settle sends nothing", !h.settle() && f.log.isEmpty());
            f.put = 1;
            f.log.clear();
            h.nudge(Way.UP);
            ok("fine: ceiling, UP is the counted DOWN (19)", f.log.contains("setTiltShiftMove(19,20.0)"));
            // the ends the range read shows spent (desk: \"a,b\" h[1] right, v[0] up)
            f.put = 0;
            f.shiftAt = new String[] {"0,1", "1,0"};
            f.log.clear();
            ok("fine: at the right end RIGHT sends nothing", !h.nudge(Way.RIGHT) && !f.log.toString().contains("setTiltShiftMove("));
            ok("fine: at the top UP sends nothing", !h.nudge(Way.UP) && !f.log.toString().contains("setTiltShiftMove("));
            ok("fine: away from the ends it moves", h.nudge(Way.LEFT) && h.nudge(Way.DOWN));
            f.shiftAt = new String[] {"1,0", "0,1"};
            ok("fine: at the left end and the bottom nothing", !h.nudge(Way.LEFT) && !h.nudge(Way.DOWN));
            f.shiftAt = new String[] {"0,0", "0,0"};
            // a held move still running stops first
            h.settle();
            h.press(Way.UP);
            f.log.clear();
            h.nudge(Way.UP);
            eq("fine: a held move stops first (5, 105), then the counted move", Arrays.asList("getProjectorPutMode()",
                    "getTiltShiftMovePositionPercentage(0)", "getTiltShiftMovePositionPercentage(1)", "setTiltShiftMove(5,0.0)",
                    "setTiltShiftCompensation()", "setTiltShiftMove(18,20.0)"), f.log);
            // a press that fails half way still settles (the presses before it settled first: only its own mark counts)
            h.settle();
            f.shiftFailMove = true;
            boolean threw = false;
            try {
                h.nudge(Way.DOWN);
            } catch (IllegalStateException e) {
                threw = true;
            }
            f.shiftFailMove = false;
            f.log.clear();
            ok("fine: a press that fails half way still gets its 105", threw && h.settle()
                    && f.log.equals(List.of("setTiltShiftCompensation()")));
            h.nudge(Way.UP);
            f.log.clear();
            h.hide();
            eq("fine: the page hides: 105 for the presses, then setKstPrepare(false, 1)",
                    Arrays.asList("setTiltShiftCompensation()", "setKstPrepare(false,1)"), f.log);
            ok("fine: the gap and the settle (one press per 150 ms, 105 after 300 ms quiet)", LensHold.FINE_GAP_MS == 150
                    && LensHold.FINE_SETTLE_MS == 300);
        }

        // ------------------------------------------------------------------ the screens' wiring

        static void wiring(File app) throws Exception {
            String lens = source(app, "LensActivity.java");
            ok("lens screen: a short gear on the shift page switches fine steps, a held one stays the reset",
                    lens.contains("        if (!held) {\n            // a short gear on the shift page switches fine steps")
                    && lens.contains("            if (shiftPage) {\n                fine = !fine;")
                    && lens.contains("        firstKey();\n        reset();\n    }"));
            ok("lens screen: fine presses before the held moves, at most one per gap, nothing at the UP",
                    lens.indexOf("        if (fine) {") > 0 && lens.indexOf("        if (fine) {") < lens.indexOf("            press(k);")
                    && lens.contains("if (now - lastFineKey < LensHold.FINE_GAP_MS) return true;"));
            ok("lens screen: a press, then the settle and the range read after the quiet",
                    lens.contains("H.postDelayed(SETTLE, LensHold.FINE_SETTLE_MS);") && lens.contains("H.postDelayed(shiftRead, LensHold.FINE_SETTLE_MS);"));
            ok("lens screen: every screen opens without fine steps", lens.contains("    private boolean fine;\n"));
            String page = source(app, "LensMemoryActivity.java");
            ok("lens memory page: the option after the stock items, its state from the store",
                    page.contains("getString(R.string.lm_delete), getString(noAf ? R.string.lm_noaf_on : R.string.lm_noaf_off)}")
                    && page.contains("default: noAutofocus(e, !noAf); break;"));
            ok("lens memory page: a move that had to focus says so, a move that failed too", page.contains("case 0: run(e, () -> go(e)); break;")
                    && page.contains("            case DONE: return R.string.lm_moving;\n            case WITH_AUTOFOCUS: return R.string.lm_with_autofocus;\n"
                    + "            default: return R.string.lm_failed;"));
            ok("lens memory page: its list with Lumen's copies in the app's preferences",
                    page.contains("sMem = LensMemory.withCopies(") && page.contains(", store(c));")
                    && page.contains(".getSharedPreferences(STORE, android.content.Context.MODE_PRIVATE);"));
            ok("lens memory page: the menu's Android side hands the network API the same store",
                    anySource(app, "        @Override public LensMemory.Store lensStore() {\n            return LensMemoryActivity.store(app);"));
            ok("network API recall: the same LensMemory with the app's store",
                    anySource(app, "new LensMemory((LensMemoryHal) hal, hal, host == null ? new LensMemory.MemoryStore() : host.lensStore())"));
        }

        /** The app's source folder of this package (the activity host with the family adapter's sources, as run.sh lays it). */
        static File sources(File app) {
            String c = LensMemory.class.getName();
            return new File(app, "src/" + c.substring(0, c.lastIndexOf('.')).replace('.', '/'));
        }

        static String source(File app, String name) throws Exception {
            return read(new File(sources(app), name));
        }

        /** Some source of the package holds TEXT. */
        static boolean anySource(File app, String text) throws Exception {
            File[] fs = sources(app).listFiles((d, n) -> n.endsWith(".java"));
            if (fs == null) return false;
            for (File f : fs) if (read(f).contains(text)) return true;
            return false;
        }

        static String read(File f) throws Exception {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
    }
}
