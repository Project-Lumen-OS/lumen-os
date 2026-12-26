// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.projector.eye.EyeRequest.Cover;

/**
 * What lies over the picture while somebody stands near the lens: by the vendor's events and by what the reader of its pipe heard, with a
 * reader that dies and a user who takes the picture back. What the window does with it is asked by the evenings of each family (EyeEvenings).
 */
public final class EyeRequestTest {
    /** The word that the reader leaves for a detector which turns the light down itself. */
    private static final String LIGHT = "card", READY = "ready";
    private final EyeRequest eye = new EyeRequest();

    private Cover after(int event) {
        eye.event(event, null);
        return eye.cover();
    }

    private static String people(int n) { return "{\"data\":[\"detect_num_ppl\", \"value\" : \"" + n + "\"]}"; }

    // ------------------------------------------------------------------ the events

    @Test void eachKindOfDetectorHasItsBeginAndItsEnd() {
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        assertThat(after(500)).isEqualTo(Cover.LIGHT_DOWN);
        assertThat(after(601)).isEqualTo(Cover.NONE);
        assertThat(after(502)).isEqualTo(Cover.SILHOUETTE);
        assertThat(after(602)).isEqualTo(Cover.NONE);
        assertThat(after(503)).isEqualTo(Cover.LIGHT_OFF);
        assertThat(after(603)).isEqualTo(Cover.NONE);
    }

    /** The camera of the T10 names itself, before and after its light goes down, and its sensor is another one that ends alike. */
    @Test void aCameraNeedsAWindowThatItCanSeeSomebodyBy() {
        for (String camera : new String[] {"setHumanDetectScreenOnOffCamera", "ResultByCamera"}) {
            eye.event(500, camera);
            assertWithMessage(camera).that(eye.cover()).isEqualTo(Cover.LIGHT_DOWN_SEEN);
            eye.event(500, "humDetByMultTof");
            assertThat(eye.cover()).isEqualTo(Cover.LIGHT_DOWN);
            eye.event(500, camera);
            assertWithMessage(camera).that(after(601)).isEqualTo(Cover.NONE);
            eye.event(500, camera);
            eye.pictureOff();
            assertWithMessage("the light went off").that(eye.cover()).isEqualTo(Cover.NONE);
        }
    }

    /** The end of another kind says nothing about the one that is on. */
    @Test void onlyItsOwnEndTakesACoverAway() {
        for (int end : new int[] {602, 603}) assertWithMessage("%s", end).that(coverAfter(500, end)).isEqualTo(Cover.LIGHT_DOWN);
        for (int end : new int[] {601, 603}) assertWithMessage("%s", end).that(coverAfter(502, end)).isEqualTo(Cover.SILHOUETTE);
        assertThat(coverAfter(503, 601)).isEqualTo(Cover.LIGHT_OFF);
        assertWithMessage("the vendor ends its light off with either").that(coverAfter(503, 602)).isEqualTo(Cover.NONE);
        for (int other : new int[] {0, 7, 18, 504, 600, 604}) assertWithMessage("%s", other).that(coverAfter(502, other)).isEqualTo(Cover.SILHOUETTE);
    }

    private static Cover coverAfter(int... events) {
        EyeRequest e = new EyeRequest();
        for (int event : events) e.event(event, null);
        return e.cover();
    }

    // ------------------------------------------------------------------ the user takes the picture back

    @Test void thePictureStaysBackUntilTheVendorAsksAnew() {
        eye.event(502, null);
        eye.takeBack();
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        assertThat(after(602)).isEqualTo(Cover.NONE);
        assertThat(after(502)).isEqualTo(Cover.SILHOUETTE);
    }

    /** A key while nothing is asked for says nothing about the next one who comes near. */
    @Test void aKeyWithoutACoverTakesNothingBack() {
        eye.takeBack();
        assertThat(after(500)).isEqualTo(Cover.LIGHT_DOWN);
    }

    /** The picture was given back to those who were there. One more has not said that. */
    @Test void onePersonMoreBringsItBack() {
        eye.event(502, null);
        eye.event(501, people(1));
        eye.takeBack();
        eye.event(501, people(1));
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        eye.event(501, people(0));
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        eye.event(501, people(1));
        assertWithMessage("somebody came where nobody was").that(eye.cover()).isEqualTo(Cover.SILHOUETTE);
        eye.takeBack();
        eye.event(501, people(3));
        assertThat(eye.cover()).isEqualTo(Cover.SILHOUETTE);
    }

    /** The count begins with the request, not with the one before. */
    @Test void aNewRequestCountsAnew() {
        eye.event(502, null);
        eye.event(501, people(3));
        eye.event(602, null);
        eye.event(502, null);
        eye.takeBack();
        eye.event(501, people(1));
        assertThat(eye.cover()).isEqualTo(Cover.SILHOUETTE);
    }

    @Test void aCountThatIsNoneChangesNothing() {
        eye.event(502, null);
        eye.takeBack();
        for (String none : new String[] {null, "", "{}", "\"detect_num_ppl\",\"value\":\"x\"", people(12_345)}) {
            eye.event(501, none);
            assertWithMessage("%s", none).that(eye.cover()).isEqualTo(Cover.NONE);
        }
        eye.event(501, people(1_234));
        assertThat(eye.cover()).isEqualTo(Cover.SILHOUETTE);
    }

