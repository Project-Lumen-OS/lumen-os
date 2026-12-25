// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.aipq.PictureHold.FAILED;
import static org.lumen.aipq.PictureHold.SAME;
import static org.lumen.aipq.PictureHold.SKIPPED;
import static org.lumen.aipq.PictureHold.WRITTEN;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Same contrast and DBLE everywhere: the vendor keeps these settings for each picture mode, signal and input, and loads another value with each of
 * them. With the option on, the last choice of the user counts for all.
 */
final class PictureHoldTest {
    /** One value of the vendor and the calls for it. */
    private final class Value {
        final String name;
        int is;
        /** It does not take a value. */
        boolean stuck;

        Value(String name, int is) {
            this.name = name;
            this.is = is;
        }

        PictureHold.Part part(int... stock) {
            return new PictureHold.Part(() -> {
                calls.add(name + "?");
                return is;
            }, v -> {
                calls.add(name + "=" + v);
                if (!stuck) is = v;
            }, stock);
        }
    }

    private final List<String> calls = new ArrayList<>();
    private final Value black = new Value("black", 1), level = new Value("level", 3), ai = new Value("ai", 0);
    /** The stock lets the user change the dynamic black in this picture. */
    private boolean allowed = true;
    private final PictureHold.Field dble = new PictureHold.Field("dble", () -> allowed, black.part(0, 1), level.part(1, 3));
    private final PictureHold.Field contrast = new PictureHold.Field("ai", () -> true, ai.part(0, 1));
    private final Kept kept = new Kept();
    private final PictureHold hold = new PictureHold(kept);

    /** The vendor loads other values, as it does with another picture mode. */
    private void loads(int newBlack, int newLevel, int newAi) {
        black.is = newBlack;
        level.is = newLevel;
        ai.is = newAi;
        calls.clear();
    }

    private void vendor(int isBlack, int isLevel, int isAi) { assertThat(List.of(black.is, level.is, ai.is)).containsExactly(isBlack, isLevel, isAi).inOrder(); }

    private void called(String... what) {
        assertThat(calls).containsExactlyElementsIn(what).inOrder();
        calls.clear();
    }

    @Test
    void withoutTheOptionNothingIsReadOrWritten() throws Exception {
        assertThat(hold.on()).isFalse();
        assertThat(hold.checkAll(dble, contrast)).isEqualTo(SKIPPED);
        hold.chose(dble);
        called();
        assertThat(kept.values).isEmpty();
    }

    @Test
    void theValuesOnTheScreenAreThoseOfEveryPicture() {
        assertThat(hold.option(true, dble, contrast)).isTrue();
        assertThat(hold.on()).isTrue();
        calls.clear();
        assertThat(hold.checkAll(dble, contrast)).isEqualTo(SAME);
        called("black?", "level?", "ai?");
        loads(0, 1, 1);
        assertThat(hold.checkAll(dble, contrast)).isEqualTo(WRITTEN);
        called("black?", "black=1", "black?", "level?", "level=3", "level?", "ai?", "ai=0", "ai?");
        vendor(1, 3, 0);
        loads(1, 1, 0);
        assertThat(hold.checkAll(dble, contrast)).isEqualTo(WRITTEN);
        called("black?", "level?", "level=3", "level?", "ai?");
    }

    @Test
    void aNewChoiceOfTheUserIsTheOneForAll() throws Exception {
        hold.option(true, dble, contrast);
        loads(0, 1, 0);
        hold.chose(dble);
        loads(1, 3, 0);
        assertThat(hold.check(dble)).isEqualTo(WRITTEN);
        vendor(0, 1, 0);
    }

    /** HLG, Dolby Vision and some picture modes: the stock closes the row there. */
    @Test
    void whereTheStockLetsNobodyChangeItTheVendorIsLeftAlone() throws Exception {
        hold.option(true, dble);
        allowed = false;
        loads(0, 1, 0);
        assertThat(hold.check(dble)).isEqualTo(SKIPPED);
        hold.chose(dble);
        called();
        allowed = true;
        assertThat(hold.check(dble)).isEqualTo(WRITTEN);
        vendor(1, 3, 0);
    }

    /** The vendor has more values than the menu, for pictures of its own. */
    @Test
    void aValueThatIsNotInTheMenuIsLeftAlone() throws Exception {
        hold.option(true, dble);
        loads(2, 1, 0);
        assertThat(hold.check(dble)).isEqualTo(SKIPPED);
        called("black?");
        loads(0, 2, 0);
        assertThat(hold.check(dble)).isEqualTo(WRITTEN);
        vendor(1, 2, 0);
    }

    /** On in a picture that cannot tell the value: the next one that can is asked. */
    @Test
    void whatIsNotKnownYetIsTakenFromTheNextPicture() throws Exception {
        allowed = false;
        assertThat(hold.option(true, dble)).isTrue();
        called();
        allowed = true;
        loads(0, 1, 0);
        assertThat(hold.check(dble)).isEqualTo(SAME);
        called("black?", "level?");
        loads(1, 3, 0);
        assertThat(hold.check(dble)).isEqualTo(WRITTEN);
        vendor(0, 1, 0);

        loads(2, 3, 0);
        hold.option(true, dble);
        assertThat(kept.of("dble#0")).isNull();
        assertThat(kept.of("dble#1")).isEqualTo(3);
        loads(1, 1, 0);
        assertThat(hold.check(dble)).isEqualTo(SAME);
        vendor(1, 1, 0);
    }

