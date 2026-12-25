// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.game.GameItem;
import org.lumen.projector.game.GameLane;
import org.lumen.projector.game.GameSteps;
import org.lumen.projector.game.GameWrites;

/** The one {@link GameWrites} of an MT9681 projector's process, on the thread "lumen-hal" with the steps of its stock player. */
final class X50Game {
    private static final String TAG = "LumenGame";
    /** GmTvManager 122 getVideoInfo: its first field says that there is one, then width, height and 1/100 Hz. */
    private static final int HAS = 1, WIDTH_MAX = 7680, HEIGHT_MAX = 4320, RATE_MAX = 50_000;
    private static final int[] COLOR_SPACES = {PictureHal.GAMUT_NATIVE, PictureHal.GAMUT_BT2020, PictureHal.GAMUT_P3,
            PictureHal.GAMUT_BT709, PictureHal.GAMUT_ADOBE};
    private static GameWrites sWrites;

    private X50Game() {}

    static synchronized GameWrites writes() {
        if (sWrites == null) sWrites = new GameWrites(new Lane(), steps());
        return sWrites;
    }

    /**
     * The stock player of the X50, TITAN, RS30, MIRA and AURA (xhplayer GameModeApi, OtherViewModel, list getDianaConfigListV2). Its
     * styles have a dynamic contrast of their own (TITAN 1.3.38: setGamePictureMode calls setDlcLevel; RS30 v1.2.28: each start of
     * the game mode does too), and the vendor moves the AI contrast with the tone mapping, which the option Same contrast and DBLE
     * everywhere holds.
     */
    static GameSteps steps() {
        return new GameSteps(3).vrr().pictures().item(GameItem.DARK).item(GameItem.SUPER_RESOLUTION).sounds(194)
                .item(GameItem.HDR, new int[] {0, 1, 2}, new int[] {0, 1, 2}).item(GameItem.COLOR_SPACE, COLOR_SPACES, COLOR_SPACES)
                .item(GameItem.FREE_SYNC).item(GameItem.ASPECT, new int[] {0, 1, 2, 4, 5, 6}, new int[] {1, 2, 5, 6})
                .outputRate().shift().contrastAgain()
                .afterHdr(h -> PictureHolds.after(PictureHolds.aiIfOffered(h::hdrType, h::aiContrast, v -> h.aiContrastSet(v == 1))))
                .readsFirst().cornerFirst().resends();
    }

    /** {width, height, 1/100 Hz} of an answer of getVideoInfo, null without a real signal. */
    static int[] signal(int[] v) {
        if (v == null || v.length < 4 || v[0] != HAS || v[1] <= 0 || v[1] > WIDTH_MAX || v[2] <= 0 || v[2] > HEIGHT_MAX
                || v[3] <= 0 || v[3] > RATE_MAX) return null;
        return new int[] {v[1], v[2], v[3]};
    }

    private static final class Lane implements GameLane {
        @Override public void post(String what, long ms, Job job, Runnable lost) {
            HalThread.postDelayed(what, g -> {
                try {
                    job.run(g);
                } catch (Exception e) {
                    log(what + ": " + e);
                    lost.run();
                }
            }, ms);
        }

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void log(String line) { Log.i(TAG, line); }
    }
}
