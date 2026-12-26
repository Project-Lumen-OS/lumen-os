// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;

/**
 * The contract of Lumen Core API level 2 (docs/architecture/LUMEN_CORE_API.md) as a module sees it through ModuleLink:
 * the level and the capability query of this unit, the session whose death token is the kill switch, the module's own
 * settings with their limits, events (each answer carries the newest number), the served row's value, and that a level
 * 1 module still works. The reference table docs/architecture/LUMEN_CORE_API_REF.md is generated from the same calls
 * and checked here.
 */
public final class CoreApiTest {
    static final CoreCalls.Caller A = new CoreCalls.Caller(true, false, "uid:10077 a", 10077, "org.lumen.module.a");
    static final CoreCalls.Caller B = new CoreCalls.Caller(true, false, "uid:10078 b", 10078, "org.lumen.module.b");

    /** Death tokens as a test holds them: kill() is the module's process dying. */
    static final class Deaths implements CoreSessions.Deaths {
        final Map<Object, Runnable> watched = new HashMap<>();

        @Override public boolean watch(Object token, Runnable died) {
            if ("dead".equals(token)) return false;
            watched.put(token, died);
            return true;
        }

        @Override public void unwatch(Object token) { watched.remove(token); }

        void kill(Object token) {
            Runnable r = watched.remove(token);
            if (r != null) r.run();
        }
    }

    static final class Store implements ModuleSettings.Store {
        final Map<String, Map<String, String>> m = new HashMap<>();
        boolean full;

        @Override public Map<String, String> all(String pkg) { return new HashMap<>(m.getOrDefault(pkg, new HashMap<>())); }

        @Override public boolean put(String pkg, String key, String value) {
            if (full) return false;
            m.computeIfAbsent(pkg, k -> new HashMap<>()).put(key, value);
            return true;
        }

        @Override public boolean remove(String pkg, String key) {
            Map<String, String> s = m.get(pkg);
            return s != null && s.remove(key) != null;
        }
    }

    Deaths deaths;
    Store store;
    CoreEvents events;
    ModuleRowValues rows;
    LightGovernorTest.Hal hal;
    LightGovernor light;
    CoreCalls core;
    long[] now = {5000};

    @BeforeEach void setUp() {
        deaths = new Deaths();
        store = new Store();
        events = new CoreEvents();
        rows = new ModuleRowValues(store, pkg -> A.pkg.equals(pkg) ? ROWS : null, (k, v) -> events.post(CoreProtocol.EV_FEATURE, k + "=" + v));
        hal = new LightGovernorTest.Hal();
        Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
        core = new CoreCalls(() -> null, () -> "abc", () -> 150L, caps);
        core.eventSeq(events::seq);
        light = new LightGovernor(hal, LightGovernorTest.LIM, new LightGovernorTest.Marks(), () -> now[0], events);
        caps.put(CoreProtocol.CAP_SESSION, new CoreSessions(deaths, core::clientGone));
        caps.put(CoreProtocol.CAP_SETTINGS, new ModuleSettings(store));
        caps.put(CoreProtocol.CAP_EVENTS, events);
        caps.put(CoreProtocol.CAP_ROWS, rows);
        caps.put(CoreProtocol.CAP_LIGHT, light);
        caps.put(CoreProtocol.CAP_CONTROL, new ControlCap(() -> null));     // level 5, every model (CoreHolder)
    }

    ModuleLink link(CoreCalls.Caller who) { return new ModuleLink((op, a) -> core.call(who, op, a)); }

    @Test void theLevelAndTheOldestLevelStillAnswered() {
        Map<String, Object> r = link(A).call(CoreProtocol.OP_INFO);
        assertThat(r.get(CoreProtocol.KEY_API)).isEqualTo(15);
        assertThat(r.get(CoreProtocol.KEY_API_MIN)).isEqualTo(1);
        assertThat(CoreProtocol.API_MIN).isAtMost(CoreProtocol.API);
        assertThat((String[]) r.get(CoreProtocol.KEY_CAPABILITIES)).asList()
                .containsExactly("control", "events", "light", "rows", "session", "settings").inOrder();
    }

