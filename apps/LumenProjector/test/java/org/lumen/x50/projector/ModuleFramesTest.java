// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.aipq.FrameStats;
import org.lumen.core.FrameFeed;
import org.lumen.projector.dble.DbleLease;
import org.lumen.projector.frames.FrameHub;

/** The frames of the picture for the Store modules of an MT9681 projector: one capture for all of them, each frame once for each, and nothing for nobody. */
public final class ModuleFramesTest {
    private static final int W = 320, H = 180, GREY = 128, WHITE = 255;
    private static final Map<String, Object> NOW = Map.of("wait_ms", 0), LIT = Map.of("black", 8, "noise_max", 32, "allowance", 100), DARKER = Map.of("black", 3, "noise_max", 3, "allowance", 0);

    private long time;
    private int takes, started;
    private boolean lost;
    private final List<String> captures = new ArrayList<>();
    private final List<Object> renewed = new ArrayList<>();
    private final ByteBuffer pixels = ByteBuffer.allocate(W * H * 4);

    /** A picture of one frame: grey, its upper left quarter white. */
    private final FrameHub hub = new FrameHub(new FrameHub.Capture() {
        @Override public boolean open() {
            captures.add("open");
            return true;
        }

        @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow) { return next(bar, sub, black, noise, allow, FrameHub.FEED_NONE); }

        @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow, int feed) {
            captures.add((bar >= 0 ? "stats " : "") + (black >= 0 ? "lit " + black + " " : "") + (feed == FrameHub.FEED_NONE ? "" : feed == FrameHub.FEED_PLANES ? "planes" : "feed"));
            time += takes;
            if (lost) return null;
            return new FrameHub.Shot(bar >= 0 ? FrameStats.flat(250, 10) : null, black >= 0 ? 7 : 0,
                    feed == FrameHub.FEED_NONE ? null : FrameFeed.reduce(0, pixels, W, H, W * 4, feed == FrameHub.FEED_PLANES));
        }

        @Override public String refused() { return lost ? "secure" : "no_video"; }

        @Override public int feedPoint() { return 8; }

        @Override public void close() { captures.add("close"); }

        @Override public int width() { return W; }

