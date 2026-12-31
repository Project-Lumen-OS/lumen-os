// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.aipq.PictureHold;
import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.PictureHolds;

/** The HDR item of the MT9681 projectors with the option Same contrast and DBLE everywhere: their vendor moves the AI contrast with it. */
public final class Mt9681GameStepsTest {
    private final List<String> calls = new ArrayList<>();
    private final Map<String, Integer> kept = new HashMap<>();
    private int mapping, aiContrast;

    private final GameHal vendor = new GameHal() {
        @Override public int currentInputSource() { return 1; }
        @Override public int gameOption() { return 1; }
        @Override public boolean gameOptionSet(int option) { throw new AssertionError(); }
        @Override public int[] gameProp() { return new int[] {0, 1, 1}; }
        @Override public boolean gameStateSet(boolean on) { throw new AssertionError(); }
        @Override public boolean gameTypeSet(boolean auto) { throw new AssertionError(); }
        @Override public int hdrType() { return 1; }
        @Override public boolean hgig() { return false; }
        @Override public boolean hgigSet(boolean on) { calls.add("hgig=" + on); return true; }
        @Override public int hdrMapping() { return mapping; }
        @Override public boolean hdrMappingSet(boolean on) {
            calls.add("mapping=" + on);
            mapping = aiContrast = on ? 1 : 0;
            return true;
        }
        @Override public int aiContrast() { calls.add("ai?"); return aiContrast; }
        @Override public boolean aiContrastSet(boolean on) { calls.add("ai=" + on); aiContrast = on ? 1 : 0; return true; }
    };

    private void toneMappingOn(boolean option, FeatureId... rows) {
        PictureHolds.offer(rows.length == 0 ? Collections.emptySet() : EnumSet.copyOf(List.of(rows)), false);
        if (option) kept.putAll(Map.of("keep_contrast", 1, "ai_contrast#0", 0));        // the user's AI contrast is off
        PictureHolds.use(new PictureHold.Store() {
            @Override public int get(String key, int none) { return kept.getOrDefault(key, none); }
            @Override public boolean put(String key, int value) { kept.put(key, value); return true; }
        });
        GameWrites w = new GameWrites(new GameLane() {
            @Override public void post(String what, long ms, Job job, Runnable lost) {
                try {
                    job.run(vendor);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
            @Override public long now() { return 0; }
            @Override public void log(String line) {}
        }, Mt9681GameSteps.steps(), (style, port) -> null);
        w.read(vendor, 1);
        calls.clear();
        w.item(GameItem.HDR, 1, 1, (h, back) -> assertThat(back).isEqualTo(1));
    }

    @AfterEach
    void nothingHeld() {
        PictureHolds.offer(Collections.emptySet(), false);
        PictureHolds.use(null);
    }

    @Test
    void withTheOptionTheAiContrastOfTheUserStays() {
        toneMappingOn(true, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_KEEP_CONTRAST);
        assertThat(calls.subList(0, 4)).containsExactly("mapping=true", "hgig=false", "ai?", "ai=false").inOrder();
        assertThat(aiContrast).isEqualTo(0);
    }

    @Test
    void withoutTheOptionOrTheRowItIsTheVendors() {
        toneMappingOn(false, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_KEEP_CONTRAST);
        assertThat(calls).containsExactly("mapping=true", "hgig=false").inOrder();
        assertThat(aiContrast).isEqualTo(1);
        toneMappingOn(true, FeatureId.PICTURE_KEEP_CONTRAST);
        assertWithMessage("a model without the row").that(calls).containsExactly("mapping=true", "hgig=false").inOrder();
    }

    @Test
    void aSignalIsReadOnlyWithARealPicture() {
        assertThat(Mt9681GameSteps.signal(new int[] {1, 3840, 2160, 5994, 1, 0})).isEqualTo(new int[] {3840, 2160, 5994});
        assertThat(Mt9681GameSteps.signal(new int[] {1, 7680, 4320, 50_000})).isEqualTo(new int[] {7680, 4320, 50_000});
        for (int[] none : new int[][] {null, {1, 1920}, {1, 1920, 1080}, {0, 1920, 1080, 6000}, {1, 0, 1080, 6000}, {1, 7681, 1080, 6000}, {1, 1920, 0, 6000}, {1, 1920, 4321, 6000},
                {1, 1920, 1080, 0}, {1, 1920, 1080, 50_001}}) {
            assertThat(Mt9681GameSteps.signal(none)).isNull();
        }
    }
}
