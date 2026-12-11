// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability hdmi_audio over a recorded fake unit: every bridge and relink call lands in a trace and each scenario pins
 * the trace line by line (the unit's side of the vendor: bind / unbind of the copies, the relink of one input). The
 * module's view (pcm, back, info) goes through CoreCalls like a provider call.
 */
class HdmiAudioCapTest {
    static final class FakeUnit implements HdmiAudioCap.Unit {
        final List<String> trace = new ArrayList<>();
        final Map<String, byte[]> stock = new LinkedHashMap<>();
        Map<String, byte[]> bound;
        boolean earc = true, bindOk = true, reloadOk = true, bindThrows;
        int shown;

        FakeUnit() {
            for (int p = 1; p <= 3; p++) {
                stock.put("edid14_" + p + ".bin", EdidAudioTest.stockLike());
                stock.put("edid20_non_hrr_" + p + ".bin", EdidAudioTest.stockLike());
            }
        }

        @Override public boolean earcLinked() { return earc; }

        @Override public Map<String, byte[]> stock() {
            trace.add("stock");
            return stock;
        }

        @Override public boolean bind(Map<String, byte[]> files) throws Exception {
            trace.add("bind " + files.size() + " " + EdidAudio.parse(files.values().iterator().next()).channels + "ch");
            if (bindThrows) throw new Exception("bridge gone");
            if (bindOk) bound = files;
            return bindOk;
        }

        @Override public boolean unbind() {
            trace.add("unbind");
            bound = null;
            return true;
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
        pcm(MOD, 6);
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
        cap.clientGone(OTHER.client());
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
}
