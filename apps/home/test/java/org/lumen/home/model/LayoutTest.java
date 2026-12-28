// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Host tests of Customize Home: the stored layout (JSON, repair, folders), the looks as data, the
 * top level with folders, where the parts go for each layout, free up memory, the network mark, the settings backup
 * file, and the permissions that Free up memory needs.
 */
public final class LayoutTest {
    private static final File HOME = new File(System.getProperty("lumen.root"), "apps/home");

    static String read(String rel) throws Exception {
        return new String(Files.readAllBytes(new File(HOME, rel).toPath()), "UTF-8");
    }

    /** What a Home before the shared JSON stored and wrote on a USB drive, letter by letter. */
    @Test
    void whatAnOlderHomeWroteIsRead() {
        HomeLayout l = HomeLayout.parse("{\"v\":1,\"look\":\"classic\",\"hero\":\"full\",\"clock\":true,\"cont\":false,\"showcase\":true,\"weather\":true,\"rows\":2,\"orderSet\":true,"
                + "\"order\":[\"folder:f1\",\"p.b\"],\"hidden\":[\"p.h\"],\"shown\":[],\"folders\":[{\"id\":\"f1\",\"name\":\"Kids' <3 & \\\"TV\\\"\",\"apps\":[\"p.a\"]}]}");
        assertWithMessage("the layout").that(Arrays.asList(l.rows, l.cont, l.order, l.hidden, l.folders.get(0).name, l.folders.get(0).apps))
                .isEqualTo(Arrays.asList(2, false, Arrays.asList("folder:f1", "p.b"), Collections.singleton("p.h"), "Kids' <3 & \"TV\"", Collections.singletonList("p.a")));
        assertWithMessage("the name after it is written and read again").that(l.copy().folders.get(0).name).isEqualTo("Kids' <3 & \"TV\"");
        BackupFile.Backup b = BackupFile.read("{\"lumen_backup\":1,\"made\":1700000000000,\"model\":\"XGIMI\",\"parts\":{\"lumen_quick_menu\":\"{\\\"v\\\":1}\",\"lumen_full_menu\":null,\"lumen_home_layout\":null}}");
        assertWithMessage("the backup").that(Arrays.asList(b.made, b.model, b.parts.get("lumen_quick_menu"))).isEqualTo(Arrays.asList(1700000000000L, "XGIMI", "{\"v\":1}"));
        assertWithMessage("a part that was as by default stays in the file, so a restore takes it back")
                .that(b.parts.containsKey("lumen_full_menu") && BackupFile.read(BackupFile.write(b.parts, b.model, b.made)).parts.equals(b.parts)).isTrue();
    }

