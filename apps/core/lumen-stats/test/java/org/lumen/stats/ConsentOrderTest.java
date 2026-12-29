// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.privacy.OlderImage;
import org.lumen.privacy.StatisticsConsent;
import org.lumen.report.ReportProbe;

/**
 * Start orders against the shared statistics switch. The old opt-outs live in the sandboxes of the apps
 * that wrote them (lumen_stats/on, lumen_report/auto, the updater's own file), so each app can import only its own.
 * Every order of the installed apps x every old opt-out source x a sender in every app: the sender goes through the
 * real Post gate to a local server that counts the POSTs. Nothing may be sent while any opt-out exists, and a build
 * without one may send only once the last installed app has started.
 */
final class ConsentOrderTest {
    // the image's list (ro.lumen.stats.apps, image data): the updater and the projector apps; HOST stands for a second
    // projector app under another package id
    private static final String UPDATER = "org.lumen.updater", CORE = "org.lumen.projector", HOST = "org.lumen.family.projector";
    private static final String[][] SOURCES = {
        {UPDATER, "ota/stats"}, {CORE, "lumen_stats/on"}, {CORE, "lumen_report/auto"},
        {HOST, "lumen_stats/on"}, {HOST, "lumen_report/auto"}};

    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(String.valueOf(got)).isEqualTo(String.valueOf(want));
    }

    private final AtomicInteger posts = new AtomicInteger();
    private final byte[] body = "{\"v\":4}".getBytes(StandardCharsets.UTF_8);
    private HttpServer srv;
    private String url;

    /** A local server that counts the POSTs, and a projector where nothing is stored. */
    @BeforeEach void aFreshProjector() throws Exception {
        srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/lumen/v1/ping", ex -> {
            ex.getRequestBody().readAllBytes();
            posts.incrementAndGet();
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        srv.start();
        url = "http://127.0.0.1:" + srv.getAddress().getPort() + "/lumen/v1/ping";
        Settings.Global.VALUES.clear();
        Settings.Secure.VALUES.clear();
        SystemProperties.VALUES.clear();
        Context.INSTALLED.clear();
    }

    @AfterEach void noServer() { srv.stop(0); }

    @Test void everyOrderOfTheAppsAndEveryOldOptOut() throws Exception {
        List<List<String>> builds = List.of(List.of(UPDATER, CORE, HOST), List.of(UPDATER, CORE), List.of(CORE, HOST), List.of(UPDATER, HOST));
        for (List<String> build : builds) {
            for (List<String> order : orders(build)) {
                List<String[]> cases = new ArrayList<>();
                cases.add(null);   // no old opt-out anywhere
                for (String[] s : SOURCES) if (build.contains(s[0])) cases.add(s);
                for (String[] source : cases) {
                    String what = order + (source == null ? " no opt-out" : " opt-out " + source[0] + " " + source[1]);
                    Settings.Global.VALUES.clear();
                    SystemProperties.VALUES.clear();
                    // the image lists exactly the apps it ships
                    list(build.toArray(new String[0]));
                    Context.INSTALLED.clear();
                    Context.INSTALLED.addAll(build);
                    posts.set(0);
                    List<Context> apps = new ArrayList<>();
                    for (String pkg : order) {
                        Context c = new Context();
                        c.packageName = pkg;
                        if (source != null && source[0].equals(pkg)) c.preferences.put(source[1], false);
                        apps.add(c);
                    }
                    int sentBeforeLast = 0;
                    // each app starts; its sender fires at once (the Post gate asks the shared switch)
                    for (int i = 0; i < apps.size(); i++) {
                        Context c = apps.get(i);
                        Post.first(new String[] {url}, body, 2000, true, u -> StatisticsConsent.on(c));
                        if (i < apps.size() - 1) sentBeforeLast = posts.get();
                    }
                    if (source != null) {
                        eq(what + ": nothing sent while an opt-out exists", 0, posts.get());
                    } else {
                        eq(what + ": nothing sent before the last installed app has started", 0, sentBeforeLast);
                        eq(what + ": sent once the last app has finalised", 1, posts.get());
                    }
                    // the next round of every sender, and a repeated boot
                    for (Context c : apps) Post.first(new String[] {url}, body, 2000, true, u -> StatisticsConsent.on(c));
                    for (Context c : apps) eq(what + ": every app reads the one answer", source == null, StatisticsConsent.on(c));
                    eq(what + ": later sends", source == null ? 1 + apps.size() : 0, posts.get());
                }
            }
        }
    }

    @Test void theMigrationNeverOverwritesAChoice() {
        Settings.Global.VALUES.clear();
        list(UPDATER, CORE, HOST);   // all three are participants here: only a listed app may send
        Context.INSTALLED.addAll(Arrays.asList(UPDATER, CORE, HOST));
        Context upd = new Context(), core = new Context();
        upd.packageName = UPDATER;
        core.packageName = CORE;
        core.preferences.put("lumen_stats/on", false);
        eq("explicit on", true, StatisticsConsent.set(upd, true));
        eq("explicit on survives an old opt-out", true, StatisticsConsent.on(core));
        Settings.Global.VALUES.clear();
        Context.INSTALLED.addAll(Arrays.asList(UPDATER, CORE, HOST));
        eq("explicit off", true, StatisticsConsent.set(upd, false));
        Context host = new Context();
        host.packageName = HOST;
        eq("explicit off survives the end of the migration", false, StatisticsConsent.on(host));
    }

    /** A report counts its projector only while the statistics are on. The user may still send one without that. */
    @Test void aReportSaysItsProjectorOnlyWithTheStatistics() {
        image(CORE, CORE);
        SystemProperties.VALUES.put("ro.serialno", "TESTSN000001");
        SystemProperties.VALUES.put("ro.boot.xgimi.modelname", "G0111");
        eq("on: the unit, as UNIT_ID.md has it for this serial", "7175", ReportProbe.unit(app(CORE)));
        StatisticsConsent.set(app(CORE), false);
        eq("off", "", ReportProbe.unit(app(CORE)));
        StatisticsConsent.set(app(CORE), true);
        SystemProperties.VALUES.remove("ro.boot.xgimi.modelname");
        eq("a projector whose model nobody knows", "", ReportProbe.unit(app(CORE)));
    }

    /** The question of the first setup: what it shows is no answer yet, and a refusal is never shown as a yes. */
    @Test void theQuestionShowsWhatHolds() {
        image(UPDATER + "," + CORE, UPDATER, CORE);
        eq("the updater has not looked yet", false, StatisticsConsent.on(app(CORE)));
        eq("nobody has refused: on", true, StatisticsConsent.offered(app(CORE)));
        eq("to show it is no choice", null, StatisticsConsent.chosen(app(CORE)));
        StatisticsConsent.on(app(UPDATER));
        eq("both have looked", true, StatisticsConsent.offered(app(CORE)) && StatisticsConsent.on(app(CORE)));
        StatisticsConsent.set(app(CORE), false);
        eq("the user's no", false, StatisticsConsent.offered(app(CORE)));
        StatisticsConsent.set(app(CORE), true);
        eq("the user's yes", true, StatisticsConsent.offered(app(CORE)));

        for (boolean checked : new boolean[] {false, true}) {
            image(UPDATER + "," + CORE, UPDATER, CORE);
            Context updater = app(UPDATER);
            updater.preferences.put("ota/stats", false);
            eq("an old no of the updater", false, StatisticsConsent.on(updater));
            if (checked) StatisticsConsent.on(app(CORE));
            eq("is shown as a no, both have looked: " + checked, false, StatisticsConsent.offered(app(CORE)));

            image(UPDATER + "," + CORE, UPDATER, CORE);
            SystemProperties.VALUES.put("persist.lumen.choice.stats", "0");
            if (checked) StatisticsConsent.on(app(UPDATER));
            eq("a no from Lumen OS Live, both have looked: " + checked, false, StatisticsConsent.offered(app(CORE)));
        }
        image(null, CORE);
        OlderImage.updater(OlderImage.Updater.NONE);
        image("!", CORE);
        eq("an image that sends nothing", false, StatisticsConsent.offered(app(CORE)));
        OlderImage.updater(null);
    }

    /** An empty key is no choice either; an app the image does not list imports its own stores but stores no default. */
    @Test void anAppThatTheImageDoesNotList() {
        list(UPDATER, CORE, HOST);
        Context.INSTALLED.addAll(Arrays.asList(UPDATER, CORE, HOST));
        Settings.Global.VALUES.put("lumen_statistics", "");
        Context other = new Context();
        other.packageName = "org.lumen.store";
        eq("empty key: off", false, StatisticsConsent.on(other));
        eq("a stranger imports its own stores", "1", Settings.Global.VALUES.get("lumen_statistics_checked_org.lumen.store"));
        eq("a stranger finalises nothing", null, Settings.Global.VALUES.get("lumen_statistics_default"));
    }

    @Test void theChoiceFromLumenOsLiveIsTheDefaultOfAFinishedMigration() {
        Settings.Global.VALUES.clear();
        SystemProperties.VALUES.clear();
        list(CORE);
        Context.INSTALLED.clear();
        Context.INSTALLED.add(CORE);
        SystemProperties.VALUES.put("persist.lumen.choice.stats", "0");
        Context only = new Context();
        only.packageName = CORE;
        eq("carried off is the default", false, StatisticsConsent.on(only));
        eq("carried off is stored as the default", "0", Settings.Global.VALUES.get("lumen_statistics_default"));
        eq("the migration never writes the user's key", null, Settings.Global.VALUES.get("lumen_statistics"));
    }

    @Test void theListDecidesByExactNames() {
        // a look-alike package that never starts does not hold the migration
        Settings.Global.VALUES.clear();
        SystemProperties.VALUES.clear();
        list(UPDATER, CORE);
        Context.INSTALLED.clear();
        Context.INSTALLED.addAll(Arrays.asList(UPDATER, CORE, "org.lumen.other.projector"));
        eq("look-alike: the updater checks", false, StatisticsConsent.on(app(UPDATER)));
        eq("look-alike: the projector app ends the migration", true, StatisticsConsent.on(app(CORE)));
        eq("look-alike: the property is the list", "[org.lumen.updater, org.lumen.projector]", StatisticsConsent.apps());
        // an installed app the image does not list: its own old opt-out still counts (a refusal anywhere is off)
        Settings.Global.VALUES.clear();
        list(UPDATER);
        eq("a list of one", "[org.lumen.updater]", StatisticsConsent.apps());
        eq("only the listed app: on", true, StatisticsConsent.on(app(UPDATER)));
        Context unlisted = app(CORE);
        unlisted.preferences.put("lumen_report/auto", false);
        eq("an unlisted app with an old opt-out: off", false, StatisticsConsent.on(unlisted));
        eq("its refusal turns the listed app off too", false, StatisticsConsent.on(app(UPDATER)));
    }

    /** No list, an empty one or one that is not fully a list of package ids: fail closed, nothing is stored, only the user's own choice is. */
    @Test void withoutAValidListNothingIsSentOrStored() throws Exception {
        for (String prop : new String[] {null, "", " , ", ",", UPDATER + ",", UPDATER + ",,", " " + UPDATER,
                UPDATER + ", " + CORE, UPDATER + ",!invalid!", UPDATER + ",org", UPDATER + ",org..lumen", "1org.lumen.x",
                UPDATER + ";" + CORE}) {
            String what = "list " + (prop == null ? "missing" : "'" + prop + "'") + ": ";
            Settings.Global.VALUES.clear();
            SystemProperties.VALUES.clear();
            if (prop != null) list(prop);
            posts.set(0);
            for (String pkg : List.of(UPDATER, CORE)) {
                Context c = app(pkg);
                eq(what + pkg + " off", false, StatisticsConsent.on(c));
                Post.first(new String[] {url}, body, 2000, true, u -> StatisticsConsent.on(c));
            }
            eq(what + "nothing sent", 0, posts.get());
            eq(what + "not a list", null, StatisticsConsent.apps());
            // without the list at all Lumen Core takes the image for an older one and keeps its own books (older())
            eq(what + "no default stored", prop == null || prop.isEmpty() ? "1" : null, Settings.Global.VALUES.get("lumen_statistics_default"));
            eq(what + "no marker", null, Settings.Global.VALUES.get("lumen_statistics_checked_" + UPDATER));
            eq(what + "the user's own choice is stored", true, StatisticsConsent.set(app(CORE), true));
            // no valid list: no app is a declared participant, so even the user's on sends nothing
            eq(what + "the user's own choice alone sends nothing", false, StatisticsConsent.on(app(UPDATER)));
        }
    }

    /**
     * An installed app that never starts: off while it may still check; the migration ends as off after the bound
     * (boots or uptime) and the others stop waiting for it; its late check stores the default; a choice always stands.
     */
    @Test void anAppThatNeverStarts() {
        for (String way : new String[] {"boots", "uptime"}) {
            Settings.Global.VALUES.clear();
            SystemProperties.VALUES.clear();
            list(UPDATER, CORE);
            Context.INSTALLED.clear();
            Context.INSTALLED.addAll(Arrays.asList(UPDATER, CORE));
            Settings.Global.VALUES.put("boot_count", "5");
            android.os.SystemClock.elapsed = 60_000;
            String what = "bound by " + way + ": ";
            eq(what + "the updater checks, the projector app never starts", false, StatisticsConsent.on(app(UPDATER)));
            eq(what + "the wait starts", "5:60000", Settings.Global.VALUES.get("lumen_statistics_since"));
            if (way.equals("boots")) {
                Settings.Global.VALUES.put("boot_count", "6");
                android.os.SystemClock.elapsed = 30_000;
                eq(what + "one boot later: still waiting, off", false, StatisticsConsent.on(app(UPDATER)));
                eq(what + "one boot later: not ended", null, Settings.Global.VALUES.get("lumen_statistics_default"));
                Settings.Global.VALUES.put("boot_count", "7");
            } else {
                android.os.SystemClock.elapsed = 60_000 + 24L * 3600_000 - 1;
                eq(what + "just under a day: still waiting, off", false, StatisticsConsent.on(app(UPDATER)));
                eq(what + "just under a day: not ended", null, Settings.Global.VALUES.get("lumen_statistics_default"));
                android.os.SystemClock.elapsed = 60_000 + 24L * 3600_000;
            }
            eq(what + "after the bound: off", false, StatisticsConsent.on(app(UPDATER)));
            eq(what + "the migration has ended (off)", "w", Settings.Global.VALUES.get("lumen_statistics_default"));
            android.content.pm.PackageManager.asked = 0;
            eq(what + "ended: off for every sender", false, StatisticsConsent.on(app(UPDATER)));
            eq(what + "ended: nobody waits for the missing app any more", 0, android.content.pm.PackageManager.asked);
            eq(what + "the user's key is untouched", null, Settings.Global.VALUES.get("lumen_statistics"));
            // the missing app starts at last: its own first ask imports its stores and stores the default
            Context late = app(CORE);
            if (way.equals("uptime")) late.preferences.put("lumen_report/auto", false);
            boolean optOut = way.equals("uptime");
            eq(what + "the late app's check", !optOut, StatisticsConsent.on(late));
            eq(what + "the default after the late check", "1", Settings.Global.VALUES.get("lumen_statistics_default"));
            eq(what + "the updater reads the same answer", !optOut, StatisticsConsent.on(app(UPDATER)));
            // a choice made while waiting wins over everything the migration stores
            eq(what + "the user's choice", true, StatisticsConsent.set(app(UPDATER), optOut));
            eq(what + "the user's choice stands", optOut, StatisticsConsent.on(app(CORE)));
        }
        Settings.Global.VALUES.remove("boot_count");
        android.os.SystemClock.elapsed = 0;
    }

    /**
     * The real senders (StatsClient's ping, ReportSender's automatic crash, ANR and boot reports) against a counting
     * transport: the reviewer's cases send nothing at all; the same senders do send once every fact holds.
     */
    @Test void theRealSendersFollowEveryFact() throws Exception {
        String none = "ping=0 crash=0 anr=0 boot=0", all = "ping=1 crash=1 anr=1 boot=1";
        try (RealSenders s = new RealSenders()) {
            // every fact holds: the harness sees each send (else the zeros below would prove nothing)
            image(UPDATER + "," + CORE, UPDATER, CORE);
            eq("sends: the projector app checks", false, StatisticsConsent.on(app(UPDATER)));
            eq("sends: every fact holds", true, StatisticsConsent.on(app(CORE)));
            eq("sends: every sender goes out", all, s.send(app(UPDATER)));
            // a malformed list while the installed projector app has not imported its refusal
            image(UPDATER + ",!invalid!", UPDATER, CORE);
            Context core = app(CORE);
            core.preferences.put("lumen_stats/on", false);
            eq("sends: a malformed entry", none, s.send(app(UPDATER)));
            // the same with the stored default and markers of an earlier, well-formed list
            image(UPDATER + ",!invalid!", UPDATER, CORE);
            stale(UPDATER, CORE);
            eq("sends: a malformed entry beats a stored default", none, s.send(app(UPDATER)));
            // a listed package that is not installed, also with a stored default and markers
            image(UPDATER + "," + CORE, UPDATER);
            eq("sends: a listed package missing", none, s.send(app(UPDATER)));
            image(UPDATER + "," + CORE, UPDATER);
            stale(UPDATER, CORE);
            eq("sends: a listed package missing beats a stored default", none, s.send(app(UPDATER)));
            // no property, or an empty one, with a stored default of 1
            for (String prop : new String[] {null, ""}) {
                image(prop, UPDATER, CORE);
                stale(UPDATER, CORE);
                eq("sends: list " + (prop == null ? "missing" : "empty") + ", stored default 1", none, s.send(app(UPDATER)));
            }
            // a listed app that has not imported its stores yet
            image(UPDATER + "," + CORE, UPDATER, CORE);
            eq("sends: a listed app has not checked", none, s.send(app(UPDATER)));
            // a stored default of 1 while a listed app has no marker (its data was cleared), or holds an old refusal
            // marker of an earlier build that wrote no refusal key
            image(UPDATER + "," + CORE, UPDATER, CORE);
            stale(UPDATER);
            eq("sends: a stored default, a listed app without its marker", none, s.send(app(UPDATER)));
            image(UPDATER + "," + CORE, UPDATER, CORE);
            stale(UPDATER);
            Settings.Global.VALUES.put("lumen_statistics_checked_" + CORE, "0:7d0c1a52-0000-4000-8000-000000000000");
            eq("sends: a stored default, a listed app's refusal marker", none, s.send(app(UPDATER)));
            // a refusal anywhere: the listed projector app's, or an app the image does not list
            image(UPDATER + "," + CORE, UPDATER, CORE);
            core = app(CORE);
            core.preferences.put("lumen_report/auto", false);
            StatisticsConsent.on(core);
            eq("sends: the projector app's old opt-out", none, s.send(app(UPDATER)));
            image(UPDATER, UPDATER, CORE);
            core = app(CORE);
            core.preferences.put("lumen_report/auto", false);
            StatisticsConsent.on(core);
            eq("sends: an unlisted app's old opt-out", none, s.send(app(UPDATER)));
            // the choice carried in from Lumen OS Live is off
            image(UPDATER + "," + CORE, UPDATER, CORE);
            SystemProperties.VALUES.put("persist.lumen.choice.stats", "0");
            StatisticsConsent.on(app(CORE));
            eq("sends: carried off", none, s.send(app(UPDATER)));
            // the user's explicit choice decides both ways
            image(UPDATER + "," + CORE, UPDATER, CORE);
            StatisticsConsent.on(app(CORE));
            eq("sends: explicit off", true, StatisticsConsent.set(app(CORE), false));
            eq("sends: explicit off", none, s.send(app(UPDATER)));
            eq("sends: explicit on", true, StatisticsConsent.set(app(CORE), true));
            eq("sends: explicit on", all, s.send(app(UPDATER)));
            // a sender the image does not list (sources copied in without the module declaration): it never sends,
            // before or after importing its old refusal, whatever the listed apps' state or the user's choice
            image(CORE, UPDATER, CORE);
            eq("sends: the listed app alone ends the migration", true, StatisticsConsent.on(app(CORE)));
            Context upd = app(UPDATER);
            upd.preferences.put("lumen_stats/on", false);
            eq("sends: an unlisted sender, its refusal not imported", none, s.send(upd));
            image(CORE, UPDATER, CORE);
            eq("sends: the listed app ends the migration", true, StatisticsConsent.on(app(CORE)));
            eq("sends: an unlisted sender without any refusal", none, s.send(app(UPDATER)));
            eq("sends: the listed app still sends", all, s.send(app(CORE)));
            eq("sends: explicit on", true, StatisticsConsent.set(app(CORE), true));
            eq("sends: an unlisted sender after an explicit on", none, s.send(app(UPDATER)));
            image(UPDATER + "," + CORE, UPDATER, CORE, HOST);
            stale(UPDATER, CORE, HOST);
            eq("sends: explicit on", true, StatisticsConsent.set(app(CORE), true));
            eq("sends: an unlisted look-alike after an explicit on", none, s.send(app(HOST)));
            for (String prop : new String[] {null, "", UPDATER + ",!invalid!"}) {
                image(prop, UPDATER, CORE);
                stale(UPDATER, CORE);
                Settings.Global.VALUES.put("lumen_statistics", "1");
                eq("sends: explicit on, list " + prop, none, s.send(app(UPDATER)));
            }
            // an OTA from an older Lumen: the latest explicit choice wins. The old stores hold no time; a choice made
            // in the installed system came after the one carried in from Lumen OS Live; among the installed system's
            // apps a refusal wins over an on. Each app's first ask at boot imports its own old store.
            String L = UPDATER + "," + CORE;
            eq("upgrade: Live refused, then on in the system", all, upgrade(s, L, "0", UPDATER + " ota/stats=true"));
            eq("upgrade: Live refused, then on in the projector app", all, upgrade(s, L, "0", CORE + " lumen_stats/on=true"));
            eq("upgrade: Live on, then refused in the system", none, upgrade(s, L, "1", CORE + " lumen_report/auto=false"));
            eq("upgrade: Live refused only", none, upgrade(s, L, "0"));
            eq("upgrade: on in one app, refused in another", none,
                    upgrade(s, L, null, UPDATER + " ota/stats=true", CORE + " lumen_stats/on=false"));
            eq("upgrade: on and refused in one app's stores", none,
                    upgrade(s, L, "0", CORE + " lumen_stats/on=true", CORE + " lumen_report/auto=false"));
            eq("upgrade: Live refused, on in the system, refused in an unlisted app", none,
                    upgrade(s, L + "," + HOST, "0", UPDATER + " ota/stats=true", HOST + " lumen_stats/on=false"));
            eq("upgrade: Live refused, on only in an app the image does not list", none,
                    upgrade(s, CORE, "0", UPDATER + " ota/stats=true"));
            eq("upgrade: no old data, Live on", all, upgrade(s, L, "1"));
            // the carried-in choice is read again at each ask: off after the migration stored on is off
            SystemProperties.VALUES.put("persist.lumen.choice.stats", "0");
            eq("upgrade: no old data, Live off read again", none, s.send(app(UPDATER)));
            // no data yet: no listed app has imported its stores (only the sender asked)
            image(L, UPDATER, CORE);
            SystemProperties.VALUES.put("persist.lumen.choice.stats", "1");
            Context fresh = app(UPDATER);
            fresh.preferences.put("ota/stats", true);
            eq("upgrade: no data imported yet", none, s.send(fresh));
            // the migrated on stays the user's to change
            upgrade(s, L, "0", UPDATER + " ota/stats=true");
            eq("upgrade: an explicit off after the migration", true, StatisticsConsent.set(app(CORE), false));
            eq("upgrade: an explicit off after the migration", none, s.send(app(UPDATER)));
            // and an unlisted sender still never sends after an upgrade that turned it on
            upgrade(s, CORE, "0", CORE + " lumen_stats/on=true");
            eq("upgrade: the listed app sends", all, s.send(app(CORE)));
            eq("upgrade: an unlisted sender after an upgrade on", none, s.send(app(UPDATER)));
        }
        Settings.Secure.VALUES.clear();
    }

    /**
     * A device after an OTA from an older Lumen: the image's LIST, every listed app and HOST installed, Live's carried
     * choice LIVE (null: none), the old store values OLD ("package file/key=true|false"); every installed app asks
     * once (its first ask at boot imports its own old store), then the first listed app's senders send.
     */
    private static String upgrade(RealSenders s, String list, String live, String... old) throws Exception {
        image(list, UPDATER, CORE, HOST);
        if (live != null) SystemProperties.VALUES.put("persist.lumen.choice.stats", live);
        for (String pkg : new String[] {UPDATER, CORE, HOST}) {
            Context c = app(pkg);
            for (String o : old) {
                String[] w = o.split("[ =]");
                if (w[0].equals(pkg)) c.preferences.put(w[1], Boolean.parseBoolean(w[2]));
            }
            StatisticsConsent.on(c);
        }
        for (String pkg : new String[] {UPDATER, CORE}) StatisticsConsent.on(app(pkg));   // the second boot's asks
        return s.send(app(list.split(",")[0]));   // the first listed app's senders
    }

    /** A fresh device: the image's list (null: none), the installed packages. */
    private static void image(String list, String... installed) {
        Settings.Global.VALUES.clear();
        SystemProperties.VALUES.clear();
        if (list != null) SystemProperties.VALUES.put(StatisticsConsent.APPS_PROP, list);
        Context.INSTALLED.clear();
        Context.INSTALLED.addAll(Arrays.asList(installed));
    }

    /** What a finished migration of an earlier image left: the default 1 and every app's marker 1. */
    private static void stale(String... apps) {
        Settings.Global.VALUES.put("lumen_statistics_default", "1");
        for (String app : apps) Settings.Global.VALUES.put("lumen_statistics_checked_" + app, "1");
    }

    /** The image's ro.lumen.stats.apps (the recipe writes it from stats_apps_prop.txt). */
    private static void list(String... pkgs) {
        SystemProperties.VALUES.put(StatisticsConsent.APPS_PROP, String.join(",", pkgs));
    }

    /** Lumen Core from the Store in an image from before the list, whose updater has a switch of its own. */
    @Test void lumenCoreInAnOlderImage() {
        List<Boolean> told = new ArrayList<>();
        OlderImage.teller(told::add);
        for (String core : new String[] {CORE, HOST}) {
            for (OlderImage.Updater u : OlderImage.Updater.values()) {
                String what = "older image, " + core + ", updater " + u + ": ";
                image(null, UPDATER, core);
                OlderImage.updater(u);
                boolean agrees = u == OlderImage.Updater.NONE || u == OlderImage.Updater.ON;
                eq(what + "the default holds only if the updater was not switched off", agrees, StatisticsConsent.on(app(core)));
                eq(what + "every other app stays off", false, StatisticsConsent.on(app(UPDATER)));
                eq(what + "the switch shows an updater that pings", u == OlderImage.Updater.ON, OlderImage.updaterOn());
                eq(what + "the user's on", true, StatisticsConsent.set(app(core), true) && StatisticsConsent.on(app(core)));
                eq(what + "the user's off", true, StatisticsConsent.set(app(core), false) && !StatisticsConsent.on(app(core)));
                image(null, UPDATER, core);
                Context c = app(core);
                c.preferences.put("lumen_report/auto", false);
                eq(what + "an old opt-out of Lumen Core counts", false, StatisticsConsent.on(c));
                told.clear();
                OlderImage.choose(app(CORE), false);
                eq(what + "off reaches the updater", u == OlderImage.Updater.NONE ? "[]" : "[false]", told);
                eq(what + "and the switch follows at once", false, OlderImage.updaterOn());
            }
        }
        // the updater's answer corrects what was only told
        image(null, UPDATER, CORE);
        OlderImage.updater(OlderImage.Updater.ON);
        OlderImage.choose(app(CORE), false);
        OlderImage.updater(OlderImage.Updater.ON);
        eq("older image: an updater that did not take the off still shows", true, OlderImage.updaterOn());
        // an image with the list: nothing of this
        list(UPDATER, CORE);
        told.clear();
        OlderImage.choose(app(CORE), true);
        eq("newer image: nothing is told", "[]", told);
        eq("newer image: the updater's own switch is not asked", false, OlderImage.updaterOn());
        eq("newer image: a list that cannot be read is no older image", false, malformed());
        for (String no : new String[] {null, "", "org.lumen.updater", "org.lumen.projectorx", "org.lumen.a.b.projector", "com.lumen.projector"}) {
            eq("no Lumen Core: " + no, false, OlderImage.core(no));
        }
        OlderImage.teller(null);
        OlderImage.updater(null);
        steps();
        returned();
        presses();
        left();
    }

    /** A press while the worker waits for the updater's answer, in both directions. */
    private static void presses() {
        image(null, UPDATER, CORE);
        Context c = app(CORE);
        OlderImage.updater(OlderImage.Updater.OFF);
        OlderImage.choose(c, false);
        int asked = OlderImage.press();
        OlderImage.choose(c, true);
        eq("a yes during the question is not overwritten", false, OlderImage.storeOff(c, asked));
        eq("the yes stands", true, StatisticsConsent.chosen(c));
        OlderImage.arrived(c, asked);
        eq("the answer to the earlier press does not confirm it", true, OlderImage.yesOnItsWay(c));
        OlderImage.arrived(c, OlderImage.press());
        eq("its own answer does", false, OlderImage.yesOnItsWay(c));
        eq("switched off elsewhere later: stored", true, OlderImage.storeOff(c, OlderImage.press()));
        eq("and off", false, StatisticsConsent.chosen(c));
        eq("a no is not stored twice", false, OlderImage.storeOff(c, OlderImage.press()));
        OlderImage.choose(c, true);
        OlderImage.choose(c, false);
        eq("a no leaves no yes on its way", false, OlderImage.yesOnItsWay(c));
        OlderImage.updater(OlderImage.Updater.NONE);
        OlderImage.choose(c, true);
        eq("without an updater nothing is on its way", false, OlderImage.yesOnItsWay(c));
    }

    /** What a Core that is taken out of an older image leaves for the old one, whose missing switches mean yes. */
    private static void left() {
        for (String how : new String[] {"chosen", "found", "old switch"}) {
            image(null, CORE);
            Context c = app(CORE);
            if (how.equals("chosen")) StatisticsConsent.set(c, false);
            if (how.equals("found")) Settings.Global.VALUES.put("lumen_statistics_refused", "0:x");
            if (how.equals("old switch")) c.preferences.put("lumen_stats/on", false);
            eq("left, " + how + ": a refusal", true, StatisticsConsent.refused(c));
            Context wiped = app(CORE);
            StatisticsConsent.leave(wiped, true);
            eq("left, " + how + ": no ping", false, wiped.preferences.get("lumen_stats/on"));
            eq("left, " + how + ": no automatic report", false, wiped.preferences.get("lumen_report/auto"));
            if (how.equals("chosen")) eq("left: the no stays", false, StatisticsConsent.chosen(wiped));
        }
        // the word for the old Core: there while the refusal holds, never over an address for tests, gone in a newer image
        String word = "persist.lumen.report.url";
        image(null, CORE);
        OlderImage.remind(true);
        eq("the old Core gets no address", false, String.valueOf(SystemProperties.VALUES.get(word)).startsWith("https://"));
        eq("this Core reads nothing in it", "", OlderImage.reports(SystemProperties.VALUES.get(word)));
        OlderImage.remind(false);
        eq("a yes takes it away", "", SystemProperties.VALUES.get(word));
        SystemProperties.VALUES.put(word, "https://test.example/report");
        OlderImage.remind(true);
        OlderImage.remind(false);
        eq("an address for tests stays", "https://test.example/report", OlderImage.reports(SystemProperties.VALUES.get(word)));
        SystemProperties.VALUES.put(word, "");
        OlderImage.remind(true);
        list(CORE);
        OlderImage.remind(true);
        eq("a newer image has its own choice", "", SystemProperties.VALUES.get(word));
        image(null, CORE);
        Context c = app(CORE);
        eq("left: nothing refused", false, StatisticsConsent.refused(c));
        StatisticsConsent.set(c, true);
        eq("left: a yes is no refusal", false, StatisticsConsent.refused(c));
        StatisticsConsent.leave(c, false);
        eq("left: a yes goes", null, StatisticsConsent.chosen(c));
        eq("left: and no switch is written", null, c.preferences.get("lumen_stats/on"));
    }

    /** What is left to do after each answer of the updater of an older image. */
    private static void steps() {
        OlderImage.Updater on = OlderImage.Updater.ON, off = OlderImage.Updater.OFF;
        eq("a stored no is repeated", OlderImage.Step.SWITCH_OFF, OlderImage.next(on, false, false));
        eq("also while a press waits", OlderImage.Step.SWITCH_OFF, OlderImage.next(on, false, true));
        eq("a stored yes is not pushed: it was switched off elsewhere", OlderImage.Step.STORE_OFF, OlderImage.next(off, true, false));
        eq("a yes on its way is no refusal", OlderImage.Step.NOTHING, OlderImage.next(off, true, true));
        eq("no answer", OlderImage.Step.ASK_AGAIN, OlderImage.next(OlderImage.Updater.UNKNOWN, false, false));
        for (Boolean chosen : new Boolean[] {null, true, false}) {
            eq("no updater", OlderImage.Step.NOTHING, OlderImage.next(OlderImage.Updater.NONE, chosen, false));
            eq("off and " + chosen, chosen != null && chosen ? OlderImage.Step.STORE_OFF : OlderImage.Step.NOTHING, OlderImage.next(off, chosen, false));
        }
        eq("on without a choice", OlderImage.Step.NOTHING, OlderImage.next(on, null, false));
        eq("on and yes", OlderImage.Step.NOTHING, OlderImage.next(on, true, false));
    }

    /** The watchdog brings the old Core back, the user refuses there, and then a newer Core or image comes. */
    private static void returned() {
        for (String list : new String[] {null, CORE}) {
            for (Boolean chosen : new Boolean[] {null, true}) {
                String what = "returned, list " + list + ", chosen " + chosen + ": ";
                image(null, CORE);
                OlderImage.updater(OlderImage.Updater.NONE);
                if (chosen != null) StatisticsConsent.set(app(CORE), chosen);
                eq(what + "on before", true, StatisticsConsent.on(app(CORE)));
                if (chosen != null) Settings.Global.VALUES.put("lumen_statistics_checked_" + CORE, "1");
                Context refused = app(CORE);
                refused.preferences.put("lumen_report/auto", false);
                if (list != null) list(list);
                eq(what + "the later refusal is the last word", false, StatisticsConsent.on(refused));
                eq(what + "and stays", false, StatisticsConsent.on(refused));
                eq(what + "a yes after it counts", true, StatisticsConsent.set(refused, true) && StatisticsConsent.on(refused));
            }
        }
        // an opt-out that the import has read long ago does not come over a later yes
        image(CORE, CORE);
        Context old = app(CORE);
        old.preferences.put("lumen_report/auto", false);
        eq("imported opt-out: off", false, StatisticsConsent.on(old));
        eq("imported opt-out, then the user's yes: on", true, StatisticsConsent.set(old, true) && StatisticsConsent.on(old));
        OlderImage.updater(null);
    }

    private static boolean malformed() {
        image(UPDATER + ",!invalid!", UPDATER, CORE);
        OlderImage.updater(OlderImage.Updater.NONE);
        return OlderImage.here() || StatisticsConsent.on(app(CORE));
    }

    private static Context app(String pkg) {
        Context c = new Context();
        c.packageName = pkg;
        return c;
    }

    private static List<List<String>> orders(List<String> apps) {
        List<List<String>> out = new ArrayList<>();
        permute(new ArrayList<>(apps), 0, out);
        return out;
    }

    private static void permute(List<String> l, int k, List<List<String>> out) {
        if (k == l.size()) { out.add(new ArrayList<>(l)); return; }
        for (int i = k; i < l.size(); i++) {
            Collections.swap(l, k, i);
            permute(l, k + 1, out);
            Collections.swap(l, k, i);
        }
    }
}
