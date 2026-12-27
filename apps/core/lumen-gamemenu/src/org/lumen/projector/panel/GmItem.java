// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.R;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The items of the game menu in the order of the dock, and all that is said of each: its group, its name, its icon, its values and the text
 * over them. A value is the place in the list. What an item does is that of the stock game menu (xhplayer, list Product_dapeng); the calls
 * are {@link GameMenu.Io}'s, what refuses what is {@link GmModel}'s.
 *
 * <p>A gated item is shown only after its getter answered a value inside the stock range on this unit ({@link GmModel.Caps}). The others
 * were proven in Lumen 1.0.4 or need no vendor call.
 */
enum GmItem implements GmSpot {
    /** Response speed: the speed bit of the option of IGmpf 647 / 648 (0, 1 standard; 3, 2 turbo). */
    LAT(Group.SPEED, false, R.string.lumen_gm_lat, R.drawable.lumen_gm_ic_zap, texts(R.string.lumen_gm_lat_0, R.string.lumen_gm_lat_1),
            R.string.lumen_gm_lat_d0, R.string.lumen_gm_lat_d1),
    /** IGmpf2 300 / 301 (state 0 / 1, source 1 / 2). */
    VRR(Group.SPEED, true, R.string.lumen_gm_vrr, R.drawable.lumen_gm_ic_vrr, texts(R.string.lumen_gm_off, R.string.lumen_gm_on),
            R.string.lumen_gm_vrr_d0, R.string.lumen_gm_vrr_d1),
    /** High frame rate: the other bit of 647 / 648 (1, 2 on). */
    HFR(Group.SPEED, false, R.string.lumen_gm_hfr, R.drawable.lumen_gm_ic_hfr, texts(R.string.lumen_gm_off, R.string.lumen_gm_auto),
            R.string.lumen_gm_hfr_d0, R.string.lumen_gm_hfr_d1),
    /** AMD FreeSync Premium (stock AMD_FREE_SYNC_PREMIUM, TV 172 / 173). */
    FS(Group.SPEED, true, R.string.lumen_gm_fs, R.drawable.lumen_gm_ic_vrr, texts(R.string.lumen_gm_off, R.string.lumen_gm_on)),
    /** Game picture: IGmpf2 298 / 299 (mode 0..4, source 1 / 2). */
    PIC(Group.PICTURE, true, R.string.lumen_gm_pic, R.drawable.lumen_gm_ic_pic,
            texts(R.string.lumen_gm_pic_0, R.string.lumen_gm_pic_1, R.string.lumen_gm_pic_2, R.string.lumen_gm_pic_3, R.string.lumen_gm_pic_4),
            R.string.lumen_gm_pic_d0, R.string.lumen_gm_pic_d1, R.string.lumen_gm_pic_d2, R.string.lumen_gm_pic_d3, R.string.lumen_gm_pic_d4),
    /** Colour space, in the order of GameProfile.COLOUR_SPACES; the Io has the wire values. */
    CS(Group.PICTURE, true, R.string.lumen_gm_cs, R.drawable.lumen_gm_ic_sliders,
            texts(R.string.lumen_gm_cs_0, R.string.lumen_gm_cs_1, R.string.lumen_gm_cs_2, R.string.lumen_gm_cs_3, R.string.lumen_gm_cs_4)),
    /** Dark scenes: IGmpf2 296 / 297 (on, picture mode 0..4, source 1 / 2). */
    DARK(Group.PICTURE, true, R.string.lumen_gm_dark, R.drawable.lumen_gm_ic_dark, texts(R.string.lumen_gm_off, R.string.lumen_gm_on),
            R.string.lumen_gm_dark_d0, R.string.lumen_gm_dark_d1),
    /** Super resolution: IGmpf2 321 / 322. */
    SR(Group.PICTURE, false, R.string.lumen_gm_sr, R.drawable.lumen_gm_ic_sr, texts(R.string.lumen_gm_off, R.string.lumen_gm_on),
            R.string.lumen_gm_sr_d0, R.string.lumen_gm_sr_d1),
    /**
     * Aspect ratio: IGmpf 664 / 665, Auto (wire 2) and 16:9 (wire 1); the wide two only where the profile names their wire values
     * (game_menu.ar_wide). A wide one only shows the stock tip (tips_aspect_ratio_adjustment_21_9: a source at 3840 x 2160).
     */
    AR(Group.PICTURE, false, R.string.lumen_gm_ar, R.drawable.lumen_gm_ic_ar,
            List.of(new Text(R.string.lumen_gm_auto, null), new Text(0, "16:9"), new Text(0, "21:9"), new Text(0, "32:9")),
            R.string.lumen_gm_ar_d0, R.string.lumen_gm_ar_d1, R.string.lumen_gm_rule_ar_4k),
    /**
     * Screen shift (stock SCREEN_OFFSET, ScreenOffsetDialog): a band over the 21:9 / 32:9 picture, UP / DOWN move it 3 UI lines, a long OK
     * restores the frame of the aspect ratio, BACK leaves it. Its tile says "Adjust", as the stock button; shown only where the aspect item is.
     */
    SO(Group.PICTURE, false, R.string.lumen_gm_so, R.drawable.lumen_gm_ic_move, texts(R.string.lumen_gm_so_value)),
    /** HDR: off, dynamic tone mapping, HGIG; the projector answers only while the content is HDR10. */
    HDR(Group.PICTURE, true, R.string.lumen_gm_hdr, R.drawable.lumen_gm_ic_sr, texts(R.string.lumen_gm_off, R.string.lumen_gm_hdr_1, R.string.lumen_gm_hdr_2)),
    /** Game sound: IGmpf2 1 / 2, 190 and on (0 reads as off); how many of them a model has says its profile (game_menu.sound). */
    SND(Group.SOUND, true, R.string.lumen_gm_snd, R.drawable.lumen_gm_ic_snd,
            texts(R.string.lumen_gm_off, R.string.lumen_gm_snd_1, R.string.lumen_gm_snd_2, R.string.lumen_gm_snd_3, R.string.lumen_gm_snd_4),
            R.string.lumen_gm_snd_d0, R.string.lumen_gm_snd_d1),
    /** Crosshair: a window of our own, and a popup of its own. */
    AIM(Group.OVERLAY, false, R.string.lumen_gm_aim, R.drawable.lumen_gm_ic_aim, texts(R.string.lumen_gm_off, R.string.lumen_gm_on), R.string.lumen_gm_aim_d),
    /** Frame counter: a window of our own at one of three places, the frame rate of 662. */
    FPS(Group.OVERLAY, false, R.string.lumen_gm_fps, R.drawable.lumen_gm_ic_fps,
            texts(R.string.lumen_gm_off, R.string.lumen_gm_fps_1, R.string.lumen_gm_fps_2, R.string.lumen_gm_fps_3), R.string.lumen_gm_fps_d),
    /**
     * Menu theme (stock MENU_THEME, the last row of every stock list), in the order of GmTheme.THEMES: which console picture the status card
     * shows. Auto picks it from the device behind the port; a pick is kept per HDMI port. The names of consoles are brands.
     */
    THEME(Group.MENU, false, R.string.lumen_theme, R.drawable.lumen_gm_ic_theme,
            List.of(new Text(R.string.lumen_gm_theme_default, null), new Text(0, "Switch"), new Text(0, "PlayStation"), new Text(0, "Xbox"),
                    new Text(R.string.lumen_gm_theme_mecha, null), new Text(R.string.lumen_gm_auto, null)));

