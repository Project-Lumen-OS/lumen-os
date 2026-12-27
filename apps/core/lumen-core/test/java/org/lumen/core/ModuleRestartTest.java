// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;

/**
 * A module whose process ends and that is back, and has taken the same things again, before Core came to the undo of the old process. That
 * undo runs late: on the thread of the vendor's calls, and for what takes seconds on one more. The faults: what the new process took is
 * taken back too (the light flashes up, the source loses its Dolby Vision setting for a minute); the new process hears "busy" because of
 * the old one, and a module puts its row back to stock then; what the new process did not take stays for ever.
 */
final class ModuleRestartTest {
    static final CoreCalls.Caller A = CoreApiTest.A, B = CoreApiTest.B;

    /** The threads that Core hands its undo to, as a test holds them: nothing runs before {@link #late}. */
    final List<Runnable> vendor = new ArrayList<>(), bridge = new ArrayList<>();
    final CoreApiTest.Deaths deaths = new CoreApiTest.Deaths();
    final Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
    final CoreCalls core = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
    final CoreSessions sessions = new CoreSessions(deaths, core::clientGone);
    final long[] now = {5_000};

    ModuleRestartTest() {
        core.goneThread(vendor::add);
        caps.put(CoreProtocol.CAP_SESSION, sessions);
    }

    /** The capability under test, with a module in it: its session is open. */
    void unit(String name, CoreCalls.Capability c) {
        caps.put(name, c);
        open("first process");
    }

    void open(String token) { assertThat(ask(A, "session.open", CoreProtocol.KEY_TOKEN, token).get(CoreProtocol.KEY_OK)).isEqualTo(true); }

    /** The process ends and the next one opens its session. The undo is on its way. */
    void restart() {
        deaths.kill("first process");
        open("second process");
        assertThat(vendor).hasSize(1);
    }

    /** Core comes to the undo. */
    void late() {
        while (!vendor.isEmpty() || !bridge.isEmpty()) (vendor.isEmpty() ? bridge : vendor).remove(0).run();
    }

    Map<String, Object> ask(CoreCalls.Caller who, String op, String key, Object value) {
        Map<String, Object> a = new HashMap<>();
        if (key != null) a.put(key, value);
        return core.call(who, op, a);
    }

    // ------------------------------------------------------------------ the light

    final LightGovernorTest.Hal hal = new LightGovernorTest.Hal();
    final LightGovernor light = new LightGovernor(hal, LightGovernorTest.LIM, new LightGovernorTest.Marks(), () -> now[0], null);

    Object dim(int permille) { return ask(A, "light.dim", CoreProtocol.KEY_PERMILLE, permille).get(CoreProtocol.KEY_PERMILLE); }

