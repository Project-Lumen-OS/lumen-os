// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The AI picture mode as the stock service of every model runs it: the menu only writes "AI" (10), and this moves the vendor to the scene of the model
 * file (film, 16) or to that of the video on screen.
 */
final class AiPqTest {
    private static final int STANDARD = 1, USER = 3, SPORT = 9, AI = 10, CHILDREN = 12, ANIME = 15, FILM = 16, FOOTBALL = 17, YOUKU = 19, YOUKU_OVER = 20;
    private static final int DOLBY = 2, VIBRANT = 20;

    /** The vendor: it says every change of the picture mode, also those of this app. */
    private static class Projector implements AiPqVendor {
        final AiPq ai;
        final List<Integer> written = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        private final Deque<Integer> events = new ArrayDeque<>();
        int mode, hdr, lumens = 2, format3d = 1;
        /** HDR Vivid is set to follow the picture, and such a picture plays. */
        boolean vividAuto, vividPlaying;
        boolean imax, window;
        /** The X50 calls every scene 10. */
        boolean coarse;
        String front = "org.lumen.home";

        Projector(String scene, int persist, int pqSet) { ai = new AiPq(scene, persist, pqSet, log::add); }

        Projector() { this("film", AiPq.PERSIST_DEFAULT, 2); }

        @Override public int pictureMode() { return coarse && mode >= 10 && mode <= 17 ? 10 : mode; }
        @Override public int hdrType() throws Exception { return hdr; }
        @Override public boolean hdrVividAuto(int pictureMode) { return vividAuto && pictureMode == pictureMode(); }
        @Override public boolean hdrVividPlaying() { return vividPlaying; }
        @Override public boolean imaxPlaying() { return imax; }
        @Override public int current3DFormat() { return format3d; }
        @Override public int lumensMode() { return lumens; }
        @Override public boolean videoPlaying() { throw new AssertionError("the driver asks this"); }
        @Override public boolean multiWindow() { return window; }
        @Override public String topPackage() { return front; }

        @Override public void setPictureMode(int m) {
            written.add(m);
            mode = m;
            events.add(m);
        }

        Projector startsIn(int m) throws Exception {
            mode = m;
            ai.start(this);
            hears();
            return this;
        }

        /** The user picks a mode in the menu. */
        void picks(int m) throws Exception {
            mode = m;
            events.add(m);
            hears();
        }

        /** An app says what it plays. */
        void plays(String type, boolean playing) throws Exception {
            ai.onVideoType(this, type, "com.app", playing);
            hears();
        }

        /** The look at the video of every 1.5 s. */
        void look(boolean playing) throws Exception {
            ai.monitorStep(this, playing);
            hears();
        }

        void wakes() throws Exception {
            ai.reset(this);
            hears();
        }

        void hears() throws Exception {
            for (int n = 0; !events.isEmpty(); n++) {
                assertWithMessage("the app and the vendor answer each other for ever").that(n).isLessThan(5);
                ai.onTvEvent(this, 5, "picturemode:" + events.poll());
            }
        }

        /** What the vendor was sent since the last question. */
        void wrote(Integer... modes) {
            assertThat(written).containsExactlyElementsIn(modes).inOrder();
            written.clear();
        }
    }

    // ------------------------------------------------------------------ the scene of the model
    @ParameterizedTest
    @CsvSource(value = {"film, 10, 16", "'', 16, 16", "NULL, 16, 16", "'', 10, 10", "bogus, 16, 16", "documentary, 10, 14", "tv, 16, 10", "variety, 10, 11", "children, 10, 12", "concert, 10, 13",
        "anime, 10, 15", "football, 10, 17"}, nullValues = "NULL")
    void theModelFileNamesTheScene(String name, int persist, int scene) throws Exception {
        Projector p = new Projector(name, persist, 2);
        assertThat(p.ai.defaultScene()).isEqualTo(scene);
        p.startsIn(STANDARD).picks(SPORT);
        p.picks(AI);
        p.wrote(scene);
    }

    @Test
    void theSmallPictureSetHasFootballAsItsScene() throws Exception {
        Projector p = new Projector("film", 10, AiPq.MULTIPQ_CROPPED).startsIn(STANDARD);
        p.picks(AI);
        p.wrote(FOOTBALL);
        p.look(true);
        p.look(false);
        p.wrote(FILM);
    }