    /** The groups of the dock. */
    enum Group {
        SPEED(R.string.lumen_gm_group_speed), PICTURE(R.string.lumen_gm_group_picture), SOUND(R.string.lumen_gm_group_sound),
        /** over the game */
        OVERLAY(R.string.lumen_gm_group_overlay), MENU(R.string.lumen_m_hdr_menu);

        final int title;

        Group(int title) { this.title = title; }
    }

    /** The name of a value: a text of the app, or the same word in every language ({@code res} 0). */
    record Text(int res, String word) {}

    /** The name in menu.json (game_menu.items) and for {@link GameMenu.Io}. */
    final String token = name().toLowerCase(Locale.ROOT);
    final Group group;
    final boolean gated;
    final int title;
    private final int icon;
    final List<Text> values;
    /** The text over the open item per value, the last one also for those after it; empty: the stock says nothing. */
    final int[] about;

    GmItem(Group group, boolean gated, int title, int icon, List<Text> values, int... about) {
        this.group = group;
        this.gated = gated;
        this.title = title;
        this.icon = icon;
        this.values = values;
        this.about = about;
    }

    private static List<Text> texts(int... res) { return java.util.Arrays.stream(res).mapToObj(r -> new Text(r, null)).toList(); }

    @Override public int icon() { return icon; }

    /** OK opens a list of the values; the crosshair has a popup of its own and the screen shift a band. */
    boolean hasList() { return this != AIM && this != SO; }

    /** Drawn in the yellow of performance (stock Boost look): turbo, VRR on, HFR on. */
    boolean fast(int value) { return value == 1 && (this == LAT || this == VRR || this == HFR); }

    /** The items of {@code tokens}, in the order of the dock. */
    static Set<GmItem> of(Collection<String> tokens) {
        Set<GmItem> out = EnumSet.noneOf(GmItem.class);
        for (GmItem i : values()) if (tokens.contains(i.token)) out.add(i);
        return out;
    }

    @Override public String toString() { return token; }
}
