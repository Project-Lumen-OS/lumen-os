// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import android.os.SystemProperties;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Host checks of the shared statistics client (test/run.sh). */
public final class PingTest {
    private static int fails, checks;

    private static void eq(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    private static String read(Path p) throws Exception { return new String(Files.readAllBytes(p), StandardCharsets.UTF_8); }

    public static void main(String[] a) throws Exception {
        Path g = Paths.get(a[0]);
        String id = Ping.newId();
        eq("uuid form", true, id.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"));
        eq("uuid random", false, id.equals(Ping.newId()));
        // the body: exactly the documented fields, the unit (never the serial), the channel of the build, trial as a
        // JSON boolean, the event
        eq("body", "{\"v\":4,\"id\":\"" + id + "\",\"unit\":\"3751\",\"model\":\"goat_elegant\","
                + "\"xgimi_model\":\"G0130\",\"version\":\"1.0.8-beta3\",\"version_code\":1000803,"
                + "\"build\":\"lumen-hb-1.0.8-beta3\",\"channel\":\"beta\",\"trial\":false,\"prev_version\":\"1.0.8-beta2\","
                + "\"prev_version_code\":1000802,\"method\":\"ota_delta\",\"event\":\"\"}",
                Ping.body(id, org.lumen.privacy.UnitId.of("AB12S3456YCD"), "goat_elegant", "G0130", "1.0.8-beta3", 1000803,
                        "lumen-hb-1.0.8-beta3", false, "1.0.8-beta2", 1000802, "ota_delta", ""));
        eq("body trial stable", true, Ping.body(id, "", "g0111", "G0111", "1.0.10", 1001099, "b", true, "", 0, "", "")
                .contains(",\"channel\":\"stable\",\"trial\":true,"));
        // whatever a caller passes as the unit, nothing but 4 hex digits goes out (a serial by mistake: "")
        for (String notUnit : new String[] {"AB12S3456YCD", "37512", "ZZZZ", "3751 ", null}) {
            eq("no serial in the body " + notUnit, true, Ping.body(id, notUnit, "m", "G0130", "1.0.10", 1, "b", false, "", 0, "", "")
                    .contains(",\"unit\":\"\","));
        }
        eq("event in the body", true, Ping.body(id, "3751", "m", "G0130", "1.0.10", 1, "b", true, "", 0, "",
                Ping.EVENT_LIVE_INSTALL).endsWith(",\"event\":\"live_install\"}"));
        eq("no serial field", false, Ping.body(id, "3751", "m", "G0130", "1.0.10", 1, "b", true, "", 0, "", "").contains("serial"));
        eq("escape", "\"a\\\"b\\\\c\\u000a\"", Ping.str("a\"b\\c\n"));
        eq("null", "\"\"", Ping.str(null));
        eq("day utc", "1970-01-01", Ping.day(23L * 3600 * 1000));
        eq("day utc next", "1970-01-02", Ping.day(24L * 3600 * 1000));
        eq("default on", true, Ping.DEFAULT_ON);
        for (String u : Ping.URLS) eq("https " + u, true, u.startsWith("https://"));
        eq("our server, the one name of LumenServers", org.lumen.privacy.LumenServers.STATS + "ping", Ping.URLS[0]);
        eq("our server's name", "https://stats.lumen-os.net/lumen/v1/ping", Ping.URLS[0]);
        eq("no other address", 1, Ping.URLS.length);
        for (String u : Ping.URLS) eq("a Lumen name " + u, true, org.lumen.privacy.LumenServers.isLumenName(u));
        eq("configured = a URL is set", Ping.URLS.length > 0, Ping.configured());
        // the channel is the build's, never a switch
        eq("beta", "beta", Ping.channel("1.0.10-beta9"));
        eq("rc", "beta", Ping.channel("1.0.11-rc2"));
        eq("model prefix beta", "beta", Ping.channel("x50max-1.0.10-beta3"));
        eq("final", "stable", Ping.channel("1.0.10"));
        eq("prefix final", "stable", Ping.channel("rs30-1.0.10"));
        eq("test build", "stable", Ping.channel("play6-t40"));
        eq("null channel", "stable", Ping.channel(null));
        // version code of an image without one
        eq("vc beta", 1001003, Ping.versionCode("x50-1.0.10-beta3"));
        eq("vc final", 1001099, Ping.versionCode("1.0.10"));
        eq("vc rc", 1001152, Ping.versionCode("rs30-1.0.11-rc2"));
        eq("vc none", 0, Ping.versionCode("play6-t40"));
        eq("vc null", 0, Ping.versionCode(null));
        for (String row : Files.readAllLines(g.resolve("image-plan/contracts/version_codes.tsv"), StandardCharsets.UTF_8)) {
            if (row.startsWith("#")) continue;
            String[] f = row.split("\t");
            eq("vc of the table " + f[0], f[1].equals("-") ? "0" : f[1], Ping.versionCode(f[0]));
        }
        // allowed(configured, on, setupDone, hold, trial, noContact)
        eq("all set", true, Ping.allowed(true, true, true, false, false, false));
        eq("held by the host", false, Ping.allowed(true, true, true, true, false, false));
        eq("switch off", false, Ping.allowed(true, false, true, false, false, false));
        eq("setup running", false, Ping.allowed(true, true, false, false, false, false));
        eq("no server", false, Ping.allowed(false, true, true, false, false, false));
        eq("no daily ping from a Lumen OS Live trial", false, Ping.allowed(true, true, true, false, true, false));
        eq("no contact with Lumen servers", false, Ping.allowed(true, true, true, false, false, true));
        // eventAllowed(configured, on, noContact, event): only the two events of the Live way
        eq("live prepare", true, Ping.eventAllowed(true, true, false, Ping.EVENT_LIVE_PREPARE));
        eq("live install", true, Ping.eventAllowed(true, true, false, Ping.EVENT_LIVE_INSTALL));
        eq("event switch off", false, Ping.eventAllowed(true, false, false, Ping.EVENT_LIVE_INSTALL));
        eq("event no contact", false, Ping.eventAllowed(true, true, true, Ping.EVENT_LIVE_INSTALL));
        eq("event no server", false, Ping.eventAllowed(false, true, false, Ping.EVENT_LIVE_INSTALL));
        eq("no other event", false, Ping.eventAllowed(true, true, false, "boot"));
        eq("no empty event", false, Ping.eventAllowed(true, true, false, ""));
        eq("events", "live_prepare live_install", Ping.EVENT_LIVE_PREPARE + " " + Ping.EVENT_LIVE_INSTALL);
        // due(updated, newBoot, newDay, sinceTry): once per start, once a day, at once after an update
        long ok = Ping.RETRY_MS;
        eq("new boot", true, Ping.due(false, true, false, ok));
        eq("same boot, same day", false, Ping.due(false, false, false, ok));
        eq("same boot, new day", true, Ping.due(false, false, true, ok));
        eq("updated", true, Ping.due(true, false, false, ok));
        eq("new boot, try just failed", false, Ping.due(false, true, false, ok - 1));
        // update fields: first ping, an update with its recorded method, an update by the installer, no change
        eq("first", "|0|first", String.join("|", Ping.update(0, "", 10012, "b2", "", "")));
        eq("ota", "1.0.9|10011|ota_delta", String.join("|", Ping.update(10011, "1.0.9", 10012, "b2", "b2", "ota_delta")));
        eq("installer", "1.0.9|10011|installer", String.join("|", Ping.update(10011, "1.0.9", 10012, "b2", "b1", "ota_full")));
        eq("no build", "1.0.9|10011|installer", String.join("|", Ping.update(10011, "1.0.9", 10012, "", "", "ota_full")));
        eq("same", "|0|", String.join("|", Ping.update(10012, "1.0.10", 10012, "b2", "b2", "ota_delta")));
        // the one sender (Post): first address that takes it, a refused address ends the send, https only
        com.sun.net.httpserver.HttpServer srv = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        java.util.List<String> got = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        int[] answer = {204};
        srv.createContext("/lumen/v1/ping", ex -> {
            got.add(ex.getRequestURI().getPath() + " " + ex.getRequestHeaders().getFirst("Content-Type") + " "
                    + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(answer[0], -1);
            ex.close();
        });
        srv.start();
        try {
            String up = "http://127.0.0.1:" + srv.getAddress().getPort() + "/lumen/v1/ping", dead = "http://127.0.0.1:9/lumen/v1/ping";
            byte[] b = "{\"v\":4}".getBytes(StandardCharsets.UTF_8);
            eq("post: the first that answers", true, Post.first(new String[] {dead, up}, b, 2000, true, u -> true));
            eq("post: body and type", "[/lumen/v1/ping application/json {\"v\":4}]", got);
            got.clear();
            eq("post: a refused address ends the send", false, Post.first(new String[] {up, up}, b, 2000, true, u -> false));
            eq("post: refused, nothing sent", 0, got.size());
            eq("post: refused second, the first one sent", true, Post.first(new String[] {up, dead}, b, 2000, true, u -> u.equals(up)));
            got.clear();
            eq("post: a refused first address ends the send, the next one is not tried", false,
                    Post.first(new String[] {dead, up}, b, 2000, true, u -> u.equals(up)));
            eq("post: refused first, nothing sent", 0, got.size());
            answer[0] = 500;
            eq("post: non-2xx is no send", false, Post.first(new String[] {up}, b, 2000, true, u -> true));
            answer[0] = 204;
            got.clear();
            eq("post: plain http only for the tests", false, Post.first(new String[] {up}, b, 2000, false, u -> true));
            eq("post: plain http, nothing sent", 0, got.size());
        } finally {
            srv.stop(0);
        }
        // the model from the registry: the X50 family reports the Z9X's product device
        eq("Z9X", "horse_popular", Device.model("G0082", "", "mt5877"));
        eq("X50 Ultra on the Z9X base", "g0111", Device.model("G0111", "horse_popular", "mt5877"));
        eq("X50 Ultra Max", "g0100", Device.model("G0100", "g0111", ""));
        eq("RS30", "g0155", Device.model("G0155", "g0155", ""));
        eq("Play 6 (image says play6)", "dragon_healthy", Device.model("G0058", "play6", ""));
        eq("HB G0148", "goat_elegant", Device.model("G0148", "goat_elegant", ""));
        eq("HB G0118 (Flagship)", "goat_elegant", Device.model("G0118", "goat_elegant", ""));
        eq("unknown model: the image's", "goat_elegant", Device.model("G0119", "goat_elegant", ""));
        eq("nothing: vendor device", "mt5877", Device.model("", "", "mt5877"));
        // the release of an image without an updater
        SystemProperties.VALUES.clear();
        SystemProperties.VALUES.put("ro.lumen.version", "1.0.9");
        SystemProperties.VALUES.put("ro.lumen.version_code", "10011");
        SystemProperties.VALUES.put("ro.lumen.build_id", "lumen-1.0.9-20261106anp");
        Release r = Device.release();
        eq("Z9X props only", "1.0.9|10011|lumen-1.0.9-20261106anp", r.version + "|" + r.versionCode + "|" + r.build);
        // an image that sets ro.lumen.version and build id only (no ro.lumen.version_code): the code of the version
        SystemProperties.VALUES.remove("ro.lumen.version_code");
        SystemProperties.VALUES.put("ro.lumen.version", "x50-1.0.10-beta3");
        SystemProperties.VALUES.put("ro.lumen.build_id", "lumen-x50-1.0.10-beta3-x");
        r = Device.release();
        eq("X50 over the Z9X base", "x50-1.0.10-beta3|1001003|lumen-x50-1.0.10-beta3-x", r.version + "|" + r.versionCode + "|" + r.build);
        SystemProperties.VALUES.put("ro.lumen.version_code", "1001003");
        SystemProperties.VALUES.put("ro.lumen.version", "hb-1.0.10-beta11");
        eq("own version code wins", 1001003, Device.release().versionCode);
        SystemProperties.VALUES.put("ro.gsid.image_running", "1");
        eq("trial", true, Device.trial());
        SystemProperties.VALUES.put("ro.gsid.image_running", "");
        eq("installed", false, Device.trial());
        // the statistics default: the choice carried in from Lumen OS Live, else on
        SystemProperties.VALUES.put("persist.lumen.choice.stats", "0");
        eq("carried off", false, Device.statsDefault());
        SystemProperties.VALUES.put("persist.lumen.choice.stats", "1");
        eq("carried on", true, Device.statsDefault());
        SystemProperties.VALUES.put("persist.lumen.choice.stats", "");
        eq("nothing carried", Ping.DEFAULT_ON, Device.statsDefault());
        // the unit: of the serial, never the serial; none for no serial
        SystemProperties.VALUES.put("ro.serialno", "AB12S3456YCD");
        eq("unit of the serial", "3751", Device.unit());
        // Android's single Global store is visible across independent app preference sandboxes.
        android.content.Context menu = new android.content.Context(), other = new android.content.Context();
        // the image's list of the apps the switch waits for (stats_apps_prop.txt -> ro.lumen.stats.apps): an image whose
        // only sender is the projector app
        String apps = "org.lumen.projector";
        android.content.Context.INSTALLED.add("org.lumen.projector");
        SystemProperties.VALUES.put(org.lumen.privacy.StatisticsConsent.APPS_PROP, apps);
        eq("new installation: on", true, org.lumen.privacy.StatisticsConsent.on(menu));
        android.provider.Settings.Global.VALUES.clear();
        SystemProperties.VALUES.put("persist.lumen.choice.stats", "0");
        eq("carried opt-out before the first send", false, org.lumen.privacy.StatisticsConsent.on(other));
        SystemProperties.VALUES.clear();
        SystemProperties.VALUES.put(org.lumen.privacy.StatisticsConsent.APPS_PROP, apps);
        for (String legacy : new String[]{"lumen_stats/on", "lumen_report/auto", "ota/stats"}) {
            android.provider.Settings.Global.VALUES.clear();
            menu.preferences.clear();
            menu.preferences.put(legacy, false);
            eq("previous opt-out: " + legacy, false, org.lumen.privacy.StatisticsConsent.on(menu));
            eq("other app observes imported opt-out: " + legacy, false, org.lumen.privacy.StatisticsConsent.on(other));
            eq("allow again", true, org.lumen.privacy.StatisticsConsent.set(other, true));
            eq("explicit shared choice wins over legacy: " + legacy, true, org.lumen.privacy.StatisticsConsent.on(menu));
        }
        // one choice key, written only by the user; the migration has its own keys: a marker per app, the refusal it
        // found and its default
        eq("one choice key", new java.util.TreeSet<>(java.util.Set.of("lumen_statistics", "lumen_statistics_default",
                        "lumen_statistics_checked_org.lumen.projector", "lumen_statistics_refused")),
                new java.util.TreeSet<>(android.provider.Settings.Global.VALUES.keySet()));
        eq("main menu turns both senders off", true, org.lumen.privacy.StatisticsConsent.set(menu, false));
        eq("other app sees current choice", false, org.lumen.privacy.StatisticsConsent.on(other));
        android.content.SharedPreferences delivery = other.getSharedPreferences("delivery", 0);
        delivery.edit().putString("id", "previous").apply();
        eq("re-enable before this sender wakes", true, org.lumen.privacy.StatisticsConsent.set(menu, true));
        org.lumen.privacy.StatisticsConsent.resetDelivery(other, delivery, "id");
        eq("re-enabled sender cannot reuse the previous id", null, delivery.getString("id", null));
        delivery.edit().putString("id", "new").apply();
        org.lumen.privacy.StatisticsConsent.resetDelivery(other, delivery, "id");
        eq("a revocation is processed once per sender", "new", delivery.getString("id", null));
        android.provider.Settings.Global.unavailable = true;
        eq("unreadable settings fail closed", false, org.lumen.privacy.StatisticsConsent.on(other));
        eq("failed write does not succeed", false, org.lumen.privacy.StatisticsConsent.set(menu, true));
        android.provider.Settings.Global.unavailable = false;
        // every host: one client, wired the same way
        String z = read(g.resolve("apps/core/lumen-updater/src/org/lumen/updater/Stats.java"));
        eq("updater sends through the module", true, z.contains("StatsClient.maybeSend(c, new State(st), new Release(Ota.currentVersion(), Ota.currentVersionCode(),")
                && z.contains("Ota.buildId()), st.noticeDue());"));
        eq("updater keeps no body of its own", false, z.contains("\"v\\\":") || z.contains("Build.getSerial"));
        String report = "apps/core/lumen-report/src/org/lumen/report/";
        String scan = read(g.resolve(report + "AutoReports.java"));
        String queue = read(g.resolve(report + "ReportSender.java"));
        String statsJob = read(g.resolve("apps/core/lumen-stats/src/org/lumen/stats/StatsJob.java"));
        String client = read(g.resolve("apps/core/lumen-stats/src/org/lumen/stats/StatsClient.java"));
        eq("projector job, updater and automatic reports use one consent accessor", true,
                statsJob.contains("StatsClient.maybeSend(") && z.contains("StatsClient.maybeSend(")
                && client.contains("Ping.allowed(Ping.configured(), StatisticsConsent.on(c),")
                && scan.contains("AutoPolicy.allowed(ReportConfig.enabled(), StatisticsConsent.on(c),")
                && queue.contains("e.kind.automatic() && (cut || !StatisticsConsent.on(c))"));
        // every send passes the switch "No contact with Lumen servers"; the body is made off the caller's thread
        String sc = read(g.resolve("apps/core/lumen-stats/src/org/lumen/stats/StatsClient.java"));
        eq("event ping gated", true, sc.contains("Ping.eventAllowed(Ping.configured(), on, NoContact.on(c), event)"));
        eq("each address gated", true, sc.contains("Post.first(Ping.URLS, body, TIMEOUT_MS, false, url -> enabled.getAsBoolean() && NoContact.allows(c, url))"));
        eq("unit, not serial", true, sc.contains("Device.unit()") && !sc.contains("Device.serial()"));
        eq("lumen-stats depends on lumen-privacy", true, read(g.resolve("apps/core/lumen-stats/module.conf")).contains("\ndepends=lumen-privacy\n"));
        for (String rcp : new String[] {"apps/updater/app.modules", "devices/g0058/app/LumenProjector.layers",
                "vendors/xgimi/platforms/mt9681/app/LumenProjector.layers"}) {
            eq(rcp + " names lumen-stats", true, read(g.resolve(rcp)).contains("\nmodule    lumen-stats\n"));
            eq(rcp + " names lumen-privacy", true, read(g.resolve(rcp)).contains("\nmodule    lumen-privacy\n"));
        }
        // every updater recipe takes the one updater's shared part (apps/updater/app.modules)
        for (String rcp : new String[] {"devices/g0082/app/LumenUpdater.layers", "apps/updater/LumenUpdater.layers",
                "vendors/xgimi/lines/hb/app/LumenUpdater.layers", "devices/g0058/app/LumenUpdater.layers"}) {
            eq(rcp + " takes apps/updater/app.modules", true,
                    read(g.resolve(rcp)).contains("\ninclude   apps/updater/app.modules\n"));
        }
        // the Play 6 app is the one projector app with its own manifest (apps/LumenProjector is gone, 0c325f033)
        for (String app : new String[] {"devices/g0058/app/LumenProjector.manifest.xml",
                "apps/LumenProjector/host/activity/AndroidManifest.xml"}) {
            String mf = read(g.resolve(app));
            eq(app + " declares StatsJob", true, mf.contains("android:name=\"org.lumen.stats.StatsJob\"")
                    && mf.contains("android:permission=\"android.permission.BIND_JOB_SERVICE\""));
            eq(app + " INTERNET", true, mf.contains("<uses-permission android:name=\"android.permission.INTERNET\" />"));
            eq(app + " serial permission", true, mf.contains("android.permission.READ_PRIVILEGED_PHONE_STATE"));
        }
        eq("Play 6 schedules at boot", true, read(g.resolve("vendors/xgimi/hal/play6-hidl/src/org/lumen/play6/BootReceiver.java"))
                .contains("if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) org.lumen.stats.StatsJob.schedule(ctx);"));
        String xb = read(g.resolve("apps/LumenProjector/host/activity/src/org/lumen/x50/projector/BootReceiver.java"));
        int sched = xb.indexOf("org.lumen.stats.StatsJob.schedule(c);"), gate = xb.indexOf("if (!App.isX50()) return;");
        eq("X50 family schedules at boot, before the model gate", true, sched > 0 && gate > sched);
        System.out.println(fails == 0 ? "PingTest: " + checks + " passed" : "PingTest: " + fails + " of " + checks + " failed");
        if (fails != 0) System.exit(1);
    }
}