    @Test
    void layout() {
        HomeLayout d = new HomeLayout();
        assertWithMessage("default look Classic").that(d.look).isEqualTo(Looks.CLASSIC);
        assertWithMessage("default = the shipped Витрина")
                .that(d.hero == Looks.FULL && d.clock && d.cont && d.showcase && d.weather && d.rows == 1).isTrue();
        HomeLayout old = HomeLayout.fromOld(Arrays.asList("a.b", "c.d", "a.b"), true, Collections.singleton("x.y"),
                Collections.singleton("org.lumen.setup"), false, false);
        assertWithMessage("old order taken once per package").that(old.order).isEqualTo(Arrays.asList("a.b", "c.d"));
        assertWithMessage("old switches and sets taken")
                .that(old.orderSet && !old.cont && !old.weather && old.hidden.contains("x.y") && old.shown.contains("org.lumen.setup")).isTrue();
        HomeLayout back = HomeLayout.parse(old.write());
        assertWithMessage("write then parse gives the same layout").that(back != null && back.write().equals(old.write())).isTrue();
        assertWithMessage("the popular films until the user chooses").that(HomeLayout.parse("{\"v\":1}").recommend).containsExactly(HomeLayout.POPULAR);
        HomeLayout from = new HomeLayout();
        from.recommend.add("a.b");
        assertWithMessage("his choice is kept").that(from.copy().recommend).containsExactly("a.b", HomeLayout.POPULAR);
        assertWithMessage("the apps of it").that(from.recommendingApps()).containsExactly("a.b");
        from.showcase = false;
        assertWithMessage("nobody is asked while they are off").that(from.recommendingApps()).isEmpty();
        from.recommend.clear();
        assertWithMessage("nobody is a choice too").that(from.copy().recommend).isEmpty();
        assertWithMessage("nothing stored = null")
                .that(HomeLayout.parse(null) == null && HomeLayout.parse("") == null && HomeLayout.parse("[]") == null).isTrue();
        assertWithMessage("a newer version is not read (never written over)").that(HomeLayout.parse("{\"v\":2}")).isNull();
        assertWithMessage("broken text = null").that(HomeLayout.parse("{\"v\":1,\"order\":[\"a\"")).isNull();
        HomeLayout r = HomeLayout.parse("{\"v\":1,\"rows\":99,\"hero\":\"huge\",\"look\":\"Bad Look!\",\"folders\":["
                + "{\"id\":\"f1\",\"name\":\"  Видео  \",\"apps\":[\"p.a\",\"p.b\"]},"
                + "{\"id\":\"f2\",\"name\":\"Twice\",\"apps\":[\"p.a\",\"p.c\"]},"
                + "{\"id\":\"f1\",\"name\":\"Same id\",\"apps\":[]},{\"id\":\"f3\",\"name\":\"\",\"apps\":[]}],"
                + "\"order\":[\"p.a\",\"folder:f9\",\"p.z\",\"p.z\"]}");
        assertWithMessage("repairable value read").that(r).isNotNull();
        assertWithMessage("rows clamped").that(r.rows).isEqualTo(HomeLayout.MAX_ROWS);
        assertWithMessage("unknown hero = full").that(r.hero).isEqualTo(Looks.FULL);
        assertWithMessage("a bad look id = Classic").that(r.look).isEqualTo(Looks.CLASSIC);
        assertWithMessage("a second folder with the same id and a nameless folder go").that(r.folders.size()).isEqualTo(2);
        assertWithMessage("folder name trimmed").that(r.folder("f1").name).isEqualTo("Видео");
        assertWithMessage("a package stays in its first folder only").that(r.folder("f2").apps).isEqualTo(Collections.singletonList("p.c"));
        assertWithMessage("order: apps in folders, unknown folders and repeats go, every folder has a place")
                .that(r.order).isEqualTo(Arrays.asList("p.z", "folder:f1", "folder:f2"));
        HomeLayout c = r.copy();
        c.rows = 1;
        assertWithMessage("a copy is its own").that(r.rows).isEqualTo(HomeLayout.MAX_ROWS);
        HomeLayout cy = new HomeLayout();
        cy.cycleRows();
        cy.cycleRows();
        assertWithMessage("rows cycle up").that(cy.rows).isEqualTo(3);
        cy.cycleRows();
        assertWithMessage("after the last the first").that(cy.rows).isEqualTo(1);
    }

