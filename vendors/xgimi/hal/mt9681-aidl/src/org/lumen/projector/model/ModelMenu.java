// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.picture.PictureSequences;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the stock menu of a model has: data of the model, never code. One vendor value names different modes on different
 * stock trees (picture mode 1 is Standard on one and Movie on another), so no model takes anything from another tree.
 *
 * <p>The files hal/picture_modes.tsv ({@link PictureModes}: the picture modes and the colour temperatures) and hal/stock_rows.tsv of
 * the model, or of its line, are assets of the projector app. A row of {@link #ROWS} is one fact:
 *
 * <pre>model codes TAB key TAB values      # codes and values with blanks between them; '#' starts a comment line</pre>
 *
 * <ul>
 * <li>rows: the rows (menu ids) of this stock beyond {@link #FAMILY}
 * <li>absent: the rows of the family that this stock does not have, or that Lumen cannot drive on it
 * <li>picture.gamut, picture.3d: the options, in the order of the stock tree
 * <li>traits: dolby_modes, the picture mode list has Dolby Vision Bright and Dark while Dolby Vision plays; original_frame, the motion
 *     compensation offers the original frame; original_timing, its stock sends the timing step with it whatever the unit's feature says;
 *     pan_tilt, the projector stands on a head with motors; af_tips, the projector draws its own autofocus tips (focus event 336);
 *     ai_contrast_in_hdr, the AI contrast switch stays in the menu while HDR plays; dble_every_format, its vendor takes the dynamic
 *     black in Dolby Vision, HDR10+ and HLG too, which somebody has measured or read in its libxgimi; halt_stop, its stock tells the
 *     vendor to stop its parts before a power off and a restart, which somebody has read in the services.jar of this model
 * <li>fan_steps: the XGIMI firmwares of this model whose settings app has Auto and ten fixed steps for the fans, and whose vendor goes back to Auto by itself when a sensor gets too warm.
 *     Somebody has read both in the files of that very firmware: a step is safe only because of the second. On any other firmware no call of the fans goes out
 * <li>glasses_shift: the 3D glasses with Bluetooth work on this model from its own Bluetooth chip, and the eyes open so many microseconds after the beat of the screen (negative: before it). Somebody
 *     has looked through a pair on this very model. Without the row nothing is asked of the chip, and no add-on is offered the glasses
 * <li>light, picture.iris, iris_f2_modes, lumens_mode.N: {@link StockLight}
 * <li>proven: what of {@link #MOVES} Lumen may move on this model, because somebody has read the calls in its own stock
 * </ul>
 *
 * A code is ro.boot.xgimi.modelname. An image knows the models of its line; any other code reads as the first of them, without the
 * light rows. Whether the eye row has the vendor modes and where the lens memory shows are said by the menu profile.
 */
public final class ModelMenu {
    public static final String ROWS = "lumen_hal/stock_rows.tsv";

    /**
     * The picture rows that every stock tree of the family has: the image page, the aspect ratio of the HDMI page, the senior
     * colour, and the colour and screen pages.
     */
    private static final List<FeatureId> FAMILY = List.of(FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_GAMUT,
            FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX,
            FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_AI_CONTRAST,
            FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES, FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL,
            FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ASPECT, FeatureId.EYE_ELDER_COLOR,
            FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
            FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET,
            FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_WB2_RESET, FeatureId.PICTURE_WB11,
            FeatureId.PICTURE_WB11_LEVEL, FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN,
            FeatureId.PICTURE_WB11_BLUE, FeatureId.PICTURE_WB11_RESET, FeatureId.PICTURE_CC, FeatureId.PICTURE_CC_COLOR,
            FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_CC_LIGHTNESS,
            FeatureId.PICTURE_CC_RESET, FeatureId.PICTURE_HDR, FeatureId.PICTURE_HDR_SCREEN_SIZE,
            FeatureId.PICTURE_HDR_SCREEN_GAIN, FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE,
            FeatureId.PICTURE_DV_SCREEN_GAIN, FeatureId.PICTURE_AUTO_SWITCH, FeatureId.PICTURE_STYLE_FILTER);

    private static final Set<String> TRAITS = Set.of("dolby_modes", "original_frame", "original_timing", "pan_tilt", "af_tips", "ai_contrast_in_hdr", "dble_every_format",
            "halt_stop");
    /** No calibration is further from the beat than a picture of 120 Hz lasts, in microseconds. */
    private static final int GLASSES_SHIFT_MAX = 8_000;

    /** Without its data nothing is offered, read or sent. */
    private static final ModelMenu NOTHING = new ModelMenu();

    /** The models of this image by their codes, in the order of the file. */
    private static volatile Map<String, ModelMenu> sModels = Collections.emptyMap();

    private final PictureModes modes;
    private final Set<FeatureId> extras = new LinkedHashSet<>();
    private final List<FeatureId> absent;
    private final Set<FeatureId> proven;
    private final List<String> gamuts;
    /** The options of picture.3d. */
    public final List<String> threeD;
    private final Set<String> traits;
    private final List<String> fanSteps;
    private final Integer glassesShift;
    public final boolean dolbyModes;
    /** The light rows, null for a model without them. */
    public final StockLight light;

    private ModelMenu() {
        this.modes = PictureModes.parse("");
        this.absent = Collections.emptyList();
        this.proven = Collections.emptySet();
        this.gamuts = this.threeD = Collections.emptyList();
        this.traits = Collections.emptySet();
        this.fanSteps = Collections.emptyList();
        this.glassesShift = null;
        this.dolbyModes = false;
        this.light = null;
    }

    private ModelMenu(PictureModes modes, Facts facts) {
        this.modes = modes;
        extras.addAll(FAMILY);
        extras.addAll(facts.features("rows"));
        this.absent = facts.features("absent");
        this.proven = Set.copyOf(facts.features("proven"));
        if (!MOVES.keySet().containsAll(proven)) throw facts.wrong("proven " + proven);
        this.gamuts = facts.words("picture.gamut", PictureSequences.GAMUT.all());
        List<String> known = new ArrayList<>();
        for (ThreeDMode m : ThreeDMode.values()) known.add(m.token);
        this.threeD = facts.words("picture.3d", known);
        this.traits = new LinkedHashSet<>(facts.words("traits", TRAITS));
        this.dolbyModes = traits.contains("dolby_modes");
        this.fanSteps = facts.words("fan_steps");
        for (String fw : fanSteps) if (!fw.matches("v[0-9]+(\\.[0-9]+)+")) throw facts.wrong("fan_steps " + fw);
        this.glassesShift = glassesShift(facts);
        this.light = StockLight.of(facts);
        facts.done();
    }

    private static Integer glassesShift(Facts facts) {
        List<String> l = facts.words("glasses_shift");
        if (l.isEmpty()) return null;
        int us = l.size() == 1 && l.get(0).matches("0|-?[1-9][0-9]{0,3}") ? Integer.parseInt(l.get(0)) : Integer.MAX_VALUE;
        if (us < -GLASSES_SHIFT_MAX || us > GLASSES_SHIFT_MAX) throw facts.wrong("glasses_shift " + l);
        return us;
    }

    /** Opens an asset of this app. */
    public interface Assets { InputStream open(String name) throws IOException; }

    /**
     * The app's start, before its providers can be asked. Throws for a table that is missing or wrong: the app then has no row that
     * needs one, and every call behind those rows is refused.
     */
    public static void load(Assets assets) throws IOException {
        use(parse(text(assets, ROWS), PictureModes.parse(text(assets, PictureModes.ASSET))));
    }

    private static String text(Assets assets, String name) throws IOException {
        try (InputStream in = assets.open(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public static void use(Map<String, ModelMenu> models) { sModels = Collections.unmodifiableMap(new LinkedHashMap<>(models)); }

    /**
     * The models that {@code rows} names. IllegalArgumentException for a row that is not codes, key and values, a key twice for one
     * model, a key or a value that the app does not know, and light rows that do not fit together.
     */
    public static Map<String, ModelMenu> parse(String rows, PictureModes modes) {
        Map<String, Facts> facts = new LinkedHashMap<>();
        String[] lines = rows.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            String[] w = line.split("\t", -1);
            if (w.length != 3) throw new IllegalArgumentException(ROWS + ":" + (i + 1) + ": not model codes, key, values");
            for (String code : w[0].split(" ")) facts.computeIfAbsent(code, Facts::new).put(w[1], w[2]);
        }
        Map<String, ModelMenu> out = new LinkedHashMap<>();
        for (Map.Entry<String, Facts> e : facts.entrySet()) out.put(e.getKey(), new ModelMenu(modes, e.getValue()));
        return out;
    }

    /** The rows of one model while they are read. */
    static final class Facts {
        private final String code;
        private final Map<String, List<String>> values = new LinkedHashMap<>();

        Facts(String code) { this.code = code; }

        public void put(String key, String value) {
            List<String> l = Arrays.asList(value.split(" "));
            if (l.contains("") || new LinkedHashSet<>(l).size() != l.size()) throw wrong(key + " " + value);
            if (values.put(key, l) != null) throw wrong(key + " twice");
        }

        /** Takes the values of {@code key}, empty without such a row. */
        public List<String> words(String key) {
            List<String> l = values.remove(key);
            return l == null ? Collections.emptyList() : l;
        }

        public List<String> words(String key, Collection<String> known) {
            List<String> l = words(key);
            for (String v : l) if (!known.contains(v)) throw wrong(key + " " + v);
            return l;
        }

        public List<FeatureId> features(String key) {
            List<FeatureId> out = new ArrayList<>();
            for (String id : words(key)) {
                FeatureId f = FeatureId.known(id);
                if (f == null) throw wrong(key + " " + id);
                out.add(f);
            }
            return Collections.unmodifiableList(out);
        }

        List<Integer> numbers(String key) {
            List<Integer> out = new ArrayList<>();
            for (String v : words(key)) {
                if (!v.matches("[0-9]{1,3}")) throw wrong(key + " " + v);
                out.add(Integer.valueOf(v));
            }
            return out;
        }

        /** The N of the keys {@code prefix}N that nobody took yet. */
        List<Integer> numbered(String prefix) {
            List<Integer> out = new ArrayList<>();
            for (String k : values.keySet()) if (k.matches(java.util.regex.Pattern.quote(prefix) + "[0-9]{1,3}")) out.add(Integer.valueOf(k.substring(prefix.length())));
            return out;
        }

        /** Every key was one that the app knows. */
        public void done() { if (!values.isEmpty()) throw wrong("unknown key " + values.keySet()); }

        public IllegalArgumentException wrong(String what) { return new IllegalArgumentException(ROWS + ": " + code + ": " + what); }
    }

    /** The menu of a model that the tables name, null for any other code. */
    public static ModelMenu known(String bootModel) { return bootModel == null ? null : sModels.get(bootModel.trim()); }

    /** The menu of a model; any other code reads as the first model of the image, whose light rows it does not get ({@link StockLight#of}). */
    public static ModelMenu of(String bootModel) {
        ModelMenu m = known(bootModel);
        if (m != null) return m;
        for (ModelMenu first : sModels.values()) return first;
        return NOTHING;
    }

    /** The options of 3D of a model's stock tree, in its order; empty for a model that the tables do not name. */
    public static List<String> threeD(String bootModel) {
        ModelMenu m = known(bootModel);
        return m == null ? Collections.emptyList() : m.threeD;
    }

    /** Is {@code token} one of this model's stock colour temperatures? */
    public boolean colorTemp(String token) { return colorTempWire(token) != null; }

    /** The vendor's light-source mode of a colour temperature, null for one that this model does not have. */
    public Integer colorTempWire(String token) { return modes.wire(FeatureId.PICTURE_COLOR_TEMP, token); }

    /** The colour temperature of a light-source mode, null for a mode that this model's tree does not name. */
    public String colorTempToken(int wire) { return modes.token(FeatureId.PICTURE_COLOR_TEMP, wire); }

    /** Is {@code token} one of this model's stock colour gamuts? */
    public boolean gamut(String token) { return gamuts.contains(token); }

    /** The rows of the family that this model does not have. */
    public List<FeatureId> absent() { return absent; }

    /**
     * The motors that the network API steps (ProjectorFeatures.LensSteps), as the app's screens move them: the focus, and with the zoom
     * row the zoom and the lens shift, the two pages of the stock screen zoom_and_optical_shift, the shift also in the small steps
     * of its page (LensHold.nudge). The screen displacement (zoom.move) stands beside it and moves the picture in the panel, not the lens.
     */
    public Set<String> lensMotors() {
        Set<String> out = new LinkedHashSet<>();
        out.add(LensSteps.FOCUS);
        if (this != NOTHING && !absent.contains(FeatureId.ZOOM)) Collections.addAll(out, LensSteps.ZOOM, LensSteps.SHIFT, LensSteps.SHIFT_FINE);
        return out;
    }

    /**
     * Has {@code bootModel} no {@code row} of the family? The screens outside the menu ask here: a row that the model does not have
     * opens nothing and sends nothing (the AURA: no zoom).
     */
    public static boolean lacks(String bootModel, FeatureId row) { return of(bootModel).absent.contains(row); }

    /**
     * The motors, the placement and the keystone, each with its vendor calls by the names that the allow list has. A model sends none of them, whoever asks,
     * until its row "proven" names the capability: a new model moves nothing, and neither does an app without its tables. A row that is only hidden in a menu
     * keeps its calls, because the stock of that model sends them too, as the keystone reset does with those of the zoom.
     */
    static final Map<FeatureId, List<String>> MOVES = Map.of(
            FeatureId.ZOOM, List.of("zoomControl", "zoomStart", "zoomFinish", "setOpticalZoomStep",
                    "setDigitalZoomStep", "getZoomStepRange", "getCurrentZoomStep2", "SetOpticalZoomLimitStep",
                    "GetCurrentZoomLimitStep", "setTiltShiftMove", "getTiltShiftMovePositionPercentage", "getTiltShiftMoveStatus",
                    "getTiltShiftCurPositionInfo", "setTiltShiftKstAlgInfo", "setTiltShiftCompensation",
                    "getShiftProfessionalMode", "getUitiltShiftSwithStatus", "setPushPullScreenState"),
            FeatureId.PROJECTION_MODE, List.of("getProjectorPutMode", "setProjectorPutMode"),
            FeatureId.PROJECTION_REAR, List.of("getAutoReverse", "setAutoReverse"),
            FeatureId.KEYSTONE_MANUAL, List.of("getCorrectKeystoneFullPiont", "setCorrectKeystoneFullPiont", "checkTrapezoidCoordinate"),
            FeatureId.KEYSTONE_RESTORE, List.of("correctKeystoneReset"),
            FeatureId.KEYSTONE_FIT_NOW, List.of("newAutoKst"));

    /** Does {@code bootModel} refuse the vendor call {@code vendorMethod} ({@link #MOVES})? Before the lookup of the service. */
    public static boolean refusesCall(String bootModel, String vendorMethod) {
        for (Map.Entry<FeatureId, List<String>> move : MOVES.entrySet()) {
            if (!move.getValue().contains(vendorMethod)) continue;
            ModelMenu m = known(bootModel);
            return m == null || !m.proven.contains(move.getKey());
        }
        return false;
    }

    /** What of {@link #MOVES} this model may move. */
    Set<FeatureId> proven() { return proven; }

    /** The rows of the family and this model's own. */
    public Set<FeatureId> extras() { return Collections.unmodifiableSet(extras); }

    /**
     * The motion compensation offers the original frame, on every firmware. The unit's stock feature real_cinema_mode only picks
     * the sequence (RealCinema.timingStep).
     */
    public boolean originalFrame() { return traits.contains("original_frame"); }

    /** Its stock sends the timing step with the original frame, whatever the unit's feature says ({@link RealCinema}). */
    public boolean originalTiming() { return traits.contains("original_timing"); }

    /** It stands on a pan-tilt head with motors (stock support_kst_translation 2, and support_pantilt_type 2, or 3 for up and down alone; 1 is a stand that is moved by hand). Without the trait nothing is ever sent to a head. */
    public boolean panTilt() { return traits.contains("pan_tilt"); }

    public boolean afTips() { return traits.contains("af_tips"); }

    public boolean aiContrastInHdr() { return traits.contains("ai_contrast_in_hdr"); }

    /**
     * The vendor takes the dynamic black in Dolby Vision, HDR10+ and HLG as in SDR and HDR10. Another one switches it off there by itself, and a value that is held
     * against it would be written at every film.
     */
    public boolean dbleInEveryFormat() { return traits.contains("dble_every_format"); }

    /** The same of {@code bootModel}, false also for a model that the tables do not name. */
    public static boolean dbleInEveryFormat(String bootModel) {
        ModelMenu m = known(bootModel);
        return m != null && m.dbleInEveryFormat();
    }

    /** Does the stock of {@code bootModel} stop the vendor's parts before a power off and a restart (power.VendorHalt)? False also for a model that the tables do not name. */
    public static boolean haltStop(String bootModel) {
        ModelMenu m = known(bootModel);
        return m != null && m.traits.contains("halt_stop");
    }

    /** May the user choose a step for the fans of {@code bootModel} on {@code firmware} (modules.FanFamily)? The name decides and not the hash: v1.2.64 and v1.2.66 have the same one. */
    public static boolean fanSteps(String bootModel, String firmware) {
        ModelMenu m = known(bootModel);
        return m != null && firmware != null && m.fanSteps.contains(firmware.trim());
    }

    /** The calibration of the Bluetooth 3D glasses on {@code bootModel} in microseconds (modules.GlassesFamily); null: nobody has made one, as for a model that the tables do not name. */
    public static Integer glassesShift(String bootModel) {
        ModelMenu m = known(bootModel);
        return m == null ? null : m.glassesShift;
    }

    /**
     * The stock has one row of four steps for the dynamic black (off, low, medium, high) and no page: its Off is level 0, and a level
     * turns it on.
     */
    public boolean blackSteps() { return has(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL); }

    /** Is {@code f} one of this model's rows (Gmpf refuses their calls everywhere else)? */
    public boolean has(FeatureId f) { return extras.contains(f); }

    /** The picture modes in the stock order. */
    public List<String> pictureTokens() { return modes.tokens(FeatureId.PICTURE_MODE); }

    public boolean offered(int id) { return pictureToken(id) != null; }

    /** The vendor id of a picture mode, -1 for one that this model does not have. */
    public int pictureId(String token) {
        Integer id = modes.wire(FeatureId.PICTURE_MODE, token);
        return id == null ? -1 : id;
    }

    /** The picture mode of a vendor id, null for one that this model's list does not have (never the raw number). */
    public String pictureToken(int id) { return modes.mode(id); }
}
