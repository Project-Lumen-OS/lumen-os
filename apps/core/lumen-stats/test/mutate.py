#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""Mutants of the shared statistics client that test/run.sh must kill. Mutates the files IN PLACE and restores them:
run it on a frozen snapshot (a builder clone or a detached worktree), never on a tree someone edits.
    python3 apps/core/lumen-stats/test/mutate.py"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
S = os.path.join(HERE, "src", "org", "lumen", "stats")
OLDER = os.path.join("..", "..", "..", "..", "..", "lumen-privacy", "src", "org", "lumen", "privacy", "OlderImage.java")
CONSENT = os.path.join("..", "..", "..", "..", "..", "lumen-privacy", "src", "org", "lumen", "privacy", "StatisticsConsent.java")
UPDATER_MANIFEST = os.path.join(*[".."] * 6 + ["updater", "AndroidManifest.xml"])
MUTANTS = [
    ("Ping.java", "channel from the version", 'PRERELEASE.matcher(version).find() ? "beta" : "stable"', '"stable"'),
    ("Ping.java", "rc is a pre-release", 'Pattern.compile("-(beta|rc)[0-9]*$")', 'Pattern.compile("-(beta)[0-9]*$")'),
    ("Ping.java", "trial in the body", '",\\"trial\\":" + trial', '",\\"trial\\":" + false'),
    ("Ping.java", "body version", '"{\\"v\\":" + VERSION', '"{\\"v\\":" + 2'),
    ("Ping.java", "first ping", 'if (lastVc == 0) return new String[] {"", "0", "first"};', ''),
    ("Ping.java", "installer when unknown", 'known ? method : "installer"', 'method'),
    ("Ping.java", "final = 99", 'm.group(4) == null ? 99 :', 'm.group(4) == null ? 0 :'),
    ("Ping.java", "hold blocks", "return configured && on && setupDone && !hold && !trial && !noContact;", "return configured && on && setupDone && !trial && !noContact;"),
    # privacy (2026-12-15): no daily ping from Lumen OS Live, no contact stops every ping, the unit only
    ("Ping.java", "no daily ping in a trial", "return configured && on && setupDone && !hold && !trial && !noContact;", "return configured && on && setupDone && !hold && !noContact;"),
    ("Ping.java", "no contact stops the daily ping", "return configured && on && setupDone && !hold && !trial && !noContact;", "return configured && on && setupDone && !hold && !trial;"),
    ("Ping.java", "no contact stops the event", "return configured && on && !noContact && (EVENT_LIVE_PREPARE", "return configured && on && (EVENT_LIVE_PREPARE"),
    ("Ping.java", "event switch", "return configured && on && !noContact && (EVENT_LIVE_PREPARE", "return configured && !noContact && (EVENT_LIVE_PREPARE"),
    ("Ping.java", "only the two events", "(EVENT_LIVE_PREPARE.equals(event) || EVENT_LIVE_INSTALL.equals(event))", "(event != null)"),
    ("Ping.java", "unit shape only", 'str(org.lumen.privacy.UnitId.valid(unit) ? unit : "")', "str(unit)"),
    ("Ping.java", "event in the body", '",\\"event\\":"\n                + str(event)', '",\\"event\\":"\n                + str("")'),
    ("Post.java", "refused address ends", "if (!gate.test(url)) return false;", "if (!gate.test(url)) continue;"),
    ("Post.java", "next address", "                // the next address\n", "                return false;\n"),
    ("Post.java", "https only", '!(url.startsWith("https://") || localHttp && url.startsWith("http://127.0.0.1:"))', '!(url.startsWith("https://") || url.startsWith("http://127.0.0.1:"))'),
    ("Post.java", "2xx only", "if (code / 100 != 2) throw", "if (code >= 600) throw"),
    ("Device.java", "carried choice", "Choice.statsDefault(prop(org.lumen.privacy.Choice.STATS_PROP), Ping.DEFAULT_ON)", "Choice.statsDefault(\"\", Ping.DEFAULT_ON)"),
    ("Device.java", "unit of the serial", "sUnit = u = org.lumen.privacy.UnitId.of(serial());", "sUnit = u = serial();"),
    ("Ping.java", "retry wait", "&& sinceTryMs >= RETRY_MS", ""),
    ("Ping.java", "new day", "(updated || newBoot || newDay)", "(updated || newBoot)"),
    ("Ping.java", "one server, a Lumen name",
     'URLS = {org.lumen.privacy.LumenServers.STATS + "ping"};',
     'URLS = {org.lumen.privacy.LumenServers.STATS + "ping", "https://old.example/lumen/v1/ping"};'),
    ("Device.java", "registry first", "if (!c.isEmpty()) return c;", ""),
    ("Device.java", "image device before vendor", "return lumenDevice.isEmpty() ? vendorDevice : lumenDevice;", "return vendorDevice;"),
    ("Device.java", "own version code", 'parse(prop("ro.lumen.version_code"), Ping.versionCode(v))', 'Ping.versionCode(v)'),
    ("Device.java", "trial prop", '"1".equals(prop("ro.gsid.image_running"))', 'false'),
    ("Models.java", "registry row", 'case "G0111": return "g0111";', 'case "G0111": return "horse_popular";'),
    # the shared switch (lumen-privacy, compiled with this suite): ConsentOrderTest, ConsentRaceTest, PingTest
    (CONSENT, "default only in its own key", 'putString(c.getContentResolver(), DEFAULT, on ? "1" : "0");',
     'putString(c.getContentResolver(), SETTING, on ? "1" : "0");'),
    (CONSENT, "a listed app must be installed",
     'if (!("1".equals(marker) || CHOSE_ON.equals(marker)) || !installed(c, app)) return false;',
     'if (!("1".equals(marker) || CHOSE_ON.equals(marker))) return false;'),
    (CONSENT, "every listed app has checked",
     'if (!("1".equals(marker) || CHOSE_ON.equals(marker)) || !installed(c, app)) return false;',
     "if (!installed(c, app)) return false;"),
    (CONSENT, "a refusal anywhere", 'if (!"1".equals(get(c, DEFAULT)) || get(c, REFUSED) != null) return false;',
     'if (!"1".equals(get(c, DEFAULT))) return false;'),
    (CONSENT, "a refusal is shared", "if (old < 0 && !Settings.Global.putString(c.getContentResolver(), REFUSED, marker)) return;", ""),
    # the migration of old explicit choices: the latest wins (the installed system's over Live's), a refusal over an on
    (CONSENT, "an old explicit on is migrated", 'old > 0 ? CHOSE_ON : "1"', '"1"'),
    (CONSENT, "an old on beats Live's off", "return chosenOn || Choice.statsDefault(", "return Choice.statsDefault("),
    (CONSENT, "an old on beats Live's off when stored",
     "boolean on = chosenOn(c, apps) || Choice.statsDefault(", "boolean on = Choice.statsDefault("),
    (CONSENT, "Live's off counts without an old on", "return chosenOn || Choice.statsDefault(SystemProperties.get(Choice.STATS_PROP, \"\"), true);",
     "return true;"),
    (CONSENT, "a refusal wins in an app's stores", "if (!stores[i].getBoolean(keys[i], true)) return -1;",
     "if (!stores[i].getBoolean(keys[i], true) && out == 0) return -1;"),
    (CONSENT, "a missing key is no on", "if (stores[i].getBoolean(keys[i], false)) out = 1;",
     "if (stores[i].getBoolean(keys[i], true)) out = 1;"),
    (CONSENT, "every old store is read", 'String[] keys = {"on", "auto", "stats"};', 'String[] keys = {"on", "auto", "x"};'),
    (CONSENT, "a stored default is no consent", "return defaultHolds(c, apps) && (!alone || OlderImage.agrees());", 'return "1".equals(get(c, DEFAULT)) && (!alone || OlderImage.agrees());'),
    # a Lumen Core from the Store in an image from before the list
    (CONSENT, "an updater that was switched off counts", "&& (!alone || OlderImage.agrees());", ";"),
    (CONSENT, "only Lumen Core speaks for an older image", "OlderImage.here() && OlderImage.core(c.getPackageName());", "OlderImage.here();"),
    (CONSENT, "a list that cannot be read is no older image", "apps == null && OlderImage.here() &&", "apps == null &&"),
    (CONSENT, "a refusal in the old Core is the last word", "            laterRefusal(c);\n", ""),
    (CONSENT, "a stored yes does not beat it", 'if (explicit != null && isOn(explicit) && !Settings.Global.putString(c.getContentResolver(), SETTING, "0:" + id)) return;', ""),
    (CONSENT, "it is read once", 'if (marker == null || marker.startsWith("0") || legacy(c) >= 0) return;', "if (marker == null || legacy(c) >= 0) return;"),
    (CONSENT, "a refusal goes back to the old Core", 'putBoolean(at[1], false).commit();', 'putBoolean(at[1], true).commit();'),
    (CONSENT, "a yes does not outlive the return", "if (explicit != null && isOn(explicit)) Settings.Global.putString(c.getContentResolver(), SETTING, null);", ""),
    (CONSENT, "an old switch is a refusal too", "get(c, REFUSED) != null || legacy(c) < 0;", "get(c, REFUSED) != null;"),
    (OLDER, "a later press wins over the answer", "return press == sPress && Boolean.TRUE", "return Boolean.TRUE"),
    (OLDER, "an earlier answer confirms nothing", "if (press == sPress && yesOnItsWay(c))", "if (yesOnItsWay(c))"),
    (OLDER, "a stored no is repeated", "if (said == Updater.ON && Boolean.FALSE.equals(chosen)) return Step.SWITCH_OFF;", ""),
    (OLDER, "a yes on its way is no refusal", "Boolean.TRUE.equals(chosen) && !waiting)", "Boolean.TRUE.equals(chosen))"),
    (OLDER, "not known yet is no yes", "sUpdater == Updater.NONE || sUpdater == Updater.ON;", "sUpdater != Updater.OFF;"),
    (OLDER, "the switch follows at once", "sUpdater = on ? Updater.ON : Updater.OFF;", ""),
    (OLDER, "an updater that is not there is told nothing", "if (!here() || sUpdater == Updater.NONE) return;", "if (!here()) return;"),
    (OLDER, "a newer image is told nothing", "if (!here() || sUpdater == Updater.NONE) return;", "if (sUpdater == Updater.NONE) return;"),
    (OLDER, "a newer image shows nothing of it", "return here() && sUpdater == Updater.ON;", "return sUpdater == Updater.ON;"),
    (CONSENT, "a choice made meanwhile", "explicit = get(c, SETTING);   // the user may have chosen meanwhile",
     "explicit = null;"),
    (CONSENT, "the wait ends", "} else if (stored == null && waitedLongEnough(c)) {", "} else if (false) {"),
    (CONSENT, "a late check stores the default", "if (stored == null || WAITED.equals(stored)) {", "if (stored == null) {"),
    (CONSENT, "no list, no consent", "if (apps == null) return false;",
     "if (apps == null) apps = Collections.singletonList(c.getPackageName());"),
    (CONSENT, "an unlisted caller never sends", "if (!apps.contains(c.getPackageName())) {", "if (false) {"),
    (CONSENT, "an unlisted caller still imports its refusal",
     "if (get(c, CHECKED + c.getPackageName()) == null) migrate(c, apps);   // its refusal still counts", ""),
    (CONSENT, "a malformed entry is no list", "if (!PACKAGE.matcher(pkg).matches()) return null;", "if (pkg.isEmpty()) continue;"),
    (CONSENT, "the list is the property", 'String v = SystemProperties.get(APPS_PROP, "");',
     'String v = "org.lumen.updater,org.lumen.projector";'),
    # the image side (ConsentVisibilityTest): the updater's exact queries entry
    (UPDATER_MANIFEST, "the updater queries the projector app",
     '        <package android:name="org.lumen.projector" />\n', ""),
]


def run():
    return subprocess.run(["sh", os.path.join(HERE, "test", "run.sh")], capture_output=True, text=True)


def main():
    files = {f: open(os.path.join(S, f)).read() for f in {m[0] for m in MUTANTS}}
    bad = [n for f, n, a, _ in MUTANTS if files[f].count(a) != 1]
    if bad:
        print("BROKEN anchors: %s" % ", ".join(bad))
        return 2
    r = run()
    if r.returncode != 0:
        print("FAIL unmutated:\n" + r.stdout[-800:] + r.stderr[-800:])
        return 1
    alive = []
    try:
        for f, n, a, b in MUTANTS:
            open(os.path.join(S, f), "w").write(files[f].replace(a, b, 1))
            r = run()
            open(os.path.join(S, f), "w").write(files[f])
            print("%-28s %s" % (n, "killed" if r.returncode else "ALIVE"))
            if r.returncode == 0:
                alive.append(n)
    finally:
        for f, s in files.items():
            open(os.path.join(S, f), "w").write(s)
    print("mutants: %d killed, %d alive" % (len(MUTANTS) - len(alive), len(alive)))
    return 1 if alive else 0


if __name__ == "__main__":
    sys.exit(main())
