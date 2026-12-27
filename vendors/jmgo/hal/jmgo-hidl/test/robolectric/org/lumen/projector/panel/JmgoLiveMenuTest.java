// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.provider.Settings;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.power.FakeShark;
import org.lumen.jmgo.shark.SharkCall;
import org.lumen.jmgo.shark.SharkException;
import org.lumen.jmgo.tv.FakeTv;
import org.lumen.jmgo.tv.TvKey;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.Model;
import org.lumen.projector.audio.JmgoPeq;
import org.lumen.projector.audio.JmgoPeqTest;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.light.FirstLight;
import org.lumen.projector.picture.PictureModes;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeAudio;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * The finished menu of every model with this adapter, over a light engine and a TV service that keep what they are sent: every row has a value and every option
 * is taken in some picture mode, and nobody is told that a change is done when the vendor refused it, forgot it or was gone.
 */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34, shadows = FakeAudio.class)
public final class JmgoLiveMenuTest {
    private static final AppProcess PROCESS = new AppProcess(JmgoPeq.class, PeqEngine.class);
    private static final int STANDARD = 7, DOLBY_BRIGHT = 5;

    private final Application app = RuntimeEnvironment.getApplication();
    private final Model model;
    private final Engine engine = new Engine();
    private final FakeTv tv = new FakeTv();
    private final Deque<Runnable> thread = new ArrayDeque<>();
    private FeatureStore store;

    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static Collection<Object[]> models() { return Model.on("vendors/jmgo/hal/jmgo-hidl"); }

    public JmgoLiveMenuTest(String code) { model = Model.of(code); }

    private static final class Engine extends FakeShark {
        int mode;
        boolean stuck;

        @Override public int put(SharkCall call, int value) throws SharkException {
            if (call == SharkCall.DISPLAY_SET_FLIP && !stuck) mode = value;
            return super.put(call, value);
        }

        @Override public int get(SharkCall call) throws SharkException {
            if (call == SharkCall.DISPLAY_GET_FLIP) getAnswers.add(mode);
            return super.get(call);
        }
    }

    @Before public void menu() throws Exception {
        PictureModes.load(() -> Files.newInputStream(model.asset(PictureModes.ASSET)));
        MenuOnScreen.install(app, model.json);
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        LightTable table = LightTable.parse(Files.readString(model.asset("lumen_jmgo/light.tsv")));
        DlpBrightness light = new DlpBrightness(engine, table, new FirstLight(app), ms -> { }, engine.log::add);
        JmgoPeqTest.theVendorHasTheEffect();
        JmgoPeq.install(app);
        store = MenuOnScreen.store(app, new JmgoFeatures(app, engine, light, tv.picture(), thread::add, thread::add, Runnable::run));
    }

    @After public void over() { PROCESS.end(); }

    private MenuCheck rows() {
        return new MenuCheck(model.menu, store, new MenuCheck.Projector() {
            @Override public void settle() { work(); }

            @Override public void second() {
                MenuOnScreen.idle(1_000);
                work();
            }
        });
    }

    private void work() {
        do {
            while (!thread.isEmpty()) thread.poll().run();
            MenuOnScreen.idle(0);
        } while (!thread.isEmpty());
    }

    private Runnable evening(int mode) {
        return () -> {
            tv.dead = tv.refuses = tv.forgets = engine.dead = engine.stuck = false;
            tv.with(TvKey.PICTURE_MODE, mode);
        };
    }

    @Test public void everyRowIsAnsweredAndEveryOptionTaken() {
        MenuCheck check = rows().leaves(FeatureId.LAMP_OFF);              // DlpPowerTest
        check.in(evening(STANDARD));
        check.in(evening(DOLBY_BRIGHT));
        check.everythingIsAnswered();
    }

    @Test public void aWriteThatTheVendorDoesNotTakeIsNotDone() {
        Runnable[] fates = {() -> tv.refuses = engine.stuck = true, () -> tv.forgets = engine.stuck = true, () -> tv.dead = engine.dead = true};
        for (Runnable fate : fates) {
            for (int mode : new int[] {STANDARD, DOLBY_BRIGHT}) assertThat(rows().onlyWhatIsDoneIsSaidToBe(evening(mode), fate)).isGreaterThan(0);
        }
    }

    /** Dolby Vision starts, or ends, while a row is open. */
    @Test public void aChoiceForAnotherPictureIsNotDoneOnThisOne() {
        rows().onlyWhatIsDoneIsSaidToBe(evening(STANDARD), () -> tv.with(TvKey.PICTURE_MODE, DOLBY_BRIGHT));
        rows().onlyWhatIsDoneIsSaidToBe(evening(DOLBY_BRIGHT), () -> tv.with(TvKey.PICTURE_MODE, STANDARD));
    }
}