    @Test
    void folders() {
        HomeLayout l = new HomeLayout();
        List<String> dock = Arrays.asList("yt", "kp", "play", "vlc", "files");
        HomeLayout.Folder f = l.newFolder("Видео", "kp", dock);
        assertWithMessage("a folder is made").that(f).isNotNull();
        assertWithMessage("the folder stands where the app stood")
                .that(l.order).isEqualTo(Arrays.asList("yt", "folder:" + f.id, "play", "vlc", "files"));
        assertWithMessage("the app is inside").that(f.apps).isEqualTo(Collections.singletonList("kp"));
        assertWithMessage("making a folder keeps the order the user saw").that(l.orderSet).isTrue();
        assertWithMessage("another app in").that(l.moveToFolder("vlc", f.id)).isTrue();
        assertWithMessage("last in the folder").that(f.apps).isEqualTo(Arrays.asList("kp", "vlc"));
        assertWithMessage("an app in a folder is not on the top level").that(l.order.contains("vlc")).isFalse();
        assertWithMessage("no such folder").that(l.moveToFolder("vlc", "nope")).isFalse();
        List<String> now = Dock.tokens(Arrays.asList("yt", "kp", "play", "vlc", "files"), l);
        assertWithMessage("an app out").that(l.removeFromFolder("kp", now)).isTrue();
        assertWithMessage("right after its folder").that(l.order.indexOf("kp")).isEqualTo(l.order.indexOf("folder:" + f.id) + 1);
        assertWithMessage("renamed and trimmed").that(l.rename(f.id, "  Кино  ") && f.name.equals("Кино")).isTrue();
        assertWithMessage("an empty name is refused").that(l.rename(f.id, "   ")).isFalse();
        now = Dock.tokens(Arrays.asList("yt", "kp", "play", "vlc", "files"), l);
        assertWithMessage("the last app out").that(l.removeFromFolder("vlc", now)).isTrue();
        assertWithMessage("a folder left empty goes").that(l.folder(f.id)).isNull();
        HomeLayout g = new HomeLayout();
        HomeLayout.Folder h = g.newFolder("Игры", "a", Arrays.asList("x", "a", "y"));
        g.moveToFolder("b", h.id);
        now = Dock.tokens(Arrays.asList("x", "a", "y", "b"), g);
        assertWithMessage("deleted").that(g.deleteFolder(h.id, now)).isTrue();
        assertWithMessage("its apps come back where it stood, in its order").that(g.order).isEqualTo(Arrays.asList("x", "a", "b", "y"));
        HomeLayout full = new HomeLayout();
        for (int i = 0; i < HomeLayout.MAX_FOLDERS; i++) full.newFolder("F" + i, "p" + i, null);
        assertWithMessage("no more than MAX_FOLDERS").that(full.newFolder("one more", "q", null)).isNull();
        HomeLayout n = new HomeLayout();
        HomeLayout.Folder a1 = n.newFolder("A", "p1", null);
        HomeLayout.Folder a2 = n.newFolder("B", "p2", null);
        assertWithMessage("folder ids differ").that(a1.id.equals(a2.id)).isFalse();
        String longName = "x".repeat(100);
        assertWithMessage("a long name is cut").that(new HomeLayout.Folder("f9", longName).name.length()).isEqualTo(HomeLayout.MAX_NAME);
    }

    @Test
    void looks() throws Exception {
        List<Looks.Look> shipped = Looks.parse(read("assets/home/looks.tsv"));
        assertWithMessage("three looks shipped").that(shipped.size()).isEqualTo(3);
        assertWithMessage("Classic first").that(shipped.get(0).id).isEqualTo(Looks.CLASSIC);
        Looks.Look cl = shipped.get(0);
        assertWithMessage("Classic is the shipped Витрина").that(cl.hero == Looks.FULL && cl.clock && cl.cont && cl.showcase && cl.rows == 1).isTrue();
        Looks.Look comp = Looks.of(shipped, "compact"), min = Looks.of(shipped, "minimal");
        assertWithMessage("Compact: small hero, two rows").that(comp != null && comp.hero == Looks.SMALL && comp.showcase && comp.rows == 2).isTrue();
        assertWithMessage("Minimal: the big clock and the apps, three rows")
                .that(min != null && min.hero == Looks.NONE && min.clock && !min.cont && !min.showcase && min.rows == 3).isTrue();
        List<Looks.Look> broken = Looks.parse("# x\nfoo big 1 1 1 1\nbar full 2 1 1 1\nbaz full 1 1 1 9\nqux none 0 0 0 2\nqux full 1 1 1 1\n");
        assertWithMessage("broken and repeated rows go, Classic always there").that(broken.size()).isEqualTo(2);
        assertWithMessage("no data file: Classic only").that(Looks.parse(null).size()).isEqualTo(1);
        HomeLayout l = new HomeLayout();
        l.apply(min);
        assertWithMessage("a picked look matches").that(Looks.matching(shipped, l) == min).isTrue();
        l.clock = !l.clock;
        assertWithMessage("a changed value: the user's own layout").that(Looks.matching(shipped, l)).isNull();
        l.apply(min);
        l.rows = 1;
        assertWithMessage("another row count: the user's own layout").that(Looks.matching(shipped, l)).isNull();
        // every shipped look has its name in English and in every language of Home
        File res = new File(HOME, "res");
        for (File dir : res.listFiles()) {
            if (!dir.getName().startsWith("values")) continue;
            File s = new File(dir, "strings_layout.xml");
            if (!dir.getName().equals("values") && !new File(dir, "strings.xml").exists()) continue;
            String t = s.exists() ? new String(Files.readAllBytes(s.toPath()), "UTF-8") : "";
            for (Looks.Look k : shipped) assertWithMessage(dir.getName() + " names look " + k.id)
                    .that(t.contains("name=\"home_look_" + k.id + "\"")).isTrue();
        }
    }

