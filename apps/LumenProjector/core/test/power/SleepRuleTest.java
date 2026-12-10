// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;

import org.lumen.projector.Family;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Host test of the one stock sleep or power off rule (power/SleepRule; stock PowerManagerService.getShutdownMode, the
 * evidence per family in each adapter's Family.sleepRule): the rule itself over a simulated boot, the unit's reads
 * through stubs, each family adapter's stock facts run through the same boot, and the wiring of the core hosts that
 * ask it (StandbyController, PowerPolicy, VendorSleep, Play6PowerKey; the MT9681 X50Sleep: the X50 host suite).
 * Run by test/power/run.sh:
 *   java ... SleepRuleTest GSI
 */
public final class SleepRuleTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL: " + what); }
    }

    /** A unit: the family's facts, Live, the property table and the setup flag; counts the property reads. */
    static final class Unit implements SleepRule.Inputs {
        SleepRule.Stock stock;
        boolean live, setup = true;
        Integer prop;
        int propReads;

        Unit(SleepRule.Stock s) { stock = s; }

        @Override public SleepRule.Stock stock() { return stock; }
        @Override public boolean live() { return live; }
        @Override public int prop(String name, int def) { propReads++; return prop == null ? def : prop; }
        @Override public boolean setupComplete() { return setup; }
    }

    /** One sleep and its wake: the answer of the sleep (asked {@code asks} times, as the hosts do). */
    static String sleep(SleepRule.Boot b, Unit u, int asks) {
        String first = b.decide(u);
        for (int i = 1; i < asks; i++) {
            String again = b.decide(u);
            if (first == null ? again != null : !first.equals(again)) return "CHANGED";
        }
        b.woke();
        return first;
    }

    /** The stock sequence of a boot with the family's facts: the 1st..14th sleep STR, the 15th and later power off. */
    static void stockBoot(String fam, SleepRule.Stock s) {
        SleepRule.Boot b = new SleepRule.Boot();
        Unit u = new Unit(s);
        boolean str = true;
        for (int n = 1; n < s.maxDefault; n++) str &= sleep(b, u, 3) == null;
        check(str, fam + ": the 1st to the " + (s.maxDefault - 1) + "th sleep of a boot stay STR (asked three times each)");
        String off = sleep(b, u, 3);
        check(off != null && off.contains("STR count " + s.maxDefault) && off.contains(s.maxProp),
                fam + ": the " + s.maxDefault + "th sleep powers off (" + off + ")");
        check(sleep(b, u, 1) != null && b.strCount() == s.maxDefault,
                fam + ": every later sleep of that boot too, the count no longer grows (" + b.strCount() + ")");
        check(u.propReads == 1, fam + ": the property is read once per boot, as stock (" + u.propReads + ")");
        SleepRule.Boot b2 = new SleepRule.Boot();
        Unit v = new Unit(s);
        v.setup = false;
        check(sleep(b2, v, 1) != null && b2.strCount() == 1, fam + ": setup not complete: the first sleep powers off, not counted");
        v.setup = true;
        check(sleep(b2, v, 1) == null && b2.strCount() == 2, fam + ": setup done: the next sleep is STR");
        SleepRule.Boot b3 = new SleepRule.Boot();
        Unit w = new Unit(s);
        w.live = true;
        w.setup = false;
        boolean never = true;
        for (int n = 0; n < 40; n++) never &= sleep(b3, w, 2) == null;
        check(never, fam + ": Lumen OS Live: never a power off (setup not complete, 40 sleeps)");
    }

    static String read(String gsi, String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(gsi, path)), StandardCharsets.UTF_8);
    }

    /** The body of the method that starts at {@code head} (to its closing brace at the method's indent). */
    static String body(String src, String head) {
        int i = src.indexOf(head);
        if (i < 0) return "";
        int lineStart = src.lastIndexOf('\n', i) + 1;
        String indent = src.substring(lineStart, i);
        int end = src.indexOf("\n" + indent + "}\n", i);
        return end < 0 ? src.substring(i) : src.substring(i, end);
    }

    public static void main(String[] a) throws Exception {
        String gsi = a[0];

        // ---- the rule (getShutdownMode's portable part)
        check(SleepRule.verdict(1, 15, true, "p") == null, "STR count 1 of 15: STR");
        check(SleepRule.verdict(14, 15, true, "p") == null, "STR count 14 of 15: STR");
        check(SleepRule.verdict(15, 15, true, "p") != null, "STR count 15 of 15: power off (strSuspendCnt >= strMaxCount)");
        check(SleepRule.verdict(1, 15, false, "p") != null, "setup not complete: power off");
        check(SleepRule.verdict(1, 0, true, "p") != null, "a limit of 0 (factory boards AA222 / AA233): every sleep powers off, as stock");
        check(SleepRule.verdict(1, -1, true, "p") != null, "a negative limit: every sleep powers off, as stock");
        check(SleepRule.verdict(2, 3, true, "p") == null && SleepRule.verdict(3, 3, true, "p") != null, "a limit of 3: the 3rd sleep");

        SleepRule.Stock xs = new SleepRule.Stock("persist.test.max", 15);
        SleepRule.Boot b = new SleepRule.Boot();
        Unit u = new Unit(xs);
        u.prop = 3;
        check(sleep(b, u, 1) == null && sleep(b, u, 1) == null && sleep(b, u, 1) != null, "property 3: the 3rd sleep of the boot powers off");
        b = new SleepRule.Boot();
        u = new Unit(xs);
        check(sleep(b, u, 1) == null, "property unset: the default (first sleep STR)");
        u.prop = 1;
        check(sleep(b, u, 1) == null && u.propReads == 1, "the property changed during the boot: stock reads it once at boot, nothing changes");
        b = new SleepRule.Boot();
        u = new Unit(null);
        u.setup = false;
        boolean none = true;
        for (int n = 0; n < 30; n++) none &= sleep(b, u, 1) == null;
        check(none && u.propReads == 0, "a family whose stock has no such rule: every sleep stays a sleep, nothing read");
        b = new SleepRule.Boot();
        u = new Unit(xs);
        String first = b.decide(u);
        b.decide(u);
        b.decide(u);
        check(first == null && b.strCount() == 2, "one sleep asked three times (STR request, vendor prepare, STR gate) counts once");
        b.woke();
        b.decide(u);
        check(b.strCount() == 3, "after the wake the next sleep counts again");

        // ---- the unit's reads (stubs: Family.sleepRule, SystemProperties, Settings.Secure)
        Context ctx = new Context();
        Family.STOCK = new SleepRule.Stock("persist.stub.max_str_cnt", 15);
        SystemProperties.P.clear();
        SystemProperties.P.put("persist.stub.max_str_cnt", "2");
        Settings.Secure.VALUES.put("user_setup_complete", 1);
        SleepRule.Inputs in = SleepRule.inputs(ctx);
        check(in.stock() == Family.STOCK && in.setupComplete() && !in.live() && in.prop("persist.stub.max_str_cnt", 15) == 2,
                "inputs: the family's facts, the setup flag, Live off, the property");
        SystemProperties.P.put("ro.gsid.image_running", "1");
        check(in.live(), "inputs: ro.gsid.image_running=1 is Lumen OS Live");
        SystemProperties.P.remove("ro.gsid.image_running");
        Settings.Secure.VALUES.put("user_setup_complete", 0);
        check(!in.setupComplete(), "inputs: user_setup_complete 0 = setup not complete");
        Settings.Secure.VALUES.remove("user_setup_complete");
        check(!in.setupComplete(), "inputs: user_setup_complete unset = not complete (stock default 0)");
        check(SleepRule.inputs(null).setupComplete(), "inputs: no context reads as complete (never a power off from a missing read)");
        Settings.Secure.VALUES.put("user_setup_complete", 1);
        check(SleepRule.decide(ctx) == null, "decide: the first sleep of the unit is STR");
        check(SleepRule.decide(ctx) == null, "decide: the same sleep asked again, the same answer");
        SleepRule.woke();
        check(SleepRule.decide(ctx) != null, "decide: the 2nd sleep with the unit's property 2 powers off");
        SleepRule.woke();

        // ---- every family adapter's stock facts (vendors/<vendor>/hal/<family>/.../Family.sleepRule), through the same
        // boot; the value in the code is the one its stock evidence quotes (the jadx line of getShutdownMode's limit)
        Pattern p = Pattern.compile("public static org\\.lumen\\.projector\\.power\\.SleepRule\\.Stock sleepRule\\(\\) \\{\\s*"
                + "return (null|new org\\.lumen\\.projector\\.power\\.SleepRule\\.Stock\\(\"([^\"]+)\", (\\d+)\\));");
        int families = 0, withRule = 0;
        java.util.List<java.nio.file.Path> adapters = new java.util.ArrayList<>();
        try (java.util.stream.Stream<java.nio.file.Path> w = Files.walk(Paths.get(gsi, "vendors"), 9)) {
            w.filter(f -> f.endsWith(Paths.get("src/org/lumen/projector/Family.java"))
                    && f.getParent().getParent().getParent().getParent().getParent().getParent().getFileName().toString().equals("hal"))
                    .sorted().forEach(adapters::add);
        }
        for (java.nio.file.Path f : adapters) {
            String fam = f.getParent().getParent().getParent().getParent().getParent().getFileName().toString();
            String src = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            families++;
            Matcher m = p.matcher(src);
            boolean found = m.find();
            check(found, fam + ": Family.sleepRule gives the stock facts (or null: its stock has no such rule)");
            if (!found) continue;
            String doc = src.substring(src.lastIndexOf("/**", m.start()), m.start());
            check(doc.contains("getShutdownMode") && doc.contains("strSuspendCnt") && doc.contains("sha256") && doc.matches("(?s).*:\\d+.*"),
                    fam + ": the stock evidence is named (getShutdownMode, strSuspendCnt, the jar's sha256, the lines)");
            String quoted = doc.replaceAll("\\s*\\*\\s*", " ");
            boolean stockHasIt = quoted.contains("strMaxCount = SystemProperties.getInt(");
            check(stockHasIt == (m.group(2) != null),
                    fam + ": the code gives the rule exactly when its stock evidence quotes getShutdownMode's limit");
            if (m.group(2) == null) continue;
            withRule++;
            SleepRule.Stock s = new SleepRule.Stock(m.group(2), Integer.parseInt(m.group(3)));
            check(quoted.contains("strMaxCount = SystemProperties.getInt(\"" + s.maxProp + "\", " + s.maxDefault + ")"),
                    fam + ": the code's limit " + s.maxProp + " " + s.maxDefault + " is the one the stock evidence quotes");
            stockBoot(fam, s);
        }
        check(families >= 4, "every family adapter answers (" + families + " found, " + withRule + " with the stock rule)");

        // ---- the wiring: one rule, asked where each host lets the projector go to STR
        String P = "apps/LumenProjector/core/src/org/lumen/projector/power/";
        String sc = read(gsi, P + "StandbyController.java");
        String dark = body(sc, "private static void goDark(String why) {");
        check(dark.indexOf("if (powerOffInsteadOfSleep(\"standby\")) return;") > 0
                && dark.indexOf("if (powerOffInsteadOfSleep(\"standby\")) return;") < dark.indexOf("sStrRequested = true;")
                && dark.indexOf("sStrRequested = true;") < dark.indexOf("SleepSource.goToSleep("),
                "StandbyController.goDark: the stock choice before the STR request and its vendor prepare");
        check(dark.indexOf("consumeRebootWhenOff") < dark.indexOf("powerOffInsteadOfSleep"), "goDark: the update restart first");
        String gate = body(sc, "static void onSleepGate(String why) {");
        check(gate.indexOf("if (powerOffInsteadOfSleep(why)) return;") > gate.indexOf("consumeRebootWhenOff")
                && gate.indexOf("if (powerOffInsteadOfSleep(why)) return;") < gate.indexOf("VendorSleep.maybeSend(")
                && gate.indexOf("if (b != null) {") < gate.indexOf("powerOffInsteadOfSleep"),
                "StandbyController.onSleepGate: a sleep Lumen did not start asks after the blockers and the update, before the prepare");
        String ask = body(sc, "static boolean powerOffInsteadOfSleep(String where) {");
        check(ask.contains("String off = SleepRule.decide(sApp);") && ask.contains("acquire(sHoldLock);")
                && ask.indexOf("acquire(sHoldLock);") < ask.indexOf("powerOffNow(")
                && ask.contains("sUpdateReboot || OtaStateReceiver.rebootWhenOffPending(sApp)) return false;"),
                "powerOffInsteadOfSleep: SleepRule, the CPU held, our power off; the update restart wins");
        check(body(sc, "static void onScreenOn() {").contains("SleepRule.woke();")
                && body(sc, "public static void exit(String why) {").contains("SleepRule.woke();"),
                "StandbyController: SCREEN_ON and a standby that ends awake end the sleep");
        check(read(gsi, P + "PowerPolicy.java").contains(
                "if (!StandbyController.powerOffInsteadOfSleep(\"before the sleep\")) VendorSleep.beforeSleep(c, StandbyController.strWouldBeAllowed());"),
                "PowerPolicy: every sleep Lumen starts (SleepSource) asks before the vendor prepare");
        String vs = read(gsi, P + "VendorSleep.java");
        check(body(vs, "static void maybeSend(").contains("if (app == null || StandbyController.poweringOff()) return;")
                && body(vs, "static void beforeSleep(").contains("if (app == null || StandbyController.poweringOff()) return;"),
                "VendorSleep: no STR prepare while the stock power off runs");
        String p6 = read(gsi, P + "Play6PowerKey.java");
        String p6sleep = body(p6, "static void sleep(Context app, String why) {");
        check(p6sleep.indexOf("String off = SleepRule.decide(app);") > p6sleep.indexOf("strBlocker(app)")
                && p6sleep.indexOf("String off = SleepRule.decide(app);") < p6sleep.indexOf("Lamp.off(\"before STR\"")
                && p6sleep.contains("halt(app, false, \"sleep: \" + off);"),
                "Play 6: its STR path asks before the lamp-off, a power off is the shared halt");
        check(body(p6, "private static void onScreenOff(Context c) {").contains("PowerActions.onSleep(c);")
                && body(p6, "static void onSleep(Context app) {").contains("String off = SleepRule.decide(app);")
                && body(p6, "private static void onScreenOn(Context c) {").contains("SleepRule.woke();"),
                "Play 6: a sleep it did not start asks at SCREEN_OFF, SCREEN_ON ends the sleep");
        // the MT9681 host and adapter (X50Sleep, Standby, LumenProjector.core): the X50 host suite (ProjectorTest)
        check(!Files.exists(Paths.get(gsi, "apps/core/lumen-menu/src/org/lumen/menu/SleepRule.java")),
                "the X50-only lumen-menu SleepRule is gone (one implementation)");
        String rule = read(gsi, P + "SleepRule.java");
        check(!rule.contains("persist.") && !rule.contains("15;") && !rule.contains("15)"),
                "the core rule names no vendor property or value: those are the families' data");

        System.out.println("SleepRuleTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
