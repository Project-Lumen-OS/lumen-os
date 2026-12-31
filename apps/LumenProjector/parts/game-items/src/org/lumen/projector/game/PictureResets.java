// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * A reset of picture settings on every projector whose vendor has ResetPictureToDefault: the calls of the stock, then what the vendor
 * leaves wrong after them.
 * <ul>
 *   <li>It turns the dynamic black off and puts its level to low before it looks at what is to be reset (DispDispatchV4 calls
 *       resetDynamicBlackToDefault first). Unless the reset is of the
 *       settings that the dynamic black belongs to, it comes back as it was. If it is, nothing of it is owed to the user any more
 *       ({@link PictureValues#blackReset}).</li>
 *   <li>In a game it stores the defaults and keeps the picture: its loading of a picture mode refuses the game picture ("Independent Game mode
 *       should NOT use this API"). So the values go out once more over their own setters, which it takes in a game: those of the
 *       style where the style has some, the others as they read now.</li>
 *   <li>With HDR10 it leaves the picture without the screen that it is made for ("Cleared HDR panel nits for type 1"), though its
 *       getter goes on telling it: {@link PictureValues#screenAgain}.</li>
 * </ul>
 * On the HAL thread. Plain Java.
 */
public final class PictureResets {
    /** What the user resets. */
    public enum Part {
        /** The sliders, the colour temperature, the motion compensation. */
        BASIC,
        /** The professional settings: the pages of the colours, the contrasts, the dynamic black. */
        PROFESSIONAL,
        /** Both, of the picture mode on screen or of every one. */
        MODE, ALL,
        /** One page: the 2-point white balance, the 11-point one, the colour correction. */
        WHITE, POINTS, COLORS;

        private boolean whole() { return this == MODE || this == ALL; }

        private boolean sliders() { return this == BASIC || whole(); }

        private boolean professional() { return this == PROFESSIONAL || whole(); }

        private boolean page(Part p) { return this == p || professional(); }
    }

    /** The reset as the stock sends it; false: the vendor said no. */
    public interface Vendor {
        boolean reset() throws Exception;
    }

    private interface Job {
        void run() throws Exception;
    }

    private PictureResets() {}

    /** Resets {@code part} over {@code vendor}. False: the vendor said no, and nothing but the dynamic black was looked after. */
    public static boolean run(Part part, GameHal h, GameWrites writes, Vendor vendor) throws Exception {
        final PictureValues p = h.picture();
        final int[] black = part.professional() ? null : black(p);
        final boolean took;
        try {
            took = vendor.reset();
        } finally {
            if (black != null) attempt(writes, "the dynamic black after a reset", () -> p.setBlack(black));
        }
        if (!took) return false;
        if (part.professional()) attempt(writes, "the owed dynamic black after a reset", () -> p.blackReset(part == Part.ALL));
        int port = game(h);
        if (port > 0) inGame(part, h, p, port, writes);
        attempt(writes, "the HDR screen after a reset", p::screenAgain);
        return true;
    }

    /** Null: this projector has none, or it does not answer. */
    private static int[] black(PictureValues p) {
        try {
            return p.black();
        } catch (Exception e) {
            return null;
        }
    }

    /** The HDMI port on the window while the game mode runs there, else 0. */
    private static int game(GameHal h) {
        try {
            return GameState.running(h.gameProp()) ? h.currentInputSource() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static void inGame(Part part, GameHal h, PictureValues p, int port, GameWrites writes) {
        final int[] style = writes.styleValues(h, port);
        for (int i = 0; i < PictureValues.SINGLES; i++) {
            if (!(i < PictureValues.WHITE ? part.sliders() : part.page(Part.WHITE))) continue;
            final int item = i;
            attempt(writes, "value " + i + " after a reset", () -> {
                int v = style != null && PictureValues.valid(style[item]) ? style[item] : p.single(item);
                if (PictureValues.valid(v)) p.setSingle(item, v);
            });
        }
        if (part.page(Part.POINTS)) for (int level : p.levels()) attempt(writes, "grey level " + level + " after a reset", () -> {
            int[] rgb = p.point(level);
            if (PictureValues.valid(rgb)) p.setPoint(level, rgb[0], rgb[1], rgb[2]);
        });
        if (part.page(Part.COLORS)) for (int i = 0; i < PictureValues.KINDS; i++) {
            final int kind = i;
            attempt(writes, "colour correction " + i + " after a reset", () -> {
                int[] all = p.colors(kind);
                if (PictureValues.valid(all)) p.setColors(kind, all);
            });
        }
        if (!part.whole()) return;
        // nothing of the picture mode is the user's own any more: the style leads again, with what it has beside these values
        attempt(writes, "the style after a reset", () -> GamePicture.edited(port, h.hdrType(), true));
        writes.styleAgain(port, line -> writes.lane().log("HDMI " + port + " game picture style after a reset: " + line));
    }

    /** One thing that does not work keeps no other from being tried: the vendor has done the reset, and the rows read what it has. */
    private static void attempt(GameWrites writes, String what, Job job) {
        try {
            job.run();
        } catch (Exception e) {
            writes.lane().log(what + ": " + e);
        }
    }
}