    // ------------------------------------------------------------------ the start and the wake
    @Test
    void itStartsInTheSceneAndOnce() throws Exception {
        Projector p = new Projector().startsIn(AI);
        p.wrote(FILM);
        assertThat(p.log).containsExactly("reset: mode 10 -> default 16", "setPictureMode(0, 16)").inOrder();
        p.startsIn(AI);
        p.wrote();
        for (int other : new int[] {STANDARD, SPORT, 18, 25}) new Projector().startsIn(other).wrote();
    }

    @Test
    void aWakeBringsTheSceneBack() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        for (int scene = 10; scene <= 17; scene++) {
            p.mode = scene;
            p.wakes();
            p.wrote(FILM);
        }
        for (int other : new int[] {SPORT, 18}) {
            p.mode = other;
            p.wakes();
            p.wrote();
        }
    }

    // ------------------------------------------------------------------ the menu
    @Test
    void aiInTheMenuIsTheSceneAtOnce() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.picks(AI);
        p.wrote(FILM);
        assertThat(p.log).containsAtLeast("picturemode:10 -> scene 16", "setPictureMode(0, 16)").inOrder();
        p.picks(STANDARD);
        p.wrote();
        for (int from : new int[] {SPORT, 27, 18}) {
            p.picks(from);
            p.wrote();
            p.picks(AI);
            p.wrote(FILM);
        }
    }

    /** As the stock: only a change to AI counts. */
    @Test
    void aiPickedTwiceIsNotWrittenTwice() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.picks(AI);
        p.wrote(FILM);
        p.picks(AI);
        p.wrote();
        assertThat(p.log).contains("picturemode:10 while already on AI scene 16");
    }

    /** Without a scene in the model file it is "tv", which is AI itself: written after another mode, and never for ever. */
    @Test
    void aSceneThatIsAiItselfIsWrittenOnce() throws Exception {
        Projector p = new Projector("", AiPq.PERSIST_DEFAULT, 2).startsIn(STANDARD);
        p.picks(AI);
        p.wrote();
        p.picks(SPORT);
        p.picks(AI);
        p.wrote(AI);
        p.picks(AI);
        p.wrote();
    }

    @Test
    void aProjectorThatCallsEverySceneTenIsNoLoop() throws Exception {
        Projector p = new Projector();
        p.coarse = true;
        p.startsIn(29);
        p.picks(AI);
        p.wrote(FILM);
        p.wakes();
        p.wrote(FILM);
    }

    /** Dolby Vision and HDR Vivid have a picture of their own, which the vendor loads. */
    @Test
    void aPictureOfTheFilmItselfIsLeftAlone() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.hdr = DOLBY;
        p.picks(AI);
        p.wrote();
        p.hdr = 1;
        p.picks(AI);
        p.wrote(FILM);

        p = new Projector().startsIn(STANDARD);
        p.vividAuto = p.vividPlaying = true;
        p.picks(AI);
        p.wrote();
        p.vividPlaying = false;
        p.picks(AI);
        p.wrote(FILM);
        p.picks(STANDARD);
        p.vividPlaying = true;
        p.vividAuto = false;
        p.picks(AI);
        p.wrote(FILM);
    }

    @Test
    void otherWordsOfTheVendorAreNone() throws Exception {
        Projector p = new Projector().startsIn(SPORT);
        p.ai.onTvEvent(p, 14, "picturemode:10");
        for (String word : new String[] {"aisr:10", "picturemode:x", "picturemode", "", null}) p.ai.onTvEvent(p, 5, word);
        p.wrote();
        p.picks(AI);
        p.wrote(FILM);
    }

    @Test
    void aVendorThatDoesNotAnswerIsNotWrittenTo() throws Exception {
        Projector p = new Projector() {
            @Override public int hdrType() { throw new IllegalStateException("gone"); }
        };
        p.startsIn(STANDARD);
        assertThrows(IllegalStateException.class, () -> p.picks(AI));
        p.wrote();
    }

    // ------------------------------------------------------------------ what an app plays
    private static Projector inAi() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.picks(AI);
        p.wrote(FILM);
        return p;
    }

    @Test
    void theSceneFollowsTheVideo() throws Exception {
        Projector p = inAi();
        p.plays("football", true);
        p.wrote(FOOTBALL);
        p.plays("football", true);
        p.wrote();
        p.plays("anime", true);
        p.wrote(ANIME);
        p.plays("a kind of tomorrow", true);
        p.wrote(FILM);
        p.plays("children", true);
        p.wrote(CHILDREN);
        p.plays("a kind of tomorrow", false);
        p.wrote();
        p.plays("anime", false);                                                   // it has stopped
        p.wrote(FILM);
        p.plays("anime", false);
        p.wrote();
    }

    /** The look at the video asks the vendor every 1.5 s, so it ends when it would write nothing any more. */
    @Test
    void theLookEndsWhenNothingIsLeftOfTheVideo() throws Exception {
        Projector p = inAi();
        assertWithMessage("AI was only just picked").that(p.ai.atRest()).isFalse();
        p.look(false);
        assertThat(p.ai.atRest()).isTrue();
        p.plays("football", true);
        assertThat(p.ai.atRest()).isFalse();
        p.look(true);
        assertThat(p.ai.atRest()).isFalse();
        p.look(false);
        p.wrote(FOOTBALL, FILM);
        assertThat(p.ai.atRest()).isTrue();
        p.plays("football", false);
        assertWithMessage("an app has said what it will play").that(p.ai.atRest()).isFalse();
        p.look(true);
        p.look(false);
        assertThat(p.ai.atRest()).isTrue();
        p.look(true);
        assertWithMessage("a video plays").that(p.ai.atRest()).isFalse();
    }

    /** The same outside of AI, where the words of the apps are only remembered. */
    @Test
    void theLookGoesOnWhileAWordIsRemembered() throws Exception {
        for (String[] words : new String[][] {{"football", "film"}, {"a kind of tomorrow", "anime"}, {AiPq.YOUKU_PLAY, AiPq.YOUKU_STOP}}) {
            Projector p = new Projector().startsIn(STANDARD);
            assertThat(p.ai.atRest()).isTrue();
            p.ai.onVideoType(p, words[0], "", true);
            assertWithMessage(words[0]).that(p.ai.atRest()).isFalse();
            p.ai.onVideoType(p, words[1], "", words[1].equals("film"));
            assertWithMessage(words[1]).that(p.ai.atRest()).isTrue();
        }
    }

    /** 3D, IMAX, Dolby Vision, HDR Vivid and two windows are no place for a scene. */
    @Test
    void aSceneIsNotForEveryPicture() throws Exception {
        Projector p = inAi();
        p.plays("children", true);
        p.wrote(CHILDREN);
        p.format3d = 2;
        p.plays("a kind of tomorrow", true);
        p.wrote();
        p.format3d = 1;
        p.window = true;
        p.plays("anime", true);
        p.window = false;
        p.imax = true;
        p.plays("anime", true);
        p.imax = false;
        p.hdr = DOLBY;
        p.plays("anime", true);
        p.hdr = 0;
        p.vividAuto = p.vividPlaying = true;
        p.plays("anime", true);
        p.wrote();
        p.vividPlaying = false;
        p.plays("ignore", true);
        p.plays("", true);
        p.plays(null, true);
        p.wrote();
        p.plays("anime", true);
        p.wrote(ANIME);
        p.vividPlaying = true;
        p.vividAuto = false;
        p.plays("children", true);
        p.wrote(CHILDREN);
    }

    /** The scene of the app waits for AI, and only while this app is in front. */
    @Test
    void outsideOfAiTheVideoIsRemembered() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.plays("football", true);
        p.wrote();
        p.front = "com.app";
        p.picks(AI);
        p.wrote(FOOTBALL);
        p.picks(STANDARD);
        p.front = "com.other";
        p.picks(AI);
        p.wrote(FILM);
        p.picks(STANDARD);
        p.front = "com.app";                                                       // the other one has made it forget this app
        p.picks(AI);
        p.wrote(FILM);
    }

    @Test
    void aVideoThatStoodStillIsNotRemembered() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.front = "com.app";
        p.plays("football", false);
        p.picks(AI);
        p.wrote(FILM);
    }

    @Test
    void aKindThatNobodyKnowsIsTheSceneOfTheModel() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.front = "com.app";
        p.plays("football", true);
        p.plays("a kind of tomorrow", true);
        p.picks(AI);
        p.wrote(FILM);
        p.picks(STANDARD);
        p.plays("anime", true);
        p.picks(AI);
        p.wrote(ANIME);
    }

    // ------------------------------------------------------------------ the end of a video
    @Test
    void theEndOfAVideoBringsTheSceneOfTheModel() throws Exception {
        Projector p = inAi();
        p.plays("football", true);
        p.wrote(FOOTBALL);
        p.look(true);
        p.look(true);
        p.wrote();
        p.look(false);
        p.wrote(FILM);
        p.look(false);
        p.wrote();
        p.picks(STANDARD);
        p.front = "com.app";                                                       // its video is over
        p.picks(AI);
        p.wrote(FILM);
    }

    /** The X50 calls every scene AI. */
    @Test
    void aProjectorThatCallsEverySceneTenGetsTheSceneBackToo() throws Exception {
        Projector p = inAi();
        p.coarse = true;
        p.plays("football", true);
        p.wrote(FOOTBALL);
        p.look(true);
        p.look(false);
        p.wrote(FILM);
    }

    @Test
    void aProjectorWithoutAModelFileGetsItsSceneBackToo() throws Exception {
        Projector p = new Projector("", FILM, 2).startsIn(AI);
        p.wrote(FILM);
        p.plays("football", true);
        p.wrote(FOOTBALL);
        p.look(true);
        p.look(false);
        p.wrote(FILM);
    }

    /** An app may say what it plays, and then never play it. */
    @Test
    void aVideoThatNeverBeganIsOverToo() throws Exception {
        Projector p = inAi();
        p.look(false);
        p.plays("football", true);
        p.wrote(FOOTBALL);
        p.look(false);
        p.wrote(FILM);

        p = new Projector("film", 10, AiPq.MULTIPQ_CROPPED).startsIn(STANDARD);
        p.hdr = DOLBY;
        p.picks(AI);
        p.hdr = 0;
        p.plays("football", true);
        p.wrote();                                                                 // football is what this model shows anyway
        p.look(false);
        p.wrote(FILM);
    }

    /** The user's own picture, the brightest light and Dolby Vision are not touched, and what the app plays is not forgotten there. */
    @ParameterizedTest
    @ValueSource(strings = {"user", "vibrant", "dolby"})
    void whereNoSceneCountsTheEndOfAVideoIsNone(String where) throws Exception {
        Projector p = new Projector().startsIn(where.equals("user") ? USER : STANDARD);
        p.front = "com.app";
        p.plays("football", true);
        if (where.equals("vibrant")) p.lumens = VIBRANT;
        if (where.equals("dolby")) p.hdr = DOLBY;
        p.look(true);
        p.look(false);
        p.wrote();
        p.lumens = 2;
        p.hdr = 0;
        p.picks(AI);
        p.wrote(FOOTBALL);
    }

    // ------------------------------------------------------------------ the Blu-ray films of Youku
    @Test
    void youkuHasModesOfItsOwn() throws Exception {
        for (int from : new int[] {STANDARD, AI}) {
            Projector p = new Projector().startsIn(from);
            p.written.clear();
            p.plays(AiPq.YOUKU_PLAY, true);
            p.wrote(YOUKU);
            p.plays(AiPq.YOUKU_STOP, false);
            p.wrote(YOUKU_OVER);
        }
    }

    @Test
    void aYoukuFilmThatEndsWithoutAWordIsOverToo() throws Exception {
        for (int from : new int[] {STANDARD, AI}) {
            Projector p = new Projector().startsIn(from);
            p.written.clear();
            if (from == STANDARD) p.look(false);                                   // it has not begun yet
            p.plays(AiPq.YOUKU_PLAY, true);
            p.wrote(YOUKU);
            if (from == STANDARD) p.look(false);
            p.wrote();
            p.look(true);
            p.look(false);
            p.wrote(YOUKU_OVER);
            p.look(true);
            p.look(false);
            p.wrote();
        }
    }

    @Test
    void inTheUsersPictureYoukuEndsWithoutAMode() throws Exception {
        Projector p = new Projector().startsIn(STANDARD);
        p.plays(AiPq.YOUKU_PLAY, true);
        p.picks(USER);
        p.written.clear();
        p.look(true);
        p.look(false);
        p.wrote();
    }
}
