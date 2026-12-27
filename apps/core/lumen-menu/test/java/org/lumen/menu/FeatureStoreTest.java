// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;

/** One state and one way to write it: the same rules, questions and events for whoever asks. */
class FeatureStoreTest {
    private static final Confirm QUESTION = new Confirm("t", "m", "ok");
    private static final MenuProfile PROFILE = MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
            + "\"picture.mode\": {\"options\": [\"standard\", \"movie\", \"hdr\"], \"support\": {\"hdr\": [\"hdr\"]}},"
            + "\"picture.pq\": {\"items\": [\"contrast\"], \"min\": 0, \"max\": 100}, \"picture.reset\": {}, \"game.speed\": {\"options\": [\"off\", \"top\"]},"
            + "\"voice.speak\": {}, \"dev.network_adb\": {}, \"game.auto_console\": {}, \"input\": {}, \"settings.launcher\": {\"options\": [\"lumen\", \"other\"]}},"
            + "\"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");

    /** The projector: answers when the test says so, and writes down what it was sent. */
    private static final class Device implements ProjectorFeatures {
        final List<Consumer<MenuState>> reads = new ArrayList<>();
        final List<String> sent = new ArrayList<>();
        final List<Consumer<Result>> writes = new ArrayList<>();
        boolean ready = true;
        Note blocked, locked;
        Confirm question;

        @Override public Set<FeatureId> implemented() {
            return EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.PICTURE_RESET, FeatureId.GAME_SPEED, FeatureId.INPUT);
        }
        @Override public boolean ready() { return ready; }
        @Override public Note blocked(FeatureId f, String value, MenuState now) { return blocked; }
        @Override public Note locked(FeatureId f, MenuState now) { return locked; }
        @Override public Confirm confirm(FeatureId f, String value, MenuState now) { return question; }
        @Override public void read(Consumer<MenuState> cb) { reads.add(cb); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { sent.add(f + "=" + value); writes.add(cb); }
        @Override public void setConfirmed(FeatureId f, String value, Consumer<Result> cb) { sent.add(f + "=" + value + " yes"); writes.add(cb); }
        @Override public void run(FeatureId f, Consumer<Result> cb) { sent.add(f.id); writes.add(cb); }
        @Override public void runConfirmed(FeatureId f, Consumer<Result> cb) { sent.add(f + " yes"); writes.add(cb); }
        @Override public boolean open(FeatureId screen, Runnable back) { sent.add("open " + screen); return true; }

        void answer(MenuState st) { reads.remove(0).accept(st); }

        void took(MenuState after) { writes.remove(0).accept(Result.done(after)); }
    }

    /** What the app keeps itself: the spoken answers, the home screen. */
    private static final class Voice implements ValueSource {
        String speak = "off";
        final List<String> wrote = new ArrayList<>();

        @Override public Set<FeatureId> features() { return EnumSet.of(FeatureId.VOICE_SPEAK, FeatureId.DEV_NETWORK_ADB, FeatureId.SETTINGS_LAUNCHER); }
        @Override public void read(MenuState now, MenuState.Builder b) { b.put(FeatureId.VOICE_SPEAK, speak); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
            speak = value;
            cb.accept(Result.done(null));
        }
        @Override public void wrote(FeatureId f, String value, MenuState after) {
            wrote.add(f + "=" + value + (after == null ? "" : " read " + after.get(f)));
        }
    }

    private final Device device = new Device();
    private final Voice voice = new Voice();
    private final List<String> events = new ArrayList<>();
    private final List<MenuState> shown = new ArrayList<>();
    private final List<Runnable> later = new ArrayList<>();
    private final List<Answer> answers = new ArrayList<>();
    private long clock = 1_000;
    private boolean setup = true;

    private final FeatureStore store = new FeatureStore(device, PROFILE, List.of(voice), new FeatureStore.Threads() {
        @Override public void main(Runnable r) { r.run(); }
        @Override public void later(Runnable r, long ms) { later.add(r); }
        @Override public void work(Runnable r) { r.run(); }
        @Override public long now() { return clock; }
        @Override public boolean setupDone() { return setup; }
    }, (f, v) -> events.add(f + "=" + v));

    private static MenuState mode(String token) { return MenuState.builder().put(FeatureId.PICTURE_MODE, token).hdr(HdrFormat.SDR).build(); }

    private void read(String token) {
        store.refresh();
        device.answer(mode(token));
    }

    private Answer set(FeatureId f, String value, Origin who) {
        store.set(f, value, who, answers::add);
        return answers.isEmpty() ? null : answers.remove(answers.size() - 1);
    }

    // ------------------------------------------------------------------ reads
    @Test void theDeviceAndTheAppsOwnValuesAreOneState() {
        assertThat(PROFILE.problems()).isEmpty();
        store.listen(shown::add);
        assertThat(store.now()).isNull();
        read("standard");
        assertThat(store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("standard");
        assertThat(store.now().get(FeatureId.VOICE_SPEAK)).isEqualTo("off");
        assertThat(shown).hasSize(1);
        store.unlisten(shown::add);
    }

    /** Asked again while a read is on its way: one more read, and only its answer is shown. */
    @Test void anAnswerThatIsOldByNowIsNotShown() {
        store.listen(shown::add);
        store.refresh();
        store.refresh();
        store.refresh();
        assertThat(device.reads).hasSize(1);
        device.answer(mode("standard"));
        assertThat(shown).isEmpty();
        assertThat(device.reads).hasSize(1);
        device.answer(mode("movie"));
        assertThat(shown).hasSize(1);
        assertThat(store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
        assertThat(device.reads).isEmpty();
    }

    /** A read the device never answered does not stop the next one, and counts for nothing when it comes after all. */
    @Test void aLostReadIsGivenUp() {
        store.refresh();
        clock += FeatureStore.LOST_MS;
        store.refresh();
        assertThat(device.reads).hasSize(2);
        Consumer<MenuState> lost = device.reads.remove(0);
        device.answer(mode("movie"));
        lost.accept(mode("standard"));
        assertThat(store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
    }

    @Test void aDeviceThatIsNotReadyHasNoValues() {
        read("standard");
        store.listen(shown::add);
        device.ready = false;
        store.refresh();
        assertThat(store.now()).isNull();
        assertThat(shown).containsExactly((MenuState) null);
        assertThat(set(FeatureId.PICTURE_MODE, "movie", Origin.MENU).kind).isEqualTo(ResultKind.NOT_READY);
        assertThat(device.sent).isEmpty();
    }

    /** A style of the game picture moves the picture settings without a write of one of their rows. */
    @Test void valuesThatMovedByThemselvesAreReadAgainByWhoeverShowsThem() {
        read("standard");
        store.stale();
        assertThat(device.reads).isEmpty();                    // nobody shows them now
        store.fresh(60_000, () -> events.add("read"));
        assertThat(events).isEmpty();
        device.answer(mode("movie"));
        assertThat(events).containsExactly("read");
        store.listen(shown::add);
        store.stale();
        device.answer(mode("standard"));
        assertThat(shown).hasSize(1);
    }

    @Test void aRequestWithoutAMenuReadsFirstWhenTheValuesAreOld() {
        List<String> seen = new ArrayList<>();
        Runnable look = () -> seen.add(store.now() == null ? "nothing" : store.now().get(FeatureId.PICTURE_MODE));
        read("standard");
        store.fresh(500, look);
        assertThat(seen).containsExactly("standard");
        clock += 501;
        store.fresh(500, look);
        assertThat(seen).hasSize(1);
        device.answer(mode("movie"));
        assertThat(seen).containsExactly("standard", "movie").inOrder();
        later.forEach(Runnable::run);
        assertThat(seen).hasSize(2);                          // once, not again when the wait is over
        clock += 501;
        store.fresh(500, look);
        later.forEach(Runnable::run);
        assertThat(seen).hasSize(3);                          // no answer: it goes on all the same
    }

    @Test void whoNeedsTheTrueValueHearsWhenThereIsNone() {
        List<Boolean> read = new ArrayList<>();
        read("standard");
        clock += 501;
        store.fresh(500, 5_000, read::add);
        assertThat(read).isEmpty();
        device.answer(mode("movie"));
        later.forEach(Runnable::run);
        assertThat(read).containsExactly(true);
        clock += 501;
        store.fresh(500, 5_000, read::add);
        later.forEach(Runnable::run);
        assertThat(read).containsExactly(true, false).inOrder();
        device.answer(mode("standard"));
        assertThat(read).hasSize(2);                          // once, not again when the answer comes after all
    }

    /** The projector is there and says nothing: no values are no answer, and what changes by itself makes none of them. */
    @Test void noValuesAreNoAnswer() {
        List<Boolean> read = new ArrayList<>();
        store.fresh(500, 5_000, read::add);
        device.answer(null);
        assertThat(read).containsExactly(false);
        store.live(mode("standard"));
        assertThat(store.now()).isNull();
        device.ready = false;
        store.fresh(500, 5_000, read::add);
        assertThat(read).containsExactly(false, false);
    }

    /** Not read yet, read, not said by the projector, not there: nobody may take one for another. */
    @Test void fourThingsCanBeKnownOfAValue() {
        assertThat(store.known(FeatureId.PICTURE_MODE, Origin.API)).isEqualTo(Known.UNKNOWN);
        assertThat(store.known(FeatureId.EYE, Origin.API)).isEqualTo(Known.ABSENT);                    // the model does not have it
        assertThat(store.known(FeatureId.DEV_NETWORK_ADB, Origin.API)).isEqualTo(Known.ABSENT);        // not for this caller
        read("standard");
        assertThat(store.known(FeatureId.PICTURE_MODE, Origin.API)).isEqualTo(Known.CONFIRMED);
        assertThat(store.known(FeatureId.PQ_CONTRAST, Origin.API)).isEqualTo(Known.FAILED);
        store.refresh();
        device.answer(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").hide(FeatureId.PQ_CONTRAST).build());
        assertThat(store.known(FeatureId.PQ_CONTRAST, Origin.API)).isEqualTo(Known.ABSENT);            // not with what is on screen
        device.ready = false;
        store.refresh();
        assertThat(store.known(FeatureId.PICTURE_MODE, Origin.API)).isEqualTo(Known.UNKNOWN);
    }

    /** A menu that is there and closed is no reason to ask the projector for everything. */
    @Test void onlyWhoIsSeenReadsWhatMovedByItself() {
        boolean[] open = {false};
        store.listen(new FeatureStore.Listener() {
            @Override public void changed(MenuState now) { shown.add(now); }
            @Override public boolean shows() { return open[0]; }
        });
        read("standard");
        store.stale();
        assertThat(device.reads).isEmpty();
        assertThat(set(FeatureId.PICTURE_MODE, "standard", Origin.KEY)).isNull();                      // sent: it may be another one by now
        device.took(mode("standard"));
        open[0] = true;
        store.stale();
        assertThat(device.reads).hasSize(1);
    }

    /** What is set already is known only from a read after the last change: here the user is on another input. */
    @Test void aValueOfBeforeIsSentAgain() {
        read("movie");
        store.outdated();
        assertThat(set(FeatureId.PICTURE_MODE, "movie", Origin.KEY)).isNull();
        assertThat(device.sent).containsExactly("picture.mode=movie");
    }

    // ------------------------------------------------------------------ who is offered what
    @Test void whatIsOfferedDependsOnTheUnitAndOnWhoAsks() {
        assertThat(store.offers(FeatureId.PICTURE_MODE, Origin.API)).isTrue();
        assertThat(store.offers(FeatureId.PQ_CONTRAST, Origin.API)).isTrue();
        assertThat(store.offers(FeatureId.PQ_SHARPNESS, Origin.MENU)).isFalse();        // not among the profile's sliders
        assertThat(store.offers(FeatureId.EYE, Origin.MENU)).isFalse();                 // not in the profile
        assertThat(store.offers(FeatureId.VOICE_SPEAK, Origin.MODULE)).isTrue();
        assertThat(store.offers(FeatureId.DEV_NETWORK_ADB, Origin.MENU)).isTrue();
        assertThat(store.offers(FeatureId.GAME_AUTO_CONSOLE, Origin.MENU)).isFalse();   // in the profile, and no module keeps it
        for (Origin o : new Origin[] {Origin.API, Origin.MODULE, Origin.SERIAL}) {
            assertThat(store.offers(FeatureId.DEV_NETWORK_ADB, o)).isFalse();
            assertThat(set(FeatureId.DEV_NETWORK_ADB, "on", o).reason).isEqualTo(Answer.NOT_OFFERED);
        }
        assertThat(voice.speak).isEqualTo("off");
    }

    // ------------------------------------------------------------------ writes
    @Test void aWriteIsReadBackAndEverybodyIsTold() {
        read("standard");
        store.listen(shown::add);
        assertThat(set(FeatureId.PICTURE_MODE, "movie", Origin.MENU)).isNull();          // no answer yet
        assertThat(events).isEmpty();
        device.took(mode("movie"));
        assertThat(answers.remove(0).done()).isTrue();
        assertThat(store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
        assertThat(store.now().get(FeatureId.VOICE_SPEAK)).isEqualTo("off");              // the app's own values stay beside it
        assertThat(shown).hasSize(1);
        assertThat(events).containsExactly("picture.mode=movie");
        assertThat(voice.wrote).containsExactly("picture.mode=movie read movie");
    }

    /** The projector took the command and has another value: everybody hears of the one that it has. */
    @Test void aCommandThatWasTakenConfirmsNothing() {
        read("standard");
        set(FeatureId.PICTURE_MODE, "movie", Origin.API);
        device.took(mode("standard"));
        Answer a = answers.remove(0);
        assertThat(a.done()).isTrue();
        assertThat(confirmed(a)).isFalse();
        assertThat(a.now).isEqualTo("standard");
        assertThat(events).containsExactly("picture.mode=standard");
        set(FeatureId.PICTURE_MODE, "movie", Origin.API);
        device.took(mode("movie"));
        assertThat(confirmed(answers.remove(0))).isTrue();
        assertThat(confirmed(set(FeatureId.PICTURE_MODE, "movie", Origin.API))).isTrue();             // it had it already
        set(FeatureId.GAME_SPEED, "top", Origin.API);
        device.took(mode("movie"));
        a = answers.remove(0);
        assertThat(a.now).isNull();
        assertThat(confirmed(a)).isFalse();                                                           // the read did not say it
    }

    @Test void whoeverWritesIsAnEvent() {
        read("standard");
        for (Origin o : Origin.values()) {
            set(FeatureId.GAME_SPEED, "top", o);
            device.took(mode("standard"));
        }
        assertThat(events).hasSize(Origin.values().length);
        store.wrote(FeatureId.GAME_SPEED, "off", Origin.GAME_MENU);
        assertThat(events.get(events.size() - 1)).isEqualTo("game.speed=off");
        assertThat(voice.wrote).contains("game.speed=off");
    }

    @Test void aWriteThatWasNotTakenIsNoEvent() {
        read("standard");
        set(FeatureId.GAME_SPEED, "top", Origin.API);
        device.writes.remove(0).accept(Result.refused("only_hdmi", mode("standard")));
        assertThat(answers.get(0).kind).isEqualTo(ResultKind.REFUSED);
        assertThat(answers.get(0).reason).isEqualTo("only_hdmi");
        assertThat(answers.get(0).note.res).isEqualTo("only_hdmi");
        set(FeatureId.GAME_SPEED, "top", Origin.API);
        device.writes.remove(0).accept(Result.failed(null));
        assertThat(events).isEmpty();
        assertThat(voice.wrote).isEmpty();
        assertThat(device.reads).hasSize(1);                  // it did not say what holds now: read
    }

    /** The question is for somebody in front of the projector; the others go on without it, every other rule holds for them too. */
    @Test void onlyTheQuestionIsSkippedForACallerWithoutAScreen() {
        read("standard");
        device.question = QUESTION;
        Answer a = set(FeatureId.GAME_SPEED, "top", Origin.MENU);
        assertThat(a.kind).isEqualTo(ResultKind.ASK);
        assertThat(a.confirm).isSameInstanceAs(QUESTION);
        assertThat(device.sent).isEmpty();
        store.yes(a, answers::add);
        set(FeatureId.GAME_SPEED, "top", Origin.SERIAL);
        store.run(FeatureId.PICTURE_RESET, Origin.API, answers::add);
        assertThat(device.sent).containsExactly("game.speed=top yes", "game.speed=top yes", "picture.reset yes").inOrder();
        device.sent.clear();

        device.blocked = Note.of("only_hdmi");
        for (Origin o : Origin.values()) assertThat(set(FeatureId.GAME_SPEED, "top", o).reason).isEqualTo("only_hdmi");
        device.blocked = null;
        device.locked = Note.toast("in_ai");
        for (Origin o : Origin.values()) assertThat(set(FeatureId.PQ_CONTRAST, "40", o).reason).isEqualTo("in_ai");
        device.locked = null;
        for (Origin o : Origin.values()) assertThat(set(FeatureId.PICTURE_MODE, "hdr", o).reason).isEqualTo(Answer.NOT_NOW);
        setup = false;
        for (Origin o : Origin.values()) assertThat(set(FeatureId.SETTINGS_LAUNCHER, "other", o).reason).isEqualTo(Answer.SETUP);
        assertThat(store.open(FeatureId.INPUT, () -> { })).isFalse();
        assertThat(device.sent).isEmpty();
    }

    /** A row that is closed now is closed for everybody: the network used to write what the menu showed grey. */
    @Test void aClosedRowIsClosedForEveryCaller() {
        store.refresh();
        device.answer(MenuState.builder().put(FeatureId.GAME_SPEED, "off").disable(FeatureId.GAME_SPEED).build());
        for (Origin o : Origin.values()) assertThat(set(FeatureId.GAME_SPEED, "top", o).reason).isEqualTo(Answer.NOT_NOW);
        assertThat(device.sent).isEmpty();
    }

    /** The device asks only once it was written to: the values first, then the question, and yes writes past it. */
    @Test void aQuestionThatNeededTheDevice() {
        read("standard");
        set(FeatureId.GAME_SPEED, "top", Origin.MENU);
        device.writes.remove(0).accept(Result.ask(QUESTION, mode("movie")));
        Answer a = answers.remove(0);
        assertThat(a.kind).isEqualTo(ResultKind.ASK);
        assertThat(store.now().get(FeatureId.PICTURE_MODE)).isEqualTo("movie");
        assertThat(events).isEmpty();
        store.yes(a, answers::add);
        assertThat(device.sent).containsExactly("game.speed=top", "game.speed=top yes").inOrder();
    }

    @Test void theValueThatIsSetIsNotSentAgain() {
        read("movie");
        Answer a = set(FeatureId.PICTURE_MODE, "movie", Origin.API);
        assertThat(a.done()).isTrue();
        assertThat(a.same).isTrue();
        assertThat(device.sent).isEmpty();
        assertThat(events).isEmpty();
    }

    @Test void whatTheAppKeepsNeedsNoDevice() {
        device.ready = false;
        assertThat(set(FeatureId.VOICE_SPEAK, "on", Origin.MENU).done()).isTrue();
        assertThat(voice.speak).isEqualTo("on");
        assertThat(device.sent).isEmpty();
        assertThat(events).containsExactly("voice.speak=on");
    }

    /** The read after the write has the value that was asked for. */
    private static boolean confirmed(Answer a) { return a.done() && a.value != null && a.value.equals(a.now); }
}
