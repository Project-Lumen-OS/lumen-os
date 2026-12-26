// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.aipq.DynamicLight.Preset.AGGRESSIVE;
import static org.lumen.aipq.DynamicLight.Preset.BALANCED;
import static org.lumen.aipq.DynamicLight.Preset.DEEP;
import static org.lumen.aipq.DynamicLight.Preset.SUBTLE;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Dynamic laser: how much of the user's light a scene gets, and how the light goes there without pumping. */
final class DynamicLightTest {
    private static FrameStats scene(int luma) { return FrameStats.flat(luma, 10); }

    /** A dark scene of which so many parts in a thousand are bright. */
    private static FrameStats dissolve(int bright) {
        int[] h = new int[FrameStats.BINS];
        h[0] = 1000 - bright;
        h[120 >> 3] = bright;
        int mean = (bright * 120 + (1000 - bright) * 2) / 1000;
        return new FrameStats(mean, mean, 0, 9, h, 1000);
    }

    private static DynamicLight rule(DynamicLight.Preset p) { return new DynamicLight(null, p); }

    // ------------------------------------------------------------------ the light of a scene
    @Test
    void aDarkSceneGetsLessAndABrightOneAll() {
        assertThat(DynamicLight.target(DEEP, scene(0))).isEqualTo(0);
        assertThat(DynamicLight.target(SUBTLE, scene(0))).isEqualTo(450);
        assertThat(DynamicLight.target(BALANCED, scene(0))).isEqualTo(200);
        assertThat(DynamicLight.target(AGGRESSIVE, scene(0))).isEqualTo(80);
        assertThat(DynamicLight.target(DEEP, scene(200))).isEqualTo(1000);
        assertThat(DynamicLight.target(DEEP, scene(90))).isEqualTo(1000);
        assertThat(DynamicLight.target(BALANCED, scene(110))).isAtLeast(950);
        assertThat(DynamicLight.target(DEEP, scene(20))).isLessThan(DynamicLight.target(SUBTLE, scene(20)));
        for (DynamicLight.Preset p : DynamicLight.Tuning.DEFAULT.presets) {
            for (int l = 1; l <= 255; l++) {
                assertWithMessage(p.name + " " + l).that(DynamicLight.target(p, scene(l))).isAtLeast(DynamicLight.target(p, scene(l - 1)));
            }
        }
    }

    /** A lamp in the night has to shine. */
    @Test
    void aSmallLightKeepsSomeOfIt() {
        FrameStats white = new FrameStats(12, 255, 0, 9, new int[FrameStats.BINS], 1000);
        assertThat(DynamicLight.target(DEEP, white)).isEqualTo((int) Math.round(1000 * Math.pow(0.35, 1.4)));
        assertThat(DynamicLight.target(DEEP, white)).isGreaterThan(DynamicLight.target(DEEP, scene(12)));
        assertThat(DynamicLight.target(BALANCED, new FrameStats(30, 160, 0, 9, new int[FrameStats.BINS], 1000))).isIn(com.google.common.collect.Range.closed(450, 560));
        for (DynamicLight.Preset p : DynamicLight.Tuning.DEFAULT.presets) {        // the lowest step of the projector's own dynamic black
            assertThat(DynamicLight.target(p, new FrameStats(5, 255, 0, 9, new int[FrameStats.BINS], 1000))).isAtLeast(50);
        }
    }

    // ------------------------------------------------------------------ one shot, one light
    @Test
    void aFlickerDoesNotPump() {
        DynamicLight r = rule(DEEP);
        r.frame(scene(40), 0);
        int lock = r.locked();
        for (int i = 1; i <= 20; i++) {
            r.frame(scene(40 + i % 2), 100L * i);
            assertThat(r.locked()).isEqualTo(lock);
        }
    }

    @Test
    void aCutIsTakenAtOnce() {
        DynamicLight r = rule(DEEP);
        for (int i = 0; i < 10; i++) r.frame(scene(40), 100L * i);
        r.frame(scene(5), 1_000);
        assertThat(r.locked()).isEqualTo(DynamicLight.target(DEEP, scene(5)));
        for (int i = 0; i < 10; i++) r.frame(scene(47), 1_100 + 100L * i);
        r.frame(scene(48), 2_100);                                                 // also to a shot that is nearly as bright
        assertThat(r.locked()).isEqualTo(DynamicLight.target(DEEP, scene(48)));
    }