    @Test void capsListsEveryCapabilityWithVerbsAndLimits() {
        Map<String, Object> r = link(A).call(CoreProtocol.OP_CAPS);
        List<String> names = Arrays.asList((String[]) r.get(CoreProtocol.KEY_NAMES));
        List<String> verbs = Arrays.asList((String[]) r.get(CoreProtocol.KEY_VERBS));
        List<String> limits = Arrays.asList((String[]) r.get(CoreProtocol.KEY_LIMITS));
        assertThat(names).containsExactly("control", "events", "light", "rows", "session", "settings").inOrder();
        assertThat(verbs.get(names.indexOf("control"))).isEqualTo("key|volume|volume_set|awake|standby|picture_off"
                + "|picture_off_set|inputs|input|input_set|autofocus|notice|lens_memory|lens_busy|lens_motors|lens_step"
                + "|lens_recall");
        assertThat(verbs.get(names.indexOf("light"))).isEqualTo("info|user|dim|back|off|on|state");
        assertThat(limits.get(names.indexOf("light")))
                .isEqualTo("ceiling=user;floor=0;full=1000;lease_ms=1500;off_ms=40;write_ms=80");
        assertThat(limits.get(names.indexOf("settings"))).isEqualTo("max_key=64;max_keys=64;max_value=4096");
        assertThat(verbs.get(names.indexOf("session"))).isEqualTo("open|close");
    }

    @Test void untrustedCallersGetNoCapability() {
        CoreCalls.Caller nobody = new CoreCalls.Caller(false, false, "uid:10099", 10099, "x");
        for (String op : new String[] {"caps", "light.dim", "settings.put", "session.open", "events.poll", "rows.value"}) {
            assertThat(core.call(nobody, op, new HashMap<>()).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_DENIED);
        }
        assertThat(hal.calls).isEmpty();
    }

    @Test void killSwitchTheModulesProcessDiesItsLightComesBackAtOnce() {
        ModuleLink a = link(A);
        assertThat(a.open("token-a")).isTrue();
        a.call("light.dim", CoreProtocol.KEY_PERMILLE, 300);
        assertThat(hal.calls).containsExactly("user", "dim 300").inOrder();
        deaths.kill("token-a");
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
        assertThat(light.heldDim()).isFalse();
    }

    @Test void aNewSessionReplacesTheOldTokenAndCloseGivesBack() {
        ModuleLink a = link(A);
        a.open("t1");
        a.open("t2");
        assertThat(deaths.watched.keySet()).containsExactly("t2");
        a.call("light.off");
        deaths.kill("t1");                                     // the old token: nothing
        assertThat(hal.calls).containsExactly("off");
        a.close();
        assertThat(hal.calls).containsExactly("off", "on").inOrder();
        assertThat(deaths.watched).isEmpty();
        assertThat(a.open("dead")).isFalse();                  // dead already: refused
        assertThat(core.call(A, "session.open", new HashMap<>()).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_LIMIT);
    }