    @Test
    void dock() {
        HomeLayout l = new HomeLayout();
        l.order.addAll(Arrays.asList("b", "folder:f1", "a"));
        HomeLayout.Folder f = new HomeLayout.Folder("f1", "F");
        f.apps.addAll(Arrays.asList("c", "gone"));
        l.folders.add(f);
        assertWithMessage("folder in its place, the rest after")
                .that(Dock.tokens(Arrays.asList("b", "a", "c", "d"), l)).isEqualTo(Arrays.asList("b", "folder:f1", "a", "d"));
        assertWithMessage("only visible members").that(Dock.members(f, new HashSet<>(Arrays.asList("c")))).isEqualTo(Collections.singletonList("c"));
        assertWithMessage("a folder without a visible app is not shown")
                .that(Dock.tokens(Arrays.asList("b", "a", "d"), l)).isEqualTo(Arrays.asList("b", "a", "d"));
        HomeLayout none = new HomeLayout();
        assertWithMessage("no folders: the apps as they come").that(Dock.tokens(Arrays.asList("x", "y"), none)).isEqualTo(Arrays.asList("x", "y"));
    }

    @Test
    void plan() {
        LayoutPlan c = LayoutPlan.of(Looks.FULL, true, false, true, false, 1, 9);
        assertWithMessage("Classic: the shipped shelf")
                .that(c.hero == Looks.FULL && c.shelfBottom == org.lumen.ui.Grid.SHELF_BOTTOM && c.upnextY == -1).isTrue();
        assertWithMessage("one row").that(c.dockY.length).isEqualTo(1);
        assertWithMessage("the shipped dock").that(c.dockY[0]).isEqualTo(org.lumen.ui.Grid.DOCK_Y);
        assertWithMessage("the single row holds all and slides").that(c.rowCount[0]).isEqualTo(9);
        LayoutPlan cr = LayoutPlan.of(Looks.FULL, true, false, true, true, 1, 9);
        assertWithMessage("Classic with a Continue row: the shipped places")
                .that(cr.hero == Looks.FULL && cr.upnextY == org.lumen.ui.Grid.UPNEXT_Y && cr.shelfBottom == org.lumen.ui.Grid.SHELF_ROW_BOTTOM).isTrue();
        LayoutPlan two = LayoutPlan.of(Looks.FULL, true, false, true, false, 2, 14);
        assertWithMessage("two rows").that(two.dockY.length).isEqualTo(2);
        assertWithMessage("two rows leave room for the small shelf only").that(two.hero).isEqualTo(Looks.SMALL);
        assertWithMessage("rows one pitch apart").that(two.dockY[1] - two.dockY[0]).isEqualTo(org.lumen.ui.Grid.APPS_PITCH);
        assertWithMessage("first row full").that(two.rowCount[0]).isEqualTo(LayoutPlan.PER_LINE);
        assertWithMessage("the last row holds the rest").that(two.rowCount[1]).isEqualTo(14 - LayoutPlan.PER_LINE);
        LayoutPlan three = LayoutPlan.of(Looks.FULL, true, false, true, false, 3, 30);
        assertWithMessage("three rows: no hero").that(three.dockY.length == 3 && three.hero == Looks.NONE).isTrue();
        assertWithMessage("the top row stays below the corner").that(three.dockY[0] >= LayoutPlan.TOP_ROOM).isTrue();
        LayoutPlan few = LayoutPlan.of(Looks.NONE, false, false, false, false, 3, 4);
        assertWithMessage("four apps make one row, never an empty one").that(few.dockY.length).isEqualTo(1);
        LayoutPlan threeCont = LayoutPlan.of(Looks.NONE, true, false, true, true, 3, 30);
        assertWithMessage("the Continue row always fits").that(threeCont.upnextY >= LayoutPlan.TOP_ROOM).isTrue();
        assertWithMessage("a row of apps gives way to the Continue row").that(threeCont.dockY.length).isEqualTo(2);
        LayoutPlan calm = LayoutPlan.of(Looks.FULL, false, true, true, false, 1, 6);
        assertWithMessage("calm screen with the big clock").that(calm.calmClock && calm.hero == Looks.FULL).isTrue();
        LayoutPlan calmOff = LayoutPlan.of(Looks.FULL, false, true, false, false, 1, 6);
        assertWithMessage("the big clock off: nothing in its place").that(!calmOff.calmClock && calmOff.hero == Looks.NONE).isTrue();
        LayoutPlan calm2 = LayoutPlan.of(Looks.FULL, false, true, true, false, 2, 12);
        assertWithMessage("two rows: the big clock moves up, above the rows").that(calm2.calmClock && calm2.hero == Looks.NONE && calm2.calmTop >= LayoutPlan.TOP_ROOM
                && calm2.calmTop + LayoutPlan.CALM_H <= calm2.dockY[0] - LayoutPlan.STILL_GAP).isTrue();
        LayoutPlan calm3 = LayoutPlan.of(Looks.FULL, false, true, true, false, 3, 30);
        assertWithMessage("three rows of apps leave no room for the big clock").that(calm3.calmClock).isFalse();
        assertWithMessage("the shipped calm screen keeps its clock where it was").that(calm.calmTop).isEqualTo(LayoutPlan.CALM_TOP);
        LayoutPlan minimal = LayoutPlan.of(Looks.NONE, false, true, true, false, 3, 9);
        assertWithMessage("Minimal with nine apps: the big clock over two rows")
                .that(minimal.calmClock && minimal.hero == Looks.NONE && minimal.dockY.length == 2).isTrue();
        LayoutPlan smallBusy = LayoutPlan.of(Looks.SMALL, true, false, true, false, 1, 6);
        assertWithMessage("never the big clock next to a shelf").that(smallBusy.calmClock).isFalse();
        LayoutPlan nothing = LayoutPlan.of(Looks.FULL, false, false, true, false, 1, 6);
        assertWithMessage("no pages: no hero").that(nothing.hero).isEqualTo(Looks.NONE);
        LayoutPlan small = LayoutPlan.of(Looks.SMALL, true, false, true, false, 1, 6);
        assertWithMessage("a small look stays small with room to spare").that(small.hero).isEqualTo(Looks.SMALL);
        LayoutPlan empty = LayoutPlan.of(Looks.FULL, true, false, true, false, 2, 0);
        assertWithMessage("no apps: no rows").that(empty.dockY.length).isEqualTo(0);
        assertWithMessage("the small art frame stays below the corner and above the rows")
                .that(two.stillY(false) >= LayoutPlan.TOP_ROOM && two.stillY(false) + 302 <= two.dockY[0] - LayoutPlan.STILL_GAP + 1).isTrue();
        LayoutPlan twoCont = LayoutPlan.of(Looks.FULL, true, false, true, true, 2, 14);
        assertWithMessage("the small art frame never goes into the corner").that(twoCont.stillY(true) >= LayoutPlan.TOP_ROOM).isTrue();
        assertWithMessage("Classic keeps the shipped frame place").that(c.stillY(false)).isEqualTo(Vitrina.stillY(false));
    }

