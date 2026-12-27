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

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability hdmi_dv (Dolby Vision off per input, Core API 10) over HdmiAudioCapTest's recorded fake unit, with inputs
 * laid out like the families with Dolby Vision: edid14_N and edid20_non_hrr_N carry the Dolby block, the game file
 * edid21_N does not; input 4 has no Dolby file at all. Both layers share the one copy set of HdmiAudioCap: every
 * scenario pins the bridge and relink trace and checks each bound copy against the stock file with the gate.
 */
class HdmiDvTest {
    static final CoreCalls.Caller DV = new CoreCalls.Caller(true, false, "dvinput", 10125, "org.lumen.module.dvinput");
    static final CoreCalls.Caller PCM = HdmiAudioCapTest.MOD, OTHER = HdmiAudioCapTest.OTHER;

    final HdmiAudioCapTest.FakeUnit u = new HdmiAudioCapTest.FakeUnit();
    final HdmiAudioCap cap = new HdmiAudioCap(u);
    final CoreCalls core = core(cap);

    HdmiDvTest() {
        u.stock.clear();
        for (int p = 1; p <= 3; p++) {
            u.stock.put("edid14_" + p + ".bin", EdidDolbyTest.dvLike());
            u.stock.put("edid20_non_hrr_" + p + ".bin", EdidDolbyTest.dvLike());
            u.stock.put("edid21_" + p + ".bin", EdidAudioTest.stockLike());
        }
        u.stock.put("edid21_4.bin", EdidAudioTest.stockLike());
    }

    static CoreCalls core(HdmiAudioCap c) {
        Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
        caps.put(CoreProtocol.CAP_HDMI_AUDIO, c);
        caps.put(CoreProtocol.CAP_HDMI_DV, c.dolby());
        return new CoreCalls(() -> null, () -> "", () -> 0L, caps);
    }

    Map<String, Object> set(CoreCalls.Caller who, Object off) {
        Map<String, Object> a = new LinkedHashMap<>();
        if (off != null) a.put(CoreProtocol.KEY_OFF, off);
        return core.call(who, "hdmi_dv.set", a);
    }

    Map<String, Object> dv(CoreCalls.Caller who, String verb) {
        return core.call(who, "hdmi_dv." + verb, new LinkedHashMap<>());
    }

    Map<String, Object> pcm(CoreCalls.Caller who, int ch) {
        return core.call(who, "hdmi_audio.pcm", new LinkedHashMap<>(Map.of(CoreProtocol.KEY_CHANNELS, ch)));
    }

