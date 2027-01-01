// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Several modules at the same piece of the projector, over the whole Core with a vendor that the test plays: who gets it, what the other
 * one hears, and that nothing stays when a module is switched off, dies, or never said who it is. The faults: two modules that write in
 * turns (the light flickers, the source reads its EDID again and again), and a projector that keeps the change of a module that is gone.
 *
 * <p>{@link #RULES} is the table of docs/architecture/LUMEN_CORE_API.md, "When two modules want the same". A new capability needs a row.
 */
final class ModulesTogetherTest {
    static final CoreCalls.Caller A = CoreApiTest.A, B = CoreApiTest.B;

    /** What Core does when a second module wants what one has. */
    enum Rule {
        /** The second one hears {@code busy} or {@code replaced} until the first one is done. */
        FIRST,
        /** The second one gets it, and the first one hears that. */
        NEWEST,
        /** Each has its own, or they only read. */
        EACH,
        /** The adapter has the rule and its test. */
        FAMILY
    }

    static final Map<String, Rule> RULES = new TreeMap<>(Map.ofEntries(Map.entry(CoreProtocol.CAP_LIGHT, Rule.FIRST),
            Map.entry(CoreProtocol.CAP_HDMI_AUDIO, Rule.FIRST), Map.entry(CoreProtocol.CAP_HDMI_DV, Rule.FIRST),
            Map.entry(CoreProtocol.CAP_DV_BLACK, Rule.FIRST), Map.entry(CoreProtocol.CAP_COLOR_SPACE, Rule.FIRST),
            Map.entry(CoreProtocol.CAP_FAN, Rule.FIRST), Map.entry(CoreProtocol.CAP_GLASSES, Rule.FIRST), Map.entry(CoreProtocol.CAP_HUD, Rule.FIRST),
            Map.entry(CoreProtocol.CAP_STEREO, Rule.NEWEST),
            Map.entry(CoreProtocol.CAP_OVERLAY, Rule.NEWEST), Map.entry(CoreProtocol.CAP_KMOD, Rule.EACH),
            Map.entry(CoreProtocol.CAP_SESSION, Rule.EACH), Map.entry(CoreProtocol.CAP_SETTINGS, Rule.EACH),
            Map.entry(CoreProtocol.CAP_ROWS, Rule.EACH), Map.entry(CoreProtocol.CAP_EVENTS, Rule.EACH),
            Map.entry(CoreProtocol.CAP_SIGNAL, Rule.EACH), Map.entry(CoreProtocol.CAP_SENSORS, Rule.EACH),
            Map.entry(CoreProtocol.CAP_SYSTEM, Rule.EACH),
            Map.entry(CoreProtocol.CAP_CEC, Rule.EACH), Map.entry(CoreProtocol.CAP_EDID, Rule.EACH),
            Map.entry(CoreProtocol.CAP_CONTROL, Rule.EACH), Map.entry(CoreProtocol.CAP_FRAMES, Rule.FAMILY),
            Map.entry(CoreProtocol.CAP_DBLE, Rule.FAMILY)));

    /** How a module takes each thing that only one can have. */
    static final Map<String, Object[]> TAKE = new LinkedHashMap<>();

    static {
        TAKE.put("light.dim", new Object[] {CoreProtocol.KEY_PERMILLE, 300});
        TAKE.put("light.off", new Object[] {});
        TAKE.put("hdmi_audio.pcm", new Object[] {CoreProtocol.KEY_CHANNELS, 6});
        TAKE.put("hdmi_dv.set", new Object[] {CoreProtocol.KEY_OFF, new int[] {2}});
        TAKE.put("dv_black.set", new Object[] {CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED});
        TAKE.put("colorspace.auto", new Object[] {CoreProtocol.KEY_VALUE, "bt2020"});
        TAKE.put("hud.line", new Object[] {CoreProtocol.KEY_TEXT, "HDR10"});
        TAKE.put("fan.set", new Object[] {CoreProtocol.KEY_VALUE, "7"});
        TAKE.put("glasses.set", new Object[] {CoreProtocol.KEY_VALUE, CoreProtocol.GLASSES_ON});
        TAKE.put("stereo.set", new Object[] {CoreProtocol.KEY_VALUE, "sbs"});
        TAKE.put("overlay.show", new Object[] {CoreProtocol.KEY_TITLE, "card"});
    }

    // ------------------------------------------------------------------ the projector

    final long[] now = {100_000};
    final CoreApiTest.Deaths deaths = new CoreApiTest.Deaths();
    final Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
    final CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
    /** What Core does later, by its time. */
    final TreeMap<Long, List<Runnable>> later = new TreeMap<>();
    final CoreSessions sessions = new CoreSessions(deaths, core::clientGone, () -> now[0],
            (ms, look) -> later.computeIfAbsent(now[0] + ms, t -> new ArrayList<>()).add(look));
    final LightGovernorTest.Hal hal = new LightGovernorTest.Hal();
    final LightGovernor light = new LightGovernor(hal, LightGovernorTest.LIM, new LightGovernorTest.Marks(), () -> now[0], null);
    final HdmiAudioCapTest.FakeUnit edid = new HdmiAudioCapTest.FakeUnit();
    final HdmiAudioCap copies = new HdmiAudioCap(edid);
    final DvBlackCap black = new DvBlackCap(new DvBlackCapTest.Fake(), (job, afterMs) -> job.run());
    final StereoCapTest.Unit video = new StereoCapTest.Unit();
    final OverlayCapTest.Drawn drawn = new OverlayCapTest.Drawn();
    final ColorSpaceCap colours = new ColorSpaceCap(new ColorSpaceCapTest.Row(), () -> now[0]);
    final FanCapTest.Vendor fans = new FanCapTest.Vendor();
    final GlassesCapTest.Engine glasses = new GlassesCapTest.Engine();
    final List<String> lines = new ArrayList<>();
    final HudCap hud = new HudCap(new CoreEvents(), () -> now[0], c -> true, new HudCapTest.Unit(), text -> lines.add(text == null ? "-" : text));

    ModulesTogetherTest() {
        edid.stock.replaceAll((name, stock) -> EdidDolbyTest.dvLike());
        caps.put(CoreProtocol.CAP_SESSION, sessions);
        caps.put(CoreProtocol.CAP_LIGHT, light);
        caps.put(CoreProtocol.CAP_HDMI_AUDIO, copies);
        caps.put(CoreProtocol.CAP_HDMI_DV, copies.dolby());
        caps.put(CoreProtocol.CAP_DV_BLACK, black);
        caps.put(CoreProtocol.CAP_STEREO, new StereoCap(video, null, new CoreEvents(), () -> now[0]));
        caps.put(CoreProtocol.CAP_OVERLAY, new OverlayCap(() -> now[0], c -> true, drawn));
        caps.put(CoreProtocol.CAP_HUD, hud);
        caps.put(CoreProtocol.CAP_COLOR_SPACE, colours);
        caps.put(CoreProtocol.CAP_FAN, new FanCap(fans, new FanCapTest.Disk(), Debt.ONCE));
        caps.put(CoreProtocol.CAP_GLASSES, new GlassesCap(glasses, (name, value) -> { }, (job, afterMs) -> job.run()));
        core.heard(sessions::heard);
    }

    /** Time goes by. */
    void pass(long ms) {
        long end = now[0] + ms;
        while (!later.isEmpty() && later.firstKey() <= end) {
            Map.Entry<Long, List<Runnable>> due = later.pollFirstEntry();
            now[0] = due.getKey();
            due.getValue().forEach(Runnable::run);
        }
        now[0] = end;
    }

    Map<String, Object> ask(CoreCalls.Caller who, String op, Object... args) {
        Map<String, Object> a = new HashMap<>();
        for (int k = 0; k < args.length; k += 2) a.put((String) args[k], args[k + 1]);
        Map<String, Object> r = core.call(who, op, a);
        assertWithMessage(op).that(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
        return r;
    }

    void open(CoreCalls.Caller who) { ask(who, "session.open", CoreProtocol.KEY_TOKEN, who.pkg); }

    /** {@code who} takes {@code op}: null when it has it, else the word that it hears. */
    String take(CoreCalls.Caller who, String op) {
        Map<String, Object> r = ask(who, op, TAKE.get(op));
        if (Boolean.TRUE.equals(r.get(CoreProtocol.KEY_BUSY))) return CoreProtocol.KEY_BUSY;
        return Boolean.TRUE.equals(r.get(CoreProtocol.KEY_REFUSED)) ? (String) r.get(CoreProtocol.KEY_REASON) : null;
    }

    /** What a module has changed on this projector and what is not back yet. */
    Set<String> changed() {
        Set<String> c = new TreeSet<>();
        if (light.heldDim()) c.add("light.dim");
        if (light.heldOff()) c.add("light.off");
        if ((int) ask(B, "hdmi_audio.info").get(CoreProtocol.KEY_CHANNELS) != 2) c.add("hdmi_audio.pcm");
        if (((int[]) ask(B, "hdmi_dv.info").get(CoreProtocol.KEY_OFF)).length > 0) c.add("hdmi_dv.set");
        if (!DvBlackCap.STOCK.equals(ask(B, "dv_black.info").get(CoreProtocol.KEY_VALUE))) c.add("dv_black.set");
        if (colours.autoToken() != null) c.add("colorspace.auto");
        if (!"auto".equals(fans.has)) c.add("fan.set");
        if (glasses.wish.place()) c.add("glasses.set");
        if (hud.on()) c.add("hud.line");
        if (!"off".equals(video.mode)) c.add("stereo.set");
        if (drawn.last() != null) c.add("overlay.show");
        return c;
    }

    // ------------------------------------------------------------------ who gets it

    @Test void everyCapabilityHasItsRule() throws Exception {
        Set<String> all = new TreeSet<>();
        for (Field f : CoreProtocol.class.getFields()) if (f.getName().startsWith("CAP_")) all.add((String) f.get(null));
        assertThat(RULES.keySet()).containsExactlyElementsIn(all);
        Set<String> taken = new TreeSet<>();
        for (String op : TAKE.keySet()) taken.add(CoreProtocol.capabilityOf(op));
        Set<String> one = new TreeSet<>(all);
        one.removeIf(c -> RULES.get(c) == Rule.EACH || RULES.get(c) == Rule.FAMILY);
        assertThat(taken).isEqualTo(one);
    }

    @Test void theSecondModuleWaitsForTheFirst() {
        open(A);
        open(B);
        for (String op : TAKE.keySet()) {
            if (RULES.get(CoreProtocol.capabilityOf(op)) != Rule.FIRST) continue;
            assertWithMessage(op).that(take(A, op)).isNull();
            assertWithMessage(op + " of the other").that(take(B, op)).isAnyOf(CoreProtocol.KEY_BUSY, CoreProtocol.WHY_REPLACED);
            assertWithMessage(op).that(changed()).containsExactly(op);
            deaths.kill(A.pkg);
            assertWithMessage(op + " after the end of the first").that(changed()).isEmpty();
            pass(1_000);
            assertWithMessage(op + " of the other").that(take(B, op)).isNull();
            ask(B, "session.close");
            assertWithMessage(op).that(changed()).isEmpty();
            pass(1_000);
            open(A);
            open(B);
        }
    }

    @Test void theNewestCardIsShownAndTheFirstModuleHearsIt() {
        open(A);
        open(B);
        take(A, "overlay.show");
        assertThat(take(B, "overlay.show")).isNull();
        pass(1_000);
        assertThat(take(A, "overlay.show")).isEqualTo(CoreProtocol.WHY_REPLACED);
        deaths.kill(A.pkg);
        assertThat(changed()).containsExactly("overlay.show");               // it is the card of the other
        deaths.kill(B.pkg);
        assertThat(changed()).isEmpty();
    }

    /** The 3D row of the user goes before Auto 3D: the last one to set a mode has it, and the end of the first changes nothing. */
    @Test void theNewest3dModeStays() {
        open(A);
        open(B);
        take(A, "stereo.set");
        ask(B, "stereo.set", CoreProtocol.KEY_VALUE, "tb");
        assertThat(ask(A, "stereo.info")).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, true, CoreProtocol.KEY_VALUE, "tb");
        deaths.kill(A.pkg);
        assertThat(video.mode).isEqualTo("tb");
        deaths.kill(B.pkg);
        assertThat(video.mode).isEqualTo("off");
    }

    /** A black frame turns the light off although another module dims it, and nobody dims a light that is off. */
    @Test void offGoesBeforeADim() {
        open(A);
        open(B);
        take(A, "light.dim");
        assertThat(take(B, "light.off")).isNull();
        pass(1_000);
        assertThat(take(A, "light.dim")).isEqualTo(CoreProtocol.KEY_BUSY);
        ask(B, "light.on");
        assertThat(take(A, "light.dim")).isNull();
    }

    /** While one module steers the colour space, another one can neither write it nor say that it steers. */
    @Test void oneModuleSteersTheColourSpace() {
        open(A);
        open(B);
        take(A, "colorspace.auto");
        assertThat(ask(B, "colorspace.set", CoreProtocol.KEY_VALUE, "bt709")).containsEntry(CoreProtocol.KEY_REASON, CoreProtocol.KEY_BUSY);
        ask(B, "colorspace.auto");                                             // "none" of a module that steers nothing
        assertThat(colours.autoToken()).isEqualTo("bt2020");
        assertThat(ask(A, "colorspace.set", CoreProtocol.KEY_VALUE, "bt709")).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        ask(A, "colorspace.auto");
        assertThat(ask(B, "colorspace.set", CoreProtocol.KEY_VALUE, "bt2020")).doesNotContainKey(CoreProtocol.KEY_REFUSED);
    }

    // ------------------------------------------------------------------ what stays

    void takeAll() {
        for (String op : TAKE.keySet()) if (!op.equals("light.off")) assertWithMessage(op).that(take(A, op)).isNull();
        assertThat(changed()).hasSize(TAKE.size() - 1);
    }

    @Test void nothingStaysOfAModuleThatDies() {
        open(A);
        takeAll();
        deaths.kill(A.pkg);
        assertThat(changed()).isEmpty();
        assertThat(edid.bound).isNull();
        assertThat(hal.calls).contains("back");
    }

    /** Its package is removed or replaced: Android tells Core, whatever the process still does. */
    @Test void nothingStaysOfAModuleThatIsRemoved() {
        open(A);
        takeAll();
        core.clientGone(CoreCalls.Caller.of(A.uid, A.pkg));
        assertThat(changed()).isEmpty();
    }

    /**
     * A module that has no session: an older one that ran on while Core started anew, or a call that came after the session had ended. Nobody
     * tells its end, so what it holds goes when it has said nothing for a minute, and not while it still calls.
     */
    @Test void nothingStaysOfAModuleWithoutASessionThatFallsSilent() {
        open(A);
        ask(A, "session.close");
        takeAll();
        for (int k = 0; k < 10; k++) {
            pass(CoreSessions.SILENT_MS / 2);
            ask(A, "hdmi_audio.info");
        }
        assertThat(changed()).containsAtLeast("hdmi_audio.pcm", "hdmi_dv.set", "dv_black.set", "stereo.set");
        pass(CoreSessions.SILENT_MS);
        assertThat(changed()).isEmpty();
        pass(CoreSessions.SILENT_MS);                                          // changed() is a question of B, which has no session either
        assertThat(later).isEmpty();                                           // and nobody is looked after for ever
    }

    /** It may come back, still without a session, and fall silent again. Each of its ends is one undo, and one look is enough for all of its calls. */
    @Test void eachSilenceIsOneEnd() {
        for (int k = 1; k <= 2; k++) {
            take(A, "light.dim");
            ask(A, "light.info");
            assertThat(later.values().stream().mapToInt(List::size).sum()).isEqualTo(1);
            pass(CoreSessions.SILENT_MS);
            assertThat(light.heldDim()).isFalse();
            assertThat(later).isEmpty();
            assertThat(hal.calls.stream().filter("back"::equals).count()).isEqualTo(k);
        }
        take(B, "light.dim");                                                  // of another one the look that comes knows nothing any more
        pass(CoreSessions.SILENT_MS);
        assertThat(hal.calls.stream().filter("back"::equals).count()).isEqualTo(3);
    }

    /** One that opens its session after it has taken something is watched by it, however long it is silent. */
    @Test void aSessionTakesTheWatchOver() {
        take(A, "hdmi_audio.pcm");
        open(A);
        open(B);
        pass(10 * CoreSessions.SILENT_MS);
        assertThat(changed()).containsExactly("hdmi_audio.pcm");
        assertThat(later).isEmpty();
        deaths.kill(A.pkg);
        assertThat(changed()).isEmpty();
    }

    // ------------------------------------------------------------------ the levels

    /** The first level of each operation, apps/core/lumen-module-api/levels.tsv. The build of the modules works out from it which Core they need. */
    @Test void everyOperationHasItsLevel() throws Exception {
        Map<String, Integer> level = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.root"), "apps/core/lumen-module-api/levels.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\t");
            assertWithMessage(line).that(f.length).isAtLeast(2);
            assertWithMessage(line).that(level.put(f[0], Integer.valueOf(f[1]))).isNull();
            for (int k = 2; k < f.length; k++) level.put(f[0] + " " + f[k].substring(0, f[k].indexOf('=')), Integer.valueOf(f[k].substring(f[k].indexOf('=') + 1)));
        }
        Set<String> offered = new TreeSet<>(List.of(CoreProtocol.OP_CAPS, CoreProtocol.OP_FEATURES, CoreProtocol.OP_INFO, CoreProtocol.OP_OPEN,
                CoreProtocol.OP_READ, CoreProtocol.OP_RUN, CoreProtocol.OP_SET));
        caps.forEach((name, c) -> { for (String verb : c.verbs()) offered.add(name + "." + verb); });
        assertThat(level.keySet()).containsAtLeastElementsIn(offered);
        for (String name : RULES.keySet()) assertWithMessage(name).that(level.keySet().stream().anyMatch(op -> op.startsWith(name + "."))).isTrue();
        level.forEach((op, l) -> {
            assertWithMessage(op).that(l).isAtLeast(CoreProtocol.API_MIN);
            assertWithMessage(op).that(l).isAtMost(CoreProtocol.API);
        });
    }
}