    @Test
    void memory() {
        List<MemoryRules.Proc> p = new ArrayList<>();
        p.add(new MemoryRules.Proc(Arrays.asList("cached.app"), 400, false, 0));
        p.add(new MemoryRules.Proc(Arrays.asList("service.app"), 300, false, 0));
        p.add(new MemoryRules.Proc(Arrays.asList("player.app"), 125, false, 0));          // foreground service: playing
        p.add(new MemoryRules.Proc(Arrays.asList("visible.app"), 200, false, 0));
        p.add(new MemoryRules.Proc(Arrays.asList("org.lumen.tvinput"), 400, true, 0));    // system: never
        p.add(new MemoryRules.Proc(Arrays.asList("ime.app"), 400, false, 0));
        p.add(new MemoryRules.Proc(Arrays.asList("two.app"), 400, false, 0));
        p.add(new MemoryRules.Proc(Arrays.asList("two.app"), 100, false, 0));             // its other process is in front
        List<String> v = MemoryRules.victims(p, new HashSet<>(Arrays.asList("ime.app")));
        assertWithMessage("only background processes of user apps, never a protected one")
                .that(v).isEqualTo(Arrays.asList("cached.app", "service.app"));
        // Lumen's own apps the user leaves (Lumen Play after a film): closed by the same rule
        List<MemoryRules.Proc> own = new ArrayList<>();
        own.add(new MemoryRules.Proc(Arrays.asList("org.lumen.play"), 400, true, 0));      // left after a film
        own.add(new MemoryRules.Proc(Arrays.asList("org.lumen.files"), 300, true, 0));
        own.add(new MemoryRules.Proc(Arrays.asList("org.lumen.projector"), 400, true, 0)); // the projector app: never
        own.add(new MemoryRules.Proc(Arrays.asList("org.lumen.store"), 400, true, 0));     // Store: never
        own.add(new MemoryRules.Proc(Arrays.asList("org.lumen.home"), 400, true, 0));      // Home: kept
        assertWithMessage("Lumen Play and Files close when in the background, no other system app, never Home")
                .that(MemoryRules.victims(own, new HashSet<>(Arrays.asList("org.lumen.home")))).isEqualTo(Arrays.asList("org.lumen.files", "org.lumen.play"));
        List<MemoryRules.Proc> playing = new ArrayList<>();
        playing.add(new MemoryRules.Proc(Arrays.asList("org.lumen.play"), 125, true, 0));  // its foreground service: playing
        playing.add(new MemoryRules.Proc(Arrays.asList("org.lumen.files"), 100, true, 0)); // in front
        assertWithMessage("a playing Lumen Play or a Files in front stays")
                .that(MemoryRules.victims(playing, new HashSet<>())).isEqualTo(new ArrayList<String>());
        List<MemoryRules.Proc> shared = new ArrayList<>();
        shared.add(new MemoryRules.Proc(Arrays.asList("org.lumen.play", "org.lumen.airplay"), 400, true, 0));
        assertWithMessage("a process shared with another system app stays")
                .that(MemoryRules.victims(shared, new HashSet<>())).isEqualTo(new ArrayList<String>());
        assertWithMessage("only Lumen Play and Files among Lumen's own apps")
                .that(MemoryRules.OWN_APPS.equals(new HashSet<>(Arrays.asList("org.lumen.files", "org.lumen.play")))).isTrue();
        assertWithMessage("freed MB").that(MemoryRules.freedMb(100L << 20, 612L << 20)).isEqualTo(512L);
        assertWithMessage("never below zero").that(MemoryRules.freedMb(600L << 20, 500L << 20)).isEqualTo(0L);
    }