    @Test
    void switchedOffItForgets() throws Exception {
        hold.option(true, dble, contrast);
        assertThat(hold.option(false, dble, contrast)).isTrue();
        assertThat(hold.on()).isFalse();
        loads(0, 1, 1);
        assertThat(hold.checkAll(dble, contrast)).isEqualTo(SKIPPED);
        called();
        assertThat(hold.option(true, dble, contrast)).isTrue();
        loads(1, 3, 0);
        hold.checkAll(dble, contrast);
        vendor(0, 1, 1);
    }

    /** What was held before is not what the user has on the screen now. */
    @Test
    void switchedOnAgainNothingOldComesBack() throws Exception {
        hold.option(true, dble);
        hold.option(false, dble);
        assertThat(kept.values.keySet()).containsExactly(PictureHold.OPTION, "dble#0", "dble#1");
        allowed = false;
        hold.option(true, dble);
        allowed = true;
        loads(0, 1, 0);
        assertThat(hold.check(dble)).isEqualTo(SAME);
        vendor(0, 1, 0);
        PictureHold.Field gone = new PictureHold.Field("dble", () -> { throw new IllegalStateException("gone"); }, black.part(0, 1), level.part(1, 3));
        loads(1, 3, 0);
        assertThat(hold.option(true, gone)).isTrue();
        assertThat(hold.check(dble)).isEqualTo(SAME);
        vendor(1, 3, 0);
    }

    @Test
    void aHeldValueThatCannotBeReadIsNotWritten() throws Exception {
        hold.option(true, dble);
        kept.unreadable = "dble#0";
        assertThat(hold.check(dble)).isEqualTo(SAME);
        vendor(1, 3, 0);
    }

    @Test
    void aVendorThatDoesNotTakeItIsAFailureAndTheOthersAreDone() throws Exception {
        PictureHold.Field gone = new PictureHold.Field("gone", () -> { throw new IllegalStateException("gone"); }, ai.part(0, 1));
        assertThat(hold.option(true, gone, dble, contrast)).isTrue();
        black.stuck = true;
        loads(0, 1, 1);
        assertThat(hold.check(dble)).isEqualTo(FAILED);
        called("black?", "black=1", "black?");
        assertThat(hold.checkAll(gone, contrast)).isEqualTo(FAILED);
        vendor(0, 1, 0);
        assertThat(hold.checkAll(contrast)).isEqualTo(SAME);
    }

    @Test
    void anotherConditionOnTopIsAskedToo() throws Exception {
        boolean[] in3d = {true};
        PictureHold.Field outside = dble.and(() -> !in3d[0]);
        hold.option(true, dble);
        loads(0, 3, 0);
        assertThat(hold.check(outside)).isEqualTo(SKIPPED);
        in3d[0] = false;
        allowed = false;
        assertThat(hold.check(outside)).isEqualTo(SKIPPED);
        allowed = true;
        assertThat(hold.check(outside)).isEqualTo(WRITTEN);
    }

    /** The row must not show On for something that is not kept. */
    @Test
    void anOptionThatIsNotKeptIsOff() {
        kept.refuses = "";
        assertThat(hold.option(true, dble)).isFalse();
        kept.refuses = null;
        kept.forgets = true;
        assertThat(hold.option(true, dble)).isFalse();
        kept.forgets = false;
        kept.broken = true;
        assertThat(hold.option(true, dble)).isFalse();
        assertThat(hold.on()).isFalse();
        called();
        assertThat(new PictureHold(null).option(true, dble)).isFalse();
        assertThat(new PictureHold(null).on()).isFalse();
    }

    // ------------------------------------------------------------------ when it looks
    /** The vendor sets its values after it has said the change, some of them late. */
    @Test
    void itLooksTwiceAfterEveryChangeOfThePicture() {
        List<Long> later = new ArrayList<>();
        hold.option(true, dble);
        hold.onTvEvent(5, "picturemode:9", later::add);
        assertThat(later).containsExactly(300L, 1500L).inOrder();
        hold.onTvEvent(0, " status:3 ", later::add);
        assertThat(later).hasSize(4);
        hold.screenOn(later::add);
        assertThat(later).hasSize(6);
        for (String word : new String[] {"status:1", "status:33", "picturemode:9", null}) hold.onTvEvent(0, word, later::add);
        for (String word : new String[] {"status:3", "aisr:1", null}) hold.onTvEvent(5, word, later::add);
        hold.onTvEvent(14, "picturemode:9", later::add);
        assertThat(later).hasSize(6);
    }

    @Test
    void withoutAnOptionItNeverLooks() {
        List<Long> later = new ArrayList<>();
        hold.onTvEvent(5, "picturemode:9", later::add);
        hold.screenOn(later::add);
        boolean[] work = {false};
        hold.also = () -> work[0];
        hold.screenOn(later::add);
        assertWithMessage("nothing is on").that(later).isEmpty();
        work[0] = true;                                                            // the option for 3D beside it
        hold.screenOn(later::add);
        hold.onTvEvent(5, "picturemode:9", later::add);
        assertThat(later).hasSize(4);
    }
}