    /** Every bound copy passes the gate against its stock file; returns the bound names in order. */
    List<String> boundChecked() {
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, byte[]> f : u.bound.entrySet()) {
            assertThat(EdidDolby.allowed(u.stock.get(f.getKey()), f.getValue())).isTrue();
            assertThat(EdidDolbyTest.diff(u.stock.get(f.getKey()), f.getValue()).size()).isAtMost(EdidDolby.MAX_DIFF);
            names.add(f.getKey());
        }
        return names;
    }

    @Test void offOnTheInputOnScreenBindsItsDolbyFilesOnlyAndReloadsIt() {
        u.shown = 2;
        Map<String, Object> r = set(DV, new int[] {2});
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
        assertThat((int[]) r.get(CoreProtocol.KEY_OFF)).isEqualTo(new int[] {2});
        assertThat((int[]) r.get(CoreProtocol.KEY_PORTS)).isEqualTo(new int[] {1, 2, 3});
        assertThat(r.get(CoreProtocol.KEY_PORT)).isEqualTo(2);
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_BUSY)).isEqualTo(false);
        assertThat(u.trace).containsExactly("stock", "bind 2 2ch", "reload 2 EDID without Dolby Vision").inOrder();
        assertThat(boundChecked()).containsExactly("edid14_2.bin", "edid20_non_hrr_2.bin").inOrder();
        for (byte[] e : u.bound.values()) assertThat(EdidDolby.hasDv(e)).isFalse();
        assertThat(cap.last()).isEqualTo("dolby vision off [2] files 2");
        assertThat(cap.held()).containsExactly(2);
        // the PCM capability sees nothing of it
        Map<String, Object> a = core.call(PCM, "hdmi_audio.info", new LinkedHashMap<>());
        assertThat(a.get(CoreProtocol.KEY_BUSY)).isEqualTo(false);
        assertThat(a.get(CoreProtocol.KEY_CHANNELS)).isEqualTo(2);
        assertThat((int[]) a.get(CoreProtocol.KEY_PORTS)).isEmpty();
    }

    @Test void anInputNotOnScreenReadsItsCopyWhenItComesOnScreenTheOthersNever() {
        u.shown = 2;
        set(DV, new int[] {1, 3});
        assertThat(u.trace).containsExactly("stock", "bind 4 2ch").inOrder();
        u.trace.clear();
        cap.onPort(2);
        cap.onPort(1);
        cap.onPort(1);
        cap.onPort(4);
        cap.onPort(3);
        assertThat(u.trace).containsExactly("reload 1 EDID without Dolby Vision", "reload 3 EDID without Dolby Vision")
                .inOrder();
        u.trace.clear();
        set(DV, new int[] {3, 1});                                      // the same list: nothing to do
        assertThat(u.trace).isEmpty();
        set(DV, new int[] {1});                                         // 3 back to stock, 1 keeps its copy
        assertThat(u.trace).containsExactly("stock", "bind 2 2ch").inOrder();
        u.trace.clear();
        cap.onPort(1);
        cap.onPort(3);
        assertThat(u.trace).containsExactly("reload 3 stock EDID");
    }

    @Test void anEmptyListOrBackGivesTheStockBlockBack() {
        u.shown = 2;
        set(DV, new int[] {2});
        u.trace.clear();
        Map<String, Object> r = set(DV, new int[0]);
        assertThat(u.trace).containsExactly("unbind", "reload 2 stock EDID").inOrder();
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat((int[]) r.get(CoreProtocol.KEY_OFF)).isEmpty();
        set(DV, new int[] {2});
        u.trace.clear();
        r = dv(DV, "back");
        assertThat(u.trace).containsExactly("unbind", "reload 2 stock EDID").inOrder();
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat(cap.last()).isEqualTo("dolby vision back: back");
        assertThat(cap.held()).isEmpty();
        u.trace.clear();
        dv(DV, "back");                                                  // nothing held: nothing done
        set(DV, new int[0]);
        assertThat(u.trace).isEmpty();
    }

    @Test void pcmAndDolbyVisionOffShareOneCopySet() {
        u.shown = 2;
        set(DV, new int[] {2});
        u.trace.clear();
        assertThat(pcm(PCM, 8).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(u.trace).containsExactly("stock", "bind 10 8ch", "reload 2 multichannel PCM EDID without Dolby Vision")
                .inOrder();
        assertThat(boundChecked()).hasSize(10);
        for (Map.Entry<String, byte[]> f : u.bound.entrySet()) {
            assertThat(EdidAudio.parse(f.getValue()).channels).isEqualTo(8);
            boolean dolbyFile = EdidDolby.hasDv(u.stock.get(f.getKey()));
            assertThat(EdidDolby.hasDv(f.getValue())).isEqualTo(dolbyFile && HdmiAudioCap.port(f.getKey()) != 2);
        }
        assertThat(cap.last()).isEqualTo("pcm 8 files 10");
        // the PCM layer goes: Dolby Vision stays off on input 2 (a rebind, not an unbind)
        u.trace.clear();
        core.call(PCM, "hdmi_audio.back", new LinkedHashMap<>());
        assertThat(u.trace).containsExactly("stock", "bind 2 2ch", "reload 2 EDID without Dolby Vision").inOrder();
        assertThat(boundChecked()).containsExactly("edid14_2.bin", "edid20_non_hrr_2.bin").inOrder();
        assertThat((int[]) dv(DV, "info").get(CoreProtocol.KEY_OFF)).isEqualTo(new int[] {2});
        // and the other way round: PCM first, Dolby Vision off goes, PCM stays
        pcm(PCM, 6);
        u.trace.clear();
        dv(DV, "back");
        assertThat(u.trace).containsExactly("stock", "bind 10 6ch", "reload 2 multichannel PCM EDID").inOrder();
        for (byte[] e : u.bound.values()) assertThat(EdidAudio.parse(e).channels).isEqualTo(6);
        assertThat(core.call(PCM, "hdmi_audio.info", new LinkedHashMap<>()).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
    }

    @Test void eArcGoingTakesThePcmLayerOnly() {
        u.shown = 1;
        set(DV, new int[] {1});
        pcm(PCM, 6);
        u.trace.clear();
        u.earc = false;
        cap.onEarc(false);
        assertThat(u.trace).containsExactly("stock", "bind 2 2ch", "reload 1 EDID without Dolby Vision").inOrder();
        assertThat(cap.last()).isEqualTo("back: eARC gone");
        assertThat((int[]) dv(DV, "info").get(CoreProtocol.KEY_OFF)).isEqualTo(new int[] {1});
        assertThat(dv(DV, "info").get(CoreProtocol.KEY_HELD)).isEqualTo(true);
    }

    @Test void theKillSwitchGivesTheStockBlockBackOnTheWorker() {
        List<Runnable> worker = new ArrayList<>();
        HdmiAudioCap c = new HdmiAudioCap(u, (job, afterMs) -> worker.add(job));
        CoreCalls k = core(c);
        u.shown = 3;
        k.call(DV, "hdmi_dv.set", new LinkedHashMap<>(Map.of(CoreProtocol.KEY_OFF, new int[] {3})));
        u.trace.clear();
        k.clientGone(OTHER);
        assertThat(worker).isEmpty();                                    // nothing of theirs
        k.clientGone(CoreCalls.Caller.of(10125, "org.lumen.module.dvinput"));
        assertThat(worker).hasSize(1);
        assertThat(u.trace).isEmpty();                                   // never on the reporting thread
        worker.get(0).run();
        assertThat(u.trace).containsExactly("unbind", "reload 3 stock EDID").inOrder();
        assertThat(c.last()).isEqualTo("dolby vision back: client gone");
        assertThat(k.call(OTHER, "hdmi_dv.set", new LinkedHashMap<>(Map.of(CoreProtocol.KEY_OFF, new int[] {1})))
                .get(CoreProtocol.KEY_HELD)).isEqualTo(true);           // free for the next module
    }

    @Test void oneHolderAnotherModuleIsBusyAndCannotGiveItBack() {
        set(DV, new int[] {1});
        u.trace.clear();
        assertThat(set(OTHER, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        Map<String, Object> b = dv(OTHER, "back");
        assertThat(b.get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        assertThat(b.get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        cap.dolby().clientGone(OTHER);
        cap.dolby().clientGone(null);
        cap.clientGone(DV);                                              // the PCM layer is not its
        assertThat(u.trace).isEmpty();
        assertThat(dv(DV, "info").get(CoreProtocol.KEY_HELD)).isEqualTo(true);
    }

    @Test void badListsAndInputsWithoutTheBlockAreRefusedBeforeABind() {
        for (Object off : new Object[] {null, new int[] {0}, new int[] {5}, new int[] {1, -1}, "2", 2, new long[] {2}}) {
            assertThat(set(DV, off).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.PORTS);
        }
        assertThat(core.call(DV, "hdmi_dv.set", null).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.PORTS);
        assertThat(u.trace).isEmpty();
        // input 4 has only a file without the block: refused after the stock read, then at once
        assertThat(set(DV, new int[] {1, 4}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.NO_DV);
        assertThat(u.trace).containsExactly("stock");
        u.trace.clear();
        assertThat(set(DV, new int[] {4}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.NO_DV);
        assertThat(u.trace).isEmpty();
        assertThat(u.bound).isNull();
        assertThat(dv(DV, "info").get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat(core.call(DV, "hdmi_dv.nope", new LinkedHashMap<>()).get(CoreProtocol.KEY_ERROR))
                .isEqualTo(CoreProtocol.ERR_UNKNOWN_OP);
    }

    @Test void aBridgeThatFailsLeavesBothLayersGone() {
        u.shown = 2;
        pcm(PCM, 6);
        u.trace.clear();
        u.bindOk = false;
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BRIDGE);
        assertThat(u.trace).containsExactly("stock", "bind 10 6ch", "unbind", "reload 2 stock EDID").inOrder();
        assertThat(cap.last()).isEqualTo("bridge refused");
        assertThat(dv(DV, "info").get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat(core.call(PCM, "hdmi_audio.info", new LinkedHashMap<>()).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat(cap.held()).isEmpty();
    }

    @Test void aStockFileTheGateRefusesBindsNothing() {
        u.stock.put("edid14_1.bin", new byte[] {1, 2, 3});
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        u.stock.remove("edid14_1.bin");
        u.stock.put("hdcp_key.bin", EdidDolbyTest.dvLike());              // never a file outside the EDID names
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        u.stock.clear();
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.EDID);
        assertThat(u.bound).isNull();
    }

    @Test void capsListTheVerbsOnlyWhereAnInputHasDolbyVision() {
        assertThat(Arrays.asList(cap.dolby().verbs())).containsExactly("info", "set", "back").inOrder();
        assertThat(CoreCalls.limits(cap.dolby().limits())).isEqualTo("ports=");      // not read yet
        cap.learn();
        assertThat(u.trace).containsExactly("stock");
        assertThat(CoreCalls.limits(cap.dolby().limits())).isEqualTo("ports=1|2|3");
        cap.learn();                                                     // once
        assertThat(u.trace).containsExactly("stock");
        HdmiAudioCapTest.FakeUnit plain = new HdmiAudioCapTest.FakeUnit();   // inputs without the block
        HdmiAudioCap p = new HdmiAudioCap(plain);
        p.learn();
        assertThat(p.dolby().verbs()).isEmpty();
        assertThat((int[]) core(p).call(DV, "hdmi_dv.info", new LinkedHashMap<>()).get(CoreProtocol.KEY_PORTS)).isEmpty();
        HdmiAudioCapTest.FakeUnit none = new HdmiAudioCapTest.FakeUnit();    // a bridge with no files: not known yet
        none.stock.clear();
        HdmiAudioCap n = new HdmiAudioCap(none);
        n.learn();
        assertThat(n.dolby().verbs()).hasLength(3);
    }

    /** While a Dolby Vision bind sits in the bridge, nothing of either capability waits for it (a user report). */
    @Test void nothingWaitsForTheBridgeWhileItBinds() throws Exception {
        u.bindInside = new CountDownLatch(1);
        u.bindRelease = new CountDownLatch(1);
        List<Runnable> worker = Collections.synchronizedList(new ArrayList<>());
        HdmiAudioCap c = new HdmiAudioCap(u, (job, afterMs) -> worker.add(job));
        CoreCalls k = core(c);
        Map<String, Object> two = new LinkedHashMap<>(Map.of(CoreProtocol.KEY_OFF, new int[] {2}));
        List<Map<String, Object>> answers = Collections.synchronizedList(new ArrayList<>());
        Map<String, Runnable> main = MainThreadWaits.actions();
        main.put("the kill switch of the module that binds", () -> k.clientGone(CoreCalls.Caller.of(10125, "org.lumen.module.dvinput")));
        main.put("hdmi_dv info", () -> answers.add(k.call(OTHER, "hdmi_dv.info", new LinkedHashMap<>())));
        main.put("set of another module", () -> answers.add(k.call(OTHER, "hdmi_dv.set", two)));
        main.put("pcm", () -> answers.add(k.call(PCM, "hdmi_audio.pcm", new LinkedHashMap<>(Map.of("channels", 6)))));
        main.put("hdmi_audio info", () -> answers.add(k.call(PCM, "hdmi_audio.info", new LinkedHashMap<>())));
        main.put("verbs", c.dolby()::verbs);
        main.put("limits", c.dolby()::limits);
        main.put("held", c::held);
        List<String> found = MainThreadWaits.check(() -> answers.add(k.call(DV, "hdmi_dv.set", two)), u.bindInside,
                u.bindRelease, main);
        assertThat(found).isEmpty();
        assertThat(answers.get(1).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(answers.get(2).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(answers.get(answers.size() - 1).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(worker).hasSize(2);                                   // the kill switch, and the end of the call that outlived it: queued, never run here
        for (Runnable undo : worker) undo.run();                         // the second one finds nothing
        assertThat(u.trace).containsExactly("stock", "bind 2 2ch", "unbind").inOrder();
        assertThat(c.last()).isEqualTo("dolby vision back: client gone");
    }

    @Test void theSameListAgainAnswersWithTheState() {
        set(DV, new int[] {1, 3});
        u.trace.clear();
        Map<String, Object> r = set(DV, new int[] {3, 1});
        assertThat((int[]) r.get(CoreProtocol.KEY_OFF)).isEqualTo(new int[] {1, 3});
        assertThat(r.get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        assertThat(u.trace).isEmpty();
    }

    /**
     * One layer goes while the bridge can no longer read the stock files, so the other one cannot be bound alone: both go. An input
     * without a layer is right, one with the copies of a module that is gone is not.
     */
    @Test void aLayerThatCannotGoAloneTakesTheOtherWithIt() {
        for (boolean pcmGoes : new boolean[] {true, false}) {
            u.stockGone = false;
            u.shown = 2;
            set(DV, new int[] {2});
            pcm(PCM, 6);
            assertThat(cap.floor(0)).isNull();
            u.trace.clear();
            u.stockGone = true;
            if (pcmGoes) core.call(PCM, "hdmi_audio.back", new LinkedHashMap<>());
            else dv(DV, "back");
            assertThat(u.trace).containsExactly("stock", "unbind", "reload 2 stock EDID").inOrder();
            assertThat(cap.last()).isEqualTo(pcmGoes ? "back: back" : "dolby vision back: back");
            assertThat((int[]) dv(DV, "info").get(CoreProtocol.KEY_OFF)).isEmpty();
            assertThat(dv(DV, "info").get(CoreProtocol.KEY_HELD)).isEqualTo(false);
            assertThat(core.call(PCM, "hdmi_audio.info", new LinkedHashMap<>()).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
            assertThat(cap.floor()).isEqualTo(-1);
        }
    }

    @Test void aFileThatIsNoEdidOfAnInputNamesNone() {
        u.stock.put("hdcp_key.bin", EdidDolbyTest.dvLike());
        cap.learn();
        assertThat(CoreCalls.limits(cap.dolby().limits())).isEqualTo("ports=1|2|3");
    }

    /** Two modules and Core's own floor want the one bridge at once: the first has it, the others hear busy and do not wait. */
    @Test void whileALayerGoesEverybodyElseIsBusy() throws Exception {
        set(DV, new int[] {1});
        u.trace.clear();
        u.unbindInside = new CountDownLatch(1);
        u.unbindRelease = new CountDownLatch(1);
        Thread back = new Thread(() -> dv(DV, "back"));
        back.start();
        assertThat(u.unbindInside.await(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(pcm(PCM, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(cap.floor(3)).isEqualTo(HdmiAudioCap.BUSY);
        u.unbindRelease.countDown();
        back.join(60_000);
        assertThat(u.trace).containsExactly("unbind");
        assertThat(pcm(PCM, 6).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
    }

    @Test void whileTheFloorIsBoundEverybodyElseIsBusy() throws Exception {
        u.stock.put("edid14_1.bin", DvTargetTest.stockLikeDv());
        u.bindInside = new CountDownLatch(1);
        u.bindRelease = new CountDownLatch(1);
        Thread floor = new Thread(() -> cap.floor(3));
        floor.start();
        assertThat(u.bindInside.await(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        assertThat(pcm(PCM, 6).get(CoreProtocol.KEY_REASON)).isEqualTo(HdmiAudioCap.BUSY);
        u.bindRelease.countDown();
        floor.join(60_000);
        assertThat(cap.floor()).isEqualTo(3);
        assertThat(set(DV, new int[] {2}).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
    }

    /**
     * A module's process ends while its set still sits in the bridge: the release waits for that set and then takes its copies away, or
     * the input would stay without Dolby Vision and nobody would hold it.
     */
    @Test void aModuleGoneInTheMiddleOfItsSetLeavesNothing() throws Exception {
        u.bindInside = new CountDownLatch(1);
        u.bindRelease = new CountDownLatch(1);
        Thread binder = new Thread(() -> set(DV, new int[] {2}));
        binder.start();
        assertThat(u.bindInside.await(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        Thread gone = new Thread(() -> cap.dolby().clientGone(DV));                  // the capability alone, without the second undo of CoreCalls
        gone.start();
        while (gone.isAlive() && gone.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        u.bindRelease.countDown();
        binder.join(60_000);
        gone.join(60_000);
        assertThat(u.trace).containsExactly("stock", "bind 2 2ch", "unbind").inOrder();
        assertThat(dv(DV, "info").get(CoreProtocol.KEY_HELD)).isEqualTo(false);
    }
}
