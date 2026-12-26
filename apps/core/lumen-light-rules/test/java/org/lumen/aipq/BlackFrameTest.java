// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.aipq.BlackFrame.Act.NONE;
import static org.lumen.aipq.BlackFrame.Act.OFF;
import static org.lumen.aipq.BlackFrame.Act.ON;
import static org.lumen.aipq.BlackFrame.PICTURE;
import static org.lumen.aipq.Frames.H;
import static org.lumen.aipq.Frames.W;
import static org.lumen.aipq.Frames.black;
import static org.lumen.aipq.Frames.grey;
import static org.lumen.aipq.Frames.paint;
import static org.lumen.aipq.Frames.rgb;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Turn off light on black frames: which frame is black, and when the light goes off and comes back. */
final class BlackFrameTest {
    private final BlackFrame rule = new BlackFrame(null);

    private void seen(BlackFrame.Act act, int... lit) {
        for (int n : lit) assertWithMessage(n + " lit").that(rule.frame(n)).isEqualTo(act);
    }

    // ------------------------------------------------------------------ the light
    @Test
    void itGoesOffAtTheThirdBlackFrameAndComesBackAtTheFirstPicture() {
        seen(NONE, PICTURE, 0, 222);
        assertThat(rule.off()).isFalse();
        seen(OFF, 0);
        assertThat(rule.off()).isTrue();
        seen(NONE, 0, 0);
        seen(ON, 223);
        assertThat(rule.off()).isFalse();
        seen(NONE, PICTURE, 0, 0, PICTURE, 0, 0);
        seen(OFF, 0);
        seen(ON, PICTURE);
    }

    /** A buffer that nobody has written to is black too. */
    @Test
    void beforeTheFirstPictureNothingGoesOff() {
        for (int i = 0; i < 50; i++) seen(NONE, 0);
        assertThat(rule.hudState()).isEqualTo("IDLE");
        seen(NONE, PICTURE, 0, 0);
        assertThat(rule.hudState()).isEqualTo("ARM");
        seen(OFF, 0);
        assertThat(rule.hudState()).isEqualTo("DARK");
        assertThat(rule.stop()).isEqualTo(ON);
        assertThat(rule.stop()).isEqualTo(NONE);
        seen(NONE, 0, 0, 0, 0);                                                    // a new session begins as the first one
    }

    @Test
    void aCaptureThatFailsBringsTheLightBack() {
        seen(NONE, PICTURE, -1, PICTURE, 0, 0);
        seen(OFF, 0);
        seen(ON, -1);
    }

    // ------------------------------------------------------------------ what is black
    private int lit(ByteBuffer f, BlackFrame.Level l) { return FrameStats.lit(f, W, H, W * 4, l.black, l.noiseMax, l.allowance(W, H)); }

    private boolean isBlack(ByteBuffer f) { return rule.black(lit(f, BlackFrame.Level.VIDEO_BLACK)); }

    /** One short word, or one point of it, is a picture under every level: nobody loses a subtitle. */
    @Test
    void aSubtitleIsAPicture() {
        for (BlackFrame.Level l : new BlackFrame.Level[] {BlackFrame.Level.VIDEO_BLACK, BlackFrame.Level.BALANCED, BlackFrame.Level.STRICT}) {
            assertThat(lit(paint(black(), W, 300, 320, 20, 3, grey(235)), l)).isEqualTo(PICTURE);
            assertThat(lit(paint(black(), W, 10, 350, 1, 1, grey(120)), l)).isEqualTo(PICTURE);
        }
    }