    // ------------------------------------------------------------------ the reader of the pipe

    /** The event may get lost, the word of the reader does not: each of the two brings the cover, and takes it away. */
    @Test void theWordOfTheReaderCountsLikeTheEvent() {
        eye.look(READY, EyeRequest.SOMEBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.SILHOUETTE);
        eye.look(READY, EyeRequest.SOMEBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.SILHOUETTE);
        eye.look(READY, EyeRequest.NOBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        eye.event(502, null);
        eye.look(READY, EyeRequest.NOBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
    }

    @Test void theWordDoesNotTakeAPictureAwayThatTheUserHasTakenBack() {
        eye.event(502, null);
        eye.takeBack();
        eye.look(READY, EyeRequest.SOMEBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
    }

    /** Its words are about silhouettes alone: a light that the vendor holds down is the vendor's. */
    @Test void theWordSaysNothingAboutTheLight() {
        eye.event(500, null);
        eye.look(READY, EyeRequest.NOBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.LIGHT_DOWN);
        eye.look(READY, EyeRequest.SOMEBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.LIGHT_DOWN);
        eye.look(READY, LIGHT, true);
        assertThat(eye.cover()).isEqualTo(Cover.LIGHT_DOWN);
    }

    // ------------------------------------------------------------------ a reader that is dead

    /** Nobody hears whether somebody stands there, so the picture is covered. */
    @Test void aDeadReaderCoversAtOnceWhileTheProtectionIsOn() {
        for (String last : new String[] {EyeRequest.SOMEBODY, EyeRequest.NOBODY}) {
            EyeRequest e = new EyeRequest();
            e.look(EyeRequest.DEAD, last, true);
            assertWithMessage(last).that(e.cover()).isEqualTo(Cover.UNHEARD);
        }
    }

    @Test void aDeadReaderCoversNothingWhileTheProtectionIsOff() {
        for (int i = 0; i < 5; i++) eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, false);
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
    }

    /** The vendor has not told its switch yet: one look may be the moment in which init starts the reader again. */
    @Test void withoutTheSwitchTheSecondLookCounts() {
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, null);
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, null);
        assertThat(eye.cover()).isEqualTo(Cover.UNHEARD);
    }

    /** The detectors that turn the light down draw nothing, so a dead reader leaves nothing open. */
    @Test void aDeadReaderOfTheOtherDetectorsCoversNothing() {
        for (String last : new String[] {LIGHT, "", null}) {
            for (int i = 0; i < 3; i++) eye.look(EyeRequest.DEAD, last, true);
            assertWithMessage("%s", last).that(eye.cover()).isEqualTo(Cover.NONE);
        }
    }

    /** Back, and maybe still with a command to read: the cover goes with the look after it. */
    @Test void aReaderThatComesBackIsBelievedAtItsSecondLook() {
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, true);
        eye.look(READY, EyeRequest.NOBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.UNHEARD);
        eye.look(READY, EyeRequest.NOBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, null);
        assertWithMessage("its count began anew").that(eye.cover()).isEqualTo(Cover.NONE);
    }

    @Test void theUserTakesThePictureBackFromADeadReaderToo() {
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, true);
        eye.takeBack();
        assertThat(eye.cover()).isEqualTo(Cover.NONE);
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, true);
        assertWithMessage("it stays back while the same reader is dead").that(eye.cover()).isEqualTo(Cover.NONE);
        eye.look(READY, EyeRequest.NOBODY, true);
        eye.look(READY, EyeRequest.NOBODY, true);
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, true);
        assertWithMessage("the next time is another one").that(eye.cover()).isEqualTo(Cover.UNHEARD);
    }

    /** The key took one cover away, and the other one was not there. */
    @Test void aKeyTakesBackOnlyWhatIsThere() {
        eye.event(502, null);
        eye.takeBack();
        eye.look(EyeRequest.DEAD, EyeRequest.SOMEBODY, true);
        assertThat(eye.cover()).isEqualTo(Cover.UNHEARD);
    }

    /** What the vendor asked for says more than that its reader is dead. */
    @Test void aRequestIsNamedBeforeADeadReader() {
        eye.look(EyeRequest.DEAD, EyeRequest.NOBODY, true);
        assertThat(after(502)).isEqualTo(Cover.SILHOUETTE);
    }

    // ------------------------------------------------------------------ the light goes off and on

    /** The vendor gives its own light back with the lamp. */
    @Test void withThePictureOffTheVendorsLightIsOver() {
        for (int begin : new int[] {500, 503}) {
            eye.event(begin, null);
            eye.pictureOff();
            assertWithMessage("%s", begin).that(eye.cover()).isEqualTo(Cover.NONE);
        }
    }

    /** Whoever stands there still stands there when the light comes back, also when the user had taken the picture back before. */
    @Test void aSilhouetteIsNeededAgainWithTheNextPicture() {
        eye.event(502, null);
        eye.takeBack();
        eye.pictureOff();
        assertThat(eye.cover()).isEqualTo(Cover.SILHOUETTE);
    }
}