    @Test void settingsAreTheModulesOwnAndLimited() {
        ModuleLink a = link(A), b = link(B);
        Map<String, Object> put = new HashMap<>();
        put.put(CoreProtocol.KEY_KEY, "mode");
        put.put(CoreProtocol.KEY_VALUE, "cut");
        assertThat(a.call("settings.put", put).get(CoreProtocol.KEY_OK)).isEqualTo(true);
        assertThat(a.call("settings.get", CoreProtocol.KEY_KEY, "mode").get(CoreProtocol.KEY_VALUE)).isEqualTo("cut");
        assertThat(b.call("settings.get", CoreProtocol.KEY_KEY, "mode").containsKey(CoreProtocol.KEY_VALUE)).isFalse();
        put.put(CoreProtocol.KEY_KEY, "Bad Key");
        assertThat(a.call("settings.put", put).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_BAD_ARGS);
        put.put(CoreProtocol.KEY_KEY, "big");
        put.put(CoreProtocol.KEY_VALUE, "x".repeat(ModuleSettings.MAX_VALUE + 1));
        assertThat(a.call("settings.put", put).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_LIMIT);
        put.put(CoreProtocol.KEY_VALUE, "1");
        for (int k = 1; k < ModuleSettings.MAX_KEYS; k++) {
            put.put(CoreProtocol.KEY_KEY, "k" + k);
            assertThat(a.call("settings.put", put).get(CoreProtocol.KEY_OK)).isEqualTo(true);
        }
        put.put(CoreProtocol.KEY_KEY, "one.too.many");
        assertThat(a.call("settings.put", put).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_LIMIT);
        put.put(CoreProtocol.KEY_KEY, "mode");                // an existing key may change at the limit
        assertThat(a.call("settings.put", put).get(CoreProtocol.KEY_OK)).isEqualTo(true);
        a.call("settings.remove", CoreProtocol.KEY_KEY, "mode");
        assertThat(Arrays.asList((String[]) a.call("settings.all").get(CoreProtocol.KEY_KEYS))).doesNotContain("mode");
    }

    @Test void eventsArriveOnceAndOnlyWhenSomethingHappened() {
        ModuleLink a = link(A);
        a.call(CoreProtocol.OP_INFO);                          // the link learns where Core's events are
        events.post(CoreProtocol.EV_SCREEN, "off");
        assertThat(a.events()).isEmpty();                      // no call answered the new number yet
        a.call(CoreProtocol.OP_INFO);
        List<String[]> got = a.events();
        assertThat(got).hasSize(1);
        assertThat(got.get(0)).asList().containsExactly("screen", "off").inOrder();
        assertThat(a.events()).isEmpty();
        light.release("source change");                        // nothing held: no event
        a.call("light.dim", CoreProtocol.KEY_PERMILLE, 300);
        light.release("source change");
        a.call(CoreProtocol.OP_INFO);
        got = a.events();
        assertThat(got).hasSize(1);
        assertThat(got.get(0)).asList().containsExactly("light_back", "source change").inOrder();
    }

