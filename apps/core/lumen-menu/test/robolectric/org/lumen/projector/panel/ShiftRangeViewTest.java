// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;

import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.LensSpot;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.R;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** What the picture of the range shows, in real pixels: where the lens or the picture is, and where it can still go. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ShiftRangeViewTest {
    private Application app;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        QpdStyle.theme(false);                                 // a menu of another test may have left the light one
        app = RuntimeEnvironment.getApplication();
    }

    private static final int M = 260;

    private Drawn range(LensSpot at) {
        ShiftRangeView v = new ShiftRangeView(app);
        v.show(at);
        return Drawn.of(v, 2 * M, 2 * M, QpdStyle.PANEL);
    }

    private static LensSpot at(String horizontal, String vertical) { return LensSpot.of(horizontal, vertical, 0, LensSpot.Motion.RESTS); }

    @Test
    public void theFrameStandsWhereTheLensIs() {
        Drawn mid = range(at("0,0", "0,0")), right = range(at("0,1", "0,0")), corner = range(at("1,0", "1,0")), none = range(LensSpot.UNKNOWN),
                moving = range(at("0,0", "0,0").with(LensSpot.Motion.MOVES));
        assertThat(mid.accent(M - 145, M) && mid.accent(M + 145, M)).isTrue();
        assertThat(right.accent(M + 72 + 145, M)).isTrue();
        assertThat(right.accent(M - 145, M)).isFalse();
        assertThat(right.light(M + 240, M)).isLessThan(right.light(M - 240, M));        // nothing left on that side
        assertThat(corner.accent(M - 72 - 145, M - 96) && corner.accent(M - 72, M - 96 - 83)).isTrue();
        assertThat(corner.light(M, M - 240)).isLessThan(corner.light(M, M + 240));
        assertThat(corner.light(M - 240, M)).isLessThan(corner.light(M + 240, M));
        assertThat(none.accent(M - 145, M) || none.bright(M - 145, M - 40)).isFalse();     // not known: no frame, not in the middle either
        assertThat(none.light(M + 240, M)).isEqualTo(mid.light(M + 240, M));
        assertThat(moving.bright(M - 145, M - 40)).isTrue();
        assertThat(moving.accent(M - 145, M - 40)).isFalse();
    }

    /** The digital shift: the picture inside the panel, where the corners of the vendor put it. A new read glides there. */
    @Test
    public void thePictureGlidesToItsNewPlace() {
        int[] rightHalf = {1920, 0, 3840, 0, 3840, 2160, 1920, 2160}, leftHalf = {0, 0, 1920, 0, 1920, 2160, 0, 2160};
        ShiftRangeView v = new ShiftRangeView(app);
        int[] frames = {0};
        Activity window = Robolectric.setupActivity(Activity.class);
        window.setContentView(new FrameLayout(window) {
            @Override public void onDescendantInvalidated(View child, View target) { frames[0]++; }
            @Override public ViewParent invalidateChildInParent(int[] location, Rect dirty) { frames[0]++; return null; }
            { addView(v, new LayoutParams(2 * M, 2 * M)); }
        });
        v.show(PictureSpot.of(rightHalf, 3840, 2160, PictureSpot.LEFT));
        Drawn a = Drawn.of(v, 2 * M, 2 * M, QpdStyle.PANEL);
        assertThat(a.accent(452, 260) && a.accent(260, 180)).isTrue();
        assertThat(a.accent(68, 180)).isFalse();
        assertThat(a.light(M + 240, M)).isLessThan(a.light(M - 240, M));
        v.show(PictureSpot.of(leftHalf, 3840, 2160, PictureSpot.RIGHT));
        Drawn b = Drawn.of(v, 2 * M, 2 * M, QpdStyle.PANEL);
        assertThat(b.accent(452, 260)).isTrue();
        assertThat(b.accent(68, 180)).isFalse();
        frames[0] = 0;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ShiftRangeView.GLIDE_MS));
        assertThat(frames[0]).isGreaterThan(0);                // the next frame was asked for
        Drawn c = Drawn.of(v, 2 * M, 2 * M, QpdStyle.PANEL);
        assertThat(c.accent(68, 180)).isTrue();
        assertThat(c.accent(452, 180)).isFalse();
        frames[0] = 0;
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertThat(frames[0]).isEqualTo(0);                    // it stands, and nothing is drawn for it any more
        v.digital(true);
        Drawn d = Drawn.of(v, 2 * M, 2 * M, QpdStyle.PANEL);
        assertThat(d.bright(68, 180)).isTrue();
        assertThat(d.accent(68, 180)).isFalse();
        v.ownArrows(false);
        Drawn e = Drawn.of(v, 2 * M, 2 * M, QpdStyle.PANEL);
        assertThat(e.light(M - 240, M)).isEqualTo(e.light(M - 240, 200));
    }
}
