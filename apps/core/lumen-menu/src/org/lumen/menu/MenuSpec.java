// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What the shared menu shows for one profile: the tiles of the quick menu, the rows of every
 * section page and popup, the All settings categories, the Boost step and the game menu items. The card and the
 * pages are FIXED for every projector; a section's row order and groups are this table's unless the profile gives
 * its model's stock order ({@code sections} in menu.json, the Keystone page of each stock tree). A feature the profile
 * lacks is simply left out, a header whose rows are all left out goes too, a section tile without popup rows goes
 * too, and an empty tile row goes. A section popup leaves out the rows that have a tile of their own on the card;
 * All settings keeps them. This class is the only place that decides presence; the views build exactly this list
 * ({@link #cardRows} adds the runtime part of the card).
 */
public final class MenuSpec {

    // ------------------------------------------------------------------ fixed layout (every device)

    /** Section ids. */
    public static final String KEYSTONE = "keystone", FOCUS = "focus", PICTURE = "picture", SOUND = "sound",
            GAME = "game", PROJECTION = "projection", EYE = "eye", GENERAL = "general", LAMP = "lamp",
            DEVELOPER = "developer";
    /**
     * The Network tile's popup: a section with the tile's own id, so the tile and its
     * round button open it like any popup. No section tile, no All settings category.
     */
    public static final String NETWORK = "network";
    /**
     * Stock Input source (root/signal of 1.3.38): the source list, the source at power-on, HDMI-CEC and the HDMI input
     * options. A page of All settings only (the Input tile opens the input picker at once).
     */
    public static final String SOURCE = "source";
    /**
     * Stock Bluetooth and accessories (root/bluetooth): the Bluetooth tile's popup and its All settings page, with the
     * tile's own id as Network: Add more devices, then the paired devices (BtPage).
     */
    public static final String BLUETOOTH = "bluetooth";
    /** The theme button of the top row: light, dark, auto. */
    public static final String THEME = "theme";

    /** Tile sizes of the card; a slider tile spans the card under the tile rows. */
    public static final String ROUND = "round", WIDE = "wide", SMALL = "small", SLIDER = "slider";
    /** The group header that is a thin line, no text (stock setting_common_line between two groups). */
    public static final String LINE = "line";
    /**
     * General's groups the code names. A model with more than the stock rows of the screensaver has all of them in a group of
     * their own behind Display and menu ({@link #ownScreensaver}); the others have the stock ones in Display and menu.
     */
    public static final String LANGUAGE_TIME = "language_time", DISPLAY_MENU = "display_menu", SCREENSAVER = "screensaver", HELP = "help";
    /** The header id of the picture page's first group (stock image_title_v4, "Picture"). */
    public static final String PICTURE_HEADER = "image";
    /**
     * Group headers a section or a profile page may have: the stock small titles of the Keystone page (size_position,
     * smart, more), its correction settings sub page shown in place (auto_correction), the stock small titles of the
     * image page (projector_brightness, image, image_more: its More is another stock text than the keystone one) and
     * of its picture settings page (basic, colour, contrast, motion, clarity, image_more), the Picture HDMI group, the line.
     */
    public static final Set<String> HEADERS = Set.of("auto_correction", "size_position", "smart", "more", "hdmi", "projector_brightness",
            PICTURE_HEADER, "basic", "colour", "contrast", "motion", "clarity", "image_more", LINE);

    /** A tile: {@code id} is a feature id or a section id (a section tile exists when its section has rows). */
    public static final class Tile {
        public final String size, id;
        /** The feature of a feature tile, null for a section tile. */
        public final FeatureId feature;
        /** The second candidate of the slot (zoom, else digital zoom), or null. */
        public final FeatureId orElse;
        /** True when the tile gives its place to a later tile of its row once the row has more tiles than places. */
        public final boolean yields;

        private Tile(String size, String id, FeatureId feature, FeatureId orElse, boolean yields) {
            this.size = size;
            this.id = id;
            this.feature = feature;
            this.orElse = orElse;
            this.yields = yields;
        }

        @Override public String toString() {
            return size + " " + id + (orElse == null ? "" : "|" + orElse) + (yields ? " (yields)" : "");
        }
    }

    /** A group of rows under an optional header (header null: no header). */
    public static final class Group {
        public final String header;
        public final List<FeatureId> rows;

        Group(String header, List<FeatureId> rows) {
            this.header = header;
            this.rows = List.copyOf(rows);
        }
    }

    private static Tile tile(String size, String section) { return new Tile(size, section, null, null, false); }

    private static Tile tile(String size, FeatureId f) { return tile(size, f, null); }

    private static Tile tile(String size, FeatureId f, FeatureId orElse) { return new Tile(size, f.id, f, orElse, false); }

    private static Group group(String header, FeatureId... rows) { return new Group(header, List.of(rows)); }

    private static Map.Entry<String, List<Group>> section(String id, Group... groups) { return Map.entry(id, List.of(groups)); }

    private static Map.Entry<FeatureId, List<Group>> page(FeatureId id, Group... groups) { return Map.entry(id, List.of(groups)); }

    @SafeVarargs private static <K> Map<K, List<Group>> table(Map.Entry<K, List<Group>>... pages) {
        Map<K, List<Group>> out = new LinkedHashMap<>();
        for (Map.Entry<K, List<Group>> e : pages) out.put(e.getKey(), e.getValue());
        return Collections.unmodifiableMap(out);
    }

    /**
     * The round buttons of the top row, left to right: network, the theme button (light, dark, auto), the gear (All settings). Network is
     * one only on a model whose 3D tile took its place on the card ({@link #onTop}). The signal panel is a
     * developer feature: no round button, one row of the For developers page of All settings.
     */
    private static final List<Tile> ROUND_TILES = List.of(tile(ROUND, FeatureId.NETWORK), tile(ROUND, THEME), tile(ROUND, GENERAL));
    /** Places of one card row: one wide tile and two small ones (stock structure). */
    public static final int ROW_PLACES = 3;
    /**
     * Rows of the card. Row 4: projection gives its place to screen
     * mirroring where both are there, so the row stays one wide and two small tiles. USB files
     * have no tile: they are in the Input popup and in Lumen Home.
     */
    private static final List<List<Tile>> TILE_ROWS = List.of(
            List.of(tile(WIDE, FeatureId.KEYSTONE_AK_NOW), tile(SMALL, KEYSTONE), tile(SMALL, FeatureId.ZOOM, FeatureId.ZOOM_DIGITAL)),
            List.of(tile(WIDE, PICTURE), tile(SMALL, SOUND), tile(SMALL, FOCUS)),
            List.of(tile(WIDE, FeatureId.INPUT), tile(SMALL, FeatureId.BLUETOOTH), tile(SMALL, FeatureId.PICTURE_3D, FeatureId.NETWORK)),
            List.of(tile(WIDE, GAME), new Tile(SMALL, PROJECTION, null, null, true), tile(SMALL, FeatureId.MIRRORING), tile(SMALL, FeatureId.EYE)));
    /**
     * The slider tiles under the tile rows, top to bottom, each where the profile has its feature: the light level
     * (brightness), then the lens iris right under it (the stock iris row of the
     * picture page, one step per stock option). A number slider spans the profile's range, a choice slider steps
     * through the profile's options in their stock order.
     */
    private static final List<FeatureId> SLIDER_TILES = List.of(FeatureId.LAMP, FeatureId.PICTURE_IRIS);

    /** True for a feature that can be a slider tile of the card. */
    public static boolean isSliderTile(String id) { return SLIDER_TILES.stream().anyMatch(f -> f.id.equals(id)); }

    /**
     * Section pages: the groups of each, a header or null and the rows, in order. A section's rows are the rows listed here (a
     * profile's stock order may only name these); the order and groups here count where the profile gives none.
     */
    private static final Map<String, List<Group>> SECTIONS = table(
            section(KEYSTONE,                   // each profile names its stock order (sections.keystone)
                    group(null, FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL,
                            FeatureId.FOCUS_SETTINGS, FeatureId.ZOOM,
                            FeatureId.ZOOM_DIGITAL, FeatureId.ZOOM_SHIFT, FeatureId.ZOOM_MOVE, FeatureId.KEYSTONE_ROTATION,
                            FeatureId.KEYSTONE_WALL_COLOR, FeatureId.KEYSTONE_COLOR_UNIFORMITY, FeatureId.ZOOM_MEMORY),
                    group("auto_correction", FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_ON_MOVE,
                            FeatureId.KEYSTONE_OBSTACLE, FeatureId.KEYSTONE_CURTAIN),
                    group("more", FeatureId.KEYSTONE_RESTORE, FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V)),
            section(FOCUS,
                    group(null, FeatureId.FOCUS_AF_NOW, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_ON_POWER,
                            FeatureId.FOCUS_ON_MOVE, FeatureId.FOCUS_SMART, FeatureId.FOCUS_GUIDE)),
            section(LAMP, group(null, FeatureId.LAMP, FeatureId.BOOST)),
            section(PICTURE,                    // stock image page: the iris under the light level, then the mode
                    group(null, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_IRIS_FORMAT, FeatureId.PICTURE_IRIS_LIGHT, FeatureId.PICTURE_MODE, FeatureId.PICTURE_DV_SCREEN,
                            FeatureId.PICTURE_CUSTOM_NEW,
                            FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_CUSTOM_BASE, FeatureId.PICTURE_AUTO_SWITCH, FeatureId.PICTURE_PQ, FeatureId.PICTURE_COLOR_TEMP,
                            FeatureId.PICTURE_MEMC, FeatureId.PICTURE_WB, FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_COLOR_OPT,
                            FeatureId.PICTURE_CC, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX, FeatureId.PICTURE_HDR,
                            FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_AI_CONTRAST,
                            FeatureId.PICTURE_DB_PAGE, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL,
                            FeatureId.PICTURE_BLACK_TUNING,
                            FeatureId.PICTURE_KEEP_CONTRAST,
                            FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES,
                            FeatureId.PICTURE_NATIVE_FPS, FeatureId.PICTURE_HDR_AUTO, FeatureId.PICTURE_STYLE,
                            FeatureId.PICTURE_LIGHT_RED, FeatureId.PICTURE_LIGHT_GREEN, FeatureId.PICTURE_LIGHT_BLUE,
                            FeatureId.PICTURE_LIGHT_RESET,
                            FeatureId.PICTURE_ULTRA120, FeatureId.PICTURE_PRO, FeatureId.PICTURE_PRO_RESET,
                            FeatureId.PICTURE_RESET, FeatureId.PICTURE_INPUTS,
                            FeatureId.PICTURE_CUSTOM_DELETE,
                            FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_STYLE_FILTER,
                            FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ANTI_RBE_MODE, FeatureId.PICTURE_3D,
                            FeatureId.PICTURE_DBLE_OFF_3D, FeatureId.PICTURE_NATIVE_FPS_OFF_3D,
                            FeatureId.PICTURE_ANTI_RBE_OFF_3D),
                    group("hdmi", FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT)),
            section(SOUND,
                    group(null, FeatureId.SOUND_ENHANCEMENT, FeatureId.SOUND_MODE, FeatureId.SOUND_EQ, FeatureId.SOUND_LEVELING,
                            FeatureId.SOUND_EARC, FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT,
                            FeatureId.SOUND_KEY_TONE)),
            section(PROJECTION, group(null, FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR)),
            section(GAME, group(null, FeatureId.GAME_MODE, FeatureId.GAME_SPEED, FeatureId.GAME_ALLM,
                    FeatureId.GAME_NATIVE_FPS, FeatureId.GAME_AUTO_CONSOLE, FeatureId.GAME_HFR_CONSOLES,
                    FeatureId.GAME_INPUT_CONSOLE)),
            section(EYE, group(null, FeatureId.EYE)),
            section(NETWORK,                    // stock Settings > Network: Wi-Fi, a line, the hotspot rows
                    group(null, FeatureId.NETWORK_WIFI),
                    group(LINE, FeatureId.NETWORK_HOTSPOT, FeatureId.NETWORK_HOTSPOT_NAME, FeatureId.NETWORK_HOTSPOT_PASSWORD,
                            FeatureId.NETWORK_HOTSPOT_RESET)),
            section(SOURCE,                     // stock root/signal: the list, then its global settings
                    group(null, FeatureId.SOURCE_LIST, FeatureId.SETTINGS_CEC, FeatureId.SETTINGS_HDMI)),
            section(BLUETOOTH, group(null, FeatureId.BLUETOOTH_ADD,     // stock root/bluetooth (BtPage adds the devices)
                    FeatureId.BLUETOOTH_ABS_VOLUME)),                  // and its other group: absolute volume
            // General grouped under headers, Send a problem report at its bottom under Help
            // (user reports are the main bug source), picture off only in the power menu and the quick menu
            section(GENERAL,
                    group(LANGUAGE_TIME, FeatureId.SETTINGS_LANGUAGE, FeatureId.SETTINGS_DATE_TIME, FeatureId.VOICE_LANGUAGE),
                    group("power", FeatureId.SETTINGS_POWER_KEY, FeatureId.SETTINGS_SLEEP_TIMER, FeatureId.LAMP_ECO),
                    group(DISPLAY_MENU, FeatureId.EYE, FeatureId.SETTINGS_SCREENSAVER_NOW, FeatureId.SETTINGS_SCREENSAVER_DELAY,
                            FeatureId.SETTINGS_SCREENSAVER_SHOW, FeatureId.EYE_ELDER_COLOR, FeatureId.SETTINGS_COLOUR_VISION,
                            FeatureId.SETTINGS_MENU_SIDE, FeatureId.SETTINGS_MENU_DENSITY, FeatureId.SETTINGS_MENU_ARROWS, FeatureId.SETTINGS_ANIM_SPEED),
                    group(SCREENSAVER, FeatureId.SETTINGS_SCREENSAVER, FeatureId.SETTINGS_SCREENSAVER_DELAY,
                            FeatureId.SETTINGS_SCREENSAVER_LIGHT, FeatureId.SETTINGS_SCREENSAVER_STANDBY,
                            FeatureId.SETTINGS_SCREENSAVER_SHOW, FeatureId.SETTINGS_SCREENSAVER_PHOTOS,
                            FeatureId.SETTINGS_SCREENSAVER_NOW),
                    group("remote_voice", FeatureId.SETTINGS_REMOTE, FeatureId.SETTINGS_REMOTE_KEYS,
                            FeatureId.SETTINGS_REMOTE_REMINDER, FeatureId.SETTINGS_GEAR_KEY, FeatureId.VOICE_SPEAK,
                            FeatureId.VOICE_KEY),
                    group("apps_devices", FeatureId.SETTINGS_LAUNCHER, FeatureId.SETTINGS_RECENTS, FeatureId.SETTINGS_CASTING,
                            FeatureId.SETTINGS_AMBIENT_SPEAKER, FeatureId.SETTINGS_PARENTAL, FeatureId.SETTINGS_SERIAL),
                    // stock small_title_more: Advanced settings (more_setting), its power on and off page behind it
                    group("more", FeatureId.SETTINGS_ADVANCED),
                    group("storage_updates", FeatureId.SETTINGS_STORAGE, FeatureId.SETTINGS_UPDATE, FeatureId.SETTINGS_ABOUT),
                    group(HELP, FeatureId.SETTINGS_REPORT, FeatureId.SETTINGS_STATS, FeatureId.SETTINGS_NO_CONTACT,
                            FeatureId.SETTINGS_LICENCES, FeatureId.SETTINGS_SYSTEM)),
            // the developer tools are one page of their own, the last of All settings (as on Android),
            // never rows of General, a section tile or a round button; the Android developer
            // screens are its System group
            // the temperature is a readout (the Sensors card shows the same value)
            section(DEVELOPER, group(null, FeatureId.SIGNAL_PANEL, FeatureId.SENSORS_PANEL, FeatureId.SIGNAL_PIN,
                    FeatureId.SIGNAL_REFRESH, FeatureId.SETTINGS_TEMPERATURE, FeatureId.SETTINGS_DIAGNOSTICS,
                    FeatureId.MIRROR_DIAG),
                    group("system", FeatureId.DEV_NETWORK_ADB, FeatureId.DEV_ANDROID)));
    /**
     * Rows of another section or of a page that a profile's stock order may also show on this section's page. The
     * stock image page starts with the light level (brightness_adjustment), while the card keeps its brightness slider; the
     * HDR tone mapping is a row of the professional settings where the stock has no HDR enhancement page.
     */
    private static final Map<String, Set<FeatureId>> ALSO_IN = Map.of(
            PICTURE, EnumSet.of(FeatureId.LAMP, FeatureId.PICTURE_HDR_MAPPING),
            KEYSTONE, EnumSet.of(FeatureId.FOCUS_AF_NOW, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_ON_POWER,
                    FeatureId.FOCUS_ON_MOVE, FeatureId.FOCUS_SMART, FeatureId.FOCUS_GUIDE,
                    FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR));
    /**
     * Sections whose rows a profile may move onto another section's page (auto and manual
     * focus on the Image correction page with a smart focus sub page, as the keystone rows). The section keeps its card
     * tile and popup, the other popup leaves the moved rows out (the card reaches each row once), and All settings
     * drops the section's own category once every row of it stands on the other page.
     */
    private static final List<String> MOVABLE = Arrays.asList(FOCUS, PROJECTION, EYE);

    /** True when a profile's stock order of {@code section} may also show {@code f}, a row of another section. */
    public static boolean alsoIn(String section, FeatureId f) { return ALSO_IN.getOrDefault(section, Set.of()).contains(f); }

    /** The Network popup's rows: a profile names all of them or none (MenuProfile), with the Network tile. */
    public static final Set<FeatureId> HOTSPOT_ROWS = Collections.unmodifiableSet(EnumSet.copyOf(flat(SECTIONS.get(NETWORK))));

    /**
     * All settings, the category rail in this order: General first, then the stock 1.3.38
     * rail: Picture correction (Keystone with focus and the projection rows where the
     * profile's stock order has them), Brightness and display (Picture), Network, Input source, Bluetooth and
     * accessories, Sound, then For developers last. A {@link #MOVABLE} section whose rows all stand on another page has
     * no category of its own.
     */
    private static final List<String> ALL_SETTINGS = List.of(GENERAL, KEYSTONE, FOCUS, PICTURE, PROJECTION, NETWORK, SOURCE, BLUETOOTH,
            SOUND, EYE, DEVELOPER);

    /** True for a section that is only a page of All settings (General, Input source, For developers): no popup. */
    public static boolean allSettingsOnly(String section) {
        return GENERAL.equals(section) || DEVELOPER.equals(section) || SOURCE.equals(section);
    }

    /**
     * Pages of the menu's own rows ({@link FeatureKind#PAGE}) and their groups, in the stock
     * order of each page (newsettings image_mode_setting). A page is there when the profile names it and at least
     * one of its rows (a page row counts when its own page is there); a row of a page needs that page in the profile
     * (MenuProfile). A page that holds pages is listed after them. The white balance of a model without the 11 points
     * shows the rows of the 2 points itself.
     */
    private static final Map<FeatureId, List<Group>> PAGES = table(
            page(FeatureId.SETTINGS_SERIAL, group(null, FeatureId.SERIAL_SWITCH, FeatureId.SERIAL_ID_GROUP,
                    FeatureId.SERIAL_ID_NUMBER, FeatureId.SERIAL_ACK_GROUP, FeatureId.SERIAL_ACK_ALL, FeatureId.SERIAL_MASTER)),
            page(FeatureId.PICTURE_WB2, group(null, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
                    FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET,
                    FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_WB2_RESET)),
            page(FeatureId.PICTURE_WB11, group(null, FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_WB11_RED,
                    FeatureId.PICTURE_WB11_GREEN, FeatureId.PICTURE_WB11_BLUE, FeatureId.PICTURE_WB11_RESET)),
            page(FeatureId.PICTURE_WB, group(null, FeatureId.PICTURE_WB2, FeatureId.PICTURE_WB11)),
            page(FeatureId.PICTURE_CC, group(null, FeatureId.PICTURE_CC_COLOR, FeatureId.PICTURE_CC_HUE,
                    FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS, FeatureId.PICTURE_CC_RESET)),
            page(FeatureId.PICTURE_HDR, group(null, FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_HDR_SCREEN_SIZE,
                    FeatureId.PICTURE_HDR_SCREEN_GAIN)),
            page(FeatureId.PICTURE_DV_SCREEN, group(null, FeatureId.PICTURE_DV_SCREEN_SIZE,
                    FeatureId.PICTURE_DV_SCREEN_GAIN)),
            page(FeatureId.PICTURE_DB_PAGE, group(null, FeatureId.PICTURE_DB_SWITCH, FeatureId.PICTURE_DB_LEVEL,
                    FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, FeatureId.PICTURE_DB_RESET)),
            // the picture values of every input (InputCopy, an option, off = stock): the switch, the copy, its undo, the
            // copy into the game picture
            page(FeatureId.PICTURE_INPUTS, group(null, FeatureId.PICTURE_INPUTS_SAME, FeatureId.PICTURE_INPUTS_COPY,
                    FeatureId.PICTURE_INPUTS_UNDO, FeatureId.PICTURE_INPUTS_GAME)),
            // stock General > Advanced settings (more_setting) > Power on and off (boot_and_power_off_settings), in the
            // stock power controls; the source at power-on is on the shared HDMI page
            page(FeatureId.SETTINGS_POWER_ON_OFF, group(null, FeatureId.POWER_ON_MUSIC,
                    FeatureId.POWER_ON_AC)),
            page(FeatureId.SETTINGS_ADVANCED, group(null, FeatureId.SETTINGS_POWER_ON_OFF,
                    FeatureId.SETTINGS_HIGH_ALTITUDE, FeatureId.SETTINGS_QUIET)));

    /** The page and the section that list a row, the first one where two do. */
    private static final Map<FeatureId, FeatureId> PAGE_OF = byRow(PAGES);
    private static final Map<FeatureId, String> SECTION_OF = byRow(SECTIONS);

    private static <K> Map<FeatureId, K> byRow(Map<K, List<Group>> table) {
        Map<FeatureId, K> out = new EnumMap<>(FeatureId.class);
        table.forEach((page, groups) -> flat(groups).forEach(f -> out.putIfAbsent(f, page)));
        return out;
    }

    /** True when {@code f} is one of the fixed pages of {@link #PAGES} (not a page a profile gives itself). */
    public static boolean isTablePage(FeatureId f) { return PAGES.containsKey(f); }

    /** The page whose rows list {@code f}, or null for a row of a section. */
    public static FeatureId pageOf(FeatureId f) { return PAGE_OF.get(f); }

    /** The section whose rows list {@code f}, or null for a feature that is no section row (a tile, a page row). */
    public static String sectionOf(FeatureId f) { return SECTION_OF.get(f); }

    /** True when {@code id} is a section of the section table. */
    public static boolean isSection(String id) { return SECTIONS.containsKey(id); }

    // ------------------------------------------------------------------ result for one profile

    public final MenuProfile profile;
    public final List<Tile> round;
    public final List<List<Tile>> rows;
    /** The slider tiles of the card, top to bottom ({@link #SLIDER_TILES} the profile has). */
    public final List<Tile> sliders;
    /** Section pages in full: All settings shows these. */
    public final Map<String, List<Group>> sections;
    /**
     * The popup of a section tile: the section without the rows that are tiles of their own on the card (keystone
     * without Auto keystone now and zoom), so the card reaches every row once.
     */
    public final Map<String, List<Group>> popups;
    public final List<String> allSettings;
    /** The pages of the menu's own rows the profile has ({@link FeatureKind#PAGE} rows), in table order. */
    public final Map<FeatureId, List<Group>> pages;
    /**
     * Rows a profile shows on another section's page ({@link #MOVABLE}: the focus rows on the Image correction page),
     * each with its own section: only that section's popup has it, the other page's popup leaves it out.
     */
    public final Map<FeatureId, String> moved;

    private MenuSpec(MenuProfile p) {
        profile = p;
        pages = pages(p);
        sections = sections(p, section -> Set.of(), pages);
        moved = Collections.unmodifiableMap(moved(p));
        popups = sections(p, this::notInPopup, pages);
        round = ROUND_TILES.stream().filter(t -> t.feature == null || onTop(t, id -> p.has(FeatureId.of(id)))).toList();
        rows = TILE_ROWS.stream().map(row -> row.stream().map(this::ofModel).filter(Objects::nonNull).toList()).filter(row -> !row.isEmpty()).toList();
        sliders = SLIDER_TILES.stream().filter(f -> p.has(f) && sliderRange(f) != null).map(f -> tile(SLIDER, f)).toList();
        allSettings = ALL_SETTINGS.stream().filter(s -> (sections.containsKey(s) || GENERAL.equals(s)) && !allMoved(s, sections, pages)).toList();
    }

    /** The rows that the popup of {@code section} leaves out: those with a tile on the card, and a moved row, which stays only in its own section's popup. */
    private Set<FeatureId> notInPopup(String section) {
        Set<FeatureId> out = EnumSet.noneOf(FeatureId.class);
        for (List<Tile> row : TILE_ROWS) {
            for (Tile t : row) {                                // of a place the one that the profile has first
                if (t.feature != null && profile.has(t.feature)) out.add(t.feature);
                else if (t.orElse != null && profile.has(t.orElse)) out.add(t.orElse);
            }
        }
        moved.forEach((f, home) -> { if (!home.equals(section)) out.add(f); });
        return out;
    }

    /** The place of the card as this model has it, null when it has nothing for it: a feature tile needs its feature, a section tile a popup with rows. */
    private Tile ofModel(Tile t) {
        boolean first = t.feature != null ? profile.has(t.feature) : popups.containsKey(t.id), second = t.orElse != null && profile.has(t.orElse);
        if (first) return t.orElse == null || second ? t : tile(t.size, t.feature);
        return second ? tile(t.size, t.orElse) : null;
    }

    /** A round button is there; network only while the 3D tile has its place on the card (3D for every film without the settings). */
    private static boolean onTop(Tile t, Predicate<String> there) {
        return there.test(t.id) && (t.feature != FeatureId.NETWORK || there.test(FeatureId.PICTURE_3D.id));
    }

    /** The groups of a section: in the profile's stock order, else the shared table's. */
    private static List<Group> order(MenuProfile p, String section) {
        List<Group> own = p.order(section);
        return own != null ? own : SECTIONS.get(section);
    }

    /**
     * The rows of a {@link #MOVABLE} section the profile shows on another section's page, and a page of the profile
     * whose rows all moved (focus.settings), each with the section it came from: only that section's popup keeps it.
     */
    private static Map<FeatureId, String> moved(MenuProfile p) {
        Map<FeatureId, String> out = new EnumMap<>(FeatureId.class);
        for (String section : SECTIONS.keySet()) {
            for (FeatureId f : flat(order(p, section))) {
                String home = sectionOf(f);
                if (MOVABLE.contains(home) && !home.equals(section)) out.put(f, home);
            }
        }
        p.pageOrders().forEach((page, groups) -> {
            List<FeatureId> rows = flat(groups);
            String home = rows.isEmpty() ? null : sectionOf(rows.get(0));
            if (!MOVABLE.contains(home) || !rows.stream().allMatch(f -> home.equals(sectionOf(f)))) return;
            for (FeatureId f : rows) out.put(f, home);
            out.put(page, home);
        });
        return out;
    }

    /** True when every row of {@link #MOVABLE} section {@code c} stands on another section's page (no own category). */
    private static boolean allMoved(String c, Map<String, List<Group>> sections, Map<FeatureId, List<Group>> pages) {
        if (!MOVABLE.contains(c) || !sections.containsKey(c)) return false;
        Set<FeatureId> elsewhere = EnumSet.noneOf(FeatureId.class);
        sections.forEach((section, groups) -> {
            if (section.equals(c)) return;
            for (FeatureId f : flat(groups)) {
                elsewhere.add(f);
                elsewhere.addAll(flat(pages.get(f)));
            }
        });
        return elsewhere.containsAll(flat(sections.get(c)));
    }

    /**
     * The section groups with the rows the profile has, minus {@code leaveOut}, in the profile's stock order where it
     * gives one; empty groups and sections go.
     */
    private static Map<String, List<Group>> sections(MenuProfile p, Function<String, Set<FeatureId>> leaveOut, Map<FeatureId, List<Group>> pages) {
        Map<String, List<Group>> out = new LinkedHashMap<>();
        for (String section : SECTIONS.keySet()) {
            List<Group> groups = groups(order(p, section), p, leaveOut.apply(section), pages);
            if (!groups.isEmpty()) out.put(section, groups);
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * The pages that the profile names, with at least one row in it (pages holding pages come after them in PAGES), then its own pages
     * (picture.settings), which hold some of them.
     */
    private static Map<FeatureId, List<Group>> pages(MenuProfile p) {
        Map<FeatureId, List<Group>> out = new LinkedHashMap<>();
        PAGES.forEach((page, table) -> {
            List<Group> groups = groups(table, p, Set.of(), out);
            if (!p.has(page) || groups.isEmpty()) return;
            boolean twoPoints = page == FeatureId.PICTURE_WB && flat(groups).equals(List.of(FeatureId.PICTURE_WB2));
            out.put(page, twoPoints ? out.get(FeatureId.PICTURE_WB2) : groups);
        });
        p.pageOrders().forEach((page, table) -> {
            List<Group> groups = groups(table, p, Set.of(), out);
            if (!groups.isEmpty()) out.put(page, groups);
        });
        return Collections.unmodifiableMap(out);
    }

    /**
     * Groups with the rows the profile has (a page row only with its page), minus {@code leaveOut}; empty ones go, and
     * a line that would open the page is no line (a line only stands between two groups). A row stands once: in the group of
     * the screensaver where the model has that group, else where the table has it first.
     */
    private static List<Group> groups(List<Group> table, MenuProfile p, Set<FeatureId> leaveOut, Map<FeatureId, List<Group>> pages) {
        List<Group> out = new ArrayList<>();
        boolean saver = ownScreensaver(p);
        for (Group g : table) {
            boolean its = SCREENSAVER.equals(g.header);
            if (its && !saver) continue;
            List<FeatureId> rows = new ArrayList<>();
            for (FeatureId f : g.rows) {
                boolean elsewhere = saver && !its && f.id.startsWith(FeatureId.SETTINGS_SCREENSAVER.id);
                boolean there = p.has(f) && (f.kind != FeatureKind.PAGE || pages.containsKey(f));
                if (there && !elsewhere && !leaveOut.contains(f)) rows.add(f);
            }
            if (!rows.isEmpty()) out.add(new Group(out.isEmpty() && LINE.equals(g.header) ? null : g.header, rows));
        }
        return Collections.unmodifiableList(out);
    }

    /** The model has rows of the screensaver that only a module of its app gives. */
    public static boolean ownScreensaver(MenuProfile p) {
        return p.has(FeatureId.SETTINGS_SCREENSAVER) || p.has(FeatureId.SETTINGS_SCREENSAVER_LIGHT)
                || p.has(FeatureId.SETTINGS_SCREENSAVER_STANDBY) || p.has(FeatureId.SETTINGS_SCREENSAVER_PHOTOS);
    }

    /** The menu of a profile; an invalid profile gives an empty menu (only the gear, nothing to set). */
    public static MenuSpec of(MenuProfile p) { return new MenuSpec(p); }

    /** The round buttons shown now, those of {@link #round} that {@code usable} accepts. */
    public List<Tile> roundRow(Predicate<String> usable) { return round.stream().filter(t -> onTop(t, usable)).toList(); }

    /**
     * The card rows shown now: of each slot the first candidate {@code usable} accepts (the runtime part: the
     * receiver app, a usable feature), a row with more tiles than {@link #ROW_PLACES} drops its yielding tile,
     * an empty row goes.
     */
    public List<List<Tile>> cardRows(Predicate<String> usable) {
        List<List<Tile>> out = new ArrayList<>();
        for (List<Tile> row : rows) {
            List<Tile> now = new ArrayList<>();
            for (Tile t : row) {
                if (usable.test(t.id)) now.add(t.orElse == null ? t : tile(t.size, t.feature));
                else if (t.orElse != null && usable.test(t.orElse.id)) now.add(tile(t.size, t.orElse));
            }
            if (now.size() > ROW_PLACES) now.removeIf(t -> t.yields);
            if (!now.isEmpty()) out.add(Collections.unmodifiableList(now));
        }
        return Collections.unmodifiableList(out);
    }

    /** True when the section has at least one row (its tile, popup and All settings category exist). */
    public boolean hasSection(String section) { return sections.containsKey(section); }

    /** Rows of a section in order (headers left out), empty when absent. */
    public List<FeatureId> rowsOf(String section) { return flat(sections.get(section)); }

    /** Rows of a section's popup in order (headers left out), empty when absent. */
    public List<FeatureId> popupRowsOf(String section) { return flat(popups.get(section)); }

    /** Rows of a page in order (headers left out), empty when the profile has no such page. */
    public List<FeatureId> pageRowsOf(FeatureId page) { return flat(pages.get(page)); }

    private static List<FeatureId> flat(List<Group> gs) {
        List<FeatureId> out = new ArrayList<>();
        if (gs != null) for (Group g : gs) out.addAll(g.rows);
        return out;
    }

    /** A header is on screen only while one of its rows is: never a header without rows. */
    public boolean headerShown(List<FeatureId> rows, MenuState st) {
        for (FeatureId f : rows) if (rowShown(f, st)) return true;
        return false;
    }

    /** A line ({@link #LINE}) is on screen only with a shown row above it and one below: never at the top of a page. */
    public boolean lineShown(List<FeatureId> above, List<FeatureId> rows, MenuState st) {
        return headerShown(above, st) && headerShown(rows, st);
    }

    /** The row of {@code f} is on screen in {@code st}; the picture sliders count while one of them is. */
    public boolean rowShown(FeatureId f, MenuState st) {
        if (st == null) return true;
        if (st.hidden(f)) return false;
        if (FeatureId.PICTURE_PQ != f) return true;
        for (String item : profile.items(f)) if (!st.hidden(FeatureId.pq(item))) return true;
        return false;
    }

    /** The Boost step of the light slider, or -1 when the model has no Boost. */
    public int boostLevel() { return profile.has(FeatureId.BOOST) ? profile.number(FeatureId.BOOST, "level", -1) : -1; }

    /** True when the tile with this id (feature or section) is on the card. */
    public boolean hasTile(String id) {
        for (Tile t : round) if (t.id.equals(id)) return true;
        for (List<Tile> r : rows) for (Tile t : r) if (t.id.equals(id) || t.orElse != null && t.orElse.id.equals(id)) return true;
        for (Tile t : sliders) if (t.id.equals(id)) return true;
        return false;
    }

    /**
     * The steps of a slider tile: a number slider's profile range {min, max}, a choice slider's option indexes
     * {0, options - 1}; null when the profile cannot draw it as a slider (a choice with fewer than two options).
     */
    public int[] sliderRange(FeatureId f) {
        if (profile.kind(f) == FeatureKind.CHOICE) {
            int n = profile.options(f).size();
            return n < 2 ? null : new int[]{0, n - 1};
        }
        return new int[]{profile.number(f, "min", 0), profile.number(f, "max", 0)};
    }

    /**
     * The step a choice slider shows for {@code token} in {@code options} (the options listed now), or null when the
     * value is unknown or not one of them (the knob then shows nothing, never an invented step).
     */
    public static Integer sliderStep(List<String> options, String token) {
        int i = token == null || options == null ? -1 : options.indexOf(token);
        return i < 0 ? null : i;
    }

    /** The option token of step {@code step} of a choice slider, or null outside the options. */
    public static String sliderToken(List<String> options, int step) {
        return options == null || step < 0 || step >= options.size() ? null : options.get(step);
    }

    /**
     * The audio format row sits at the bottom of the sound output page wherever the profile
     * has that page; without it, it stays a row of the sound section.
     */
    public static boolean onOutputPage(FeatureId f, MenuProfile p) {
        return FeatureId.SOUND_FORMAT == f && p != null && p.has(FeatureId.SOUND_OUTPUT);
    }
}