    @Test void eventsKeepTheNewestAndSayWhatWasLost() {
        for (int k = 0; k < CoreEvents.KEEP + 10; k++) events.post(CoreProtocol.EV_SIGNAL, "s" + k);
        Map<String, Object> r = link(A).call("events.poll", CoreProtocol.KEY_SINCE, 0L);
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).hasLength(CoreEvents.KEEP);
        assertThat(r.get("lost")).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_SEQ)).isEqualTo((long) CoreEvents.KEEP + 10);
    }

    @Test void aModuleReadsItsOwnRowAndHearsEveryChange() throws Exception {
        assertThat(link(A).call("rows.value", CoreProtocol.KEY_ID, "dynamic_light").get(CoreProtocol.KEY_VALUE))
                .isEqualTo("balanced");                                   // nobody set it: the row's default
        ModuleLink l = link(A);
        l.call("info");
        assertThat(rows.set(A.pkg, ROWS.row("dynamic_light"), "deep")).isTrue();
        assertThat(l.call("rows.value", CoreProtocol.KEY_ID, "dynamic_light").get(CoreProtocol.KEY_VALUE)).isEqualTo("deep");
        assertThat(l.events()).comparingElementsUsing(com.google.common.truth.Correspondence.<String[], String>from(
                (e, x) -> (e[0] + " " + e[1]).equals(x), "is")).contains(CoreProtocol.EV_FEATURE + " " + A.pkg + "/dynamic_light=deep");
        assertThat(link(A).call("settings.get", CoreProtocol.KEY_KEY, "row.dynamic_light").get(CoreProtocol.KEY_VALUE))
                .isEqualTo("deep");                                       // the module's own store in Core
        assertThat(CorePortOk(link(A).call("rows.value", CoreProtocol.KEY_ID, "nope"))).isFalse();
        assertThat(CorePortOk(link(B).call("rows.value", CoreProtocol.KEY_ID, "dynamic_light"))).isFalse();   // not B's row
    }

    /** Level 6: a module writes its own row (a 3D module puts its row back to off when the vendor ended 3D). */
    @Test void aModuleWritesItsOwnRowAndTheMenuFollows() throws Exception {
        java.util.List<String> menu = new java.util.ArrayList<>();
        rows.onModuleWrite(menu::add);
        ModuleLink l = link(A);
        l.call("info");
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_ID, "dynamic_light");
        a.put(CoreProtocol.KEY_VALUE, "off");
        Map<String, Object> r = l.call("rows.set", a);
        assertThat(CorePortOk(r)).isTrue();
        assertThat(r.get(CoreProtocol.KEY_VALUE)).isEqualTo("off");
        assertThat(menu).containsExactly(A.pkg + "/dynamic_light");                  // the menu reads it, the run follows
        assertThat(l.events()).comparingElementsUsing(com.google.common.truth.Correspondence.<String[], String>from(
                (e, x) -> (e[0] + " " + e[1]).equals(x), "is")).contains(CoreProtocol.EV_FEATURE + " " + A.pkg + "/dynamic_light=off");
        a.put(CoreProtocol.KEY_VALUE, "nope");                                         // a value the row does not have
        assertThat(CorePortOk(link(A).call("rows.set", a))).isFalse();
        a.put(CoreProtocol.KEY_VALUE, "deep");
        assertThat(CorePortOk(link(B).call("rows.set", a))).isFalse();                  // not B's row
        assertThat(rows.get(A.pkg, ROWS.row("dynamic_light"))).isEqualTo("off");
        assertThat(menu).hasSize(1);
    }

    static final org.lumen.moduleapi.ModuleRows ROWS = rowsOf("row picture dynamic_light choice t off=o subtle=s balanced=b deep=d\n"
            + "default dynamic_light balanced\nrun dynamic_light\n");

    static org.lumen.moduleapi.ModuleRows rowsOf(String text) {
        try {
            return org.lumen.moduleapi.ModuleRows.parse(text);
        } catch (org.lumen.moduleapi.ModuleRows.Bad e) {
            throw new AssertionError(e);
        }
    }

    static boolean CorePortOk(Map<String, Object> r) { return org.lumen.moduleapi.CorePort.ok(r); }

    @Test void everyAnswerCarriesTheEventNumber() {
        events.post(CoreProtocol.EV_SCREEN, "on");
        assertThat(core.call(A, "caps", new HashMap<>()).get(CoreProtocol.KEY_EVENT_SEQ)).isEqualTo(1L);
        assertThat(core.call(A, "nope.x", new HashMap<>()).get(CoreProtocol.KEY_EVENT_SEQ)).isEqualTo(1L);
    }

    /** The generated reference of the protocol (docs/architecture/LUMEN_CORE_API_REF.md) is the one of this Core. */
    @Test void referenceIsCurrent() throws Exception {
        java.nio.file.Path gsi = java.nio.file.Paths.get(System.getProperty("lumen.root"));
        java.nio.file.Path ref = gsi.resolve("docs/architecture/LUMEN_CORE_API_REF.md"), fresh = gsi.resolve("build/gradle/lumen-core/LUMEN_CORE_API_REF.md");
        String want = CoreApiReference.render(core.call(A, CoreProtocol.OP_CAPS, new HashMap<>()),
                java.nio.file.Files.readAllLines(gsi.resolve("apps/core/lumen-module-api/levels.tsv")));
        String have = java.nio.file.Files.exists(ref) ? java.nio.file.Files.readString(ref) : "";
        if (have.equals(want)) return;
        java.nio.file.Files.createDirectories(fresh.getParent());
        java.nio.file.Files.writeString(fresh, want);
        assertWithMessage("stale reference: cp build/gradle/lumen-core/LUMEN_CORE_API_REF.md docs/architecture/").that(have).isEqualTo(want);
    }

    /**
     * published.tsv: the operations and words in the packages that the Store has given out. A module keeps the package that it has while Core is updated, so one word that goes or
     * is written in another way breaks a module that nobody builds any more. The build of lumen-modules sees only the sources of today.
     */
    @Test void everyPublishedModuleIsUnderstood() throws Exception {
        java.nio.file.Path api = java.nio.file.Paths.get(System.getProperty("lumen.root"), "apps/core/lumen-module-api");
        java.util.Set<String> operations = new java.util.TreeSet<>(), words = new java.util.TreeSet<>();
        for (String line : java.nio.file.Files.readAllLines(api.resolve("levels.tsv"))) if (!line.startsWith("#")) operations.add(line.split("\t")[0]);
        for (java.lang.reflect.Field f : CoreProtocol.class.getFields()) if (f.getType() == String.class) words.add((String) f.get(null));
        List<String> modules = new ArrayList<>();
        for (String line : java.nio.file.Files.readAllLines(api.resolve("published.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            assertWithMessage(line).that(f).hasLength(4);
            modules.add(f[0] + " " + f[1]);
            if (!f[2].isEmpty()) assertWithMessage(f[0] + " " + f[1] + " asks for").that(operations).containsAtLeastElementsIn(f[2].split(" "));
            assertWithMessage(f[0] + " " + f[1] + " says").that(words).containsAtLeastElementsIn(f[3].split(" "));
        }
        assertThat(modules).containsNoDuplicates();
        assertThat(modules).isNotEmpty();
    }

    @Test void everySessionHasANumberOfItsOwn() {
        Map<String, Object> token = new HashMap<>();
        token.put(CoreProtocol.KEY_TOKEN, "t1");
        assertThat(core.call(A, "session.open", token).get("session")).isEqualTo(1);
        assertThat(core.call(B, "session.open", token).get("session")).isEqualTo(2);
        assertThat(core.call(A, "session.nope", token).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }

    /** The process may end between its light and its session: the open is refused, and the light is the user's again. */
    @Test void aModuleDeadBeforeItsSessionLosesWhatItHolds() {
        link(A).call("light.dim", CoreProtocol.KEY_PERMILLE, 300);
        assertThat(link(A).open("dead")).isFalse();
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
    }

    /**
     * A module's process ends, and Android starts it again before the light's thread came to the undo. That is about the old process: the
     * new session stays, or nobody would notice when this process ends too.
     */
    @Test void aModuleThatComesBackSoonerThanTheUndoKeepsItsNewSession() {
        List<Runnable> light = new ArrayList<>();
        core.goneThread(light::add);
        link(A).open("t1");
        deaths.kill("t1");
        core.clientGone(CoreCalls.Caller.of(A.uid, A.pkg));            // the end of its run service says the same
        assertThat(link(A).open("t2")).isTrue();
        for (Runnable undo : light) undo.run();
        light.clear();
        assertThat(deaths.watched.keySet()).containsExactly("t2");
        link(A).call("light.dim", CoreProtocol.KEY_PERMILLE, 300);
        deaths.kill("t2");
        assertThat(light).hasSize(1);
        light.get(0).run();
        assertThat(hal.calls).containsExactly("user", "dim 300", "back").inOrder();
    }

    /** The same for a module that lets go and begins anew at once. */
    @Test void aModuleThatClosesAndOpensAgain() {
        List<Runnable> light = new ArrayList<>();
        core.goneThread(light::add);
        link(A).open("t1");
        link(A).close();
        link(A).open("t2");
        for (Runnable undo : light) undo.run();
        assertThat(deaths.watched.keySet()).containsExactly("t2");
    }

    @Test void theSettingsOfACallerWithoutAPackage() {
        for (String pkg : new String[] {null, ""}) {
            CoreCalls.Caller who = new CoreCalls.Caller(true, false, "uid:10079", 10079, pkg);
            for (String verb : new String[] {"get", "put", "remove", "all"}) {
                assertThat(link(who).call("settings." + verb, CoreProtocol.KEY_KEY, "mode").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_LIMIT);
            }
            assertThat(link(who).call("settings.nope").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
        }
        assertThat(link(A).call("settings.nope").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
        assertThat(store.m).isEmpty();
    }

    private Map<String, Object> put(String key, String value) {
        Map<String, Object> a = new HashMap<>();
        a.put(CoreProtocol.KEY_KEY, key);
        a.put(CoreProtocol.KEY_VALUE, value);
        return core.call(A, "settings.put", a);
    }

    @Test void aSettingFillsItsLimitsAndNoMore() {
        String longest = "k".repeat(ModuleSettings.MAX_KEY), biggest = "x".repeat(ModuleSettings.MAX_VALUE);
        assertThat(put(longest, biggest).get(CoreProtocol.KEY_OK)).isEqualTo(true);
        assertThat(link(A).call("settings.get", CoreProtocol.KEY_KEY, longest).get(CoreProtocol.KEY_VALUE)).isEqualTo(biggest);
        for (String bad : new String[] {null, "", longest + "k", "Big"}) {
            assertThat(put(bad, "1").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_BAD_ARGS);
            assertThat(link(A).call("settings.get", CoreProtocol.KEY_KEY, bad).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_BAD_ARGS);
            assertThat(link(A).call("settings.remove", CoreProtocol.KEY_KEY, bad).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_BAD_ARGS);
        }
        assertThat(put("mode", null).get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_BAD_ARGS);
        assertThat(store.m.get(A.pkg).keySet()).containsExactly(longest);
    }

    /** The storage of the projector is full: the module hears it, for its settings and for its row, and no change is told. */
    @Test void aStoreThatDoesNotTakeTheValue() {
        store.full = true;
        assertThat(put("mode", "cut").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_FAILED);
        assertThat(rows.set(A.pkg, ROWS.row("dynamic_light"), "deep")).isFalse();
        assertThat(events.seq()).isEqualTo(0);
        assertThat(link(A).call("rows.nope").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }

    /** What a poll answers a module that saw everything up to {@code since}: the numbers, then whether it missed something. */
    private String polled(Object since) {
        Map<String, Object> r = link(A).call("events.poll", CoreProtocol.KEY_SINCE, since);
        return r.get(CoreProtocol.KEY_SEQS) + " lost=" + r.get("lost");
    }

    @Test void aModuleHearsWhatCameAfterTheNumberItSaw() {
        assertThat(polled(0L)).isEqualTo(" lost=false");
        for (int k = 1; k <= 3; k++) events.post(CoreProtocol.EV_SIGNAL, "s" + k);
        assertThat(polled(0L)).isEqualTo("1,2,3 lost=false");
        assertThat(polled(1)).isEqualTo("2,3 lost=false");
        assertThat(polled(3L)).isEqualTo(" lost=false");
        assertThat(polled("1")).isEqualTo("1,2,3 lost=false");         // no number: from the beginning
        for (int k = 4; k <= CoreEvents.KEEP + 10; k++) events.post(CoreProtocol.EV_SIGNAL, "s" + k);
        assertThat(polled(10L)).endsWith(" lost=false");                // the oldest kept one is the next
        assertThat(polled(9L)).endsWith(" lost=true");
        assertThat(link(A).call("events.nope").get(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }
}
