// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.control.Projector;

/**
 * CoreCalls: what a trusted caller may ask of the projector through Lumen Core. The menu's own engine answers (the
 * same Projector the network API drives); an untrusted caller gets "denied" before anything runs; family
 * capabilities ("light.set") reach only their capability and learn when a client is gone.
 */
public final class CoreCallsTest {
    static final CoreCalls.Caller MODULE = new CoreCalls.Caller(true, false, "uid:10077");
    static final CoreCalls.Caller PLATFORM = new CoreCalls.Caller(false, true, "uid:1000");
    static final CoreCalls.Caller NOBODY = new CoreCalls.Caller(false, false, "uid:10099");

    /** The menu engine as a test sees it: two features, values, outcomes by id. */
    static final class FakeProjector implements Projector {
        final Map<String, String> values = new LinkedHashMap<>();
        final java.util.Set<String> unread = new java.util.TreeSet<>();
        final List<String> calls = new ArrayList<>();
        Outcome next = Outcome.DONE;

        FakeProjector() {
            values.put("picture.mode", "cinema");
            values.put("sound.volume", "12");
        }

        @Override public Map<String, String> info() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("model", "g0111");
            m.put("build", "x50-1.0.10-beta40");
            return m;
        }

        @Override public List<Feature> features() {
            return Arrays.asList(new Feature("picture.mode", CHOICE, Arrays.asList("cinema", "game", "vivid"), 0, 0),
                    new Feature("sound.volume", SLIDER, Collections.emptyList(), 0, 100),
                    new Feature("focus.af_now", ACTION, Collections.emptyList(), 0, 0));
        }

        @Override public Map<String, String> read() { return new LinkedHashMap<>(values); }

        @Override public Reading reading() { return new Reading(read(), unread); }

        @Override public Outcome set(String id, String value) {
            calls.add("set " + id + "=" + value);
            if (next.kind == Outcome.Kind.DONE) values.put(id, value);
            return next;
        }

        @Override public Outcome run(String id) { calls.add("run " + id); return next; }

        @Override public Outcome open(String id) { calls.add("open " + id); return next; }

        @Override public boolean key(String key, String action) { return false; }

        @Override public int[] volume() { return new int[] {0, 0}; }

        @Override public boolean setVolume(int step) { return false; }

        @Override public Boolean muted() { return null; }

        @Override public boolean awake() { return true; }

        @Override public Outcome standby() { return Outcome.FAILED; }

        @Override public Boolean pictureOff() { return null; }

        @Override public Outcome pictureOff(boolean off) { return Outcome.FAILED; }

        @Override public List<String> inputs() { return Collections.emptyList(); }

        @Override public String input() { return null; }

        @Override public Outcome input(String input) { return Outcome.FAILED; }

        @Override public Outcome autofocus() { return Outcome.FAILED; }