        @Override public int height() { return H; }
    }, () -> time, new FrameHub.Runner() {
        @Override public void start(Runnable loop) { started++; }

        @Override public void sleep(long ms) {}
    }, 0L);

    private final X50ModuleCaps caps = new X50ModuleCaps(hub, new DbleLease(new DbleLease.Dble() {
        @Override public void off() {}

        @Override public void back() {}
    }, Runnable::run, () -> time), () -> time, renewed::add, () -> false, () -> "high", () -> "pq");

    ModuleFramesTest() {
        for (int i = 0; i < W * H; i++) {
            byte v = (byte) (i % W < W / 2 && i / W < H / 2 ? WHITE : GREY);
            for (int c = 0; c < 3; c++) pixels.put(i * 4 + c, v);
        }
    }

    private Map<String, Object> ask(String verb, Map<String, Object> args, String module) {
        try {
            return caps.frames(verb, args, module);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private List<String> step() throws Exception {
        captures.clear();
        hub.step();
        return captures;
    }

    // ------------------------------------------------------------------ one capture
    @Test
    void aFrameIsAnsweredOnceToEachModule() throws Exception {
        assertThat(ask("level", null, "clipguard")).containsExactly("level", -1);
        assertThat(started).isEqualTo(1);
        assertThat(step()).containsExactly("open", "stats ").inOrder();
        assertThat(ask("level", null, "clipguard")).containsAtLeast("level", 250, "seq", 1L);
        assertThat(ask("level", null, "clipguard").get("level")).isEqualTo(-1);
        assertWithMessage("a module that lost count").that(ask("level", Map.of("after", 0L), "clipguard").get("seq")).isEqualTo(1L);
        assertThat(ask("level", Map.of("after", 1), "clipguard").get("level")).isEqualTo(-1);
        Map<String, Object> other = ask("stats", null, "laser");
        assertThat(other).containsAtLeast("seq", 1L, "peak", 250, "white", 1000, "area", 1000);
        assertThat(renewed).contains("laser");
        assertThat(started).isEqualTo(1);
    }

    @Test
    void whatTheModulesWantIsTakenInOnePass() throws Exception {
        ask("stats", null, "laser");
        ask("lit", LIT, "black frames");
        takes = 12;
        assertThat(step()).containsExactly("open", "stats lit 8 ").inOrder();
        Map<String, Object> lit = ask("lit", LIT, "black frames");
        assertThat(lit).containsAtLeast("lit", 7, "capture_ms", 12, "age_ms", 0, "user_off", false);
        assertWithMessage("counted at another black").that(ask("lit", DARKER, "black frames").get("lit")).isEqualTo(-1);
        assertThat(step()).containsExactly("stats lit 3 ");
        assertThat(ask("lit", DARKER, "black frames").get("lit")).isEqualTo(7);
        lost = true;
        step();
        assertWithMessage("a capture that failed is no frame").that(ask("lit", DARKER, "black frames").get("lit")).isEqualTo(-1);
    }

    @Test
    void theCaptureEndsWithTheLastModule() throws Exception {
        ask("stats", null, "laser");
        ask("lit", LIT, "black frames");
        hub.step();
        ask("close", null, "black frames");
        assertThat(step()).containsExactly("stats ");
        ask("close", null, "laser");
        assertThat(step()).containsExactly("close");
        assertThat(hub.capturing()).isFalse();
        ask("level", null, "clipguard");
        assertThat(started).isEqualTo(2);
        time += 5_000;
        caps.tick();
        assertWithMessage("a module that died says nothing any more").that(hub.clients()).isEqualTo(0);
        assertThat(hub.step()).isFalse();
    }

    @Test
    void whatTheModulesMayKnow() {
        assertThat(ask("info", null, "x")).containsExactly("width", W, "height", H, "pace_ms", (int) FrameHub.PACE_MS, "dble_level", "high");
        assertThat(ask("other", null, "x")).isNull();
        assertThat(X50ModuleCaps.frameVerbs()).asList().contains("feed");
        assertThat(caps.frameLimits()).containsAtLeast("raw", "never", "rate", "pace", "pace_ms", "40", "feed_ms", "250", "feed_w", "160", "feed_h", "90", "feed_point", "8");
    }

    // ------------------------------------------------------------------ the feed for a display
    @Test
    void aDisplayAloneGetsFourFramesInASecondWithTheirNumbers() throws Exception {
        assertThat(ask("feed", NOW, "hud")).containsExactly("seq", 0L, "refused", "no_video", "feed_ms", 250, "transfer", "pq", "point", 8, "osd", false);
        assertThat(hub.pace()).isEqualTo(FrameHub.FEED_MS);
        assertThat(step()).containsExactly("open", "feed").inOrder();
        Map<String, Object> f = ask("feed", NOW, "hud");
        assertThat(f).containsAtLeast("seq", 1L, "max", WHITE, "p995", WHITE, "peak", WHITE, "pixels", W * H, "apl", 626, "dble_level", "high");
        int[] hist = (int[]) f.get("hist");
        assertThat(hist[WHITE]).isEqualTo(W * H / 4);
        assertThat(hist[GREY]).isEqualTo(W * H * 3 / 4);
        assertThat(f).doesNotContainKey("luma");
        Map<String, Object> early = ask("feed", NOW, "hud");
        assertThat(early).doesNotContainKey("hist");
        assertWithMessage("the next one is only not due yet, which is no refusal").that(early).doesNotContainKey("refused");
        assertThat(early.get("seq")).isEqualTo(1L);
    }

    @Test
    void theSmallPicturesComeOnlyWhenAsked() throws Exception {
        Map<String, Object> both = Map.of("want", new String[] {"luma", "chroma"}, "wait_ms", 0);
        ask("feed", NOW, "hud");
        hub.step();
        time = 250;
        assertWithMessage("a frame without them is none for this one").that(ask("feed", both, "scope")).doesNotContainKey("hist");
        assertThat(step()).containsExactly("planes");
        Map<String, Object> f = ask("feed", both, "scope");
        byte[] luma = (byte[]) f.get("luma"), cb = (byte[]) f.get("cb"), cr = (byte[]) f.get("cr");
        assertThat(luma).hasLength(160 * 90);
        assertThat(luma[0] & 0xff).isEqualTo(WHITE);
        assertThat(luma[luma.length - 1] & 0xff).isEqualTo(GREY);
        assertThat(cb).hasLength(80 * 45);
        assertThat(cr[cr.length - 1] & 0xff).isEqualTo(GREY);
        assertThat(f).containsAtLeast("fw", 160, "fh", 90);
        assertWithMessage("the other display takes the same frame").that(ask("feed", NOW, "hud").get("seq")).isEqualTo(2L);
    }

    @Test
    void aProtectedVideoSaysWhyAndKeepsTheNumber() throws Exception {
        ask("feed", NOW, "hud");
        hub.step();
        ask("feed", NOW, "hud");
        lost = true;
        time = 300;
        hub.step();
        assertThat(ask("feed", NOW, "hud")).containsAtLeast("refused", "secure", "seq", 1L);
        lost = false;
        time = 600;
        hub.step();
        assertThat(ask("feed", NOW, "hud").get("seq")).isEqualTo(2L);
        ask("close", null, "hud");
        hub.step();
        assertWithMessage("whoever comes later does not get the picture of long ago").that(ask("feed", NOW, "new")).containsKey("refused");
    }

    /** One in six frames of a module that needs them all carries the feed. */
    @Test
    void besideAModuleOfTheLightTheFeedRidesOnItsFrames() throws Exception {
        ask("feed", NOW, "hud");
        ask("stats", null, "laser");
        assertThat(hub.pace()).isEqualTo(FrameHub.PACE_MS);
        assertThat(step()).containsExactly("open", "stats feed").inOrder();
        for (time = 40; time < 240; time += 40) assertThat(step()).containsExactly("stats ");
        time = 240;
        assertThat(step()).containsExactly("stats feed");
        assertThat(ask("stats", null, "hud")).containsKey("mean");
        assertThat(ask("feed", NOW, "hud")).containsKey("hist");
        ask("close", null, "laser");
        ask("close", null, "hud");
        ask("feed", NOW, "hud");
        assertThat(hub.pace()).isEqualTo(FrameHub.FEED_MS);
    }

    /** A user of the picture HUD: the average level showed for three seconds and went. Two clocks that meet only by chance, for two minutes. */
    @Test
    void whoeverLooksFourTimesInASecondNeverMissesTheFeedForOne() throws Exception {
        for (int capture : new int[] {8, 15, 38, 50}) {
            takes = capture;
            long end = time + 120_000, look = time, got = time, longest = 0;
            while (time < end) {
                long began = time;
                hub.stats("laser", X50ModuleCaps.LEVEL_BAR, X50ModuleCaps.LEVEL_SUBTITLE, -1);
                hub.step();
                long ends = Math.max(time, began + hub.pace());
                for (; look <= ends; look += 252) {                       // a timer of 250 ms and its own work
                    time = Math.max(time, look);
                    if (hub.feed("hud", false, -1, 0) == null) continue;
                    longest = Math.max(longest, look - got);
                    got = look;
                }
                time = ends;
            }
            assertWithMessage("a capture of " + capture + " ms").that(Math.max(longest, look - got)).isLessThan(1_000L);
            hub.close("laser");
            hub.close("hud");
            hub.step();
        }
    }
}