    @Test
    void aDissolveIsFollowed() {
        DynamicLight r = rule(SUBTLE);
        for (int i = 0; i < 10; i++) r.frame(dissolve(300), 100L * i);
        int before = r.locked();
        for (int i = 1; i <= 3; i++) r.frame(dissolve(300 + 60 * i), 1_000 + 100L * i);
        assertThat(r.locked()).isEqualTo(before);                                  // three steps may be a movement in the picture
        r.frame(dissolve(540), 1_400);
        assertThat(r.locked()).isGreaterThan(before);
        DynamicLight f = rule(DEEP);
        f.frame(scene(60), 0);
        int start = f.locked();
        for (int i = 1; i <= 12; i++) f.frame(scene(60 - 4 * i), 100L * i);
        assertThat(f.locked()).isLessThan(start);
    }

    /** Scenes that look alike, with the light that a strength of one level gives them. */
    private static void levels(DynamicLight r, int... permille) {
        for (int level : permille) {
            r.preset(new DynamicLight.Preset("one", level, 450, 100, 0));
            r.frame(scene(0), 0);
        }
    }

    /** The light stays while a scene wants no more than 20 % more or less, and 10 is added to both, so that this holds in the dark too. */
    @Test
    void aSmallChangeInTheDarkIsNone() {
        DynamicLight r = rule(DEEP);
        levels(r, 0, 1, 1, 1, 1, 1);
        assertThat(r.locked()).isEqualTo(0);
        levels(r, 5, 5, 5, 5, 5);
        assertThat(r.locked()).isEqualTo(5);
        r = new DynamicLight(DynamicLight.Tuning.parse(List.of("lock_band 70"), null), DEEP);
        levels(r, 190, 204, 204, 204, 204, 204);                                   // 214 is 200 and 7 %: just within
        assertThat(r.locked()).isEqualTo(190);
        levels(r, 205, 205, 205, 205, 205);
        assertThat(r.locked()).isEqualTo(205);
    }

    /** The middle one of the last frames counts, whenever the odd one came. */
    @Test
    void oneOddFrameIsNotFollowed() {
        DynamicLight r = rule(DEEP);
        for (int level : new int[] {500, 100, 500, 500, 100, 500, 500}) {
            levels(r, level);
            assertThat(r.locked()).isEqualTo(500);
        }
    }

    /** So far apart as the file says is a cut already. */
    @Test
    void theDistanceOfACut() {
        for (int distance : new int[] {240, 239}) {
            DynamicLight r = new DynamicLight(DynamicLight.Tuning.parse(List.of("cut_delta 240"), null), DEEP);
            r.frame(dissolve(500), 0);
            int before = r.locked();
            r.frame(dissolve(500 - distance), 100);
            assertThat(r.locked()).isEqualTo(distance == 240 ? DynamicLight.target(DEEP, dissolve(260)) : before);
        }
    }

    // ------------------------------------------------------------------ the way there
    /** How much of the way, as the eye sees it, the light has gone 300 ms after the scene has changed. */
    private static double after300ms(int from, int to) {
        DynamicLight r = new DynamicLight(DynamicLight.Tuning.parse(List.of("cut_delta 1000", "lock_band 0", "median 1"), null), DEEP);
        long now = 0;
        for (int i = 0; i < 100; i++) r.frame(dissolve(from), now += 100);
        double start = Math.log(r.level() + 10);
        for (int i = 0; i < 3; i++) r.frame(dissolve(to), now += 100);
        return (Math.log(r.level() + 10) - start) / (Math.log(DynamicLight.target(DEEP, dissolve(to)) + 10) - start);
    }

    @Test
    void itRisesFasterThanItFalls() {
        assertThat(after300ms(100, 900)).isWithin(0.03).of(1 - Math.exp(-300.0 / 450));
        assertThat(after300ms(900, 100)).isWithin(0.03).of(1 - Math.exp(-300.0 / 850));
    }

