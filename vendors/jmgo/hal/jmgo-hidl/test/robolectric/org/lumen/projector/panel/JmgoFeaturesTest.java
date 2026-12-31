// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.media.AudioDeviceInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.power.FakeShark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.tv.FakeTv;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Known;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.audio.JmgoPeq;
import org.lumen.projector.audio.JmgoPeqTest;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.light.FirstLight;
import org.lumen.testkit.FakeAudio;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The rows of the JMGO adapter over a vendor that keeps the light and the projection mode. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class JmgoFeaturesTest {
    private static final LightTable TABLE = LightTable.parse("1\t300\t300\t300\t0\n2\t400\t350\t380\t0\n3\t500\t400\t460\t0\n");

    private final Application app = RuntimeEnvironment.getApplication();
    private final Vendor hal = new Vendor();
    private final FakeTv tv = new FakeTv();
    private final Deque<Runnable> thread = new ArrayDeque<>();
    /** What the guard over the heat says of a light that has not all its levels. */
    private String why;
    private DlpBrightness light;
    private final JmgoFeatures menu = menu(TABLE);

    /** The numbers that were written are read. */
    private static final class Vendor extends FakeShark {
        int mode;
        boolean stuck;

        @Override public int put(SharkCall call, int value) throws org.lumen.jmgo.shark.SharkException {
            if (call == SharkCall.DISPLAY_SET_FLIP && !stuck) mode = value;
            return super.put(call, value);
        }

        @Override public int get(SharkCall call) throws org.lumen.jmgo.shark.SharkException {
            if (call == SharkCall.DISPLAY_GET_FLIP) getAnswers.add(mode);
            return super.get(call);
        }
    }

    private JmgoFeatures menu(LightTable table) {
        light = table == null ? null : new DlpBrightness(hal, table, new FirstLight(app), ms -> { }, hal.log::add);
        return new JmgoFeatures(app, hal, light, top -> why == null ? null : why + top, tv.picture(), thread::add, thread::add, Runnable::run);
    }

    private void work() { while (!thread.isEmpty()) thread.poll().run(); }

    private MenuState read(JmgoFeatures of) {
        List<MenuState> got = new ArrayList<>();
        of.read(got::add);
        assertThat(got).isEmpty();                       // never on the thread that asks
        work();
        return got.get(0);
    }

    private Result set(FeatureId row, String value) {
        List<Result> got = new ArrayList<>();
        menu.set(row, value, got::add);
        work();
        return got.get(0);
    }

    @Test public void theLightHasTheLevelsBelowTheOneOfTheStart() {
        hal.currents = "R400G350B380C0";
        MenuState now = read(menu);
        assertThat(now.number(FeatureId.LAMP)).isEqualTo(2);
        assertThat(now.top(FeatureId.LAMP)).isEqualTo(2);
        Result down = set(FeatureId.LAMP, "1");
        assertThat(down.kind).isEqualTo(ResultKind.DONE);
        assertThat(down.after.number(FeatureId.LAMP)).isEqualTo(1);
        assertThat(down.after.top(FeatureId.LAMP)).isEqualTo(2);
        assertThat(set(FeatureId.LAMP, "3").kind).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.LAMP, "2").kind).isEqualTo(ResultKind.DONE);
        assertThat(hal.currents).isEqualTo("R400G350B380C0");
    }

    /** Fewer levels than the model has come with their reason, and it goes with them. */
    @Test public void aLightThatIsHeldSaysWhy() {
        hal.currents = "R500G400B460C0";
        why = "hot ";
        assertThat(read(menu).note(FeatureId.LAMP)).isNull();
        light.room(3, 2);
        MenuState now = read(menu);
        assertThat(now.top(FeatureId.LAMP)).isEqualTo(2);
        assertThat(now.note(FeatureId.LAMP)).isEqualTo("hot 2");
        light.room(3, 1);
        now = read(menu);
        assertWithMessage("the row stays, or nobody would read the reason").that(now.hidden(FeatureId.LAMP)).isFalse();
        assertThat(now.note(FeatureId.LAMP)).isEqualTo("hot 1");
        light.room(3, 3);
        assertThat(read(menu).note(FeatureId.LAMP)).isNull();
    }

    /** What he chose, and never what the guard or a refusal left of it. */
    @Test public void onlyTheChoiceOfTheUserIsKeptForTheNextStart() {
        hal.currents = "R500G400B460C0";
        assertThat(kept()).isEqualTo(0);
        assertThat(set(FeatureId.LAMP, "2").kind).isEqualTo(ResultKind.DONE);
        assertThat(kept()).isEqualTo(2);
        light.room(3, 1);
        assertThat(light.fit()).isEqualTo(DlpBrightness.Fit.LOWERED);
        assertThat(set(FeatureId.LAMP, "3").kind).isEqualTo(ResultKind.FAILED);
        assertThat(kept()).isEqualTo(2);
    }

    private int kept() { return app.createDeviceProtectedStorageContext().getSharedPreferences("jmgo_light_wish", 0).getInt("level", 0); }

    @Test public void noRowForALightWithNothingToChoose() {
        hal.currents = "R300G300B300C0";
        assertThat(read(menu).hidden(FeatureId.LAMP)).isTrue();
        hal.currents = "R1G1B1C1";
        assertThat(read(menu).hidden(FeatureId.LAMP)).isTrue();
        assertThat(read(menu(null)).hidden(FeatureId.LAMP)).isTrue();
    }

    @Test public void aModelWithoutATableNeverWritesTheLight() {
        List<Result> got = new ArrayList<>();
        menu(null).set(FeatureId.LAMP, "1", got::add);
        work();
        assertThat(got.get(0).kind).isEqualTo(ResultKind.FAILED);
        for (String call : hal.calls) assertThat(call).doesNotContain("put 201");
    }

    /** Front, rear, front ceiling, rear ceiling are 0 to 3 for this vendor. */
    @Test public void theFourModesAreTwoRows() {
        String[][] rows = {{"table", "off"}, {"table", "on"}, {"ceiling", "off"}, {"ceiling", "on"}};
        for (int mode = 0; mode < rows.length; mode++) {
            hal.mode = mode;
            MenuState now = read(menu);
            assertThat(now.get(FeatureId.PROJECTION_MODE)).isEqualTo(rows[mode][0]);
            assertThat(now.get(FeatureId.PROJECTION_REAR)).isEqualTo(rows[mode][1]);
        }
        hal.mode = 7;
        assertThat(read(menu).has(FeatureId.PROJECTION_MODE)).isFalse();
        assertThat(read(menu).has(FeatureId.PROJECTION_REAR)).isFalse();
    }

    @Test public void eachRowKeepsWhatTheOtherSays() {
        assertThat(set(FeatureId.PROJECTION_REAR, "on").kind).isEqualTo(ResultKind.DONE);
        assertThat(hal.mode).isEqualTo(1);
        assertThat(set(FeatureId.PROJECTION_MODE, "ceiling").after.get(FeatureId.PROJECTION_REAR)).isEqualTo("on");
        assertThat(hal.mode).isEqualTo(3);
        assertThat(set(FeatureId.PROJECTION_REAR, "off").kind).isEqualTo(ResultKind.DONE);
        assertThat(hal.mode).isEqualTo(2);
        assertThat(set(FeatureId.PROJECTION_MODE, "table").kind).isEqualTo(ResultKind.DONE);
        assertThat(hal.mode).isEqualTo(0);
    }

    @Test public void theModeThatIsThereSendsNothing() {
        assertThat(set(FeatureId.PROJECTION_MODE, "table").kind).isEqualTo(ResultKind.DONE);
        for (String call : hal.calls) assertThat(call).startsWith("get ");
    }

    @Test public void aTurnThatDidNotHappenIsNoSuccess() {
        hal.stuck = true;
        Result r = set(FeatureId.PROJECTION_MODE, "ceiling");
        assertThat(r.kind).isEqualTo(ResultKind.FAILED);
        assertThat(r.after.get(FeatureId.PROJECTION_MODE)).isEqualTo("table");
    }

    @Test public void anUnknownWordOrADeadServiceIsNoSuccess() {
        assertThat(set(FeatureId.PROJECTION_MODE, "wall").kind).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.LAMP, "bright").kind).isEqualTo(ResultKind.FAILED);
        hal.dead = true;
        assertThat(set(FeatureId.PROJECTION_MODE, "ceiling").kind).isEqualTo(ResultKind.FAILED);
        for (String call : hal.calls) assertThat(call).startsWith("get ");
    }

    @Test public void aRowOfAnotherProjectorIsRefused() {
        assertThat(set(FeatureId.KEYSTONE_REALTIME, "on").kind).isEqualTo(ResultKind.REFUSED);
        List<Result> got = new ArrayList<>();
        menu.run(FeatureId.FOCUS_AF_NOW, got::add);
        assertThat(got.get(0).kind).isEqualTo(ResultKind.REFUSED);
        assertThat(menu.open(FeatureId.FOCUS_MANUAL, null)).isFalse();
        for (String call : hal.calls) assertThat(call).startsWith("get ");
        assertThat(tv.writes).isEmpty();
    }

    /** The row is there with the effect of Android, names the preset, and goes while the sound is elsewhere. */
    @Test @Config(shadows = {FakeAudio.class, NamedResources.class}) public void theEqualizerNamesItsPreset() {
        NamedResources.use(R.class);
        assertThat(read(menu).hidden(FeatureId.SOUND_EQ)).isTrue();
        JmgoPeqTest.theVendorHasTheEffect();
        JmgoPeq.install(app);
        assertThat(read(menu).get(FeatureId.SOUND_EQ)).isEqualTo("eq_preset_flat");
        PeqEngine.get().choose(PeqProfile.ANY_MODE, PeqProfile.NIGHT);
        assertThat(read(menu).get(FeatureId.SOUND_EQ)).isEqualTo("eq_preset_night");
        FakeAudio.of(app).connect(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "00:11:22:33:44:55", "Headphones");
        assertThat(read(menu).hidden(FeatureId.SOUND_EQ)).isTrue();
    }

    @After public void noEqualizer() {
        ReflectionHelpers.setStaticField(JmgoPeq.class, "sVendor", null);
        ReflectionHelpers.setStaticField(PeqEngine.class, "sEngine", null);
    }

    /** Two services of the vendor: one that is gone takes only its own rows with it. */
    @Test public void theLightStaysWhenTheTvServiceIsGone() {
        hal.currents = "R400G350B380C0";
        tv.dead = true;
        MenuState now = read(menu);
        assertThat(now.number(FeatureId.LAMP)).isNotNull();
        assertThat(now.hidden(FeatureId.PICTURE_MODE)).isTrue();
        assertThat(now.hidden(FeatureId.PICTURE_SETTINGS)).isTrue();
        assertThat(set(FeatureId.PQ_CONTRAST, "40").kind).isEqualTo(ResultKind.FAILED);
        tv.dead = false;
        hal.dead = true;
        now = read(menu);
        assertWithMessage("the light had a level, and says nothing now").that(now.known(FeatureId.LAMP)).isEqualTo(Known.FAILED);
        assertThat(now.number(FeatureId.PQ_CONTRAST)).isEqualTo(50);
        tv.dead = true;
        now = read(menu);
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MODE, FeatureId.PQ_CONTRAST, FeatureId.PICTURE_NOISE}) {
            assertWithMessage("%s stays in its place without a value", f).that(now.known(f)).isEqualTo(Known.FAILED);
        }
        assertThat(now.hidden(FeatureId.PICTURE_SETTINGS)).isFalse();
        assertThat(now.hidden(FeatureId.PICTURE_DV_SCREEN)).isTrue();
    }
}
