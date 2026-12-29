// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.control.Projector;
import org.lumen.control.Projector.Outcome;
import org.lumen.projector.R;
import org.lumen.source.Opened;
import org.lumen.source.SourceKey;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** The projector for a caller without a screen (Lumen Core, the network): what it lists it can do, by the rules of the menu. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuRemoteTest {
    private static final String INPUTS = ", \"picture.inputs\": {}, \"picture.inputs.same\": {}, \"picture.inputs.copy\": {}, \"picture.inputs.undo\": {}";

    private Application app;
    private final TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.PICTURE_RESET,
            FeatureId.PICTURE_CUSTOM_NEW, FeatureId.KEYSTONE_MANUAL);
    private final List<FeatureId> pages = new ArrayList<>();
    private final List<String> told = new ArrayList<>();
    private FeatureStore store;
    private MenuRemote remote;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\", \"hdr\"], \"support\": {\"hdr\": [\"hdr\"]}},"
                + " \"picture.pq\": {\"items\": [\"contrast\", \"sharpness\"], \"min\": 0, \"max\": 50, \"sharpness_max\": 20}, \"picture.reset\": {}, \"picture.custom_new\": {},"
                + " \"keystone.manual\": {}, \"settings.anim_speed\": {\"options\": [\"normal\", \"fast\", \"off\"]},"
                + " \"dev.network_adb\": {}, \"settings.licences\": {}, \"settings.remote_reminder\": {}" + INPUTS);
        device.holds.put(FeatureId.PICTURE_MODE, "standard");
        device.holds.put(FeatureId.PQ_CONTRAST, "25");
        FeatureWatch.listen((f, v) -> told.add(f + "=" + v));
        store = AppStore.of(app, device, new OneThread());
        remote = new MenuRemote(app, store, pages::add);
    }

    /** On a thread of its own, as the callers are; the main thread works meanwhile. */
    private static <T> T call(Callable<T> c) throws Exception { return end(begin(c)); }

    private static <T> FutureTask<T> begin(Callable<T> c) {
        FutureTask<T> t = new FutureTask<>(c);
        new Thread(t).start();
        return t;
    }

    private static <T> T end(FutureTask<T> t) throws Exception {
        while (!t.isDone()) work();
        return t.get();
    }

    private static void work() throws Exception {
        shadowOf(Looper.getMainLooper()).idle();
        Thread.sleep(1);
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** {@code c} has begun, and the projector was asked for its values. */
    private <T> FutureTask<T> asks(Callable<T> c) throws Exception {
        int before = device.reads;
        FutureTask<T> t = begin(c);
        while (device.reads == before) work();
        return t;
    }

    private Map<String, Projector.Feature> listed() throws Exception {
        Map<String, Projector.Feature> out = new TreeMap<>();
        for (Projector.Feature f : call(remote::features)) out.put(f.id, f);
        return out;
    }

    @Test
    public void everyRowThatIsListedCanBeServed() throws Exception {
        Map<String, Projector.Feature> all = listed();
        assertThat(all.keySet()).containsAtLeast("picture.mode", "picture.pq.contrast", "picture.reset", "picture.inputs.same", "picture.inputs.copy",
                "settings.anim_speed", "keystone.manual");
        assertThat(all.get("picture.pq.contrast").max).isEqualTo(50);
        assertThat(all.get("picture.pq.sharpness").max).isEqualTo(20);
        // not from outside, and nothing that only the menu's own window can do
        assertThat(all.keySet()).containsNoneOf("dev.network_adb", "settings.licences", "picture.custom_new", "picture.pq", "picture.inputs");
        for (Projector.Feature f : all.values()) {
            Outcome o;
            switch (f.kind) {
                case Projector.TOGGLE: o = call(() -> remote.set(f.id, "on")); break;
                case Projector.CHOICE: o = call(() -> remote.set(f.id, f.options.get(1))); break;
                case Projector.SLIDER: o = call(() -> remote.set(f.id, "" + f.min)); break;
                case Projector.ACTION: o = call(() -> remote.run(f.id)); break;
                case Projector.SCREEN: o = call(() -> remote.open(f.id)); break;
                default: continue;
            }
            if (!f.id.startsWith("picture.inputs.undo")) assertThat(f.id + " " + o.kind).isEqualTo(f.id + " " + Outcome.Kind.DONE);
        }
    }

    @Test
    public void whatIsNotListedIsRefused() throws Exception {
        assertThat(call(() -> remote.set("dev.network_adb", "on")).kind).isEqualTo(Outcome.Kind.REFUSED);
        assertThat(call(() -> remote.run("picture.custom_new")).kind).isEqualTo(Outcome.Kind.REFUSED);
        assertThat(call(() -> remote.set("no.such", "on")).kind).isEqualTo(Outcome.Kind.FAILED);
        assertThat(device.sent).isEmpty();
    }

    /** A client of a released build knows the switch by its former id, where on meant that nobody is reminded. */
    @Test
    public void aRowAnswersToTheIdItHadToo() throws Exception {
        assertThat(listed().keySet()).containsAtLeast("settings.remote_reminder", "settings.remote_quiet");
        assertThat(call(remote::read)).containsEntry("settings.remote_reminder", "off");
        assertThat(call(remote::read)).containsEntry("settings.remote_quiet", "on");
        assertThat(call(() -> remote.set("settings.remote_quiet", "off")).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(told).containsExactly("settings.remote_reminder=on", "settings.remote_quiet=off");
        assertThat(call(remote::read)).containsEntry("settings.remote_reminder", "on");
        assertThat(call(remote::read)).containsEntry("settings.remote_quiet", "off");
        assertThat(call(() -> remote.set("settings.remote_reminder", "off")).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(call(remote::read)).containsEntry("settings.remote_quiet", "on");
        assertThat(call(() -> remote.set("settings.remote_quiet", "perhaps")).kind).isEqualTo(Outcome.Kind.FAILED);
    }

    /** HDR modes are grey in the menu while the picture is SDR; from outside they could still be set. */
    @Test
    public void theRulesOfTheMenuHoldHereToo() throws Exception {
        assertThat(call(() -> remote.set("picture.mode", "hdr")).kind).isEqualTo(Outcome.Kind.REFUSED);
        device.refusal = Note.of("only_hdmi");
        Outcome o = call(() -> remote.set("picture.pq.contrast", "30"));
        assertThat(o.kind).isEqualTo(Outcome.Kind.REFUSED);
        assertThat(o.reason).isEqualTo("only_hdmi");
        assertThat(call(() -> remote.open("keystone.manual")).reason).isEqualTo("only_hdmi");
        assertThat(device.sent).isEmpty();
        assertThat(told).isEmpty();
        device.ready = false;
        assertThat(call(() -> remote.set("picture.pq.contrast", "30")).kind).isEqualTo(Outcome.Kind.NOT_READY);
        pass(3_600_000);
        assertThat(call(() -> remote.set("picture.pq.contrast", "30")).kind).isEqualTo(Outcome.Kind.NOT_READY);
    }

    @Test
    public void theValuesAreThoseOfTheMenu() throws Exception {
        Map<String, String> now = call(remote::read);
        assertThat(now).containsEntry("picture.mode", "standard");
        assertThat(now).containsEntry("picture.pq.contrast", "25");
        assertThat(now).containsEntry("picture.inputs.same", "off");
        assertThat(now).containsKey("settings.anim_speed");
        assertThat(now).doesNotContainKey("dev.network_adb");
    }

    /** What the projector has and does not say is named, and what it does not have with this picture is not. */
    @Test
    public void whatWasNotSaidIsNotLeftOutWithoutAWord() throws Exception {
        device.holds.remove(FeatureId.PQ_CONTRAST);
        Projector.Reading now = call(remote::reading);
        assertThat(now.values).containsEntry("picture.mode", "standard");
        assertThat(now.unread).contains("picture.pq.contrast");
        assertThat(now.unread).containsNoneOf("picture.mode", "picture.reset", "keystone.manual", "eye");
        TestProjector silent = new TestProjector(FeatureId.PICTURE_MODE) {
            @Override public void read(java.util.function.Consumer<org.lumen.menu.MenuState> cb) { cb.accept(null); }
        };
        now = call(new MenuRemote(app, AppStore.of(app, silent, new OneThread()), pages::add)::reading);
        assertThat(now.values).isEmpty();
        assertThat(now.unread).contains("picture.mode");
    }

    /** The projector takes the command and keeps another value: the caller hears of the one that it has. */
    @Test
    public void aWriteAnswersWithTheValueThatIsThere() throws Exception {
        assertThat(call(() -> remote.set("picture.pq.contrast", "30")).now).isEqualTo("30");
        TestProjector stubborn = new TestProjector(FeatureId.PICTURE_MODE) {
            @Override public void set(FeatureId f, String value, java.util.function.Consumer<ProjectorFeatures.Result> cb) {
                cb.accept(ProjectorFeatures.Result.done(org.lumen.menu.MenuState.builder().put(FeatureId.PICTURE_MODE, "standard").build()));
            }
        };
        MenuRemote r = new MenuRemote(app, AppStore.of(app, stubborn, new OneThread()), pages::add);
        Outcome o = call(() -> r.set("picture.mode", "movie"));
        assertThat(o.kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(o.now).isEqualTo("standard");
    }

    /** The projector is busy and answers late, or not at all: the client gets the value of now or none, never one of some time ago. */
    @Test
    public void aValueIsNotOlderThanTheQuestion() throws Exception {
        assertThat(call(remote::read)).containsEntry("picture.mode", "standard");
        pass(3_600_000);
        device.slow = true;
        device.holds.put(FeatureId.PICTURE_MODE, "movie");     // the projector itself has changed it
        FutureTask<Map<String, String>> asked = asks(remote::read);
        pass(4_000);
        device.answer();
        assertThat(end(asked)).containsEntry("picture.mode", "movie");
        pass(1_000);
        asked = asks(remote::read);
        pass(MenuRemote.WAIT_MS);
        assertThat(end(asked)).isEmpty();
    }

    @Test
    public void aWriteIsNotDecidedByAnOldValue() throws Exception {
        assertThat(call(remote::read)).containsEntry("picture.mode", "standard");
        pass(3_600_000);
        device.slow = true;
        device.holds.put(FeatureId.PICTURE_MODE, "movie");
        FutureTask<Outcome> set = asks(() -> remote.set("picture.mode", "standard"));
        pass(4_000);
        device.answer();
        assertThat(end(set).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(device.sent).containsExactly("picture.mode=standard");
        pass(2_000);
        set = asks(() -> remote.set("picture.mode", "movie"));
        pass(MenuRemote.WAIT_MS);
        assertThat(end(set).kind).isEqualTo(Outcome.Kind.TIMEOUT);
        assertThat(device.sent).hasSize(1);
        set = asks(() -> remote.set("settings.anim_speed", "fast"));   // the app keeps it itself
        pass(2_000);
        assertThat(end(set).kind).isEqualTo(Outcome.Kind.DONE);
    }

    /** The projector is there, and its vendor says nothing: no rule can be asked, so nothing is written. */
    @Test
    public void nothingIsWrittenWithoutValues() throws Exception {
        TestProjector silent = new TestProjector(FeatureId.PICTURE_MODE) {
            @Override public void read(java.util.function.Consumer<org.lumen.menu.MenuState> cb) { cb.accept(null); }
        };
        MenuRemote r = new MenuRemote(app, AppStore.of(app, silent, new OneThread()), pages::add);
        assertThat(call(() -> r.set("picture.mode", "movie")).kind).isEqualTo(Outcome.Kind.TIMEOUT);
        assertThat(silent.sent).isEmpty();
        assertThat(call(r::read)).isEmpty();
    }

    /** With "Same settings on all inputs", a value set from outside goes to the other inputs as one set in the menu does. */
    @Test
    public void aChangeFromOutsideIsSharedBetweenTheInputs() throws Exception {
        assertThat(call(() -> remote.set("picture.inputs.same", "on")).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(call(() -> remote.set("picture.pq.contrast", "40")).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(told).containsAtLeast("picture.inputs.same=on", "picture.pq.contrast=40");
        device.input = 2;                                      // another input with its own values
        device.holds.put(FeatureId.PQ_CONTRAST, "10");
        store.moved();
        while (!"40".equals(device.holds.get(FeatureId.PQ_CONTRAST))) work();     // once the disk has what this input had
    }

    /** The stored lens positions are there with the row of the menu alone, and nothing moves while a screen holds the motors. */
    @Test
    public void theLensMovesOnlyWhereTheMenuHasTheRow() throws Exception {
        class Lens extends TestProjector implements ProjectorFeatures.LensPositions {
            String busy;
            int at = 1;

            Lens() { super(FeatureId.PICTURE_MODE, FeatureId.ZOOM_MEMORY); }

            @Override public ProjectorFeatures.LensList lensList() {
                return new ProjectorFeatures.LensList(List.of(1, 2), List.of("Film", "Game"), at, false);
            }
            @Override public String lensBusy() { return busy; }
            @Override public ProjectorFeatures.Result lensRecall(int id) {
                at = id;
                return ProjectorFeatures.Result.done(null);
            }
        }
        Lens lens = new Lens();
        MenuRemote without = new MenuRemote(app, AppStore.of(app, lens, new OneThread()), pages::add);
        assertThat(call(without::hasLensMemory)).isFalse();
        assertThat(call(() -> without.lensRecall(2)).kind).isEqualTo(Outcome.Kind.FAILED);
        assertThat(lens.at).isEqualTo(1);
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\"]}, \"zoom.memory\": {}");
        MenuRemote with = new MenuRemote(app, AppStore.of(app, lens, new OneThread()), pages::add);
        assertThat(call(with::hasLensMemory)).isTrue();
        assertThat(call(with::lensMemory).slots).hasSize(2);
        assertThat(call(with::lensBusy)).isNull();
        lens.busy = ProjectorFeatures.LensPositions.SCREEN_OPEN;
        assertThat(call(with::lensBusy)).isEqualTo(ProjectorFeatures.LensPositions.SCREEN_OPEN);
        Outcome no = call(() -> with.lensRecall(2));
        assertThat(no.kind).isEqualTo(Outcome.Kind.REFUSED);
        assertThat(no.reason).isEqualTo(ProjectorFeatures.LensPositions.SCREEN_OPEN);
        assertThat(lens.at).isEqualTo(1);
        lens.busy = null;
        assertThat(call(() -> with.lensRecall(2)).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(lens.at).isEqualTo(2);
    }

    /** The corners and the steps of the lens are there with their rows, and whoever asks: nothing moves while the projector says no. */
    @Test
    public void theCornersMoveOnlyWhereTheMenuHasTheRow() throws Exception {
        List<String> moved = new ArrayList<>();
        class Moving extends TestProjector implements ProjectorFeatures.LensSteps {
            String busy;

            Moving() { super(FeatureId.PICTURE_MODE, FeatureId.KEYSTONE_MANUAL, FeatureId.ZOOM); }

            @Override public Set<String> lensMotors() { return new java.util.LinkedHashSet<>(List.of(SHIFT, SHIFT_FINE)); }
            @Override public String lensBusy() { return busy; }
            @Override public ProjectorFeatures.Result lensStep(String motor, String dir, int steps) {
                moved.add(motor + " " + dir + " " + steps);
                return ProjectorFeatures.Result.done(null);
            }
            @Override public ProjectorFeatures.CornerMoves corners() {
                return new ProjectorFeatures.CornerMoves() {
                    @Override public Projector.Corners corners() { return new Projector.Corners(1920, 1080, new int[4], new int[4]); }
                    @Override public ProjectorFeatures.Result cornerStep(String corner, String dir, int steps) {
                        moved.add(corner + " " + dir + " " + steps);
                        return ProjectorFeatures.Result.refused(ProjectorFeatures.LensSteps.AT_END, null);
                    }
                };
            }
        }
        Moving device = new Moving();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\"]}");
        MenuRemote without = new MenuRemote(app, AppStore.of(app, device, new OneThread()), pages::add);
        assertThat(call(without::hasCorners)).isFalse();
        assertThat(call(without::corners)).isNull();
        assertThat(call(without::lensMotors)).isEmpty();
        assertThat(call(() -> without.cornerStep("top_left", "up", 1)).kind).isEqualTo(Outcome.Kind.FAILED);
        assertThat(moved).isEmpty();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\"]}, \"keystone.manual\": {}, \"zoom\": {}");
        MenuRemote with = new MenuRemote(app, AppStore.of(app, device, new OneThread()), pages::add);
        assertThat(call(with::hasCorners)).isTrue();
        assertThat(call(with::corners).width).isEqualTo(1920);
        assertThat(call(with::lensMotors)).containsExactly(Projector.SHIFT, Projector.SHIFT_FINE).inOrder();
        for (String why : new String[] {ProjectorFeatures.LensPositions.SCREEN_OPEN, ProjectorFeatures.LensPositions.EYE_PROTECTION}) {
            device.busy = why;
            assertThat(call(() -> with.cornerStep("top_left", "up", 1)).reason).isEqualTo(why);
            assertThat(call(() -> with.lensStep(Projector.SHIFT_FINE, "up", 1)).reason).isEqualTo(why);
        }
        assertThat(moved).isEmpty();
        device.busy = null;
        assertThat(call(() -> with.cornerStep("top_left", "up", 2)).reason).isEqualTo(ProjectorFeatures.LensSteps.AT_END);
        assertThat(call(() -> with.lensStep(Projector.SHIFT_FINE, "up", 3)).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(moved).containsExactly("top_left up 2", "shift_fine up 3").inOrder();
    }

    /** A projector whose adapter has no such moves, though its menu has the row. */
    @Test
    public void anAdapterWithoutTheCornersSaysSo() throws Exception {
        assertThat(call(remote::hasCorners)).isFalse();
        assertThat(call(() -> remote.cornerStep("top_left", "up", 1)).kind).isEqualTo(Outcome.Kind.FAILED);
    }

    /** The inputs are Home and the ports of the TV input list, not the options of the power-on source: hdmi1 was unknown on the X50. */
    @Test
    public void theInputsAreThoseOfTheSourceKey() throws Exception {
        assertThat(call(remote::inputs)).containsExactly("home");
        assertThat(call(() -> remote.input("usb")).kind).isEqualTo(Outcome.Kind.FAILED);
        assertThat(call(() -> remote.input())).isEqualTo("hdmi1");
        device.input = 0;
        assertThat(call(() -> remote.input())).isEqualTo("home");
    }

    /** The way of an input to the screen, with an end that the test gives. */
    @Implements(value = SourceKey.class, isInAndroidSdk = false)
    public static final class Way {
        static Opened end;

        @Implementation protected static void openPort(Context c, int port, String why, Consumer<Opened> told) { told.accept(end); }
    }

    /** A client of the network may sit in another room: it hears that the projector asks for a password, and never that an input is open which is not. */
    @Test
    @Config(shadows = Way.class)
    public void anInputIsDoneOnlyWhenItOpens() throws Exception {
        Way.end = Opened.DONE;
        assertThat(call(() -> remote.input("hdmi1")).kind).isEqualTo(Outcome.Kind.DONE);
        Way.end = Opened.ASKED;
        Outcome asked = call(() -> remote.input("hdmi1"));
        assertThat(asked.kind).isEqualTo(Outcome.Kind.REFUSED);
        assertThat(asked.reason).isEqualTo("child_lock");
        Way.end = Opened.UNKNOWN;
        assertThat(call(() -> remote.input("hdmi1")).kind).isEqualTo(Outcome.Kind.NOT_READY);
        Way.end = Opened.FAILED;
        assertThat(call(() -> remote.input("hdmi7")).kind).isEqualTo(Outcome.Kind.FAILED);
    }

    /** A page of the menu that is no screen of the projector: the menu opens there. */
    @Test
    public void aPageOfTheMenuOpensTheMenu() throws Exception {
        TestProjector paged = new TestProjector(FeatureId.SOUND_EQ) {
            @Override public boolean open(FeatureId screen, Runnable back) { return false; }
        };
        TestProjector.profile(app, "\"sound.eq\": {}");
        MenuRemote r = new MenuRemote(app, AppStore.of(app, paged, new OneThread()), pages::add);
        assertThat(call(() -> r.open("sound.eq")).kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(pages).containsExactly(FeatureId.SOUND_EQ);
    }

    /** A module that asks for a focus on a projector without one hears so. */
    @Test
    public void withoutAFocusMotorNoAutofocusIsPromised() throws Exception {
        assertThat(call(remote::autofocus)).isEqualTo(Outcome.FAILED);
        assertThat(shadowOf(app).getBroadcastIntents().stream().filter(i -> MenuRequest.SHOW_PANEL.equals(i.getAction())).count()).isEqualTo(0);
        TestProjector focus = new TestProjector(FeatureId.FOCUS_AF_NOW);
        TestProjector.profile(app, "\"focus.af_now\": {}");
        assertThat(call(new MenuRemote(app, AppStore.of(app, focus, new OneThread()), pages::add)::autofocus)).isEqualTo(Outcome.DONE);
        assertThat(shadowOf(app).getBroadcastIntents().stream().filter(i -> "autofocus".equals(i.getStringExtra("action"))).count()).isEqualTo(1);
    }
}