    @Test void theDimOfTheNewProcessStays() {
        unit(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        restart();
        now[0] += 100;
        assertThat(dim(500)).isEqualTo(500);                          // not "busy": the hold before it was its own
        late();
        assertThat(hal.calls).containsExactly("user", "dim 300", "dim 500").inOrder();
        assertThat(light.heldDim()).isTrue();
        deaths.kill("second process");
        late();
        assertThat(hal.calls).containsExactly("user", "dim 300", "dim 500", "back").inOrder();
    }

    @Test void theLightThatTheNewProcessTurnedOffStaysOff() {
        unit(CoreProtocol.CAP_LIGHT, light);
        ask(A, "light.off", null, null);
        restart();
        assertThat(ask(A, "light.off", null, null)).doesNotContainKey(CoreProtocol.KEY_BUSY);
        late();
        assertThat(hal.calls).containsExactly("off", "off").inOrder();
        ask(A, "light.on", null, null);
        assertThat(hal.calls).containsExactly("off", "off", "on").inOrder();
    }

    /** The new process has no use for the light any more: the old dim goes all the same, and its "back" is no reason to wait for it. */
    @Test void theLightThatOnlyTheOldProcessHeldComesBack() {
        unit(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        restart();
        assertThat(ask(A, "light.state", null, null).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        late();
        assertThat(hal.calls).containsExactly("user", "dim 300", "back", "paused");
        assertThat(light.heldDim()).isFalse();
    }

    @Test void anotherModuleStillWaitsForItsTurn() {
        unit(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        restart();
        assertThat(ask(B, "light.dim", CoreProtocol.KEY_PERMILLE, 200).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
        assertThat(ask(B, "light.off", null, null)).doesNotContainKey(CoreProtocol.KEY_BUSY);
        assertThat(ask(A, "light.off", null, null).get(CoreProtocol.KEY_BUSY)).isEqualTo(true);
    }

    /** The user switches the module off while its call is at work: Core has undone everything before the call takes the light. */
    @Test void aCallThatIsStillAtWorkWhenItsModuleEndsKeepsNothing() {
        core.goneThread(Runnable::run);
        boolean[] ends = {true};
        unit(CoreProtocol.CAP_LIGHT, new CoreCalls.Capability() {
            @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
                if (ends[0]) core.clientGone(CoreCalls.Caller.of(A.uid, A.pkg));
                ends[0] = false;
                return light.call(verb, args, client);
            }

            @Override public void clientGone(Object client) { light.clientGone(client); }
            @Override public String[] verbs() { return light.verbs(); }
        });
        dim(300);
        assertThat(light.heldDim()).isFalse();
        assertThat(hal.calls).contains("back");
        now[0] += 100;
        dim(400);                                                     // on again: a new life, and its light stays
        assertThat(light.heldDim()).isTrue();
    }

    // ------------------------------------------------------------------ who says that a process has ended

    /** Android tells the end of the service on the main thread, here after the new process is at work: its session knows better. */
    @Test void aLateWordOfAndroidIsNotAboutTheNewProcess() {
        unit(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        restart();
        now[0] += 100;
        dim(500);
        sessions.serviceDied(CoreCalls.Caller.of(A.uid, A.pkg));
        late();
        assertThat(light.heldDim()).isTrue();
        assertThat(hal.calls).doesNotContain("back");
    }

    /** A module that never opened a session has nobody else to tell its end. */
    @Test void aModuleWithoutASessionEndsWithItsService() {
        caps.put(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        sessions.serviceDied(CoreCalls.Caller.of(A.uid, A.pkg));
        late();
        assertThat(light.heldDim()).isFalse();
    }

    /** The new process is there before the end of the old one is heard: its session ends the old one, and that word changes nothing later. */
    @Test void aSessionInPlaceOfOneWhoseEndNobodyHeard() {
        unit(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        open("second process");
        assertThat(deaths.watched.keySet()).containsExactly("second process");
        now[0] += 100;
        dim(500);
        late();
        assertThat(light.heldDim()).isTrue();
        open("third process");
        late();
        assertThat(light.heldDim()).isFalse();
    }

    /** The same token once more is the same session. */
    @Test void aSessionThatIsOpenedTwiceGoesOn() {
        unit(CoreProtocol.CAP_LIGHT, light);
        dim(300);
        open("first process");
        assertThat(vendor).isEmpty();
        assertThat(light.heldDim()).isTrue();
    }

    // ------------------------------------------------------------------ what the source and Dolby Vision get

    final HdmiAudioCapTest.FakeUnit edid = new HdmiAudioCapTest.FakeUnit();
    final HdmiAudioCap copies = new HdmiAudioCap(edid, (job, afterMs) -> bridge.add(job));

    @Test void theMultichannelPcmOfTheNewProcessStays() {
        unit(CoreProtocol.CAP_HDMI_AUDIO, copies);
        ask(A, "hdmi_audio.pcm", CoreProtocol.KEY_CHANNELS, 6);
        restart();
        Map<String, Object> seen = ask(A, "hdmi_audio.info", null, null);
        assertThat(seen).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);     // so the module asks
        assertThat(ask(A, "hdmi_audio.pcm", CoreProtocol.KEY_CHANNELS, 6).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        late();
        assertThat(edid.trace).containsExactly("stock", "bind 6 6ch").inOrder();                          // no input reads its EDID again
        assertThat(ask(A, "hdmi_audio.info", null, null).get(CoreProtocol.KEY_CHANNELS)).isEqualTo(6);
        deaths.kill("second process");
        late();
        assertThat(edid.bound).isNull();
    }

    @Test void anotherNumberOfChannelsOfTheNewProcessStays() {
        unit(CoreProtocol.CAP_HDMI_AUDIO, copies);
        ask(A, "hdmi_audio.pcm", CoreProtocol.KEY_CHANNELS, 6);
        deaths.kill("first process");
        vendor.remove(0).run();                                       // the undo waits on the bridge's own thread now
        open("second process");
        assertThat(ask(A, "hdmi_audio.pcm", CoreProtocol.KEY_CHANNELS, 8).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        late();
        assertThat(edid.trace).containsExactly("stock", "bind 6 6ch", "stock", "bind 6 8ch").inOrder();
    }

    private void dolbyFiles() {
        edid.stock.clear();
        for (int p = 1; p <= 2; p++) edid.stock.put("edid20_non_hrr_" + p + ".bin", EdidDolbyTest.dvLike());
    }

    @Test void theInputsWithoutDolbyVisionOfTheNewProcessStay() {
        dolbyFiles();
        unit(CoreProtocol.CAP_HDMI_DV, copies.dolby());
        ask(A, "hdmi_dv.set", CoreProtocol.KEY_OFF, new int[] {2});
        restart();
        assertThat(ask(A, "hdmi_dv.info", null, null)).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        assertThat(ask(A, "hdmi_dv.set", CoreProtocol.KEY_OFF, new int[] {2}).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        late();
        assertThat(edid.trace).containsExactly("stock", "bind 1 2ch").inOrder();
        assertThat(ask(A, "hdmi_dv.info", null, null).get(CoreProtocol.KEY_OFF)).isEqualTo(new int[] {2});
    }

    /** The new process says that every input has its Dolby Vision, as at the first start: it holds nothing then. */
    @Test void anEmptyListHoldsNothing() {
        dolbyFiles();
        unit(CoreProtocol.CAP_HDMI_DV, copies.dolby());
        assertThat(ask(A, "hdmi_dv.set", CoreProtocol.KEY_OFF, new int[0]).get(CoreProtocol.KEY_HELD)).isEqualTo(false);
        assertThat(ask(B, "hdmi_dv.info", null, null).get(CoreProtocol.KEY_BUSY)).isEqualTo(false);
        assertThat(edid.trace).isEmpty();
    }

    @Test void theDolbyVisionBlackOfTheNewProcessStays() {
        DvBlackCapTest.Fake vendorFiles = new DvBlackCapTest.Fake();
        DvBlackCap black = new DvBlackCap(vendorFiles, (job, afterMs) -> bridge.add(job));
        unit(CoreProtocol.CAP_DV_BLACK, black);
        ask(A, "dv_black.set", CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED);
        restart();
        assertThat(ask(A, "dv_black.info", null, null)).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        assertThat(ask(A, "dv_black.set", CoreProtocol.KEY_VALUE, DvBlackCap.CORRECTED).get(CoreProtocol.KEY_HELD)).isEqualTo(true);
        late();
        assertThat(black.applied()).isEqualTo(DvBlackCap.CORRECTED);
        assertThat(vendorFiles.edidFloor).isEqualTo(3);
        deaths.kill("second process");
        late();
        assertThat(black.applied()).isEqualTo(DvBlackCap.STOCK);
    }

    // ------------------------------------------------------------------ what is on the screen

    @Test void the3dOfTheNewProcessStays() {
        StereoCapTest.Unit video = new StereoCapTest.Unit();
        unit(CoreProtocol.CAP_STEREO, new StereoCap(video, null, new CoreEvents(), () -> now[0], (job, afterMs) -> bridge.add(job)));
        ask(A, "stereo.set", CoreProtocol.KEY_VALUE, "sbs");
        restart();
        assertThat(ask(A, "stereo.info", null, null)).containsAtLeast(CoreProtocol.KEY_HELD, false, CoreProtocol.KEY_BUSY, false);
        ask(A, "stereo.set", CoreProtocol.KEY_VALUE, "sbs");
        late();
        assertThat(video.sent).containsExactly("sbs", "sbs").inOrder();
        deaths.kill("second process");
        late();
        assertThat(video.mode).isEqualTo("off");
    }

    @Test void theCardOfTheNewProcessStays() {
        OverlayCapTest.Drawn drawn = new OverlayCapTest.Drawn();
        unit(CoreProtocol.CAP_OVERLAY, new OverlayCap(() -> now[0], c -> true, drawn));
        ask(A, "overlay.show", CoreProtocol.KEY_TITLE, "before");
        restart();
        assertThat(ask(A, "overlay.show", CoreProtocol.KEY_TITLE, "after").get(CoreProtocol.KEY_SHOWN)).isEqualTo(true);
        late();
        assertThat(drawn.last().get(CoreProtocol.KEY_TITLE)).isEqualTo("after");
        ask(B, "overlay.show", CoreProtocol.KEY_TITLE, "of another");
        now[0] += CoreProtocol.CARD_RATE_MS;
        assertThat(ask(A, "overlay.show", CoreProtocol.KEY_TITLE, "again").get(CoreProtocol.KEY_REASON)).isEqualTo(CoreProtocol.WHY_REPLACED);
    }

    @Test void theLineAndTheFieldsOfTheNewProcessStay() {
        HudCapTest.Unit u = new HudCapTest.Unit();
        unit(CoreProtocol.CAP_HUD, u.hud);
        ask(A, "hud.put", CoreProtocol.KEY_FIELDS, new String[] {"a=old"});
        ask(A, "hud.line", CoreProtocol.KEY_TEXT, "SDR");
        restart();
        ask(A, "hud.put", CoreProtocol.KEY_FIELDS, new String[] {"a=new"});
        u.now.addAndGet(300);
        assertThat(ask(A, "hud.line", CoreProtocol.KEY_TEXT, "HDR10")).doesNotContainKey(CoreProtocol.KEY_REFUSED);
        late();
        u.now.addAndGet(300);
        ask(A, "hud.line", CoreProtocol.KEY_TEXT, "HLG");
        assertThat(u.drawn).containsExactly("SDR | old", "HDR10 | new", "HLG | new").inOrder();
        assertThat(u.watched).containsExactly(true);
        deaths.kill("second process");
        late();
        ask(B, "hud.line", CoreProtocol.KEY_TEXT, "SDR");
        assertThat(u.drawn.get(u.drawn.size() - 1)).isEqualTo("SDR");             // its fields went with it
    }

    @Test void whatAutoStandsForInTheNewProcessStays() {
        ColorSpaceCap colours = new ColorSpaceCap(new ColorSpaceCapTest.Row(), () -> now[0]);
        unit(CoreProtocol.CAP_COLOR_SPACE, colours);
        ask(A, "colorspace.auto", CoreProtocol.KEY_VALUE, "bt709");
        restart();
        ask(A, "colorspace.auto", CoreProtocol.KEY_VALUE, "bt2020");
        late();
        assertThat(colours.autoToken()).isEqualTo("bt2020");
    }
}
