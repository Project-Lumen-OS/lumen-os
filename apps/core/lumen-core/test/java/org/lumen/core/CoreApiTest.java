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
 * The contract of Lumen Core API level 2 as a module sees it through ModuleLink:
 * the level and the capability query of this unit, the session whose death token is the kill switch, the module's own
 * settings with their limits, events (each answer carries the newest number), the served row's value, and that a level
 * 1 module still works. The reference table the design notes are generated from the same calls
 * and checked here (-Dlumen.update=true rewrites it).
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

        @Override public Map<String, String> all(String pkg) { return new HashMap<>(m.getOrDefault(pkg, new HashMap<>())); }

        @Override public boolean put(String pkg, String key, String value) {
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

    @Test void levelTwelveAndTheOldestLevelStillAnswered() {
        Map<String, Object> r = link(A).call(CoreProtocol.OP_INFO);
        assertThat(r.get(CoreProtocol.KEY_API)).isEqualTo(12);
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

    /**
     * The generated reference of the protocol matches this Core. Both API
     * docs are private (docs/repo/publish_audit.py EXCLUDE): the public export, which has neither, skips this.
     */
    @Test void referenceIsCurrent() throws Exception {
        java.nio.file.Path gsi = java.nio.file.Paths.get(System.getProperty("lumen.gsi"));
        java.nio.file.Path ref = gsi.resolve("docs/architecture/LUMEN_CORE_API_REF.md");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.exists(gsi.resolve("docs/architecture/LUMEN_CORE_API.md")),
                "the public export: the internal API docs are not in it");
        String want = CoreApiReference.render(core.call(A, CoreProtocol.OP_CAPS, new HashMap<>()));
        java.nio.file.Path fresh = java.nio.file.Files.createTempFile("LUMEN_CORE_API_REF", ".md");
        java.nio.file.Files.writeString(fresh, want);
        String have = java.nio.file.Files.exists(ref) ? java.nio.file.Files.readString(ref) : "";
        assertWithMessage("stale reference: cp " + fresh + " docs/architecture/LUMEN_CORE_API_REF.md").that(have).isEqualTo(want);
    }
}