    @Test
    void theBarsOfAFilmDoNotMakeItBlack() {
        int bar = 46;
        assertThat(isBlack(paint(black(), W, 0, bar, W, H - 2 * bar, grey(17)))).isFalse();
        assertThat(isBlack(paint(black(), W, 0, bar, W, H - 2 * bar, grey(16)))).isTrue();
        assertThat(isBlack(paint(black(), W, 200, 150, 40, 20, grey(30)))).isFalse();
        assertThat(isBlack(paint(black(), W, 0, bar, W, 1, grey(200)))).isFalse();
        assertThat(isBlack(paint(black(), W, 80, 0, W - 160, H, grey(20)))).isFalse();
        assertThat(isBlack(paint(Frames.of(W, H, grey(16)), W, 0, bar, W, H - 2 * bar, grey(90)))).isFalse();
    }

    @Test
    void theNoiseOfABlackVideoIsBlack() {
        ByteBuffer f = black();
        for (int i = 0; i < 200; i++) paint(f, W, i * 37 % W, i % 46, 1, 1, grey(20));
        assertThat(isBlack(f)).isTrue();
        assertThat(lit(f, BlackFrame.Level.STRICT)).isEqualTo(PICTURE);
        for (int i = 200; i < 223; i++) paint(f, W, i, 200, 1, 1, rgb(0, 0, 64));
        assertThat(isBlack(f)).isFalse();
    }

    /** Counted for 1080p, whatever size the capture has. */
    @Test
    void theNoiseGrowsWithTheFrame() {
        BlackFrame.Level l = BlackFrame.Level.VIDEO_BLACK;
        assertThat(l.allowance(640, 360)).isEqualTo(222);
        assertThat(l.allowance(1920, 1080)).isEqualTo(2000);
        assertThat(l.allowance(3840, 2160)).isEqualTo(8000);
        assertThat(BlackFrame.Tuning.DEFAULT.allowance()).isEqualTo(222);
        assertThat(rule.black(-1)).isFalse();
    }

    // ------------------------------------------------------------------ the switch in the menu
    @Test
    void itIsOffUntilTheUserTurnsItOn() {
        Kept kept = new Kept();
        assertThat(new BlackFrame.Option(kept).on()).isFalse();
        assertThat(kept.values).isEmpty();
        assertThat(new BlackFrame.Option(kept).set(true)).isTrue();
        assertThat(new BlackFrame.Option(kept).on()).isTrue();
        assertThat(kept.values).containsExactly("black_frame", 1);
        assertThat(new BlackFrame.Option(kept).set(false)).isTrue();
        assertThat(new BlackFrame.Option(kept).on()).isFalse();
    }

    @Test
    void aSwitchThatIsNotKeptDidNotMove() {
        Kept kept = new Kept();
        BlackFrame.Option o = new BlackFrame.Option(kept);
        kept.refuses = true;
        assertThat(o.set(true)).isFalse();
        kept.refuses = false;
        kept.forgets = true;
        assertThat(o.set(true)).isFalse();
        kept.broken = true;
        assertThat(o.set(true)).isFalse();
        assertThat(o.on()).isFalse();
        assertThat(new BlackFrame.Option(null).set(true)).isFalse();
        assertThat(new BlackFrame.Option(null).on()).isFalse();
    }

    // ------------------------------------------------------------------ the file with its numbers
    private final List<String> wrong = new ArrayList<>();

    private BlackFrame.Tuning file(String... rows) {
        wrong.clear();
        return BlackFrame.Tuning.parse(List.of(rows), wrong);
    }

    private static String numbers(BlackFrame.Tuning t) {
        return t.level.name + " " + t.frames + " " + t.frameMs + " " + t.errors + " " + t.retryMs + " " + t.staleMs + " " + t.point + " " + t.width + " " + t.height + " " + t.fadeOutMs + " "
                + t.fadeInMs + " " + t.fadeStepMs;
    }

    private static String level(BlackFrame.Level l) { return l.name + " " + l.black + " " + l.noiseMax + " " + l.noisePx; }

