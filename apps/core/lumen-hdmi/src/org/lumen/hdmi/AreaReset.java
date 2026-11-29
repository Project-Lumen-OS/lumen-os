// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

/**
 * The display area check of the stock HDMI player's start (xhplayer InputActivity.onCreate -> checkAndResetDisplayArea;
 * in the X50 / TITAN 1.2.64 and 1.3.38, RS30 G0155 / G0170 and HB G0148 players, not in the Z9X player): read the
 * vendor's video area (GmTvManager getDisplayArea, panel pixels), scale it to the screen with the factors
 * screen / output timing (DisplayManager getOutputTimingInfo disp_width / disp_height) and, when it is narrower or lower
 * than the screen, send restoreWinByAspRatio(getAspectRatio()): a shifted picture (the game menu's screen shift) comes
 * back to the frame of its aspect ratio. Stock divides two ints for the factor, so a 4K output (disp_width 3840 on a
 * 1920 screen) scales by 0 and the reset runs at every start; an unread area counts as 0 x 0 (stock
 * GmDisplayManager.getDisplayArea gives DisplayArea(0, 0, 0, 0) when the call fails).
 *
 * <p>The other stock area call, InputActivity.setDisplayArea (signal in, picture mode event 5, aspect event 17,
 * configuration change; the 4:3 box when the ratio is 0), never reaches the vendor on any shipped firmware: its window
 * rect comes from ActivityManager.getBoundsByPackageName by reflection, a method no stock framework.jar has (Z9X
 * V6.15.62, HB G0130 / G0148, X50 1.2.64 / 1.3.38, MIRA 1.3.1, RS30 G0170, fw 1.1.66), so it returns null and nothing
 * is sent. Lumen sends nothing there either.
 *
 * <p>Plain Java (host-tested); the model's {@link Host} makes the HAL calls on its HAL thread.
 */
public final class AreaReset {
    /** What the model reads and writes. */
    public interface Host {
        /** getDisplayArea: {left, top, width, height} in panel pixels, null when the vendor answered false. */
        int[] area() throws Exception;
        /** getOutputTimingInfo: {disp_width, disp_height}. */
        int[] timing() throws Exception;
        /** The screen the player draws on (DisplayMetrics width, height of the default display). */
        int[] screen();
        /** getAspectRatio. */
        int aspect() throws Exception;
        /** restoreWinByAspRatio(ratio). */
        boolean restore(int ratio) throws Exception;
        void log(String line);
    }

    private AreaReset() {}

    /** Stock's test: the area in screen pixels (integer factor, as stock) is narrower or lower than the screen. */
    public static boolean needed(int[] area, int[] timing, int[] screen) {
        int[] a = area == null ? new int[4] : area;
        return (int) (a[2] * factor(screen[0], timing[0])) < screen[0]
                || (int) (a[3] * factor(screen[1], timing[1])) < screen[1];
    }

    /** Stock's factor: int / int, 1 without a timing. */
    private static float factor(int screen, int timing) {
        return timing > 0 ? screen / timing : 1.0f;
    }

    /** The player starts on an HDMI input (before its source switch). Any failure ends the check, as stock's catch. */
    public static void onPlayerStart(Host h) {
        try {
            int[] area = h.area();
            int[] timing = h.timing();
            int[] screen = h.screen();
            boolean reset = needed(area, timing, screen);
            String what = "area " + (area == null ? "unread" : area[2] + "x" + area[3]) + ", timing " + timing[0] + "x"
                    + timing[1] + ", screen " + screen[0] + "x" + screen[1];
            if (!reset) {
                h.log(what + ": full, nothing sent");
                return;
            }
            int ratio = h.aspect();
            h.log(what + ": not full, restoreWinByAspRatio(" + ratio + ") -> " + h.restore(ratio));
        } catch (Throwable t) {
            h.log("display area check: " + t);
        }
    }
}