        @Override public void notice(String what, String arg) { }
    }

    /** A capability that records its calls and the clients it was told are gone. */
    static final class FakeLight implements CoreCalls.Capability {
        final List<String> calls = new ArrayList<>();
        final List<Object> gone = new ArrayList<>();

        @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
            calls.add(verb + " " + args.get(CoreProtocol.KEY_VALUE) + " by " + client);
            if ("boom".equals(verb)) throw new IllegalStateException("hal");
            if (!"set".equals(verb) && !"user".equals(verb)) return null;
            Map<String, Object> r = new HashMap<>();
            r.put(CoreProtocol.KEY_VALUE, 700);
            return r;
        }

        @Override public void clientGone(Object client) { gone.add(client); }
    }

    private final FakeProjector p = new FakeProjector();
    private final FakeLight light = new FakeLight();
    private final CoreCalls core = new CoreCalls(() -> p, () -> "abc123", () -> 150L, Collections.singletonMap("light", light));

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static void ok(Map<String, Object> r) {
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
    }

    private static void err(Map<String, Object> r, String why) {
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(false);
        assertThat(r.get(CoreProtocol.KEY_ERROR)).isEqualTo(why);
    }

    @Test
    public void untrustedCallerIsDeniedEverything() {
        for (String op : new String[] {"info", "features", "read", "set", "run", "open", "light.set", "nope"}) {
            err(core.call(NOBODY, op, args(CoreProtocol.KEY_ID, "picture.mode", CoreProtocol.KEY_VALUE, "game")),
                    CoreProtocol.ERR_DENIED);
        }
        assertThat(p.calls).isEmpty();
        assertThat(light.calls).isEmpty();
        err(core.call(null, "info", args()), CoreProtocol.ERR_DENIED);
    }

    @Test
    public void infoNamesTheUnit() {
        for (CoreCalls.Caller who : new CoreCalls.Caller[] {MODULE, PLATFORM}) {
            Map<String, Object> r = core.call(who, CoreProtocol.OP_INFO, args());
            ok(r);
            assertThat(r.get(CoreProtocol.KEY_MODEL)).isEqualTo("g0111");
            assertThat(r.get(CoreProtocol.KEY_LUMEN)).isEqualTo("x50-1.0.10-beta40");
            assertThat(r.get(CoreProtocol.KEY_SERIAL_SHA256)).isEqualTo("abc123");
            assertThat(r.get(CoreProtocol.KEY_API)).isEqualTo(CoreProtocol.API);
            assertThat(r.get(CoreProtocol.KEY_LUMEN_CODE)).isEqualTo(150L);
            assertThat((String[]) r.get(CoreProtocol.KEY_CAPABILITIES)).asList().containsExactly("light");
        }
    }

    @Test
    public void infoGivesTheUnitNeverTheSerialAndTheStockVersion() {
        Map<String, Object> r = core.call(MODULE, CoreProtocol.OP_INFO, args());
        assertThat(r.get(CoreProtocol.KEY_UNIT)).isEqualTo("");                       // none handed over yet
        assertThat(r.get(CoreProtocol.KEY_STOCK)).isEqualTo("");
        core.unitFacts(() -> "0a1f", () -> "v1.2.64");
        r = core.call(MODULE, CoreProtocol.OP_INFO, args());
        assertThat(r.get(CoreProtocol.KEY_UNIT)).isEqualTo("0a1f");
        assertThat(r.get(CoreProtocol.KEY_STOCK)).isEqualTo("v1.2.64");
        core.unitFacts(() -> "XG0111ABCDEF", null);                                    // never anything but a unit
        assertThat(core.call(MODULE, CoreProtocol.OP_INFO, args()).get(CoreProtocol.KEY_UNIT)).isEqualTo("");
    }

    @Test
    public void featuresAsParallelArrays() {
        Map<String, Object> r = core.call(MODULE, CoreProtocol.OP_FEATURES, args());
        ok(r);
        assertThat((String[]) r.get(CoreProtocol.KEY_IDS)).asList()
                .containsExactly("picture.mode", "sound.volume", "focus.af_now").inOrder();
        assertThat((String[]) r.get(CoreProtocol.KEY_KINDS)).asList().containsExactly("choice", "slider", "action").inOrder();
        assertThat((String[]) r.get(CoreProtocol.KEY_OPTIONS)).asList().containsExactly("cinema|game|vivid", "", "").inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_MAX)).asList().containsExactly(0, 100, 0).inOrder();
        assertThat((int[]) r.get(CoreProtocol.KEY_MIN)).asList().containsExactly(0, 0, 0).inOrder();
    }

    @Test
    public void readOneOrAll() {
        Map<String, Object> one = core.call(MODULE, CoreProtocol.OP_READ, args(CoreProtocol.KEY_ID, "picture.mode"));
        ok(one);
        assertThat(one.get(CoreProtocol.KEY_VALUE)).isEqualTo("cinema");
        err(core.call(MODULE, CoreProtocol.OP_READ, args(CoreProtocol.KEY_ID, "picture.nope")), CoreProtocol.ERR_BAD_ARGS);
        Map<String, Object> all = core.call(MODULE, CoreProtocol.OP_READ, args());
        ok(all);
        assertThat((String[]) all.get(CoreProtocol.KEY_IDS)).asList().containsExactly("picture.mode", "sound.volume").inOrder();
        assertThat((String[]) all.get(CoreProtocol.KEY_VALUES)).asList().containsExactly("cinema", "12").inOrder();
    }

    /** A value that the projector did not say is told as that: a module must not take it for "off", and not for a name that this projector lacks. */
    @Test
    public void whatTheProjectorDidNotSay() {
        p.unread.add("lamp.level");
        assertThat((String[]) core.call(MODULE, CoreProtocol.OP_READ, args()).get(CoreProtocol.KEY_UNREAD)).asList().containsExactly("lamp.level");
        err(core.call(MODULE, CoreProtocol.OP_READ, args(CoreProtocol.KEY_ID, "lamp.level")), CoreProtocol.ERR_NOT_READY);
        err(core.call(MODULE, CoreProtocol.OP_READ, args(CoreProtocol.KEY_ID, "lamp.nope")), CoreProtocol.ERR_BAD_ARGS);
    }

    /** The answer of a write has the value that is there after it, which need not be the one that was asked for. */
    @Test
    public void aWriteAnswersTheValueThatIsThere() {
        Map<String, Object> a = args(CoreProtocol.KEY_ID, "picture.mode", CoreProtocol.KEY_VALUE, "game");
        assertThat(core.call(MODULE, CoreProtocol.OP_SET, a)).doesNotContainKey(CoreProtocol.KEY_VALUE);      // nobody has read it
        p.next = Projector.Outcome.done("cinema");
        Map<String, Object> r = core.call(MODULE, CoreProtocol.OP_SET, a);
        ok(r);
        assertThat(r.get(CoreProtocol.KEY_VALUE)).isEqualTo("cinema");
    }

    @Test
    public void setRunOpenGoThroughTheMenuEngine() {
        ok(core.call(MODULE, CoreProtocol.OP_SET, args(CoreProtocol.KEY_ID, "picture.mode", CoreProtocol.KEY_VALUE, "game")));
        ok(core.call(PLATFORM, CoreProtocol.OP_RUN, args(CoreProtocol.KEY_ID, "focus.af_now")));
        ok(core.call(MODULE, CoreProtocol.OP_OPEN, args(CoreProtocol.KEY_ID, "picture.mode")));
        assertThat(p.calls).containsExactly("set picture.mode=game", "run focus.af_now", "open picture.mode").inOrder();
        assertThat(p.values.get("picture.mode")).isEqualTo("game");
    }

    @Test
    public void outcomesBecomeErrors() {
        p.next = Projector.Outcome.refused("lumen_note_hdr");
        Map<String, Object> r = core.call(MODULE, CoreProtocol.OP_SET, args(CoreProtocol.KEY_ID, "picture.mode", CoreProtocol.KEY_VALUE, "vivid"));
        err(r, CoreProtocol.ERR_REFUSED);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo("lumen_note_hdr");
        p.next = Projector.Outcome.FAILED;
        err(core.call(MODULE, CoreProtocol.OP_RUN, args(CoreProtocol.KEY_ID, "focus.af_now")), CoreProtocol.ERR_FAILED);
        p.next = Projector.Outcome.TIMEOUT;
        err(core.call(MODULE, CoreProtocol.OP_OPEN, args(CoreProtocol.KEY_ID, "x")), CoreProtocol.ERR_TIMEOUT);
        p.next = Projector.Outcome.NOT_READY;
        err(core.call(MODULE, CoreProtocol.OP_OPEN, args(CoreProtocol.KEY_ID, "x")), CoreProtocol.ERR_NOT_READY);
    }

    @Test
    public void setNeedsIdAndValue() {
        err(core.call(MODULE, CoreProtocol.OP_SET, args(CoreProtocol.KEY_ID, "picture.mode")), CoreProtocol.ERR_BAD_ARGS);
        err(core.call(MODULE, CoreProtocol.OP_SET, args(CoreProtocol.KEY_VALUE, "x")), CoreProtocol.ERR_BAD_ARGS);
        err(core.call(MODULE, CoreProtocol.OP_RUN, args()), CoreProtocol.ERR_BAD_ARGS);
        err(core.call(MODULE, CoreProtocol.OP_SET, args(CoreProtocol.KEY_ID, "", CoreProtocol.KEY_VALUE, "x")), CoreProtocol.ERR_BAD_ARGS);
        assertThat(p.calls).isEmpty();
    }

    @Test
    public void noMenuEngineYetIsNotReady() {
        CoreCalls early = new CoreCalls(() -> null, () -> "", () -> null, Collections.emptyMap());
        err(early.call(MODULE, CoreProtocol.OP_FEATURES, args()), CoreProtocol.ERR_NOT_READY);
        err(early.call(MODULE, CoreProtocol.OP_SET, args(CoreProtocol.KEY_ID, "a", CoreProtocol.KEY_VALUE, "b")), CoreProtocol.ERR_NOT_READY);
        Map<String, Object> info = early.call(MODULE, CoreProtocol.OP_INFO, args());
        ok(info);                                                    // info still answers from the image's facts
        assertThat(info.get(CoreProtocol.KEY_MODEL)).isEqualTo("");
        assertThat(info.get(CoreProtocol.KEY_LUMEN_CODE)).isEqualTo(0L);
        CoreCalls throwing = new CoreCalls(() -> { throw new IllegalStateException("menu"); }, () -> "", () -> 0L, Collections.emptyMap());
        err(throwing.call(MODULE, CoreProtocol.OP_READ, args()), CoreProtocol.ERR_NOT_READY);
    }

    @Test
    public void capabilityCallsReachTheirCapabilityOnly() {
        Map<String, Object> r = core.call(MODULE, "light.set", args(CoreProtocol.KEY_VALUE, 500));
        ok(r);
        assertThat(r.get(CoreProtocol.KEY_VALUE)).isEqualTo(700);
        assertThat(light.calls).containsExactly("set 500 by uid:10077 module");
        err(core.call(MODULE, "light.nope", args()), CoreProtocol.ERR_UNKNOWN_OP);
        err(core.call(MODULE, "frames.next", args()), CoreProtocol.ERR_UNKNOWN_OP);
        err(core.call(MODULE, "nope", args()), CoreProtocol.ERR_UNKNOWN_OP);
        err(core.call(MODULE, "light.boom", args()), CoreProtocol.ERR_FAILED);
        err(core.call(MODULE, null, args()), CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test
    public void clientGoneReachesEveryCapability() {
        core.clientGone("token-1");
        assertThat(light.gone).containsExactly("token-1");
    }

    /** The kill switch runs on the family's HAL thread, never on the caller's (the main thread refuses vendor calls). */
    @Test
    public void clientGoneRunsOnTheFamilysThread() {
        List<Runnable> hal = new ArrayList<>();
        core.goneThread(hal::add);
        core.clientGone("token-2");
        assertThat(light.gone).isEmpty();
        hal.forEach(Runnable::run);
        assertThat(light.gone).containsExactly("token-2");
        core.goneThread(null);                              // none given: the HAL thread stays
        core.clientGone("token-3");
        assertThat(light.gone).containsExactly("token-2");
        assertThat(hal).hasSize(2);
    }

    @Test
    public void callerClassification() {
        assertThat(MODULE.trusted()).isTrue();
        assertThat(PLATFORM.trusted()).isTrue();
        assertThat(NOBODY.trusted()).isFalse();
        assertThat(MODULE.toString()).contains("module");
        assertThat(PLATFORM.toString()).contains("platform");
    }

    /**
     * Who holds a light or a session is the app, by its uid: the notice of its removal knows neither its signer nor its log name.
     * Only callers whose uid nobody knows are told apart by their names.
     */
    @Test
    public void anAppIsTheSameByItsUid() {
        for (int uid : new int[] {0, 10077}) {
            CoreCalls.Caller calls = new CoreCalls.Caller(true, false, "uid:" + uid + " a", uid, "org.lumen.module.a");
            CoreCalls.Caller removed = CoreCalls.Caller.of(uid, "org.lumen.module.a");
            assertThat(removed).isEqualTo(calls);
            assertThat(removed.hashCode()).isEqualTo(calls.hashCode());
            assertThat(calls).isNotEqualTo(CoreCalls.Caller.of(uid + 1, "org.lumen.module.a"));
            assertThat(calls).isNotEqualTo(new CoreCalls.Caller(true, false, calls.who));
        }
        assertThat(MODULE).isEqualTo(new CoreCalls.Caller(false, false, "uid:10077"));
        assertThat(MODULE).isNotEqualTo(NOBODY);
        assertThat(MODULE).isNotEqualTo("uid:10077");
    }

    @Test
    public void aCapabilityThatNamesNoVerbsIsListedWithoutThem() {
        Map<String, Object> r = core.call(MODULE, CoreProtocol.OP_CAPS, args());
        ok(r);
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).asList().containsExactly("light");
        assertThat((String[]) r.get(CoreProtocol.KEY_VERBS)).asList().containsExactly("");
        assertThat((String[]) r.get(CoreProtocol.KEY_LIMITS)).asList().containsExactly("");
    }
}
