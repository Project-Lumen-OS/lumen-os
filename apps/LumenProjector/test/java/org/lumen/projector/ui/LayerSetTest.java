// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The layers over a game (crosshair, frame counter) and the black cover of the eye protection: none may stay above it. */
public final class LayerSetTest {
    private static final class Screen implements LayerSet.Windows<String, String> {
        final List<String> on = new ArrayList<>();
        final List<String> calls = new ArrayList<>();
        boolean refuses;

        @Override public void add(String view, String params) throws Exception {
            calls.add("add " + view + " " + params);
            if (refuses) throw new IllegalStateException("BadTokenException");
            on.add(view);
        }

        @Override public void remove(String view) { calls.add("remove " + view); on.remove(view); }
    }

    private final Screen screen = new Screen();
    private Boolean cover = false;
    private boolean cannotTell;
    private final LayerSet<String, String> layers = new LayerSet<>(screen, () -> {
        if (cannotTell) throw new IllegalStateException("no tasks");
        return cover;
    });

    private void cover(Boolean up) {
        cover = up;
        layers.sync();
    }

    @Test
    public void onlyACoverThatIsKnownToBeDownLetsLayersShow() {
        assertThat(LayerSet.onScreen(false)).isTrue();
        assertThat(LayerSet.onScreen(true)).isFalse();
        assertThat(LayerSet.onScreen(null)).isFalse();
    }

    @Test
    public void theLayersLeaveUnderTheCoverAndComeBackAfterIt() {
        assertThat(layers.add("aim", "lp1")).isTrue();
        assertThat(screen.calls).containsExactly("add aim lp1");
        assertThat(layers.isShown("aim")).isTrue();
        cover(true);
        assertThat(screen.on).isEmpty();
        assertThat(layers.isShown("aim")).isFalse();
        assertThat(layers.add("fps", "lp2")).isTrue();
        assertThat(screen.on).isEmpty();
        cover(false);
        assertThat(screen.on).containsExactly("aim", "fps");
    }

    @Test
    public void nothingIsSentTwice() {
        layers.add("aim", "lp1");
        cover(false);
        assertThat(screen.calls).hasSize(1);
        cover(true);
        cover(true);
        assertThat(screen.calls).hasSize(2);
    }

    @Test
    public void whoeverCannotTellTheCoverShowsNoLayer() {
        layers.add("aim", "lp1");
        cover(null);
        assertThat(screen.on).isEmpty();
        cover(false);
        cannotTell = true;
        layers.sync();
        assertThat(screen.on).isEmpty();
    }

    @Test
    public void aRemovedLayerNeverComesBack() {
        layers.add("aim", "lp1");
        layers.add("fps", "lp2");
        layers.remove("fps");
        assertThat(screen.on).containsExactly("aim");
        assertThat(layers.count()).isEqualTo(1);
        cover(true);
        cover(false);
        assertThat(screen.on).containsExactly("aim");
        layers.remove("aim");
        cover(true);
        cover(false);
        assertThat(screen.on).isEmpty();
        assertThat(layers.count()).isEqualTo(0);
    }

    @Test
    public void aLayerThatAndroidRefusedIsTriedAgain() {
        screen.refuses = true;
        layers.add("aim", "lp1");
        assertThat(layers.isShown("aim")).isFalse();
        screen.refuses = false;
        layers.sync();
        assertThat(layers.isShown("aim")).isTrue();
        assertThat(screen.on).containsExactly("aim");
    }
}
