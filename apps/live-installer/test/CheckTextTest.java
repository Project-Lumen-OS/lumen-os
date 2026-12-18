// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import org.lumen.icons.IconStatus;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * CheckText: every line the engine can write into the check report shows on screen as a string of this app, never as
 * the engine text. Run: java -Dgsi=GSI_DIR org.lumen.dsuinstall.CheckTextTest
 */
public final class CheckTextTest {
    private static int fails, oks;

    private static void ok(String what, boolean v) {
        if (v) oks++;
        else {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** The string names of the app: every res/values/strings*.xml. */
    private static Set<String> strings(Path app) throws Exception {
        Set<String> out = new LinkedHashSet<>();
        Pattern n = Pattern.compile("<string name=\"([a-z0-9_]+)\"");
        try (Stream<Path> s = Files.list(app.resolve("res/values"))) {
            for (Path f : (Iterable<Path>) s::iterator) {
                if (!f.getFileName().toString().startsWith("strings")) continue;
                Matcher m = n.matcher(read(f));
                while (m.find()) out.add(m.group(1));
            }
        }
        return out;
    }

    /** {level, id} of every report line Engine.java can add (both sides of a "cond ? A : B" level). */
    private static List<String[]> engineLines(String eng) {
        List<String[]> out = new ArrayList<>();
        Matcher m = Pattern.compile("add\\(p, \"([a-z_]+)\", ([^,]+),").matcher(eng);
        while (m.find()) {
            String lv = m.group(2);
            for (String[] w : new String[][] {{"OK", "0"}, {"WARN", "1"}, {"FAIL", "2"}, {"INFO", "3"}}) {
                if (Pattern.compile("\\b" + w[0] + "\\b").matcher(lv).find()) out.add(new String[] {w[1], m.group(1)});
            }
        }
        out.add(new String[] {"2", "internal"});                   // Engine: p.checks.add(new Check("internal", FAIL, ...))
        out.add(new String[] {"2", "report"});                     // InstallActivity.report(): no readable report
        return out;
    }

    /** The screen shows one line per text: the product and the config check both read det_firmware once. */
    static void screenLines() {
        String[] rep = {"0\tmodel\tG0111", "0\tproduct\tstock product dianapro", "0\tconfig\tthe stock vendor has",
                "0\teye\ton"};
        java.util.List<String[]> l = CheckText.screen(rep);
        int fw = 0;
        for (String[] f : l) if ("det_firmware".equals(f[1])) fw++;
        ok("screen: the firmware line once (product + config)", fw == 1 && l.size() == 3);
        ok("screen: report order kept", "det_model".equals(l.get(0)[1]) && "det_firmware".equals(l.get(1)[1])
                && "det_eye".equals(l.get(2)[1]));
        java.util.List<String[]> w = CheckText.screen(new String[]{"0\tproduct\tok", "1\tconfig\tnot readable"});
        ok("screen: the unusual line wins over the OK line of the same subject", w.size() == 1
                && "det_firmware_warn".equals(w.get(0)[1]) && "1".equals(w.get(0)[0]));
        java.util.List<String[]> f2 = CheckText.screen(new String[]{"2\tproduct\tx", "2\tconfig\ty"});
        ok("screen: every failed check keeps its own line", f2.size() == 2 && "chk_product".equals(f2.get(0)[1])
                && "chk_config".equals(f2.get(1)[1]));
        ok("screen: lines that are no report lines are skipped", CheckText.screen(new String[]{"junk", ""}).isEmpty());
    }

    public static void main(String[] a) throws Exception {
        screenLines();
        Path gsi = Paths.get(System.getProperty("gsi"));
        Path app = gsi.resolve("apps/live-installer");
        Set<String> names = strings(app);
        String eng = read(app.resolve("src/org/lumen/dsuinstall/Engine.java"));
        List<String[]> lines = engineLines(eng);
        ok("the engine lines were found (" + lines.size() + ")", lines.size() > 40);
        String[] texts = {"x", "Google services: yes, 23 files of MindTheGapps.zip checked",
                "Google services: inside this image", "Google services: no (can be chosen)",
                "no update pending, an XGIMI update for slot b was being prepared (x): installing replaces it",
                "Google services: not downloaded"};
        for (String[] l : lines) {
            for (String t : texts) {
                String k = CheckText.key(l[0], l[1], t);
                ok("level " + l[0] + " " + l[1] + " '" + t + "' -> " + k + " is a string of the app", names.contains(k));
                ok("level " + l[0] + " " + l[1] + ": never the engine text", !k.equals(t) && !k.contains(" "));
            }
        }
        for (String[] l : lines) {
            if (!"2".equals(l[0]) && !"google".equals(l[1])) {
                ok("level " + l[0] + " " + l[1] + " has a line of its own, not the catch-all",
                        !CheckText.key(l[0], l[1], "x").startsWith("det_other"));
            }
        }
        ok("trial on: det_dsu", "det_dsu".equals(CheckText.key("0", "dsu", "Lumen OS runs as a DSU try (dsu)")));
        ok("room: det_super", "det_super".equals(CheckText.key("0", "super", "room in super: 1874 MiB free")));
        ok("start settings: det_vbmeta", "det_vbmeta".equals(CheckText.key("0", "vbmeta", "vbmeta_b: flags 3")));
        ok("sound files: det_blobs", "det_blobs".equals(CheckText.key("0", "blobs", "11 codec and audio files")));
        ok("A/B block: det_misc", "det_misc".equals(CheckText.key("0", "misc", "A/B block: a: priority 15")));
        ok("product and config read the same", CheckText.key("0", "product", "x").equals(CheckText.key("0", "config", "x"))
                && CheckText.key("1", "product", "x").equals(CheckText.key("1", "config", "x")));
        ok("firmware version cleared vs check only", "det_revision".equals(CheckText.key("0", "revision", "x"))
                && "det_revision_info".equals(CheckText.key("3", "revision", "x")));
        ok("Google: yes / inside / no", "det_google_yes".equals(CheckText.key("0", "google", texts[1]))
                && "det_google_inside".equals(CheckText.key("0", "google", texts[2]))
                && "det_google_no".equals(CheckText.key("0", "google", texts[3]))
                && "det_google_yes".equals(CheckText.key("3", "google", "Google services: yes (the add-on is built at check time)")));
        ok("an unfinished update vs an unknown state", "det_ota_replaced".equals(CheckText.key("1", "ota", texts[4]))
                && "det_ota_warn".equals(CheckText.key("1", "ota", "no update pending (unknown)"))
                && "det_ota".equals(CheckText.key("0", "ota", "no update pending (none)")));
        ok("the old owner line has no text of its own (no switch any more)", "det_other".equals(CheckText.key("3", "owner", "real install switched on")));
        ok("no engine line of the old maintainer switch", !Pattern.compile("add\\(p, \"owner\"").matcher(eng).find());
        ok("a failed check: chk_<id>", "chk_super".equals(CheckText.key("2", "super", "x"))
                && "chk_eye".equals(CheckText.key("2", "eye", "eye protection is off")));
        ok("super: no room vs a table the check does not know",
                "chk_super_room".equals(CheckText.failKey("super", "no plan for slot b: no free region of 1090805760 bytes in super for system (12 MiB free)"))
                && "chk_super_room".equals(CheckText.failKey("super", "no plan for slot b: group group_oem_b would hold 5000 bytes > maximum 4000"))
                && "chk_super".equals(CheckText.failKey("super", "no plan for slot b: source partition odm_a is not in this projector's profile"))
                && "chk_super".equals(CheckText.failKey("super", "cannot read the LP metadata of super: no LP geometry (magic 0x00000000)")));
        ok("a failed Google check by its cause", "chk_google_missing".equals(CheckText.failKey("google", texts[5]))
                && "chk_google_bad".equals(CheckText.failKey("google", "sha256 differs"))
                && "google_fixed_off".equals(CheckText.failKey("google", "this image cannot add them"))
                && "google_fixed_on".equals(CheckText.failKey("google", "they cannot be left out"))
                && "chk_google_channel".equals(CheckText.failKey("google", "no update channel for Google services"))
                && "chk_google".equals(CheckText.failKey("google", "x")));
        // the gate text (InstallActivity.gateText): refused, update first, a trial only, check only (review F2, F10)
        List<String> none = new ArrayList<>(), v64 = new ArrayList<>();
        v64.add("1.2.64");
        ok("gate: refused", "gate_refuse".equals(CheckText.gateKey("refuse", v64)) && "gate_refuse".equals(CheckText.gateKey("refuse", none)));
        ok("gate: dry with a version that installs = update first", "gate_dry".equals(CheckText.gateKey("dry", v64)));
        ok("gate: dry without any = a trial only", "gate_trial".equals(CheckText.gateKey("dry", none)));
        ok("gate: anything else = check only", "plan_only".equals(CheckText.gateKey("", v64)) && "plan_only".equals(CheckText.gateKey("live", none)));
        for (String g : new String[] {"refuse", "dry", "", "live"})
            for (List<String> v : java.util.Arrays.asList(none, v64))
                ok("gate " + g + " " + v + " is a string of the app", names.contains(CheckText.gateKey(g, v)));
        // the help code of a failure screen (review F5): numbers only, every failure the engine can name has one
        Matcher sm = Pattern.compile("STEPS = \\{([^}]*)\\}").matcher(eng);
        List<String> steps = new ArrayList<>();
        if (sm.find()) for (Matcher q = Pattern.compile("\"([a-z_]+)\"").matcher(sm.group(1)); q.find(); ) steps.add(q.group(1));
        ok("the engine steps were found (" + steps.size() + ")", steps.size() > 10 && steps.get(6).equals("system"));
        ok("help code: writing Lumen OS, a read or write error", "07-14".equals(CheckText.helpCode(steps, "system", "io")));
        ok("help code: unknown step and rule", "00-00".equals(CheckText.helpCode(steps, "", "")) && "00-00".equals(CheckText.helpCode(steps, "x", "y")));
        ok("help code: a stopped installer screen", "07-15".equals(CheckText.helpCode(steps, "system", "stale")));
        ok("help code: only digits", CheckText.helpCode(steps, "activate", "activate").matches("[0-9]{2}-[0-9]{2}"));
        Matcher fm = Pattern.compile("new Failure\\(\"([a-z_]+)\"").matcher(eng);
        int fails0 = 0;
        while (fm.find()) {
            fails0++;
            ok("the failure " + fm.group(1) + " has a help number", CheckText.FAILS.contains(fm.group(1)));
        }
        ok("the engine failures were found (" + fails0 + ")", fails0 > 20);
        ok("help numbers are unique", new LinkedHashSet<>(CheckText.FAILS).size() == CheckText.FAILS.size());
        ok("the help line is a string", names.contains("det_help_code"));
        ok("an unreadable report: chk_internal", "chk_internal".equals(CheckText.key("2", "report", "x")));
        ok("an unknown check: the catch-all of its level", "det_other".equals(CheckText.key("0", "new_check", "x"))
                && "det_other".equals(CheckText.key("3", "new_check", "x"))
                && "det_other_warn".equals(CheckText.key("1", "new_check", "x")));
        ok("marks: done, unusual, failed, note", CheckText.mark("0") == IconStatus.DONE && CheckText.mark("1") == IconStatus.WARN
                && CheckText.mark("2") == IconStatus.FAILED && CheckText.mark("3") == IconStatus.INFO);
        ok("report lines: level 0..3, three fields", CheckText.parse("0\tdsu\tLumen OS runs") != null
                && CheckText.parse("4\tdsu\tx") == null && CheckText.parse("0\tdsu") == null
                && CheckText.parse("WOULD: write") == null && "x\ty".equals(CheckText.parse("3\tpower\tx\ty")[2]));
        ok("the catch-alls are strings", names.contains(CheckText.OTHER) && names.contains(CheckText.OTHER_WARN)
                && names.contains(CheckText.FAIL_OTHER) && names.contains("det_saved") && names.contains("det_stopped_at"));
        System.out.println("CheckTextTest: " + oks + " ok, " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