    @Test
    void net() {
        assertWithMessage("no network").that(NetIcon.of(false, false, false, false, -1)).isEqualTo(NetIcon.OFF);
        assertWithMessage("the cable wins").that(NetIcon.of(true, true, true, true, 2)).isEqualTo(NetIcon.ETHERNET);
        assertWithMessage("Wi-Fi bars").that(NetIcon.of(true, true, false, true, 3)).isEqualTo(NetIcon.WIFI_3);
        assertWithMessage("bars clamped").that(NetIcon.of(true, true, false, true, 9)).isEqualTo(NetIcon.WIFI_4);
        assertWithMessage("no internet: the weakest bars").that(NetIcon.of(true, true, false, false, 4)).isEqualTo(NetIcon.WIFI_1);
        assertWithMessage("unknown strength: full").that(NetIcon.of(true, true, false, true, -1)).isEqualTo(NetIcon.WIFI_4);
        assertWithMessage("the key only with a VPN on a network")
                .that(NetIcon.vpn(true, true) && !NetIcon.vpn(false, true) && !NetIcon.vpn(true, false)).isTrue();
    }

    @Test
    void backup() {
        Map<String, String> v = new HashMap<>();
        v.put("lumen_quick_menu", "{\"v\":1}");
        v.put(HomeLayout.KEY, new HomeLayout().write());
        v.put("other_key", "never");
        String text = BackupFile.write(v, "G0082", 1700000000000L);
        BackupFile.Backup b = BackupFile.read(text);
        assertWithMessage("a written backup reads back").that(b).isNotNull();
        assertWithMessage("every part, no other key").that(b.parts.keySet()).isEqualTo(new HashSet<>(BackupFile.KEYS));
        assertWithMessage("a part as it was").that(b.parts.get("lumen_quick_menu")).isEqualTo("{\"v\":1}");
        assertWithMessage("a default part is null (restore removes it)")
                .that(b.parts.containsKey("lumen_full_menu") && b.parts.get("lumen_full_menu") == null).isTrue();
        assertWithMessage("the model").that(b.model).isEqualTo("G0082");
        assertWithMessage("a newer file is refused").that(BackupFile.read("{\"lumen_backup\":2,\"parts\":{\"lumen_full_menu\":null}}")).isNull();
        assertWithMessage("a part that is not text: the whole file refused")
                .that(BackupFile.read("{\"lumen_backup\":1,\"parts\":{\"lumen_full_menu\":5}}")).isNull();
        assertWithMessage("a good part next to one that is not text: the whole file refused")
                .that(BackupFile.read("{\"lumen_backup\":1,\"parts\":{\"lumen_quick_menu\":\"x\",\"lumen_full_menu\":5}}")).isNull();
        assertWithMessage("only foreign keys: refused").that(BackupFile.read("{\"lumen_backup\":1,\"parts\":{\"evil\":\"x\"}}")).isNull();
        assertWithMessage("not a backup").that(BackupFile.read("not json") == null && BackupFile.read(null) == null).isTrue();
        BackupFile.Backup f = BackupFile.read("{\"lumen_backup\":1,\"parts\":{\"evil\":\"x\",\"lumen_quick_menu\":\"q\"}}");
        assertWithMessage("a foreign key never travels").that(f != null && !f.parts.containsKey("evil")).isTrue();
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < BackupFile.MAX_PART + 10; i++) big.append('x');
        assertWithMessage("an oversized part refused")
                .that(BackupFile.read("{\"lumen_backup\":1,\"parts\":{\"lumen_quick_menu\":\"" + big + "\"}}")).isNull();
    }

    @Test
    void permissions() throws Exception {
        // Android 14 ActivityManagerService.killBackgroundProcesses closes another package's processes only for a caller
        // holding KILL_ALL_BACKGROUND_PROCESSES (signature|privileged); without it it logs "Invalid packageName" and
        // returns, so Free up memory closed nothing. FORCE_STOP_PACKAGES plays no part there.
        // The build of the image allows every privileged permission that the manifest asks for, and no other one.
        String manifest = read("AndroidManifest.xml");
        for (String permission : List.of("KILL_ALL_BACKGROUND_PROCESSES", "REAL_GET_TASKS", "GET_ACCOUNTS_PRIVILEGED"))
            assertWithMessage("Home asks for " + permission)
                    .that(manifest.contains("<uses-permission android:name=\"android.permission." + permission + "\"")).isTrue();
        assertWithMessage("free memory asks no force stop permission it never uses").that(manifest.contains("FORCE_STOP_PACKAGES")).isFalse();
    }
}