    @Test
    void itBeginsAtTheUsersLightAndArrives() {
        DynamicLight r = rule(DEEP);
        assertThat(r.level()).isEqualTo(1000);
        assertThat(r.locked()).isEqualTo(-1);
        assertThat(r.frame(scene(5), 5_000)).isEqualTo(1000);                      // no jump with the first frame
        assertThat(r.frame(scene(5), 5_100)).isLessThan(1000);
        for (int i = 2; i < 100; i++) r.frame(scene(5), 5_000 + 100L * i);
        assertThat(r.level()).isWithin(2).of(DynamicLight.target(DEEP, scene(5)));
        int dark = r.level();
        assertThat(r.frame(scene(200), 15_000)).isGreaterThan(dark);
        int before = r.level();
        assertThat(r.frame(scene(200), 14_000)).isEqualTo(before);                 // a clock that goes back
        for (int i = 1; i < 100; i++) r.frame(scene(200), 14_000 + 100L * i);
        assertThat(r.level()).isEqualTo(1000);
    }

    /** At a cut the eye does not see the light move, so it may be quick: 150 ms, and with 0 at once. */
    @Test
    void aCutIsQuick() {
        for (int cut : new int[] {150, 0}) {
            DynamicLight r = new DynamicLight(DynamicLight.Tuning.parse(List.of("cut_ms " + cut), null), DEEP);
            for (int i = 0; i < 100; i++) r.frame(scene(200), 100L * i);
            r.frame(scene(5), 10_000);
            double from = Math.log(1010), to = Math.log(DynamicLight.target(DEEP, scene(5)) + 10);
            double share = cut == 0 ? 1 : 1 - Math.exp(-100.0 / cut);
            assertThat((double) r.level()).isWithin(1).of(Math.exp(from + (to - from) * share) - 10);
        }
        DynamicLight same = new DynamicLight(DynamicLight.Tuning.parse(List.of("cut_ms 0"), null), DEEP);
        same.frame(scene(200), 7);
        assertThat(same.frame(scene(60), 7)).isEqualTo(DynamicLight.target(DEEP, scene(60)));     // two frames in one millisecond
    }

    @Test
    void aNewSessionBeginsAsTheFirstOne() {
        DynamicLight used = rule(DEEP), fresh = rule(DEEP);
        for (int i = 0; i < 40; i++) used.frame(dissolve(10 * i), 100L * i);
        used.reset();
        assertThat(used.level()).isEqualTo(1000);
        assertThat(used.locked()).isEqualTo(-1);
        for (int i = 0; i < 40; i++) assertThat(used.frame(dissolve(400 - 10 * i), 9_000 + 100L * i)).isEqualTo(fresh.frame(dissolve(400 - 10 * i), 100L * i));
    }

    /** From where the light is, not from the start. */
    @Test
    void anotherStrengthCountsFromTheNextFrame() {
        DynamicLight r = rule(DEEP);
        for (int i = 0; i < 100; i++) r.frame(scene(5), 100L * i);
        int deep = r.level();
        r.preset(null);
        assertThat(r.preset()).isSameInstanceAs(DEEP);
        r.preset(SUBTLE);
        assertThat(r.level()).isEqualTo(deep);
        for (int i = 100; i < 200; i++) r.frame(scene(5), 100L * i);
        assertThat(r.level()).isWithin(2).of(DynamicLight.target(SUBTLE, scene(5)));
        assertThat(rule(null).preset()).isSameInstanceAs(SUBTLE);
    }

    // ------------------------------------------------------------------ the row in the menu
    @Test
    void theChoiceIsKept() {
        Kept kept = new Kept();
        DynamicLight.Option o = new DynamicLight.Option(kept);
        assertThat(o.get()).isEqualTo(0);
        assertThat(o.set(4)).isTrue();
        assertThat(new DynamicLight.Option(kept).get()).isEqualTo(4);
        assertThat(o.set(-1)).isFalse();
        assertThat(o.set(0)).isTrue();
        assertThat(o.get()).isEqualTo(0);
        kept.values.put(DynamicLight.OPTION, -3);
        assertThat(o.get()).isEqualTo(0);
        kept.refuses = true;
        assertThat(o.set(2)).isFalse();
        kept.refuses = false;
        kept.forgets = true;
        assertThat(o.set(2)).isFalse();
        kept.broken = true;
        assertThat(o.set(2)).isFalse();
        assertThat(o.get()).isEqualTo(0);
        assertThat(new DynamicLight.Option(null).get()).isEqualTo(0);
        assertThat(new DynamicLight.Option(null).set(1)).isFalse();
    }

    // ------------------------------------------------------------------ the file with its numbers
    private static List<String> presets(DynamicLight.Tuning t) {
        List<String> all = new ArrayList<>();
        for (DynamicLight.Preset p : t.presets) all.add(p.name + " " + p.floor + " " + p.knee + " " + p.gamma + " " + p.guard);
        return all;
    }