    @Test
    void theFileThatIsShippedIsRead() throws Exception {
        List<String> rows = Files.readAllLines(new File(System.getProperty("lumen.root"), "apps/core/lumen-light-rules/assets/lumen_aipq/black_frame.tsv").toPath());
        BlackFrame.Tuning t = file(rows.toArray(new String[0]));
        assertThat(wrong).isEmpty();
        assertThat(numbers(t)).isEqualTo("video_black 3 16 5 2000 1500 9 640 360 300 200 100");
        assertThat(numbers(t)).isEqualTo(numbers(BlackFrame.Tuning.DEFAULT));
        List<String> levels = new ArrayList<>();
        for (String name : new String[] {"video_black", "balanced", "strict"}) {
            List<String> with = new ArrayList<>(rows);
            with.add("preset " + name);
            levels.add(level(BlackFrame.Tuning.parse(with, wrong).level));
        }
        assertThat(levels).containsExactly("video_black 16 64 2000", "balanced 8 32 500", "strict 3 3 0").inOrder();
        assertThat(levels).containsExactly(level(BlackFrame.Level.VIDEO_BLACK), level(BlackFrame.Level.BALANCED), level(BlackFrame.Level.STRICT)).inOrder();
    }

    @Test
    void everyNumberCanBeAnotherOne() {
        assertThat(numbers(file("# a comment", "", "frames\t2", "frame_ms 0", "errors 3 # why", "retry_ms 500", "stale_ms 900", "point 8", "width 320", "height 180", "fade_out_ms 1000",
                "fade_in_ms 0", "fade_step_ms 80", "preset strict"))).isEqualTo("strict 2 0 3 500 900 8 320 180 1000 0 80");
        assertThat(wrong).isEmpty();
        assertThat(level(file("level mine 20 80 100", "preset mine").level)).isEqualTo("mine 20 80 100");
        assertThat(level(file("level strict 1 1 0", "preset strict").level)).isEqualTo("strict 1 1 0");
        assertThat(level(file("level least 0 0 0", "preset least").level)).isEqualTo("least 0 0 0");
        assertThat(level(file("level most 64 254 20000", "preset most").level)).isEqualTo("most 64 254 20000");
        assertThat(wrong).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"frames 0", "frames 31", "frame_ms -1", "frame_ms 1001", "stale_ms 199", "stale_ms x", "colour 3", "width 640 1", "width", "fade_out_ms 1001", "fade_step_ms 79",
        "preset nope", "preset", "level x 65 80 1", "level y 10 9 1", "level y 10 255 1", "level y -1 5 1", "level y 1 5 -1", "level y 1 5 20001", "level z 1 2", "level Q 1 2 3", "level z 1 2 c"})
    void aMistakeIsNamedAndChangesNothing(String row) {
        assertThat(numbers(file(row))).isEqualTo(numbers(BlackFrame.Tuning.DEFAULT));
        assertThat(wrong).hasSize(1);
        assertThat(wrong.get(0)).startsWith("black_frame.tsv: ");
        assertThat(numbers(BlackFrame.Tuning.parse(List.of(row), null))).isEqualTo(numbers(BlackFrame.Tuning.DEFAULT));
    }

    @Test
    void theFadeHasAStepForEachTenthOfASecond() {
        BlackFrame.Tuning t = BlackFrame.Tuning.DEFAULT;
        assertThat(List.of(t.steps(300), t.steps(200), t.steps(50), t.steps(0), t.steps(-1))).containsExactly(3, 2, 1, 0, 0).inOrder();
        BlackFrame.Tuning hard = new BlackFrame.Tuning(BlackFrame.Level.STRICT, 1, 16, 5, 2000, 1500, 9, 640, 360);
        assertThat(numbers(hard)).isEqualTo("strict 1 16 5 2000 1500 9 640 360 0 0 100");
        BlackFrame first = new BlackFrame(hard);
        assertThat(first.frame(PICTURE)).isEqualTo(NONE);
        assertThat(first.frame(0)).isEqualTo(OFF);
        assertThat(first.frame(1)).isEqualTo(ON);
        assertThat(first.tuning()).isSameInstanceAs(hard);
    }
}
