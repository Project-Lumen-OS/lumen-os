// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability hdmi_audio over a recorded fake unit: every bridge and relink call lands in a trace and each scenario pins
 * the trace line by line (the unit's side of the vendor: bind / unbind of the copies, the relink of one input). The
 * module's view (pcm, back, info) goes through CoreCalls like a provider call.
 */
class HdmiAudioCapTest {
    static final class FakeUnit implements HdmiAudioCap.Unit {
        final List<String> trace = Collections.synchronizedList(new ArrayList<>());
        final Map<String, byte[]> stock = new LinkedHashMap<>();
        volatile Map<String, byte[]> bound;
        volatile boolean earc = true, bindOk = true, reloadOk = true, unbindOk = true, bindThrows, stockGone;
        volatile int shown;
        /** set: bind (unbind) counts {@code *Inside} down and waits for {@code *Release} (a bridge that takes long) */
        volatile CountDownLatch bindInside, bindRelease, unbindInside, unbindRelease;

        FakeUnit() {
            for (int p = 1; p <= 3; p++) {
                stock.put("edid14_" + p + ".bin", EdidAudioTest.stockLike());
                stock.put("edid20_non_hrr_" + p + ".bin", EdidAudioTest.stockLike());
            }
        }

        @Override public boolean earcLinked() { return earc; }

        @Override public Map<String, byte[]> stock() throws Exception {
            trace.add("stock");
            if (stockGone) throw new Exception("bridge gone");
            return stock;
        }

        @Override public boolean bind(Map<String, byte[]> files) throws Exception {
            trace.add("bind " + files.size() + " " + EdidAudio.parse(files.values().iterator().next()).channels + "ch");
            slow(bindInside, bindRelease);
            if (bindThrows) throw new Exception("bridge gone");
            if (bindOk) bound = files;
            return bindOk;
        }

        @Override public boolean unbind() throws Exception {
            trace.add("unbind");
            slow(unbindInside, unbindRelease);
            if (!unbindOk) return false;
            bound = null;
            return true;
        }

        private static void slow(CountDownLatch inside, CountDownLatch release) throws InterruptedException {
            if (inside == null) return;
            inside.countDown();
            if (!release.await(120, TimeUnit.SECONDS)) throw new IllegalStateException("never released");
        }

        @Override public int shownPort() { return shown; }

        @Override public boolean reload(int port, String why) {
            trace.add("reload " + port + " " + why);
            return reloadOk;
        }

        @Override public String route() { return "dsp"; }
    }

    static final CoreCalls.Caller MOD = new CoreCalls.Caller(true, false, "mcpcm", 10123, "org.lumen.module.mcpcm");
    static final CoreCalls.Caller OTHER = new CoreCalls.Caller(true, false, "other", 10124, "org.lumen.module.other");

    final FakeUnit u = new FakeUnit();
    final HdmiAudioCap cap = new HdmiAudioCap(u);
    final CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L,
            new LinkedHashMap<>(Map.of(CoreProtocol.CAP_HDMI_AUDIO, cap)));

    Map<String, Object> pcm(CoreCalls.Caller who, Object ch) {
        Map<String, Object> a = new LinkedHashMap<>();
        if (ch != null) a.put("channels", ch);
        return core.call(who, "hdmi_audio.pcm", a);
    }

    Map<String, Object> call(CoreCalls.Caller who, String verb) {
        return core.call(who, "hdmi_audio." + verb, new LinkedHashMap<>());
    }

    @Test void fiveOneBindsEveryCopyAndReloadsTheInputOnScreen() {
        u.shown = 2;
        Map<String, Object> r = pcm(MOD, 6);
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
        assertThat(r.get("held")).isEqualTo(true);
        assertThat(r.get("channels")).isEqualTo(6);
        assertThat((int[]) r.get("ports")).isEqualTo(new int[] {2});
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch", "reload 2 multichannel PCM EDID").inOrder();
        for (Map.Entry<String, byte[]> f : u.bound.entrySet()) {
            assertThat(EdidAudio.onlyAudioChanged(u.stock.get(f.getKey()), f.getValue())).isTrue();
        }
        assertThat(cap.last()).isEqualTo("pcm 6 files 6");
        assertThat(cap.held()).containsExactly(2);
    }

    @Test void theSameAskAgainChangesNothingAnotherCountRebinds() {
        pcm(MOD, 6);
        u.trace.clear();
        assertThat(pcm(MOD, 6)).containsAtLeast("held", true, "channels", 6);
        assertThat(u.trace).isEmpty();
        u.shown = 1;
        Map<String, Object> r = pcm(MOD, 8);
        assertThat(r.get("channels")).isEqualTo(8);
        assertThat(u.trace).containsExactly("stock", "bind 6 8ch", "reload 1 multichannel PCM EDID").inOrder();
    }

    @Test void inputsNotOnScreenReadTheCopyWhenTheyComeOnScreenOnce() {
        pcm(MOD, 8);
        assertThat(u.trace).containsExactly("stock", "bind 6 8ch").inOrder();
        u.trace.clear();
        cap.onPort(3);
        cap.onPort(3);
        cap.onPort(0);
        cap.onPort(1);
        assertThat(u.trace).containsExactly("reload 3 multichannel PCM EDID", "reload 1 multichannel PCM EDID").inOrder();
        assertThat((int[]) call(MOD, "info").get("ports")).isEqualTo(new int[] {1, 3});
    }

    @Test void aRefusedReloadIsTriedAgainAtTheNextSession() {
        pcm(MOD, 6);
        u.reloadOk = false;
        cap.onPort(2);
        u.reloadOk = true;
        cap.onPort(2);
        cap.onPort(2);
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch", "reload 2 multichannel PCM EDID",
                "reload 2 multichannel PCM EDID").inOrder();
    }

    @Test void backGivesTheStockFilesAndEachInputReadsThemWhenOnScreen() {
        u.shown = 2;
        pcm(MOD, 6);
        cap.onPort(3);
        u.trace.clear();
        Map<String, Object> r = call(MOD, "back");
        assertThat(r.get("held")).isEqualTo(false);
        assertThat(r.get("channels")).isEqualTo(2);
        assertThat(u.trace).containsExactly("unbind", "reload 2 stock EDID").inOrder();
        u.trace.clear();
        cap.onPort(1);                                                        // never held the copy
        cap.onPort(3);
        cap.onPort(3);
        assertThat(u.trace).containsExactly("reload 3 stock EDID");
        assertThat(cap.held()).isEmpty();
        assertThat(cap.last()).isEqualTo("back: back");
    }

    /** The bridge does not answer while the module goes: the copies lie there still, so no input reads its EDID, and it is asked again when an input comes on the screen. */
    @Test void copiesThatTheBridgeDidNotTakeAwayAreAskedForAgain() {
        u.shown = 2;
        pcm(MOD, 6);
        u.trace.clear();
        u.unbindOk = false;
        core.clientGone(MOD);
        assertThat(call(MOD, "info")).containsAtLeast("held", false, "channels", 2);
        cap.onPort(3);
        assertThat(u.trace).containsExactly("unbind", "unbind").inOrder();
        u.unbindOk = true;
        u.shown = 3;
        cap.onPort(3);                                                        // it has never read the copy
        cap.onPort(2);
        cap.onPort(2);
        assertThat(u.trace).containsExactly("unbind", "unbind", "unbind", "reload 2 stock EDID").inOrder();
        assertThat(u.bound).isNull();
    }

    /** No input changes, so nothing but the time brings the next try: the source must not go on sending what nobody plays. */
    @Test void copiesThatTheBridgeDidNotTakeAwayGoWithoutAnotherInput() throws Exception {
        DvBlackCapTest.Later later = new DvBlackCapTest.Later();
        HdmiAudioCap c = new HdmiAudioCap(u, later);
        u.shown = 2;
        c.call(HdmiAudioCap.VERB_PCM, new LinkedHashMap<>(Map.of("channels", 6)), MOD);
        assertThat(later.jobs).isEmpty();
        u.trace.clear();
        u.unbindOk = false;
        c.clientGone(MOD);
        assertThat(later.pass(20_000)).containsExactly(0L, 5L, 15L).inOrder();
        assertThat(u.trace).containsExactly("unbind", "unbind", "unbind").inOrder();
        u.unbindOk = true;
        assertThat(later.pass(100_000)).containsExactly(35L);
        assertThat(u.trace).containsExactly("unbind", "unbind", "unbind", "unbind", "reload 2 stock EDID").inOrder();
        assertThat(u.bound).isNull();
        assertThat(c.held()).isEmpty();
        assertThat(later.jobs).isEmpty();
    }

    /** The next module has the inputs before the bridge is asked again: its copies stay. */
    @Test void theNextTryLeavesTheCopiesOfANewHolderAlone() throws Exception {
        DvBlackCapTest.Later later = new DvBlackCapTest.Later();
        HdmiAudioCap c = new HdmiAudioCap(u, later);
        Map<String, Object> six = new LinkedHashMap<>(Map.of("channels", 6));
        c.call(HdmiAudioCap.VERB_PCM, six, MOD);
        u.unbindOk = false;
        c.clientGone(MOD);
        later.pass(0);
        u.unbindOk = true;
        assertThat(c.call(HdmiAudioCap.VERB_PCM, six, OTHER)).containsEntry("held", true);
        u.trace.clear();
        later.pass(1_000_000);
        assertThat(u.trace).isEmpty();
        assertThat(u.bound).isNotNull();
    }

    /** The files are stock again, and the input on screen did not take the relink: it still says what the copy said. */
    @Test void anInputOnScreenThatDidNotReadItsFilesIsAskedAgain() throws Exception {
        DvBlackCapTest.Later later = new DvBlackCapTest.Later();
        HdmiAudioCap c = new HdmiAudioCap(u, later);
        u.shown = 1;
        c.call(HdmiAudioCap.VERB_PCM, new LinkedHashMap<>(Map.of("channels", 6)), MOD);
        u.trace.clear();
        u.reloadOk = false;
        c.clientGone(MOD);
        later.pass(0);
        u.reloadOk = true;
        assertThat(later.pass(100_000)).containsExactly(5L);
        assertThat(u.trace).containsExactly("unbind", "reload 1 stock EDID", "reload 1 stock EDID").inOrder();
        assertThat(later.jobs).isEmpty();
    }

    /** The app starts again, and the bridge is not there yet: whether copies of the run before it lie there is asked until it says so. */
    @Test void whatAnEarlierRunLeftGoesAsSoonAsTheBridgeAnswers() {
        DvBlackCapTest.Later later = new DvBlackCapTest.Later();
        HdmiAudioCap c = new HdmiAudioCap(over(null, null, true), later);
        u.stockGone = true;
        u.shown = 2;
        c.startup();
        assertThat(u.trace).containsExactly("left", "stock").inOrder();
        assertThat(c.held()).isEmpty();
        later.pass(5_000);
        u.stockGone = false;
        u.trace.clear();
        later.pass(100_000);
        assertThat(u.trace).containsExactly("left", "reload 2 stock EDID", "stock").inOrder();
        assertThat(c.held()).containsExactly(1, 3, 4);                      // each of them reads it when it comes on the screen
        assertThat(later.jobs).isEmpty();
        c.onPort(3);
        assertThat(c.held()).containsExactly(1, 4);
    }

    /** The unit, whose bridge answers so, one after the other, when it is asked at the start what an earlier run has left. */
    private HdmiAudioCap.Unit over(Boolean... answers) {
        List<Boolean> left = new ArrayList<>(Arrays.asList(answers));
        return new HdmiAudioCap.Unit() {
            @Override public boolean earcLinked() { return true; }
            @Override public Map<String, byte[]> stock() throws Exception { return u.stock(); }
            @Override public boolean bind(Map<String, byte[]> files) throws Exception { return u.bind(files); }
            @Override public boolean unbind() throws Exception { return u.unbind(); }

            @Override public Boolean unbindLeft() {
                u.trace.add("left");
                return left.remove(0);
            }

            @Override public int shownPort() { return u.shown; }
            @Override public boolean reload(int port, String why) { return u.reload(port, why); }
            @Override public String route() { return u.route(); }
        };
    }

    /** A module binds before the bridge has said what an earlier run left: an input that the module does not change may have read an old copy, and reads its file again. */
    @Test void aBindBeforeThatAnswerLeavesNoInputWithAnOldCopy() throws Exception {
        u.stock.replaceAll((name, stock) -> EdidDolbyTest.dvLike());
        HdmiAudioCap c = new HdmiAudioCap(over((Boolean) null));
        c.startup();
        c.dolby().call(CoreProtocol.HDMI_DV_SET, new LinkedHashMap<>(Map.of(CoreProtocol.KEY_OFF, new int[] {2})), MOD);
        u.trace.clear();
        c.onPort(1);
        c.onPort(1);
        assertThat(u.trace).containsExactly("reload 1 stock EDID");
    }

    /** The bridge cannot take anything away at the start: it is asked until it can. */
    @Test void aBridgeThatFailsAtTheStartIsAskedAgain() {
        DvBlackCapTest.Later later = new DvBlackCapTest.Later();
        u.unbindOk = false;
        new HdmiAudioCap(u, later).startup();
        u.unbindOk = true;
        assertThat(later.pass(100_000)).containsExactly(5L);
        assertThat(u.trace).containsExactly("unbind", "stock", "unbind").inOrder();
    }

    /** An input comes on the screen and does not take the relink. The user stays on it, so only the time brings the next try. */
    @Test void anInputThatComesOnScreenAndDoesNotReadIsAskedAgain() throws Exception {
        DvBlackCapTest.Later later = new DvBlackCapTest.Later();
        HdmiAudioCap c = new HdmiAudioCap(u, later);
        c.call(HdmiAudioCap.VERB_PCM, new LinkedHashMap<>(Map.of("channels", 6)), MOD);
        u.trace.clear();
        u.reloadOk = false;
        u.shown = 2;
        c.onPort(2);
        u.reloadOk = true;
        assertThat(later.pass(100_000)).containsExactly(5L);
        assertThat(u.trace).containsExactly("reload 2 multichannel PCM EDID", "reload 2 multichannel PCM EDID").inOrder();
        assertThat(c.held()).containsExactly(2);
    }

    /** Nothing was left: no input reads its EDID again, for the picture goes away for a second then. */
    @Test void aStartWithNothingLeftDisturbsNoInput() {
        u.shown = 2;
        cap.startup();
        cap.onPort(2);
        assertThat(u.trace).containsExactly("unbind", "stock").inOrder();
        assertThat(cap.held()).isEmpty();
    }

    /** eARC goes at the same moment, and another module takes the inputs: its copies lie in the place of the old ones, and nothing is owed any more. */
    @Test void newCopiesTakeThePlaceOfThoseThatWereLeft() {
        pcm(MOD, 6);
        u.unbindOk = false;
        core.clientGone(MOD);
        u.trace.clear();
        assertThat(pcm(OTHER, 8).get("held")).isEqualTo(true);
        cap.onPort(1);
        assertThat(u.trace).containsExactly("stock", "bind 6 8ch", "reload 1 multichannel PCM EDID").inOrder();
        u.trace.clear();
        cap.onEarc(false);
        u.unbindOk = true;
        u.shown = 1;
        cap.onEarc(false);
        assertThat(u.trace).containsExactly("unbind", "unbind", "reload 1 stock EDID").inOrder();
    }

    @Test void withoutEarcNothingIsBoundAndLosingEarcTakesTheCopiesBack() {
        u.earc = false;
        Map<String, Object> r = pcm(MOD, 6);
        assertThat(r.get("refused")).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.NO_EARC);
        assertThat(u.trace).isEmpty();
        u.earc = true;
        u.shown = 1;
        pcm(MOD, 6);
        u.trace.clear();
        cap.onEarc(true);
        assertThat(u.trace).isEmpty();
        cap.onEarc(false);
        assertThat(u.trace).containsExactly("unbind", "reload 1 stock EDID").inOrder();
        assertThat(cap.last()).isEqualTo("back: eARC gone");
        u.trace.clear();
        cap.onEarc(false);
        assertThat(u.trace).isEmpty();
    }

    @Test void oneHolderAnotherModuleIsBusyAndCannotGiveItBack() {
        pcm(MOD, 6);
        u.trace.clear();
        Map<String, Object> r = pcm(OTHER, 8);
        assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        Map<String, Object> b = call(OTHER, "back");
        assertThat(b.get("busy")).isEqualTo(true);
        assertThat(b.get("held")).isEqualTo(false);
        cap.clientGone(OTHER);
        assertThat(u.trace).isEmpty();
        assertThat(call(MOD, "info").get("held")).isEqualTo(true);
        assertThat(call(MOD, "info").get("busy")).isEqualTo(false);
    }

    @Test void theKillSwitchTheHolderGoneGivesTheStockBack() {
        u.shown = 3;
        pcm(MOD, 8);
        u.trace.clear();
        core.clientGone(CoreCalls.Caller.of(10123, "org.lumen.module.mcpcm"));
        assertThat(u.trace).containsExactly("unbind", "reload 3 stock EDID").inOrder();
        assertThat(cap.last()).isEqualTo("back: client gone");
        assertThat(pcm(OTHER, 6).get("held")).isEqualTo(true);                // free for the next module
    }

    @Test void badArgumentsAreRefusedBeforeAnythingIsRead() {
        for (Object ch : new Object[] {null, 2, 5, 7, 9, "6", 6L}) {
            Map<String, Object> r = pcm(MOD, ch);
            assertThat(r.get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.CHANNELS);
        }
        assertThat(core.call(MOD, "hdmi_audio.pcm", null).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.CHANNELS);
        assertThat(u.trace).isEmpty();
        assertThat(core.call(MOD, "hdmi_audio.nope", new LinkedHashMap<>()).get(CoreProtocol.KEY_ERROR))
                .isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test void aStockFileThatCannotBeChangedBindsNothing() {
        byte[] noSpk = EdidAudioTest.stockLike();
        noSpk[128 + 29] = (byte) 0xE3;
        EdidAudio.fixChecksum(noSpk, 128);
        u.stock.put("edid21_2.bin", noSpk);
        assertThat(pcm(MOD, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        assertThat(u.trace).containsExactly("stock");
        assertThat(cap.last()).isEqualTo("refused edid21_2.bin: no speaker allocation block");
        u.stock.remove("edid21_2.bin");
        u.stock.put("hdcp_key.bin", EdidAudioTest.stockLike());               // never a file outside the EDID names
        assertThat(pcm(MOD, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        u.stock.clear();
        assertThat(pcm(MOD, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        for (int k = 0; k <= HdmiAudioCap.MAX_FILES; k++) u.stock.put("edid" + k + "_1.bin", EdidAudioTest.stockLike());
        assertThat(pcm(MOD, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        assertThat(u.bound).isNull();
    }

    @Test void aBridgeThatRefusesLeavesNothingHeld() {
        u.shown = 2;
        u.bindOk = false;
        assertThat(pcm(MOD, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BRIDGE);
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch", "unbind").inOrder();
        assertThat(call(MOD, "info").get("held")).isEqualTo(false);
        u.bindOk = true;
        pcm(MOD, 6);
        u.trace.clear();
        u.bindThrows = true;
        assertThat(pcm(MOD, 8).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BRIDGE);
        assertThat(u.trace).containsExactly("stock", "bind 6 8ch", "unbind", "reload 2 stock EDID").inOrder();
        Map<String, Object> i = call(MOD, "info");
        assertThat(i.get("held")).isEqualTo(false);
        assertThat(i.get("channels")).isEqualTo(2);
        assertThat(cap.held()).isEmpty();                                     // the 6ch copy left input 2 at once
        u.trace.clear();
        cap.onPort(2);
        assertThat(u.trace).isEmpty();
    }

    @Test void capsListTheVerbsAndTheLimits() {
        assertThat(Arrays.asList(cap.verbs())).containsExactly("info", "pcm", "back").inOrder();
        assertThat(CoreCalls.limits(cap.limits())).isEqualTo("channels=6|8;earc=required;route=dsp");
        Map<String, Object> i = call(MOD, "info");
        assertThat(i.get("earc")).isEqualTo(true);
        assertThat(i.get("route")).isEqualTo("dsp");
        assertThat(i.get("held")).isEqualTo(false);
        assertThat(i.get("busy")).isEqualTo(false);
        assertThat((int[]) i.get("ports")).isEmpty();
    }

    @Test void bindsLeftByAnEarlierRunAreReloadedToStockWhenShown() {
        u.shown = 2;
        cap.leftover(1, 2, 0, 3);
        assertThat(u.trace).containsExactly("reload 2 stock EDID");
        assertThat(cap.held()).containsExactly(1, 3).inOrder();
        assertThat(cap.last()).isEqualTo("leftover binds taken back");
        u.trace.clear();
        cap.onPort(3);
        cap.leftover((int[]) null);
        assertThat(u.trace).containsExactly("reload 3 stock EDID");
        assertThat(cap.held()).containsExactly(1);
    }

    @Test void fileNamesNameTheirInput() {
        assertThat(HdmiAudioCap.port("edid21_freesync_120hz_3.bin")).isEqualTo(3);
        assertThat(HdmiAudioCap.port("edid14_1.bin")).isEqualTo(1);
        assertThat(HdmiAudioCap.port("edid20_non_hrr_4.bin")).isEqualTo(4);
        for (String n : new String[] {null, "edid14_5.bin", "edid14_0.bin", "hdcp_key.bin", "edid_cfg.ini",
                "../edid14_1.bin", "edid14_1.bin.bak", "EDID14_1.bin", "edid14_12.bin"}) {
            assertThat(HdmiAudioCap.port(n)).isEqualTo(0);
        }
    }

    /**
     * a user report: a binder thread held the capability's monitor across the bridge's bind (sleep-poll, 8 s) and unbind
     * (8 s more) while the main thread waited for it in clientGone: ANR. While a bind sits in the bridge, the kill
     * switch, info, another pcm and the log readers answer at once (MainThreadWaits), and the gone module's copies go on
     * the worker right after its bind.
     */
    @Test void nothingWaitsForTheBridgeWhileItBinds() throws Exception {
        u.bindInside = new CountDownLatch(1);
        u.bindRelease = new CountDownLatch(1);
        List<Runnable> worker = Collections.synchronizedList(new ArrayList<>());
        HdmiAudioCap c = new HdmiAudioCap(u, (job, afterMs) -> worker.add(job));
        CoreCalls k = new CoreCalls(() -> null, () -> "", () -> 0L, new LinkedHashMap<>(Map.of(CoreProtocol.CAP_HDMI_AUDIO, c)));
        Map<String, Object> six = new LinkedHashMap<>(Map.of("channels", 6));
        List<Map<String, Object>> answers = Collections.synchronizedList(new ArrayList<>());
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("the kill switch of the module that binds", () -> k.clientGone(CoreCalls.Caller.of(10123, "org.lumen.module.mcpcm")));
        main.put("info", () -> answers.add(k.call(OTHER, "hdmi_audio.info", new LinkedHashMap<>())));
        main.put("pcm of another module", () -> answers.add(k.call(OTHER, "hdmi_audio.pcm", six)));
        main.put("pcm again of the module that binds", () -> answers.add(k.call(MOD, "hdmi_audio.pcm", six)));
        main.put("back of another module", () -> answers.add(k.call(OTHER, "hdmi_audio.back", new LinkedHashMap<>())));
        main.put("eARC up", () -> c.onEarc(true));
        main.put("no input on screen", () -> c.onPort(0));
        main.put("last", c::last);
        main.put("held", c::held);
        main.put("limits", c::limits);
        List<String> found = MainThreadWaits.check(() -> answers.add(k.call(MOD, "hdmi_audio.pcm", six)), u.bindInside,
                u.bindRelease, main);
        assertThat(found).isEmpty();
        assertThat(answers.get(1).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(answers.get(2).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(answers.get(answers.size() - 1).get("held")).isEqualTo(true);       // the bind itself went through
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch").inOrder();
        assertThat(worker).hasSize(2);                                   // the kill switch, and the end of the call that outlived it: queued, never run here
        for (Runnable undo : worker) undo.run();                         // the second one finds nothing
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch", "unbind").inOrder();
        assertThat(c.last()).isEqualTo("back: client gone");
        assertThat(k.call(OTHER, "hdmi_audio.pcm", six).get("held")).isEqualTo(true);
    }

    @Test void aGoneHolderIsReleasedOnTheWorkerNeverOnTheReportingThread() throws Exception {
        List<Runnable> worker = new ArrayList<>();
        HdmiAudioCap c = new HdmiAudioCap(u, (job, afterMs) -> worker.add(job));
        u.shown = 1;
        c.call(HdmiAudioCap.VERB_PCM, new LinkedHashMap<>(Map.of("channels", 8)), MOD);
        u.trace.clear();
        c.clientGone(null);
        c.clientGone(OTHER);
        assertThat(worker).isEmpty();                                    // nothing of theirs: nothing queued
        c.clientGone(MOD);
        assertThat(worker).hasSize(1);
        assertThat(u.trace).isEmpty();
        worker.get(0).run();
        assertThat(u.trace).containsExactly("unbind", "reload 1 stock EDID").inOrder();
        c.clientGone(MOD);
        assertThat(worker).hasSize(1);                                   // no longer the holder
    }

    @Test void eArcLostDuringABindTakesTheCopiesBackRightAfterIt() throws Exception {
        u.bindInside = new CountDownLatch(1);
        u.bindRelease = new CountDownLatch(1);
        Thread binder = new Thread(() -> pcm(MOD, 6));
        binder.start();
        assertThat(u.bindInside.await(60, TimeUnit.SECONDS)).isTrue();
        u.earc = false;
        Thread watcher = new Thread(() -> cap.onEarc(false));
        watcher.start();
        while (watcher.isAlive() && watcher.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch").inOrder();   // waits for the bind, takes nothing yet
        u.bindRelease.countDown();
        binder.join(60_000);
        watcher.join(60_000);
        assertThat(u.trace).containsExactly("stock", "bind 6 6ch", "unbind").inOrder();
        assertThat(cap.last()).isEqualTo("back: eARC gone");
        assertThat(call(MOD, "info").get("held")).isEqualTo(false);
    }

    @Test void aPcmWhileTheCopiesGoIsBusyNotKeptWaiting() throws Exception {
        pcm(MOD, 6);
        u.trace.clear();
        u.unbindInside = new CountDownLatch(1);
        u.unbindRelease = new CountDownLatch(1);
        Thread back = new Thread(() -> call(MOD, "back"));
        back.start();
        assertThat(u.unbindInside.await(60, TimeUnit.SECONDS)).isTrue();
        assertThat(pcm(MOD, 8).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(pcm(OTHER, 8).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(cap.last()).isEqualTo("pcm 6 files 6");                 // read at once while the unbind runs
        u.unbindRelease.countDown();
        back.join(60_000);
        assertThat(cap.last()).isEqualTo("back: back");
        assertThat(pcm(OTHER, 8).get("held")).isEqualTo(true);
    }

    @Test void losingEarcWithNothingBoundTakesNothing() {
        cap.onEarc(false);
        assertThat(u.trace).isEmpty();
        assertThat(cap.last()).isEmpty();
    }

    /** The way back needs no stock file: a bridge that cannot read them any more still takes the copies away. */
    @Test void theLastLayerGoesWithoutTheStockFiles() {
        u.shown = 2;
        pcm(MOD, 6);
        u.trace.clear();
        u.stockGone = true;
        assertThat(call(MOD, "back").get("held")).isEqualTo(false);
        assertThat(u.trace).containsExactly("unbind", "reload 2 stock EDID").inOrder();
        assertThat(pcm(MOD, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        assertThat(u.bound).isNull();
    }

    @Test void asManyFilesAsAUnitCanHave() {
        u.stock.clear();
        for (int k = 0; k < HdmiAudioCap.MAX_FILES; k++) u.stock.put("edid" + k + "_1.bin", EdidAudioTest.stockLike());
        assertThat(pcm(MOD, 6).get("held")).isEqualTo(true);
        assertThat(u.bound).hasSize(HdmiAudioCap.MAX_FILES);
    }
}