    @Test
    void theFileThatIsShippedIsRead() throws Exception {
        List<String> wrong = new ArrayList<>();
        DynamicLight.Tuning t = DynamicLight.Tuning.parse(Files.readAllLines(new File(System.getProperty("lumen.root"), "apps/core/lumen-light-rules/assets/lumen_aipq/dynamic_light.tsv").toPath()), wrong);
        assertThat(wrong).isEmpty();
        assertThat(t.values()).isEqualTo(DynamicLight.Tuning.DEFAULT.values());
        assertThat(t.values()).isEqualTo(new int[] {100, 450, 850, 150, 350, 60, 4, 5, 200, 4, 100, 1500, 5, 2000, 24, 120, 9, 320, 180, 0});
        assertThat(presets(t)).containsExactly("subtle 450 450 80 800", "balanced 200 450 100 600", "aggressive 80 400 120 450", "deep 0 350 140 350").inOrder();
        assertThat(presets(t)).isEqualTo(presets(DynamicLight.Tuning.DEFAULT));
        assertThat(t.preset(0)).isNull();
        assertThat(t.preset(1).name).isEqualTo("subtle");
        assertThat(t.preset(4).name).isEqualTo("deep");
        assertThat(t.preset(5)).isNull();
        assertThat(t.preset(-1)).isNull();
    }

    @Test
    void everyNumberCanBeAnotherOne() {
        List<String> wrong = new ArrayList<>(), rows = new ArrayList<>(List.of("# a comment", ""));
        int[] v = new int[DynamicLight.Tuning.KEYS.length];
        for (int i = 0; i < v.length; i++) rows.add(DynamicLight.Tuning.KEYS[i] + " " + (v[i] = DynamicLight.Tuning.RANGE[i][1]));
        rows.add("preset mine 0 50 20 1000");
        rows.add("preset other 1000 1000 400 0");
        rows.add("preset mine 1 51 21 999");
        DynamicLight.Tuning t = DynamicLight.Tuning.parse(rows, wrong);
        assertThat(wrong).isEmpty();
        assertThat(t.values()).isEqualTo(v);
        assertThat(presets(t)).containsExactly("other 1000 1000 400 0", "mine 1 51 21 999").inOrder();
        for (int i = 0; i < v.length; i++) rows.add(DynamicLight.Tuning.KEYS[i] + " " + (v[i] = DynamicLight.Tuning.RANGE[i][0]));
        assertThat(DynamicLight.Tuning.parse(rows, wrong).values()).isEqualTo(v);
        assertThat(wrong).isEmpty();
        assertThat(DynamicLight.Tuning.parse(List.of("cut_delta 100", "dissolve_delta 300"), wrong).dissolveDelta).isEqualTo(100);
    }

    @ParameterizedTest
    @ValueSource(strings = {"frame_ms 15", "frame_ms 1001", "nope 3", "median x", "median", "median 5 5", "preset ugly 0 300 120", "preset Ugly 0 300 120 0", "preset wide 1001 300 100 500",
        "preset wide -1 300 100 500", "preset wide 0 49 100 500", "preset wide 0 1001 100 500", "preset wide 0 300 19 500", "preset wide 0 300 401 500", "preset wide 0 300 100 -1",
        "preset wide 0 300 100 1001", "preset wide 0 300 100 x"})
    void aMistakeIsNamedAndChangesNothing(String row) {
        List<String> wrong = new ArrayList<>();
        DynamicLight.Tuning t = DynamicLight.Tuning.parse(List.of(row), wrong);
        assertThat(wrong).hasSize(1);
        assertThat(wrong.get(0)).startsWith("dynamic_light.tsv: ");
        assertThat(t.values()).isEqualTo(DynamicLight.Tuning.DEFAULT.values());
        assertThat(presets(t)).isEqualTo(presets(DynamicLight.Tuning.DEFAULT));
    }

    /** A module may build one from its own numbers. */
    @Test
    void aStrengthStaysWithinItsLimits() {
        assertThat(presets(new DynamicLight.Tuning(List.of(new DynamicLight.Preset("low", -5, 0, 0, -5), new DynamicLight.Preset("high", 2000, 2000, 2000, 2000)), DynamicLight.Tuning.DEFAULT.values())))
                .containsExactly("low 0 50 20 0", "high 1000 1000 400 1000").inOrder();
    }
}
