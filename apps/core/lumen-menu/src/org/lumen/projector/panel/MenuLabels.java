// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.Section;
import org.lumen.projector.R;
import org.lumen.ui.ThemeMode;

/**
 * The words of the menu that belong to no single setting: the titles of the groups, the icons of the theme, Boost, the projection picture. A
 * setting has its own in {@link FeatureId}, its options in {@link org.lumen.menu.Choices}, a page in {@link org.lumen.menu.Section}. The texts are
 * in lumen_strings_*.xml, in every language; a device never brings menu texts of its own.
 */
final class MenuLabels {
    private MenuLabels() {}

    /** The name of an option of {@code f}, a string resource; 0: it has none. */
    static int option(FeatureId f, String token) { return f.choices.text(token); }

    /** The title of a group, 0 when it has none (a line has no text). */
    static int header(String id) {
        switch (id) {
            case "auto_correction": return R.string.lumen_qpd_autocorrect;
            case "size_position": return R.string.lumen_m_kst_size_position;
            case "smart": return R.string.lumen_m_kst_smart;
            case "more": return R.string.lumen_m_kst_more;
            case "projector_brightness": return R.string.lumen_m_hdr_projector_brightness;
            case "image": return R.string.lumen_m_hdr_image;
            case "basic": return R.string.lumen_m_hdr_basic;
            case "colour": return R.string.lumen_m_hdr_colour;
            case "contrast": return R.string.lumen_m_hdr_contrast;
            case "motion": return R.string.lumen_m_hdr_motion;
            case "clarity": return R.string.lumen_m_hdr_clarity;
            case "image_more": return R.string.lumen_m_hdr_image_more;
            case "screensaver": return R.string.lumen_m_hdr_screensaver;
            case "power": return R.string.lumen_m_hdr_power;
            case "language_time": return R.string.lumen_m_hdr_language_time;
            case "display_menu": return R.string.lumen_m_hdr_display_menu;
            case "remote_voice": return R.string.lumen_m_hdr_remote_voice;
            case "apps_devices": return R.string.lumen_m_hdr_apps_devices;
            case "storage_updates": return R.string.lumen_m_hdr_storage_updates;
            case "help": return R.string.lumen_m_hdr_help;
            case "system": return R.string.lumen_m_hdr_system;
            default: return 0;
        }
    }

    /** The name of a group in the list of the quick menu's editor. */
    static int group(String id) {
        Section s = Section.of(id);
        return s == null ? R.string.lumen_apps : s.category();
    }

    /** The icon of a setting or a section: its own, else that of the page it is a row of by its id; 0: none. */
    static int icon(String id) {
        String page = MenuRequest.after(id, MenuRequest.PAGE);
        for (String of = page == null ? id : page; ; of = of.substring(0, of.lastIndexOf('.'))) {
            FeatureId f = FeatureId.of(of);
            Section s = Section.of(of);
            if (f != null && f.icon != 0) return f.icon;
            if (s != null) return s.icon;
            if (of.lastIndexOf('.') <= 0) return 0;
        }
    }

    /** The icon of the theme's tile for a mode: sun, moon, half disc. */
    static int themeIcon(ThemeMode m) {
        switch (m) {
            case DARK: return R.drawable.lumen_qpd_ic_theme_dark;
            case AUTO: return R.drawable.lumen_qpd_ic_theme_auto;
            default: return R.drawable.lumen_qpd_ic_theme_light;
        }
    }

    /** The Boost hint of the profile's boost.summary token (what Boost means on that model's stock). */
    static int boostSummary(String token) {
        return "brighter".equals(token) ? R.string.lumen_m_boost_effect_brighter : R.string.lumen_m_boost_effect;
    }

    /** The line under the row of {@code f}, 0 for none: that of the row, unless the profile says something else of this model. */
    static int line(FeatureId f, MenuProfile profile) {
        return f == FeatureId.PICTURE_KEEP_CONTRAST && profile.dbleInEveryFormat() ? R.string.lumen_m_keep_contrast_note_dble : f.line;
    }

    /** The first sentence under the projection picture: how the projector is placed (projection.mode token). */
    static int tipMount(String mode) {
        switch (mode) {
            case "table": return R.string.lumen_qpd_tip_table;
            case "ceiling": return R.string.lumen_qpd_tip_ceiling;
            case "auto": return R.string.lumen_qpd_tip_auto;
            default: return 0;
        }
    }

    /** The second sentence under the projection picture: the viewer's side of the screen (ProjectionSetup.side). */
    static int tipSide(String side) {
        switch (side) {
            case "front": return R.string.lumen_qpd_tip_front;
            case "rear": return R.string.lumen_qpd_tip_rear;
            default: return 0;
        }
    }
}
