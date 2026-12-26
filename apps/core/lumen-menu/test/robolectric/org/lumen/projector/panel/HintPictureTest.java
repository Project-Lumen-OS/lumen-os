// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.graphics.Color;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectionSetup;
import org.lumen.menu.Strings;
import org.lumen.menu.utils.Texts;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * The hint pictures beside the rows, in real pixels. The one of the projection shows the setup that was read: a tester saw the rear picture
 * and its text whatever was chosen.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NamedResources.class)
public final class HintPictureTest {
    /** The popup is 440 wide, its picture 16:9. */
    private static final int W = 440, PICTURE = Math.round(W * 9f / 16f);
    private static final int BODY = 0xFFB9C2D0, LENS = 0xFF3B78E7, STAND = 0xFF5A6476, SCREEN = 0xFFEFF3FA, PERSON = 0xFFF4F4F6;

    private Application app;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        MenuStyle.theme(false);                                 // a menu of another test may have left the light one
        NamedResources.texts(Strings.of("values"));
        for (String remote : new String[] {"lumen_focus_guide_remote_front", "lumen_focus_guide_remote_side"}) NamedResources.picture(remote, () -> Vectors.picture(remote));
        app = RuntimeEnvironment.getApplication();
    }

    private static Drawn draw(HintBlock t) { return Drawn.of(t, W, 0, MenuStyle.PANEL); }

    private Drawn draw(HintPicture kind, int text, CharSequence title) { return draw(new HintBlock(app, kind, app.getString(text), title)); }

    private String caption(ProjectionSetup s) { return Texts.sentences(app.getString(MenuLabels.tipMount(s.mount)), app.getString(MenuLabels.tipSide(s.side()))); }

    private HintBlock projection(ProjectionSetup s) {
        HintBlock t = new HintBlock(app, HintPicture.PROJECTION, null);
        t.show(s, s == null ? null : caption(s));
        return t;
    }

    // ------------------------------------------------------------------ the projection
    private static ProjectionSetup read(String mode, Boolean rear) {
        MenuState.Builder b = MenuState.builder();
        if (mode != null) b.put(FeatureId.PROJECTION_MODE, mode);
        if (rear != null) b.on(FeatureId.PROJECTION_REAR, rear);
        return ProjectionSetup.of(b.build());
    }

    @Test
    public void theSetupIsWhatWasRead() {
        assertThat(read("table", false)).isEqualTo(ProjectionSetup.FRONT_TABLE);
        assertThat(read("ceiling", false)).isEqualTo(ProjectionSetup.FRONT_CEILING);
        assertThat(read("table", true)).isEqualTo(ProjectionSetup.REAR_TABLE);
        assertThat(read("ceiling", true)).isEqualTo(ProjectionSetup.REAR_CEILING);
        assertThat(read("auto", false)).isEqualTo(ProjectionSetup.AUTO_FRONT);
        assertThat(read("auto", true)).isEqualTo(ProjectionSetup.AUTO_REAR);
        assertThat(read("table", null)).isNull();
        assertThat(read(null, true)).isNull();
        assertThat(read("desk", false)).isNull();
        assertThat(ProjectionSetup.of((MenuState) null)).isNull();
    }

    /** The stock has the picture on the switch of the rear projection, on every model. */
    @Test
    public void everyModelWithTheRearSwitchHasThePicture() {
        int n = 0;
        for (Model x : Model.all()) {
            MenuProfile p = x.menu;
            if (!p.has(FeatureId.PROJECTION_REAR)) continue;
            n++;
            assertWithMessage("%s", x).that(p.hint(FeatureId.PROJECTION_REAR)).isEqualTo(ProjectionSetup.HINT);
            assertWithMessage("%s", x).that(p.options(FeatureId.PROJECTION_MODE)).containsAtLeast("table", "ceiling").inOrder();
        }
        for (Model x : Model.by("xgimi")) {                      // the auto flip is a call of that vendor
            if (x.menu.has(FeatureId.PROJECTION_REAR)) assertWithMessage("%s", x).that(x.menu.options(FeatureId.PROJECTION_MODE)).containsExactly("auto", "table", "ceiling").inOrder();
        }
        assertThat(n).isAtLeast(6);
    }

    @Test
    public void everySetupHasACaptionOfItsOwnInEveryLanguage() {
        for (Map.Entry<String, Map<String, String>> language : Strings.all().entrySet()) {
            NamedResources.texts(language.getValue());
            List<String> captions = new ArrayList<>();
            for (ProjectionSetup s : ProjectionSetup.values()) captions.add(caption(s));
            assertWithMessage(language.getKey()).that(captions).containsNoDuplicates();
            // two sentences stand side by side with a space, and without one in Chinese and Japanese
            if (language.getKey().matches("values-(zh|ja).*")) assertWithMessage(language.getKey()).that(caption(ProjectionSetup.REAR_CEILING)).doesNotContain(" ");
        }
    }

    @Test
    public void thePictureShowsWhereTheProjectorStands() {
        for (ProjectionSetup s : ProjectionSetup.values()) {
            HintBlock t = projection(s);
            assertThat(t.getVisibility()).isEqualTo(View.VISIBLE);
            assertThat(t.text().toString()).isEqualTo(caption(s));
            Drawn d = draw(t);
            assertWithMessage(s + ": the caption under the picture").that(d.height()).isGreaterThan(PICTURE + 14);
            assertWithMessage(s + ": the screen").that(d.at(0.55 * W, 0.47 * PICTURE)).isEqualTo(SCREEN);
            assertWithMessage(s + ": the viewer").that(d.at(0.08 * W, 0.42 * PICTURE)).isEqualTo(PERSON);
            // in front of the screen on the left, behind it on the right
            double own = (s.rear ? 0.82 : 0.28) * W, other = (s.rear ? 0.28 : 0.82) * W, up = 0.26 * PICTURE, down = 0.6 * PICTURE;
            double near = s.rear ? 0.74 : 0.36, beam = (near + (0.55 - near) * 0.8) * W;
            for (double y : new double[] {up, down}) assertWithMessage(s + ": nothing on the other side").that(d.at(other, y)).isNotEqualTo(BODY);
            if (s.auto()) {                                    // faint at both places, with a turning arrow and no beam
                for (double y : new double[] {up, down}) assertWithMessage(s + ": faint").that(Color.red(d.at(own, y))).isIn(com.google.common.collect.Range.open(0x40, 0xA0));
                double arc = ((s.rear ? 0.70 : 0.40) * W) + (s.rear ? -1 : 1) * 0.17 * PICTURE;
                assertWithMessage(s + ": the arrow " + d.hex(arc, 0.43 * PICTURE)).that(Color.blue(d.at(arc, 0.43 * PICTURE))).isGreaterThan(0xB0);
                assertWithMessage(s + ": no beam").that(Color.blue(d.at(beam, 0.5 * PICTURE))).isLessThan(0x80);
                continue;
            }
            double y = s.ceiling() ? up : down;
            assertWithMessage(s + ": the projector").that(d.at(own, y)).isEqualTo(BODY);
            assertWithMessage(s + ": one projector").that(d.at(own, s.ceiling() ? down : up)).isNotEqualTo(BODY);
            assertWithMessage(s + ": what it stands on or hangs from").that(d.at(own, (s.ceiling() ? 0.16 : 0.672) * PICTURE)).isEqualTo(STAND);
            assertWithMessage(s + ": the lens towards the screen").that(d.at(near * W + (s.rear ? 12 : -12), y)).isEqualTo(LENS);
            int light = d.at(beam, 0.5 * PICTURE);
            assertWithMessage(s + ": the beam").that(Color.blue(light)).isGreaterThan(Math.max(0x90, Color.red(light) + 0x30));
        }
    }

    /** Auto, then Table, the rear switch, Ceiling: each read is drawn, the same one again is not. The copy in All settings follows. */
    @Test
    public void anotherReadIsAnotherPicture() {
        HintBlock t = projection(null);
        assertThat(t.getVisibility()).isEqualTo(View.GONE);
        Drawn before = null;
        for (ProjectionSetup s : new ProjectionSetup[] {ProjectionSetup.AUTO_FRONT, ProjectionSetup.FRONT_TABLE, ProjectionSetup.REAR_TABLE, ProjectionSetup.REAR_CEILING,
                ProjectionSetup.FRONT_CEILING, ProjectionSetup.AUTO_REAR}) {
            t.show(s, caption(s));
            assertWithMessage(s + " is laid out anew").that(t.isLayoutRequested()).isTrue();
            assertThat(t.setup()).isEqualTo(s);
            Drawn now = draw(t);
            if (before != null) assertWithMessage(s + " is another picture").that(now.differs(before)).isGreaterThan(100);
            before = now;
            t.show(s, caption(s));
            assertWithMessage(s + " again").that(t.isLayoutRequested()).isFalse();
        }
        HintBlock copy = t.copyFor("Rear projection");
        assertThat(copy.setup()).isEqualTo(ProjectionSetup.AUTO_REAR);
        t.show(ProjectionSetup.FRONT_CEILING, caption(ProjectionSetup.FRONT_CEILING));
        assertThat(copy.setup()).isEqualTo(ProjectionSetup.FRONT_CEILING);
        assertThat(copy.text().toString()).isEqualTo(caption(ProjectionSetup.FRONT_CEILING));
        t.show(null, null);
        assertThat(copy.getVisibility()).isEqualTo(View.GONE);
        t.show(ProjectionSetup.REAR_TABLE, caption(ProjectionSetup.REAR_TABLE));
        assertThat(copy.getVisibility()).isEqualTo(View.VISIBLE);
    }

    // ------------------------------------------------------------------ the other pictures
    @Test
    public void onlySomePicturesHeadTheirPage() {
        for (HintPicture p : Arrays.asList(HintPicture.PICTURE_MODE, HintPicture.PROJECTION, HintPicture.FOCUS_FRONT, HintPicture.FOCUS_SIDE)) assertThat(p.headsPage()).isTrue();
        for (HintPicture p : Arrays.asList(HintPicture.BLACK_FRAME, HintPicture.DYNAMIC_LIGHT)) assertThat(p.headsPage()).isFalse();
        assertThat(HintPicture.of(null)).isNull();
        assertThat(Stream.of("picture_mode", ProjectionSetup.HINT, "focus_guide_front", "focus_guide_side", "black_frame", "dynamic_light").map(HintPicture::of).toArray())
                .isEqualTo(HintPicture.values());
        assertThat(draw(new HintBlock(app, HintPicture.PICTURE_MODE, "Choose a mode for what you watch.")).height()).isGreaterThan(PICTURE);
    }

    /** The point of the 300 x 720 picture of a remote, which stands in the middle of the hint. */
    private static boolean key(Drawn d, float x, float y) {
        float s = Math.min(W / 300f, PICTURE * 0.92f / 720f);
        return d.accent((W - Math.round(300 * s)) / 2 + x * s, (PICTURE - Math.round(720 * s)) / 2 + y * s);
    }

    /** The key is marked where the remote of the model has it, and the text says so. */
    @Test
    public void theRemoteOfTheFocusPageMarksItsKey() {
        Drawn front = draw(HintPicture.FOCUS_FRONT, R.string.lumen_qpd_tip_focus_guide_front, null), side = draw(HintPicture.FOCUS_SIDE, R.string.lumen_qpd_tip_focus_guide, null);
        assertThat(key(front, 150, 149)).isTrue();
        assertThat(key(front, 252, 126)).isFalse();
        assertThat(key(side, 222, 126)).isTrue();
        assertThat(key(side, 150, 149)).isFalse();
        assertThat(app.getString(R.string.lumen_qpd_tip_focus_guide_front)).doesNotContain("side");
        assertThat(app.getString(R.string.lumen_qpd_tip_focus_guide)).contains("side");
    }

    /** Left a film frame in its full colours under the beam, right the black one with the light off. */
    @Test
    public void theFullFrameToBlackTurnsTheLightOff() {
        Drawn d = draw(HintPicture.BLACK_FRAME, R.string.lumen_qpd_tip_black_frame, null);
        double half = W / 2.0, x = half * 0.20, top = PICTURE * 0.11, lens = PICTURE * 0.795;
        assertWithMessage("the sky " + d.hex(x, top)).that(Color.blue(d.at(x, top))).isGreaterThan(0xA0);
        assertThat(d.light(half + x, top)).isLessThan(0x10);
        assertThat(d.at(half / 2, lens)).isEqualTo(LENS);
        assertThat(d.at(half + half / 2, lens)).isEqualTo(STAND);
        assertThat(d.light(half / 2, PICTURE * 0.65)).isGreaterThan(d.light(half + half / 2, PICTURE * 0.65) + 20);
    }

    /** A picture that is drawn again looks the same: it takes nothing over from the last time. */
    @Test
    public void aPictureDrawnAgainIsTheSame() {
        for (HintPicture p : HintPicture.values()) {
            HintBlock t = p == HintPicture.PROJECTION ? projection(ProjectionSetup.FRONT_TABLE) : new HintBlock(app, p, "A text.");
            Drawn first = draw(t);
            assertWithMessage("%s", p).that(draw(t).differs(first)).isEqualTo(0);
        }
    }

    /** One dark scene twice: with the option the sky and the hills are darker, the moon is not, and the bar of the light is low. */
    @Test
    public void theDynamicLaserDimsTheSceneAndNotItsLights() {
        Drawn d = draw(HintPicture.DYNAMIC_LIGHT, R.string.lumen_qpd_tip_dynamic_light, null);
        double half = W / 2.0, x0 = half * 0.14, w = half * 0.72, y0 = PICTURE * 0.10, h = PICTURE * 0.46;
        double[][] dimmed = {{half * 0.20, PICTURE * 0.15}, {x0 + w * 0.15, y0 + h * 0.92}};
        for (double[] p : dimmed) assertThat(d.light(p[0], p[1])).isGreaterThan(2 * Math.max(1, d.light(half + p[0], p[1])));
        double moonX = x0 + w * 0.76, moonY = y0 + h * 0.26;
        assertThat(d.bright(moonX, moonY)).isTrue();
        assertThat(d.at(half + moonX, moonY)).isEqualTo(d.at(moonX, moonY));
        double low = half * 0.24 + half * 0.052, high = half * 0.24 + half * 0.312, bar = PICTURE * 0.90;
        assertThat(d.accent(low, bar) && d.accent(high, bar) && d.accent(half + low, bar)).isTrue();
        assertThat(d.accent(half + high, bar)).isFalse();
        // on the card of All settings the name of the row stands over the text
        assertThat(draw(HintPicture.DYNAMIC_LIGHT, R.string.lumen_qpd_tip_dynamic_light, "Dynamic laser").height()).isGreaterThan(d.height());
    }
}
