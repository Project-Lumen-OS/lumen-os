// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.ArgSpec;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host checks of rs30-parity-projection: the stock window session of the corner and rotation pages (GeometrySession),
 * the stock game check, the picture rotation dial (ScreenRotation), the lens memory list (LensMemory) and the two new
 * ArgSpec words (a float range, a string), with recording fakes held to the allow list ranges.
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
        CHECK.done();
    }

    // ------------------------------------------------------------------ closes a dead process owed (GeometryOwed)

    static void owed() throws Exception {
        GeometryOwed.install(new GeometryOwed.Memory());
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
        ok("X50Features: the five refused entries", X50Features.GAME_FAST_REFUSED.size() == 5
                && X50Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.KEYSTONE_AK_NOW)
                && X50Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.KEYSTONE_MANUAL)
                && X50Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.ZOOM)
                && X50Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.ZOOM_MOVE)
                && X50Features.GAME_FAST_REFUSED.contains(org.lumen.menu.FeatureId.KEYSTONE_ROTATION));
        // the stock toast per entry (common.json gameModeFast: autoKeystone, manualKeystone, pictureZoom and
        // zoomDisplacement, screenRotation), none for an entry that is not refused
        ok("toast: auto keystone", "game_fast_ak".equals(X50Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_AK_NOW)));
        ok("toast: manual keystone", "game_fast_keystone".equals(X50Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_MANUAL)));
        ok("toast: zoom", "game_fast_zoom".equals(X50Features.gameFastText(org.lumen.menu.FeatureId.ZOOM)));
        ok("toast: shift", "game_fast_zoom".equals(X50Features.gameFastText(org.lumen.menu.FeatureId.ZOOM_MOVE)));
        ok("toast: rotation", "game_fast_rotation".equals(X50Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_ROTATION)));
        ok("toast: none for the keystone reset", X50Features.gameFastText(org.lumen.menu.FeatureId.KEYSTONE_RESTORE) == null);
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
        ok("lens: go there", m.apply(sofa));
        eq("lens: 108 update_all, 110, 107", Arrays.asList("108(1,{\"id\":1,\"name\":\"Sofa\",\"option\":\"update_all\"})",
                "110(3)", "107(1)"), h.log);
        h.takes = false;
        eq("lens: a refused save", LensMemory.Save.REFUSED, m.create("Desk"));
        ok("lens: a refused go", !m.apply(sofa));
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
     * netapi-lens-1211: the move to a stored position by id (the network API without the page) is the 107 of OK on its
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
                inside.add(page.apply(new LensMemory.Entry(1, "Sofa")));
            } catch (Exception e) {
                inside.add(e);
            }
        };
        eq("recall: a second move while 107 is out", LensMemory.Recall.DONE, api.recall(3));
        eq("recall: ... the lens moves, the API's second move is BUSY, the page's OK is refused", Arrays.asList(true,
                LensMemory.Recall.BUSY, false), inside);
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
        ok("ArgSpec float range: negative, reversed or empty ends are malformed", ArgSpec.error("f:-1..2") != null
                && ArgSpec.error("f:2..1") != null && ArgSpec.error("f:-0.0..1") != null && ArgSpec.error("f:..1") != null
                && ArgSpec.error("f:1..") != null && ArgSpec.error("f:0..NaN") != null);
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
}
