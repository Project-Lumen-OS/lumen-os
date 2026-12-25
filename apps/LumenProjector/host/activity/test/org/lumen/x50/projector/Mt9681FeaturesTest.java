// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.projector.game.GamePicture;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.menu.Signal;
import org.lumen.projector.geometry.Placement;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Host checks of Mt9681Features, the X50 adapter of the shared menu (apps/core/lumen-menu): the profiles of the X50 Ultra
 * (devices/g0111/menu.json) and the X50 Ultra Max (devices/g0100/menu.json) against the adapter, every feature mapped
 * onto the stock X50 sequences with the recording fakes of ProjectorTest / HdmiAudioTest, and the gates: the light
 * level, the iris and the dynamic black where each model's stock has them (StockLight, none on any other model), no
 * ambient light or laser current call anywhere, eye
 * protection only through the stock user-row calls, HDMI rows only on HDMI, the level angles only inside the stock
 * angle dialog calls while the keystone page is open; and the wiring of the quick menu D: the activity host, never an
 * overlay window, the old menu only over LumenEyeGuard's cover.
 *   java org.lumen.x50.projector.Mt9681FeaturesTest APP_DIR GSI_DIR
 */
public final class Mt9681FeaturesTest {
    private static final Check CHECK = new Check("Mt9681FeaturesTest");

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    static final Executor DIRECT = Runnable::run;

    static final class Host implements Mt9681Features.Host {
        final List<String> log = HalTrace.list();
        List<String> outputs = Arrays.asList(AudioRules.AUTO, AudioRules.SPEAKER, AudioRules.ARC);
        String output = AudioRules.SPEAKER, format = "pcm";

        @Override public boolean open(FeatureId screen, Runnable back) { log.add("open " + screen); return true; }
        @Override public void autoFocus() { log.add("autoFocus"); }
        @Override public List<String> soundOutputs() { return outputs; }
        @Override public String soundOutput() { return output; }
        @Override public void soundOutputSet(String kind) { log.add("output " + kind); output = kind; }
        @Override public String soundFormat() { return format; }
        @Override public void soundFormatSet(String wire) { log.add("format " + wire); format = wire; }
        @Override public void earcChanged(boolean on) { log.add("earc " + on); }
        @Override public void pause(long ms) { }
        Boolean answer = true;          // null: never answers
        final List<String> asked = new ArrayList<>();
        @Override public void confirm(String text, Runnable yes, Runnable no) {
            asked.add(text);
            if (answer == null) return;
            if (answer) yes.run();
            else no.run();
        }
        /** later(): kept in order with their delays; the test runs them (tick). */
        final List<Runnable> timers = new ArrayList<>();
        final List<Long> delays = new ArrayList<>();
        @Override public void later(Runnable r, long ms) { timers.add(r); delays.add(ms); }
        @Override public void lampOff(java.util.function.Consumer<Result> cb) {
            log.add("lampOff");
            cb.accept(Result.done(null));
        }
        @Override public void menuChanged() { log.add("menu changed"); }
        /** lensBusy(): a lens screen of the app in front, null for none. */
        String busy;
        @Override public String lensBusy() { log.add("lensBusy"); return busy; }
        /** lensStore(): Lumen's own copies of the positions, one store as the app's preferences. */
        final LensMemory.Store store = new LensMemory.MemoryStore();
        @Override public LensMemory.Store lensStore() { return store; }
        /** lensMotors(), lensStep(): the motors the app's screens move here, a step recorded. */
        java.util.Set<String> motors = java.util.Collections.emptySet();
        @Override public java.util.Set<String> lensMotors() { return motors; }
        @Override public Result lensStep(String motor, String dir, int steps) {
            log.add("lensStep " + motor + " " + dir + " " + steps);
            return Result.done(null);
        }

        /** Runs the timers queued now (not the ones they queue). */
        void tick() {
            List<Runnable> now = new ArrayList<>(timers);
            timers.clear();
            delays.clear();
            for (Runnable r : now) r.run();
        }
    }

    /**
     * The stock 3D calls (ThreeDHal) recorded with the stock argument checks of GmpfCall (22: 1..4, 23: 2..3); the
     * vendor takes a mode unless {@link #takes} is false, a read throws while {@link #readFails}.
     */
    static final class ThreeDFake implements ThreeDHal {
        final List<String> log = HalTrace.list();
        int format = FORMAT_OFF, picture = 39, hdr = HDR_SDR, timing = 6, source = 0, hdmiFps = 6000;
        boolean to2d, video = true, support4k = true, takes = true, readFails;
        int[] game = {1, 0, 0};
        /**
         * Whether the output runs the default timing (libxgimi Msrv_Display_Control_V4::CheckSupport3D: no 3D mode starts
         * on another one, "m_enSystemTimingState is not default timing"); a test ties it to the original frame.
         */
        java.util.function.BooleanSupplier defaultTiming = () -> true;

        private void read(String call) throws Exception {
            log.add(call);
            if (readFails) throw new IllegalStateException(call);
        }

        @Override public boolean enable3d(int f) {
            log.add("enable3D(" + f + ")");
            if (f < FORMAT_OFF || f > FORMAT_FRAME_PACKING) throw new IllegalArgumentException("22 " + f);
            boolean ok = takes && (f == FORMAT_OFF || defaultTiming.getAsBoolean());
            if (ok) { format = f; to2d = false; }
            return ok;
        }

        @Override public boolean enable3dTo2d(int f) {
            log.add("enable3DTo2D(" + f + ")");
            if (f != FORMAT_SBS && f != FORMAT_TB) throw new IllegalArgumentException("23 " + f);
            boolean ok = takes && defaultTiming.getAsBoolean();
            if (ok) { format = f; to2d = true; }
            return ok;
        }

        @Override public int format3d() throws Exception { read("getCurrent3DFormat()"); return format; }
        @Override public boolean to2d() throws Exception { read("is3DTo2DEnabled()"); return to2d; }
        @Override public boolean videoPlaying() throws Exception { read("isVideoPlaying()"); return video; }
        @Override public boolean format3dSupported() throws Exception { read("is3DFormatSupported(0)"); return support4k; }
        @Override public int userTiming() throws Exception { read("getOutputTimingInfo()"); return timing; }
        @Override public int hdrType() throws Exception { read("getHdrType()"); return hdr; }
        @Override public int hdmiFrameRate() throws Exception { read("getHdmiInfo()"); return hdmiFps; }
        @Override public int currentInputSource() throws Exception { read("getCurrentInputSource()"); return source; }
        @Override public int pictureMode() throws Exception { read("getPictureMode(0)"); return picture; }
        @Override public int[] gameProp() throws Exception { read("getGameModeProp()"); return game.clone(); }

        boolean sent() { return any(log, "enable3D"); }
    }

    /** What one 3D pick answered: at once (a refusal), after the read-back delay (a sent mode), the delays it asked. */
    static final class Set3d {
        Result now, later;
        List<Long> delays;
        int answers;
    }

    /**
     * The unit whose laser tables a rig reads (IrisLight.unitDir): a tester's X50 Ultra (its tables as the vendor keeps
     * them, test/fixtures/iris_light/g0111_tester); a test points it elsewhere (IrisLightTest, an empty folder).
     */
    static java.io.File unitDir = IrisLightTest.TESTER;

    /**
     * The stock feature real_cinema_mode a rig's unit reads (RealCinema): on where the model's stock feature.xml has it
     * (G0111, G0100, G0155 on every firmware read; the TITANs H0061..H0063 on v1.3.38 and an unknown firmware), off on
     * the TITANs' v1.2.99 and v1.2.54 and on every other model. A test sets {@link #realCinema} to force it.
     */
    static String stockFeatureXml(String model, String firmware) {
        boolean titan = model.matches("H006[123]");
        boolean on = realCinema != null ? realCinema : model.equals("G0111") || model.equals("G0100")
                || model.equals("G0155") || titan && !firmware.equals("v1.2.99") && !firmware.equals("v1.2.54");
        return on ? "<features>\n    <feature key=\"" + RealCinema.FEATURE + "\" value=\"1\"/>\n</features>\n" : null;
    }

    /** Not null: the next rigs read this real_cinema_mode whatever the model and firmware (true on, false none). */
    static Boolean realCinema;

    static final class Rig {
        final ProjectorTest.Fake hal = new ProjectorTest.Fake();
        final HdmiAudioTest.Fake hdmi = new HdmiAudioTest.Fake();
        final ThreeDFake td = new ThreeDFake();
        final Host host = new Host();
        final Map<String, String> props = new HashMap<>();
        final Rs30RowsTest.FakePicture pic;
        final SoundRowsTest.FakeSound sound = new SoundRowsTest.FakeSound();
        final Mt9681Features f;

        Rig(String model) {
            this(model, null);
        }

        /** {@code pic}: the RS30 picture client (Gmpf in the app), null as the X50 menus before rs30-menu. */
        Rig(String model, Rs30RowsTest.FakePicture pic) {
            this(model, pic, null);
        }

        /** {@code pro}: the family picture client (Gmpf in the app), null as the menus before rs30-parity-picture. */
        Rig(String model, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) {
            this(model, pic, pro, null);
        }

        /** {@code color}: the family's colour and screen pages client (Gmpf in the app), null as before rs30-parity-picture2. */
        Rig(String model, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro, ColorHal color) {
            this(model, pic, pro, color, "");
        }

        /** {@code firmware}: the stock firmware the unit runs (x50-1338-menu: the v1.3.38 rows), "" unknown. */
        Rig(String model, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro, ColorHal color, String firmware) {
            this(model, pic, pro, color, firmware, h -> h);
        }

        /** {@code wrap}: the Hal the adapter gets around this rig's fake (a test adds an interface, e.g. CustomPictureHal). */
        Rig(String model, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro, ColorHal color, String firmware,
            java.util.function.UnaryOperator<Hal> wrap) {
            this.pic = pic;
            hal.menu = ModelMenu.of(model);
            IrisLight.unitDir(unitDir);
            RealCinema.reader(m -> stockFeatureXml(m, firmware));
            if (pic != null) pic.timingStep = RealCinema.timingStep(model);   // as Gmpf.originalTimingStep for the boot model
            f = new Mt9681Features(wrap.apply(hal), hdmi, pic, pro, color, td, sound, props::put, model, firmware, DIRECT, DIRECT, host,
                    eyeOptions(model));
        }

        List<String> all() {
            List<String> l = new ArrayList<>(hal.log);
            l.addAll(hdmi.log);
            l.addAll(sound.log);
            return l;
        }

        void clear() {
            hal.log.clear();
            hdmi.log.clear();
            sound.log.clear();
            host.log.clear();
            td.log.clear();
        }

        /** A 3D pick: the answers before the timers ran (a refusal answers at once), the delays asked, one tick later. */
        Set3d set3d(String value) {
            Set3d s = new Set3d();
            List<Result> got = new ArrayList<>();
            f.set(FeatureId.PICTURE_3D, value, got::add);
            s.now = got.isEmpty() ? null : got.get(0);
            s.delays = new ArrayList<>(host.delays);
            host.tick();
            s.later = got.size() > (s.now == null ? 0 : 1) ? got.get(got.size() - 1) : null;
            s.answers = got.size();
            return s;
        }

        MenuState read() {
            MenuState[] s = new MenuState[1];
            f.read(x -> s[0] = x);
            return s[0];
        }

        Result set(FeatureId feature, String value) {
            Result[] r = new Result[1];
            f.set(feature, value, x -> r[0] = x);
            return r[0];
        }

        Result run(FeatureId action) {
            Result[] r = new Result[1];
            f.run(action, x -> r[0] = x);
            return r[0];
        }

        Result setConfirmed(FeatureId feature, String value) {
            Result[] r = new Result[1];
            f.setConfirmed(feature, value, x -> r[0] = x);
            return r[0];
        }

        /** As the menu does it: set, and when the adapter asks (Result.ask) the user's answer, yes = setConfirmed. */
        Result answered(FeatureId feature, String value, boolean yes) {
            Result x = set(feature, value);
            return x != null && x.kind == ResultKind.ASK && yes ? setConfirmed(feature, value) : x;
        }
    }

    static boolean any(List<String> log, String prefix) {
        for (String s : log) if (s.startsWith(prefix)) return true;
        return false;
    }

    /** The signal panel's HDMI or DVI from 38 getHdmiInfo (live G0111: 122 said DVI under an HDMI box). */
    static void hdmiInfo() {
        int[] live = {3840, 2160, 0, 1, 6000};
        ok("hdmi info: HDMI mode 1 is HDMI, not DVI", Boolean.FALSE.equals(HdmiInfo.dvi(live)));
        ok("hdmi info: HDMI mode 0 is DVI", Boolean.TRUE.equals(HdmiInfo.dvi(new int[] {1920, 1080, 0, 0, 6000})));
        ok("hdmi info: no struct, no answer", HdmiInfo.dvi(null) == null && HdmiInfo.dvi(new int[4]) == null);
        ok("hdmi info: the rate field", HdmiInfo.rate(live) == 6000 && HdmiInfo.rate(null) == 0 && HdmiInfo.rate(new int[4]) == 0);
    }

    /**
     * IMAX Enhanced (stock image_mode_imax_enhanced: vendor picture mode 2, support IMAX / HDR10): the content kind is
     * PictureUtils.getCurSourceType's, Dolby Vision first, then 163 getExtDecInfo("format&isimax"), then the HDR kind;
     * 163 is asked only on a model with the mode (stock feature.xml support_imax) and never while Dolby Vision plays.
     */
    static void imaxEnhanced() throws Exception {
        String ask = "163 getExtDecInfo(format&isimax)";
        for (String model : new String[]{"G0111", "G0100", "G0155", "G0114", "H0062", "G0104"}) {
            ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
            Rig r = new Rig(model, new Rs30RowsTest.FakePicture(), pro);
            pro.hdrType = 1;
            pro.imax = 1;
            MenuState s = r.read();
            ok(model + " IMAX Enhanced content: kind IMAX, the page names HDR10", s.signal() == Signal.IMAX
                    && s.format() == HdrFormat.HDR10 && pro.log.contains(ask));
            pro.imax = 0;
            ok(model + " HDR10 without the IMAX flag: kind HDR10", r.read().signal() == Signal.HDR10);
            pro.hdrType = 0;
            pro.imax = 1;
            ok(model + " the IMAX flag on SDR: kind IMAX (stock asks it before the HDR kind)", r.read().signal() == Signal.IMAX);
            pro.hdrType = PictureSettingsRule.HDR_DOLBY_VISION;
            pro.log.clear();
            s = r.read();
            ok(model + " Dolby Vision: kind Dolby, 163 not asked", s.signal() == Signal.DOLBY && !pro.log.contains(ask));
            ok(model + " IMAX Enhanced is vendor picture mode 2", ModelMenu.of(model).pictureId("imax") == 2);
        }
        for (String model : new String[]{"G0109", "G0110"}) {
            ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
            Rig r = new Rig(model, new Rs30RowsTest.FakePicture(), pro);
            pro.hdrType = 1;
            pro.imax = 1;
            ok(model + " (no IMAX Enhanced mode, support_imax false): 163 not asked, kind HDR10",
                    r.read().signal() == Signal.HDR10 && !pro.log.contains(ask) && ModelMenu.of(model).pictureId("imax") == -1);
        }
        Rig x = new Rig("G0111", new Rs30RowsTest.FakePicture(), new ProPictureTest.FakePro());
        x.hal.picMode = 10;
        x.clear();
        Result done = x.set(FeatureId.PICTURE_MODE, "imax");
        ok("X50 IMAX Enhanced chosen = setPictureMode(0,2), read back imax", done.kind == ResultKind.DONE
                && x.hal.log.contains("setPictureMode(0,2)") && "imax".equals(done.after.get(FeatureId.PICTURE_MODE)));
    }

    public static void main(String[] a) throws Exception {
        File app = new File(a[0]), gsi = new File(a[1]);
        profiles(gsi);
        unread(gsi);
        hdmiInfo();
        rs30(gsi);
        rs30Extras();
        stockLight();
        boostAndTuning();
        iris();
        irisLock();
        threeD(gsi);
        picturePage();
        imaxEnhanced();
        aspect();
        eye();
        toggles();
        powerOnAc(gsi);
        picture();
        dynamicPicture();
        angles();
        sound();
        hdmiRows();
        game();
        projection();
        actionsAndScreens();
        lensPositions();
        lensSteps();
        openMenus();
        statics(app);
        wiring(app, gsi);
        hiddenNeverCalled(gsi);
        CHECK.done();
    }

    /**
     * The eye options of the model's menu profile as the app passes them (X50Menu.newFeatures: MenuController.profile),
     * read from the tree the suite runs on (-Dlumen.gsi, the menu layers' view); null where the model has no profile.
     */
    static List<String> eyeOptions(String bootModel) {
        String g = System.getProperty("lumen.gsi");
        if (g == null || bootModel == null || bootModel.trim().isEmpty()) return null;
        String c = bootModel.trim().toLowerCase(java.util.Locale.ROOT);
        if (!new File(g, "devices/" + c + "/menu.json").isFile()) return null;
        try {
            return profile(new File(g), c).options(FeatureId.EYE);
        } catch (Exception e) {
            throw new IllegalStateException("profile " + c, e);
        }
    }

    /** The rows of StockLight and the option over them (the light level, Boost, iris, its brightness option, the dynamic
     *  black and its level tuning). */
    static final List<FeatureId> LIGHT_ROWS = List.of(FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS,
            FeatureId.PICTURE_IRIS_LIGHT, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING);

    /**
     * The family members the adapter has no rows for yet (FamilyModels.UNREAD: an "adapter" row of test/family_gaps.tsv
     * each, a model read only from a Lumen Installer report), checked here instead of skipped: no image of it, no model
     * row and no hash rule (every vendor call refused), no StockLight row, and no light row in its menu profile or in the
     * adapter (the light level, the iris and the dynamic black are off until a full dump).
     */
    static void unread(File gsi) throws Exception {
        Set<String> served = new HashSet<>();
        for (String[] c : FamilyModels.PAIRS) served.add(c[0]);
        for (String[] c : FamilyModels.UNREAD) {
            ok(c[1] + ": either served or unread, never both", !served.contains(c[0]));
            List<String> conf = Arrays.asList(Check.descriptor(gsi, "devices/" + c[0] + "/device.conf").split("\n"));
            ok(c[1] + ": no image runs the app on it (image none)", conf.contains("image=none"));
            ok(c[1] + ": no model row, no hash rule, not an image of the family (every vendor call refused)",
                    org.lumen.hal.GmpfModel.of(c[0], c[1], c[1]) == null && org.lumen.hal.GmpfModel.ruleOf(c[1]) == org.lumen.hal.HashRule.NONE
                    && !org.lumen.hal.GmpfModel.isFamilyImage(c[0]));
            ok(c[1] + ": no StockLight row, no Boost", StockLight.of(c[1]) == null && !StockLight.boost(c[1]));
            MenuProfile p = profile(gsi, c[0]);
            ok(c[1] + " profile valid " + p.problems(), p.ok() && c[0].equals(p.device()) && c[1].equals(p.model()));
            Set<FeatureId> adapter = new Rig(c[1]).f.implemented();
            for (FeatureId f : LIGHT_ROWS) {
                ok(c[1] + ": " + f + " off until a full dump: not in its menu profile, not in the adapter, no stock row",
                        !p.has(f) && !adapter.contains(f) && !StockLight.has(c[1], f));
            }
        }
    }

    /**
     * The calls of a capability the G0153 may not use: the lens motors (zoom, tilt shift), the
     * projection page (put mode, auto flip), the four corners and the keystone reset. The app's HAL call gate
     * (ModelMenu.refusesCall, asked by Gmpf.offered before every lookup and transaction) refuses them whoever asks; the
     * fakes here pass the same gate (HalTrace.gate), and every row and value of the menu spec is driven through it.
     */
    static final String[] HIDDEN_CALLS = {"zoomControl", "setTiltShiftMove", "getTiltShift", "getProjectorPutMode",
            "setProjectorPutMode", "getAutoReverse", "setAutoReverse", "getCorrectKeystoneFullPiont",
            "setCorrectKeystoneFullPiont", "checkTrapezoidCoordinate", "correctKeystoneReset"};

    static void hiddenNeverCalled(File gsi) throws Exception {
        for (String h : HIDDEN_CALLS) {
            if (h.equals("getTiltShift")) continue;                    // a prefix of the two position reads below
            ok("gate: the G0153 refuses " + h, ModelMenu.refusesCall("G0153", h));
            ok("gate: the X50 keeps " + h, !ModelMenu.refusesCall("G0111", h));
        }
        ok("gate: the G0153 refuses the lens position reads", ModelMenu.refusesCall("G0153", "getTiltShiftMovePositionPercentage")
                && ModelMenu.refusesCall("G0153", "getTiltShiftCurPositionInfo"));
        ok("gate: the G0153 keeps auto keystone and the picture", !ModelMenu.refusesCall("G0153", "autoKst")
                && !ModelMenu.refusesCall("G0153", "setPictureMode"));
        String hal = Check.read(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/"
                + Sequences.class.getPackage().getName().replace('.', '/') + "/Gmpf.java"));
        ok("gate: the HAL answers AidlTransport.offered from ModelMenu.refusesCall", hal.contains(
                "    @Override protected boolean offered(GmpfCall c) {\n        return !ModelMenu.refusesCall(App.bootModel(), c.method());"));
        MenuProfile own = profile(gsi, "g0153"), full = profile(gsi, "g0111");
        ok("menu spec: the G0153 and G0111 profiles read " + own.problems() + full.problems(), own.ok() && full.ok()
                && !own.features().isEmpty());
        Rig r = new Rig("G0153", null, new ProPictureTest.FakePro());
        final List<String> refused = new ArrayList<>();
        HalTrace.gate = s -> {
            String m = s.split("[( ]", 2)[0];
            if (ModelMenu.refusesCall("G0153", m)) {
                refused.add(s);
                // as AidlTransport.NotOffered: an UnsupportedOperationException before the transaction
                throw new UnsupportedOperationException(m + " is not offered on this model: nothing sent");
            }
        };
        int driven = 0;
        final List<String> asked = new ArrayList<>(), acted = new ArrayList<>();
        try {
            r.clear();
            r.read();
            // every row of the menu spec (the G0153's own, and the G0111's for the rows the G0153 hides) and every value
            java.util.Set<FeatureId> rows = new java.util.LinkedHashSet<>(own.features());
            rows.addAll(full.features());
            for (FeatureId f : rows) {
                // the game speed row opens only with the game mode on (148 state 0, basic): there top speed would
                // reach the keystone reset (the HDMI rows' GAME_SPEED)
                if (f == FeatureId.GAME_SPEED) r.hdmi.prop = new int[] {0, 0, r.hdmi.option};
                if (f == FeatureId.LAMP_OFF || f == FeatureId.FOCUS_AF_NOW) continue;    // the host's own screens
                Result ran = null;
                try {
                    ran = r.run(f);
                } catch (RuntimeException e) {
                    // a refusal by exception sends nothing either: the log below decides
                }
                if (!own.features().contains(f) && (ran == null || ran.kind != ResultKind.REFUSED)) acted.add(f + "=" + (ran == null ? "" : ran.kind));
                java.util.Set<String> values = new java.util.LinkedHashSet<>(own.options(f));
                values.addAll(full.options(f));
                for (String v : values) {
                    driven++;
                    try {
                        r.host.asked.clear();
                        Result x = r.set(f, v);
                        // the menu side (UI): a row the model does not have never asks the user to confirm
                        if ((x != null && x.kind == ResultKind.ASK || !r.host.asked.isEmpty()) && !own.features().contains(f)) {
                            asked.add(f + "=" + v + " " + r.host.asked);
                        }
                        if (x != null && x.kind == ResultKind.ASK) r.setConfirmed(f, v);
                    } catch (RuntimeException e) {
                        // as above
                    }
                }
            }
        } finally {
            HalTrace.gate = null;
        }
        ok("G0153: no confirmation asked for a row it does not have " + asked, asked.isEmpty());
        ok("G0153: a row it does not have is refused by the app itself, before the gate " + acted, acted.isEmpty());
        List<String> bad = new ArrayList<>();
        for (String c : r.all()) for (String h : HIDDEN_CALLS) if (c.startsWith(h)) bad.add(c);
        ok("G0153: " + rows(own, full) + " rows, " + driven + " values driven: zero zoom, tilt-shift, projection-mode, corner"
                + " and keystone reset calls " + bad, bad.isEmpty() && driven > 50);
        ok("G0153: the game top speed's keystone reset reached the gate and was refused there " + refused,
                refused.contains("correctKeystoneReset(0)"));
        // the old menu (over the eye cover) has none of those rows either (UI)
        List<MenuRow> old = Menu.rows("G0153");
        for (MenuRow m : new MenuRow[]{MenuRow.MANUAL_KEYSTONE, MenuRow.ZOOM_SHIFT, MenuRow.KEYSTONE_RESET,
                MenuRow.HORIZONTAL_ANGLE, MenuRow.VERTICAL_ANGLE, MenuRow.PLACEMENT, MenuRow.REAR}) {
            ok("G0153 old menu: no " + m, !old.contains(m));
        }
    }

    private static int rows(MenuProfile a, MenuProfile b) {
        java.util.Set<FeatureId> s = new java.util.HashSet<>(a.features());
        s.addAll(b.features());
        return s.size();
    }

    static MenuProfile profile(File gsi, String c) throws Exception {
        String j = new String(Files.readAllBytes(new File(gsi, "devices/" + c + "/menu.json").toPath()), StandardCharsets.UTF_8);
        return MenuProfile.parse(j);
    }

    /** The family models with the X50 light rows (stock analysis): every model of the
     *  registry but the light gaps of test/family_gaps.tsv. */
    static final String[][] FAMILY = FamilyModels.of("light");
    static final List<String> DIANA = List.of("dynamic", "f2", "f3", "f4", "f5_5", "f7");
    static final List<String> ATHENA3_ULTRA_MAX = List.of("f2", "f3", "f4", "f5_5", "f7", "dynamic");

    /**
     * x50-iris-quick: the iris row (the page row and the quick menu slider under the brightness slider) is drawn closed
     * in the office (6, 25) and performance (5) picture modes on every family model, and each press answers the stock
     * toast before anything moves; every other mode leaves it open (the RS30 bright mode too: f/2.0 is still taken).
     * One rule from the last state read, so the card slider and the page row are closed and opened together.
     */
    static void irisLock() {
        String[][] closed = {{"25", X50MenuTokens.R_IRIS_OFFICE}, {"6", X50MenuTokens.R_IRIS_OFFICE},
                {"5", X50MenuTokens.R_IRIS_PERFORMANCE}};
        for (String[] c : FAMILY) {
            Rig m = new Rig(c[1]);
            String[] stop = FamilyModels.irisStops(FamilyModels.iris(c[1], ATHENA3_ULTRA_MAX, DIANA));
            m.hal.picMode = 25;
            ok(c[1] + " iris lock: nothing read yet, nothing closed", m.f.locked(FeatureId.PICTURE_IRIS, null) == null);
            for (String[] b : closed) {
                m.hal.picMode = Integer.parseInt(b[0]);
                m.hal.iris = X50MenuTokens.irisValue(stop[0]);
                MenuState st = m.read();
                org.lumen.menu.ProjectorFeatures.Note l = m.f.locked(FeatureId.PICTURE_IRIS, st);
                org.lumen.menu.ProjectorFeatures.Note n = m.f.blocked(FeatureId.PICTURE_IRIS, null, st);
                ok(c[1] + " iris in picture mode " + b[0] + ": drawn closed with the stock toast " + b[1],
                        l != null && l.toast && b[1].equals(l.res) && stop[0].equals(st.get(FeatureId.PICTURE_IRIS)));
                ok(c[1] + " iris in picture mode " + b[0] + ": a step or a pick is refused before it moves, nothing sent",
                        n != null && n.toast && b[1].equals(n.res) && m.f.blocked(FeatureId.PICTURE_IRIS, "f2", st) != null
                                && !any(m.hal.log, "SetIrisLevel"));
                ok(c[1] + " iris lock in picture mode " + b[0] + ": the light level stays open",
                        m.f.locked(FeatureId.LAMP, st) == null);
            }
            boolean rs30 = FamilyModels.rs30(c[1]);
            for (int mode : new int[] {10, 9, 1, 29, 35, 27, 38, 39, 24, 40}) {
                m.hal.picMode = mode;
                m.hal.iris = 20;
                MenuState st = m.read();
                org.lumen.menu.ProjectorFeatures.Note l = m.f.locked(FeatureId.PICTURE_IRIS, st);
                if (rs30 && mode == 40) {
                    ok(c[1] + " iris in the RS30 vendor's f/2.0 picture mode 40: greyed with the stock picture mode toast, nothing sent",
                            l != null && l.toast && X50MenuTokens.R_IRIS_PICTURE_MODE.equals(l.res)
                                    && m.f.blocked(FeatureId.PICTURE_IRIS, null, st) != null
                                    && m.f.blocked(FeatureId.PICTURE_IRIS, "f2", st) != null && !any(m.hal.log, "SetIrisLevel")
                                    && "f2".equals(st.get(FeatureId.PICTURE_IRIS)) && m.f.locked(FeatureId.LAMP, st) == null);
                } else {
                    ok(c[1] + " iris in picture mode " + mode + ": open", l == null
                            && m.f.blocked(FeatureId.PICTURE_IRIS, null, st) == null);
                }
            }
        }
        StockLight rs30 = StockLight.of("G0155"), x50 = StockLight.of("G0111");
        ok("irisLock: office and performance on every model, the vendor f/2.0 modes only where the model's stock has them",
                Sequences.irisLock(25, x50) == X50MenuTokens.R_IRIS_OFFICE && Sequences.irisLock(6, x50) == X50MenuTokens.R_IRIS_OFFICE
                        && Sequences.irisLock(5, x50) == X50MenuTokens.R_IRIS_PERFORMANCE && Sequences.irisLock(40, x50) == null
                        && Sequences.irisLock(10, x50) == null && Sequences.irisLock(0, null) == null
                        && Sequences.irisLock(40, rs30) == X50MenuTokens.R_IRIS_PICTURE_MODE
                        && Sequences.irisLock(10, rs30) == null && Sequences.irisLock(40, null) == null);
    }

    static void profiles(File gsi) throws Exception {
        MenuProfile u = profile(gsi, "g0111"), m = profile(gsi, "g0100");
        ok("g0111 profile valid " + u.problems(), u.ok());
        ok("g0100 profile valid " + m.problems(), m.ok());
        ok("g0111 profile is device g0111 / model G0111", "g0111".equals(u.device()) && "G0111".equals(u.model()));
        ok("g0100 profile is device g0100 / model G0100", "g0100".equals(m.device()) && "G0100".equals(m.model()));
        ok("adapter of both profiles = Mt9681Features", u.adapter().endsWith("/Mt9681Features.java") && u.adapter().equals(m.adapter()));
        ok("X50 Ultra: the adapter implements exactly the profile", exact("G0111", u));
        ok("X50 Ultra Max: the adapter implements exactly the profile", exact("G0100", m));
        // but the option Allow lowering brightness at F5.5 and F7: offered where the model reads its units' tables
        java.util.Set<FeatureId> ultra = new java.util.LinkedHashSet<>(u.features());
        ultra.remove(FeatureId.PICTURE_IRIS_LIGHT);
        java.util.Set<FeatureId> max = new java.util.LinkedHashSet<>(m.features());
        ok("X50 Ultra Max profile = the Ultra profile (stock dianamax = dianapro, byte for byte), the iris light where read",
                u.has(FeatureId.PICTURE_IRIS_LIGHT) == StockIrisLight.has("G0111")
                && m.has(FeatureId.PICTURE_IRIS_LIGHT) == StockIrisLight.has("G0100")
                && (StockIrisLight.has("G0100") ? max.remove(FeatureId.PICTURE_IRIS_LIGHT) : true) && max.equals(ultra)
                && m.hints().equals(u.hints()) && m.options(FeatureId.PICTURE_IRIS).equals(u.options(FeatureId.PICTURE_IRIS)));
        for (String[] c : FAMILY) {
            MenuProfile p = profile(gsi, c[0]);
            StockLight l = StockLight.of(c[1]);
            ok(c[1] + ": a StockLight row", l != null && l.models.stream().anyMatch(g -> g.model.equals(c[1]) && g.codename.equals(c[0])));
            if (l == null) continue;   // the light checks below read the row: the FAIL above stands for them
            // x50-picture-stock: the Boost step (support_brightness_boost 2) and the dynamic black level tuning
            // (image_mode_vibrant_correct) on the X50 and TITAN models, neither on the RS30 (athena35ultramax)
            boolean rs30 = FamilyModels.rs30(c[1]);
            List<FeatureId> rows = rs30 ? List.of(FeatureId.LAMP, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_DYNAMIC_BLACK)
                    : List.of(FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING);
            ok(c[1] + ": the profile's light rows = its stock rows " + rows, l.rows().equals(rows) && rows.stream().allMatch(p::has)
                    && p.has(FeatureId.BOOST) != rs30 && p.has(FeatureId.PICTURE_BLACK_TUNING) != rs30 && l.boost != rs30);
            ok(c[1] + ": lamp 1..10, the Boost step 11 where stock has it", p.number(FeatureId.LAMP, "min", -1) == Hal.LIGHT_MIN
                    && p.number(FeatureId.LAMP, "max", -1) == Hal.LIGHT_MAX
                    && (rs30 || p.number(FeatureId.BOOST, "level", -1) == Hal.LIGHT_BOOST));
            ok(c[1] + ": the tuning slider is the stock -40..40", rs30 || p.number(FeatureId.PICTURE_BLACK_TUNING, "min", 0) == Hal.BLACK_TUNING_MIN
                    && p.number(FeatureId.PICTURE_BLACK_TUNING, "max", 0) == Hal.BLACK_TUNING_MAX);
            ok(c[1] + ": iris options = the stock node map order = StockLight", p.options(FeatureId.PICTURE_IRIS).equals(l.irisTokens())
                    && l.irisTokens().equals(FamilyModels.iris(c[1], ATHENA3_ULTRA_MAX, DIANA)));
            List<FeatureId> pic = MenuSpec.of(p).rowsOf(MenuSpec.PICTURE);
            // the Lumen option "Allow lowering brightness at F5.5 and F7" right under the iris where offered
            int mode = p.has(FeatureId.PICTURE_IRIS_LIGHT) ? 3 : 2;
            ok(c[1] + ": the light level, the iris under it, then the picture mode (stock image page order) " + pic,
                    pic.size() > mode && pic.get(0) == FeatureId.LAMP && pic.get(1) == FeatureId.PICTURE_IRIS
                    && (mode == 2 || pic.get(2) == FeatureId.PICTURE_IRIS_LIGHT) && pic.get(mode) == FeatureId.PICTURE_MODE);
            List<FeatureId> pro = new ArrayList<>();
            for (MenuSpec.Group g : MenuSpec.of(p).pages.getOrDefault(FeatureId.PICTURE_SETTINGS, List.of())) pro.addAll(g.rows);
            int db = pro.indexOf(FeatureId.PICTURE_DYNAMIC_BLACK);
            ok(c[1] + ": the picture settings page holds the dynamic black, its tuning right under it " + pro, db > 0
                    && pic.contains(FeatureId.PICTURE_SETTINGS) && !pic.contains(FeatureId.PICTURE_DYNAMIC_BLACK)
                    && (rs30 ? !pro.contains(FeatureId.PICTURE_BLACK_TUNING) : pro.get(db + 1) == FeatureId.PICTURE_BLACK_TUNING));
            ok(c[1] + ": dynamic black hint = stock img_dynamic_black_bit_enhancement_tips", "dynamic_black".equals(p.hints().get(FeatureId.PICTURE_DYNAMIC_BLACK)));
            ok(c[1] + ": the adapter implements exactly the profile", exact(c[1], p));
        }
        // every family model in exactly one row, but a light gap whose stock light data is unread (the Dangbei G0153:
        // its own pq database), which has none (fail closed)
        java.util.Set<String> lit = new java.util.HashSet<>();
        for (String[] c : FamilyModels.of("light")) lit.add(c[0]);
        long unlit = Arrays.stream(org.lumen.hal.GmpfModel.values()).filter(g -> StockLight.of(g.model) == null).count();
        ok("StockLight: every family model in exactly one row, no other (a light gap may have none)",
                Arrays.stream(StockLight.values()).mapToInt(l -> l.models.size()).sum() == org.lumen.hal.GmpfModel.values().length - unlit
                && Arrays.stream(org.lumen.hal.GmpfModel.values()).allMatch(g -> StockLight.of(g.model) == null
                        ? !lit.contains(g.codename) : StockLight.of(g.model).models.contains(g)));
        // lumen-menu v2.1 ids, implemented
        for (FeatureId f : new FeatureId[]{FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V, FeatureId.PICTURE_DYNAMIC_CONTRAST,
                FeatureId.SETTINGS_SLEEP_TIMER, FeatureId.SETTINGS_REMOTE, FeatureId.SETTINGS_LICENCES}) {
            ok("v2.1 id " + f + " on both X50 profiles", u.has(f) && m.has(f));
        }
        ok("nothing pending on either profile", u.pending().isEmpty() && m.pending().isEmpty());
        // the sensor card (apps/core/lumen-sensors) on the For developers page of both profiles
        ok("sensors.panel on both X50 profiles", u.has(FeatureId.SENSORS_PANEL) && m.has(FeatureId.SENSORS_PANEL));
        // cec-core: the shared HDMI-CEC page with the stock signal_setting_control_cec rows (X50Cec), a page of the app
        ok("settings.cec on both X50 profiles and the RS30, a page in the menu", u.has(FeatureId.SETTINGS_CEC) && m.has(FeatureId.SETTINGS_CEC)
                && Mt9681Features.featuresOf("G0111").contains(FeatureId.SETTINGS_CEC)
                && Mt9681Features.featuresOf("G0155").contains(FeatureId.SETTINGS_CEC)
                && Arrays.asList(Mt9681Features.OPENED).contains(FeatureId.SETTINGS_CEC));
        ok("eye options off / follow / rest (stock more_eye_state)", u.options(FeatureId.EYE).equals(List.of("off", "follow", "rest")));
        List<String> pm = ModelMenu.X50.listTokens();
        ok("picture.mode tokens = the X50 tree list in its order, then Dolby Vision Bright and Dark", u.options(FeatureId.PICTURE_MODE).equals(pm)
                && m.options(FeatureId.PICTURE_MODE).equals(pm) && pm.size() == Sequences.PICTURE_MODES.length + 2);
        ok("sound.mode tokens = the X50 tree list in its order", u.options(FeatureId.SOUND_MODE).equals(Arrays.asList(X50MenuTokens.SOUND_TOKENS))
                && X50MenuTokens.SOUND_TOKENS.length == Sequences.SOUND_MODES.length);
        ok("sound.format tokens = stock PCM / Passthrough / Auto", u.options(FeatureId.SOUND_FORMAT).equals(Arrays.asList(X50MenuTokens.FORMAT_TOKENS)));
        for (String o : u.options(FeatureId.SOUND_OUTPUT)) ok("sound.output " + o + " is an X50 kind", X50MenuTokens.outputKind(o) != null);
        ok("game.speed basic / top_speed (stock game level basic / low latency)", u.options(FeatureId.GAME_SPEED).equals(List.of("basic", "top_speed")));
        ok("hints only where the X50 tree has a tipsImg, and the focus tab's remote picture (remote_focus_img_guide, type 52), "
                + "(Full frame to black and Dynamic laser are Store modules with their own rows, 2026-12-12)",
                u.hints().keySet().equals(Set.of(FeatureId.EYE, FeatureId.PICTURE_MODE, FeatureId.KEYSTONE_CURTAIN,
                FeatureId.PROJECTION_REAR, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.FOCUS_GUIDE))
                && "focus_guide_front".equals(u.hints().get(FeatureId.FOCUS_GUIDE)));
        ok("game aspect ratio as stock PICTURE_ASPECT_RATIO (TV 35 like the HDMI row; 21:9 / 32:9 = 5 / 6)", u.gameItems().contains("ar")
                && m.gameItems().contains("ar") && u.gameArWide().equals(java.util.List.of(5, 6)) && m.gameArWide().equals(java.util.List.of(5, 6)));
        ok("game menu on both, long gear = game menu", u.gameMenu() && m.gameMenu() && "game_menu".equals(u.gearLong()));
        // fail closed: a model without a StockLight row has none of the light rows
        for (String model : new String[]{"", null, "g0111", "G0082", "G01110", "h0062", "H0064", "G0112", "G0111X"}) {
            for (FeatureId f : new FeatureId[]{FeatureId.LAMP, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_DYNAMIC_BLACK}) {
                ok("no " + f + " for model " + model, !Mt9681Features.featuresOf(model).contains(f) && !StockLight.has(model, f));
            }
            ok("no StockLight row for model " + model, StockLight.of(model) == null);
        }
        MenuProfile t = profile(gsi, "h0062");
        ok("h0062 profile valid " + t.problems(), t.ok());
        ok("h0062 profile is device h0062 / model H0062, adapter Mt9681Features", "h0062".equals(t.device()) && "H0062".equals(t.model())
                && u.adapter().equals(t.adapter()));
        // stock dianahypro has no (rs232-parental) 通用-家长设置 (general_v2 parental_settings); it has no screen_saver_simple
        // either, but the screensaver rows with Show (Gallery and Photos) are on as on its X50 Ultra twin (2026-12-07)
        java.util.Set<FeatureId> noSaver = new java.util.LinkedHashSet<>(u.features());
        noSaver.remove(FeatureId.SETTINGS_PARENTAL);
        noSaver.add(FeatureId.PICTURE_ANTI_RBE_MODE);         // its picture_anti_rbe_entrance page has the mode (dianapro has not)
        // Turn off Original frame rate in 3D is in both profiles (the unit's real_cinema_mode decides, RealCinema)
        if (!StockIrisLight.has("H0062")) noSaver.remove(FeatureId.PICTURE_IRIS_LIGHT);   // no unit tables read there
        ok("TITAN Noir Pro profile = the Ultra profile but the parent page (stock dianahypro has none), plus the rainbow "
                + "reduction mode; the screensaver rows with Show as on the Ultra",
                new java.util.LinkedHashSet<>(t.features()).equals(noSaver) && t.features().contains(FeatureId.SETTINGS_SCREENSAVER_DELAY)
                && t.features().contains(FeatureId.SETTINGS_SCREENSAVER_SHOW)
                && u.features().contains(FeatureId.SETTINGS_PARENTAL)
                && t.hints().equals(u.hints()) && t.pending().isEmpty());
        ok("TITAN picture.mode tokens = its tree list in its order", t.options(FeatureId.PICTURE_MODE).equals(ModelMenu.TITAN.listTokens()));
        ok("TITAN eye options off / follow / rest (stock more_eye_state)", t.options(FeatureId.EYE).equals(List.of("off", "follow", "rest")));
        MenuProfile tm = profile(gsi, "h0063");
        ok("h0063 profile valid " + tm.problems(), tm.ok());
        ok("h0063 profile is device h0063 / model H0063, adapter Mt9681Features", "h0063".equals(tm.device()) && "H0063".equals(tm.model())
                && u.adapter().equals(tm.adapter()));
        ok("TITAN Noir Max profile = the Pro profile (stock dianahymax = dianahypro, byte for byte)", tm.features().equals(t.features())
                && tm.hints().equals(t.hints()) && tm.pending().isEmpty());
        ok("TITAN Noir Max picture.mode tokens = the TITAN list", tm.options(FeatureId.PICTURE_MODE).equals(ModelMenu.TITAN.listTokens()));
        MenuProfile tn = profile(gsi, "h0061");
        ok("h0061 profile valid " + tn.problems(), tn.ok());
        ok("h0061 profile is device h0061 / model H0061, adapter Mt9681Features", "h0061".equals(tn.device()) && "H0061".equals(tn.model())
                && u.adapter().equals(tn.adapter()));
        ok("TITAN Noir profile = the Pro profile (stock dianahy = dianahypro, byte for byte, the same feature.xml)",
                tn.features().equals(t.features()) && tn.hints().equals(t.hints()) && tn.pending().isEmpty());
        ok("TITAN Noir picture.mode tokens = the TITAN list", tn.options(FeatureId.PICTURE_MODE).equals(ModelMenu.TITAN.listTokens()));
        ok("light rows for G0111 trimmed", Mt9681Features.featuresOf(" G0111 ").contains(FeatureId.LAMP)
                && Mt9681Features.featuresOf(" G0111 ").contains(FeatureId.PICTURE_DYNAMIC_BLACK));
    }

    /**
     * x50-picture-stock: the stock Boost step of the light slider (newsettings BrightnessCell, support_brightness_boost
     * 2) and the dynamic black level tuning (image_mode_vibrant_correct, VibrantCorrectDialog) on the models whose stock
     * has them, nothing of either on the RS30 or a model outside the family table.
     */
    static void boostAndTuning() {
        for (String[] c : FAMILY) {
            boolean has = !FamilyModels.rs30(c[1]);
            Rig r = new Rig(c[1]);
            r.hal.light = 10;
            r.hal.picMode = 9;          // sport: the stock picture settings page opens (PictureSettingsRule)
            r.hal.black = 1;
            r.hal.tuning = 0.01;
            MenuState s = r.read();
            if (!has) {
                ok(c[1] + " read: no Boost, no tuning value, neither read", !s.has(FeatureId.BOOST) && !s.has(FeatureId.PICTURE_BLACK_TUNING)
                        && !any(r.all(), "getLensDispMode") && !any(r.all(), "getVibrantHDRXCoeff"));
                r.clear();
                ok(c[1] + " Boost refused, nothing sent", r.set(FeatureId.BOOST, "on").kind == ResultKind.REFUSED
                        && !any(r.all(), "setLensDispMode") && !any(r.all(), "isImaxVideoPlaying") && !any(r.all(), "setDlpLumensLevel"));
                ok(c[1] + " tuning refused, nothing sent", r.set(FeatureId.PICTURE_BLACK_TUNING, "5").kind == ResultKind.REFUSED
                        && !any(r.all(), "setVibrantHDRXCoeff") && !any(r.all(), "getVibrantHDRXCoeff"));
                continue;
            }
            ok(c[1] + " read: Boost off, level 10, tuning 0.01 * 2000 = 20", "off".equals(s.get(FeatureId.BOOST))
                    && Integer.valueOf(10).equals(s.number(FeatureId.LAMP)) && Integer.valueOf(20).equals(s.number(FeatureId.PICTURE_BLACK_TUNING)));
            // Boost on: two presses past 10 in the menu, then the stock startBoostMode
            r.clear();
            Result x = r.set(FeatureId.BOOST, "on");
            int a = r.hal.log.indexOf("setLensDispMode(1)"), b = r.hal.log.indexOf("setDlpLumensLevel(11)");
            ok(c[1] + " Boost on = IMAX check, 151(1), 6(11), read back on", x.kind == ResultKind.DONE
                    && r.hal.log.indexOf("isImaxVideoPlaying()") >= 0 && r.hal.log.indexOf("isImaxVideoPlaying()") < a && a < b
                    && "on".equals(x.after.get(FeatureId.BOOST)) && !x.after.has(FeatureId.LAMP));
            ok(c[1] + " read under Boost: on, no level number", "on".equals(r.read().get(FeatureId.BOOST)) && !r.read().has(FeatureId.LAMP));
            r.clear();
            x = r.set(FeatureId.BOOST, "off");
            a = r.hal.log.indexOf("setLensDispMode(0)");
            b = r.hal.log.indexOf("setDlpLumensLevel(10)");
            ok(c[1] + " Boost off = 151(0), 6(10), read back off at 10, no IMAX check", x.kind == ResultKind.DONE && a >= 0 && a < b
                    && !any(r.hal.log, "isImaxVideoPlaying") && "off".equals(x.after.get(FeatureId.BOOST))
                    && Integer.valueOf(10).equals(x.after.number(FeatureId.LAMP)));
            // the stock refusals: 3D on (both ways), an IMAX video when switching on; nothing sent
            r.td.format = ThreeDHal.FORMAT_SBS;
            r.clear();
            x = r.set(FeatureId.BOOST, "on");
            ok(c[1] + " Boost in 3D refused with the stock note, nothing sent", x.kind == ResultKind.REFUSED
                    && X50MenuTokens.R_BOOST_3D.equals(x.reason) && !any(r.hal.log, "setLensDispMode") && !any(r.hal.log, "setDlpLumensLevel"));
            r.hal.lensDisp = Hal.LENS_DISP_BOOST;
            r.hal.light = 11;
            r.clear();
            x = r.set(FeatureId.BOOST, "off");
            ok(c[1] + " leaving Boost in 3D refused too (stock checks 3D both ways)", x.kind == ResultKind.REFUSED
                    && X50MenuTokens.R_BOOST_3D.equals(x.reason) && !any(r.hal.log, "setLensDispMode"));
            r.td.format = ThreeDHal.FORMAT_OFF;
            r.hal.imax = true;
            r.clear();
            x = r.set(FeatureId.BOOST, "off");
            ok(c[1] + " leaving Boost during an IMAX video: allowed (stock checks IMAX only to switch on)", x.kind == ResultKind.DONE
                    && r.hal.log.contains("setLensDispMode(0)") && !any(r.hal.log, "isImaxVideoPlaying"));
            r.clear();
            x = r.set(FeatureId.BOOST, "on");
            ok(c[1] + " Boost during an IMAX video refused with the stock note, nothing sent", x.kind == ResultKind.REFUSED
                    && X50MenuTokens.R_BOOST_IMAX.equals(x.reason) && !any(r.hal.log, "setLensDispMode") && !any(r.hal.log, "setDlpLumensLevel"));
            r.hal.imax = false;
            // the tuning slider: each step sent as stock (step / 2000), read back; outside -40..40 nothing
            r.clear();
            x = r.set(FeatureId.PICTURE_BLACK_TUNING, "-12");
            ok(c[1] + " tuning -12 = 193(-0.006), read back", x.kind == ResultKind.DONE && r.hal.log.contains("setVibrantHDRXCoeff(-0.006)")
                    && Integer.valueOf(-12).equals(x.after.number(FeatureId.PICTURE_BLACK_TUNING)));
            r.clear();
            r.hal.tuningTakes = false;
            x = r.set(FeatureId.PICTURE_BLACK_TUNING, "7");
            ok(c[1] + " tuning 7 the vendor does not keep: failed, the slider shows the kept -12", x.kind == ResultKind.FAILED
                    && r.hal.log.contains("setVibrantHDRXCoeff(0.0035)") && Integer.valueOf(-12).equals(x.after.number(FeatureId.PICTURE_BLACK_TUNING)));
            r.hal.tuningTakes = true;
            for (String bad : new String[]{"41", "-41", "x"}) {
                r.clear();
                x = r.set(FeatureId.PICTURE_BLACK_TUNING, bad);
                ok(c[1] + " tuning " + bad + " failed, nothing sent", x.kind == ResultKind.FAILED && !any(r.hal.log, "setVibrantHDRXCoeff"));
            }
            // a row of the stock picture settings page: refused with the page in the AI and performance modes
            ok(c[1] + " tuning is on the picture settings page", PictureSettingsRule.onPage(X50ProPictureRows.PICTURE_PAGES, FeatureId.PICTURE_BLACK_TUNING));
            int[] pageModes = {10, 5};
            String[] pageWhy = {PictureSettingsRule.NOTE_AI, PictureSettingsRule.NOTE_PERFORMANCE};
            for (int i = 0; i < pageModes.length; i++) {
                r.hal.picMode = pageModes[i];
                r.clear();
                x = r.set(FeatureId.PICTURE_BLACK_TUNING, "4");
                ok(c[1] + " tuning in mode " + pageModes[i] + ": refused " + pageWhy[i] + ", nothing sent", x.kind == ResultKind.REFUSED
                        && pageWhy[i].equals(x.reason) && !any(r.hal.log, "setVibrantHDRXCoeff"));
            }
            r.hal.picMode = 9;
            // gone while the dynamic black is off (stock PictureFactory: vibrant_correct GONE at type 0), shown again
            r.hal.black = 0;
            r.clear();
            s = r.read();
            ok(c[1] + " dynamic black off: the tuning row hidden, not read", s.hidden(FeatureId.PICTURE_BLACK_TUNING)
                    && !s.has(FeatureId.PICTURE_BLACK_TUNING) && !any(r.hal.log, "getVibrantHDRXCoeff"));
            r.clear();
            ok(c[1] + " dynamic black off: a tuning step refused, nothing sent", r.set(FeatureId.PICTURE_BLACK_TUNING, "3").kind
                    == ResultKind.REFUSED && !any(r.hal.log, "setVibrantHDRXCoeff"));
            r.clear();
            x = r.set(FeatureId.PICTURE_DYNAMIC_BLACK, "on");
            ok(c[1] + " dynamic black on: the tuning row back with its value", x.kind == ResultKind.DONE
                    && !x.after.hidden(FeatureId.PICTURE_BLACK_TUNING) && Integer.valueOf(-12).equals(x.after.number(FeatureId.PICTURE_BLACK_TUNING)));
        }
        for (String model : new String[]{"", "G0082", "g0111"}) {
            Rig n = new Rig(model);
            n.read();
            n.clear();
            ok("model " + model + ": Boost and tuning refused, nothing read or sent", n.set(FeatureId.BOOST, "on").kind == ResultKind.REFUSED
                    && n.set(FeatureId.PICTURE_BLACK_TUNING, "1").kind == ResultKind.REFUSED && !any(n.all(), "setLensDispMode")
                    && !any(n.all(), "VibrantHDRXCoeff") && !any(n.all(), "isImaxVideoPlaying"));
        }
    }

    /**
     * The light rows on every family model (StockLight) and on none other: read and sent on the Ultra Max, the RS30 and
     * the TITANs as on the Ultra, the Boost read 152 only where the stock reads it, nothing on a model without a row.
     */
    static void stockLight() {
        for (String[] c : FAMILY) {
            Rig r = new Rig(c[1]);
            String[] stop = FamilyModels.irisStops(FamilyModels.iris(c[1], ATHENA3_ULTRA_MAX, DIANA));
            r.hal.light = 7;
            r.hal.iris = X50MenuTokens.irisValue(stop[0]);
            MenuState s = r.read();
            boolean boost = !FamilyModels.rs30(c[1]);
            ok(c[1] + " read: lamp from DisplayManager 7, iris and dynamic black read", "7".equals(s.get(FeatureId.LAMP))
                    && stop[0].equals(s.get(FeatureId.PICTURE_IRIS)) && s.has(FeatureId.PICTURE_DYNAMIC_BLACK)
                    && r.hal.log.contains("GetIrisLevel()"));
            ok(c[1] + " read: the Boost read 152 only where the stock reads it (" + boost + ")", any(r.all(), "getLensDispMode") == boost);
            r.clear();
            Result x = r.set(FeatureId.LAMP, "5");
            ok(c[1] + " lamp 5: 6(5), read back", x.kind == ResultKind.DONE && r.hal.log.contains("setDlpLumensLevel(5)")
                    && "5".equals(x.after.get(FeatureId.LAMP)) && any(r.hal.log, "getLensDispMode") == boost);
            r.clear();
            r.hal.lensDisp = Hal.LENS_DISP_BOOST;
            x = r.set(FeatureId.LAMP, "6");
            if (boost) {
                ok(c[1] + " lamp under a stock Boost: refused with the stock word, no 6", x.kind == ResultKind.REFUSED
                        && X50MenuTokens.R_BOOST.equals(x.reason) && !any(r.hal.log, "setDlpLumensLevel"));
                ok(c[1] + " read under a stock Boost: no lamp number invented", !r.read().has(FeatureId.LAMP));
            } else {
                ok(c[1] + " lamp: a 152 value means nothing on a model without the Boost, 6(6) sent, 152 never read",
                        x.kind == ResultKind.DONE && r.hal.log.contains("setDlpLumensLevel(6)") && !any(r.hal.log, "getLensDispMode"));
                ok(c[1] + " read with a 152 value: the level as read", "6".equals(r.read().get(FeatureId.LAMP)));
            }
            r.hal.lensDisp = 0;
            r.hal.picMode = 9;  // sport: the stock picture settings page opens (PictureSettingsRule), AI refuses its rows
            r.clear();
            x = r.set(FeatureId.PICTURE_DYNAMIC_BLACK, "on");
            ok(c[1] + " dynamic black on = 172(1), read back", x.kind == ResultKind.DONE && any(r.hal.log, "setDynamicBlackType"));
        }
        // the RS30 at its factory iris (pq settings_default aperture_f_num 0 = dynamic): stock DisplayMutexManager and the
        // vendor interceptor hold the light level until the iris is fixed, the slider says why, the iris row frees it
        Rig rs = new Rig("G0155");
        rs.hal.iris = 0;
        rs.hal.light = 10;
        rs.hal.picMode = 10;
        rs.clear();
        Result held = rs.set(FeatureId.LAMP, "6");
        ok("G0155 at the factory dynamic iris: the light level refused with the stock note, nothing sent",
                held.kind == ResultKind.REFUSED && "lumen_m_iris_lamp_dynamic".equals(held.reason)
                        && !any(rs.hal.log, "setDlpLumensLevel") && "10".equals(held.after.get(FeatureId.LAMP)));
        ok("G0155: the read state shows the dynamic iris, the slider's IrisRule note comes from it",
                "dynamic".equals(rs.read().get(FeatureId.PICTURE_IRIS))
                        && "lumen_m_iris_lamp_dynamic".equals(org.lumen.menu.IrisRule.heldNote("dynamic")));
        rs.clear();
        Result fixed = rs.set(FeatureId.PICTURE_IRIS, "f2");
        ok("G0155: iris f/2.0 = 199(20), read back", fixed.kind == ResultKind.DONE && rs.hal.log.contains("SetIrisLevel(20)")
                && "f2".equals(fixed.after.get(FeatureId.PICTURE_IRIS)));
        rs.clear();
        Result freed = rs.set(FeatureId.LAMP, "6");
        ok("G0155 at f/2.0: light level 6 = 6(6), read back, no 152", freed.kind == ResultKind.DONE
                && rs.hal.log.contains("setDlpLumensLevel(6)") && "6".equals(freed.after.get(FeatureId.LAMP))
                && !any(rs.hal.log, "getLensDispMode"));
        rs.hal.iris = 55;
        rs.clear();
        held = rs.set(FeatureId.LAMP, "7");
        ok("G0155 at f/5.5: the light level refused with the stock held note", held.kind == ResultKind.REFUSED
                && "lumen_m_iris_lamp_held".equals(held.reason) && !any(rs.hal.log, "setDlpLumensLevel"));
        for (String model : new String[]{"", "G0082", "g0111", "H0064"}) {
            Rig n = new Rig(model);
            MenuState s = n.read();
            ok("model " + model + " read: no lamp, iris or dynamic black value", !s.has(FeatureId.LAMP) && !s.has(FeatureId.PICTURE_IRIS)
                    && !s.has(FeatureId.PICTURE_DYNAMIC_BLACK));
            ok("model " + model + " read: no light, boost, iris or dynamic black call", !any(n.all(), "getDlpLumensLevel")
                    && !any(n.all(), "getLensDispMode") && !any(n.all(), "GetIrisLevel") && !any(n.all(), "getDynamicBlackType"));
            n.clear();
            ok("model " + model + " lamp set refused, nothing sent", n.set(FeatureId.LAMP, "5").kind == ResultKind.REFUSED
                    && !any(n.all(), "setDlpLumensLevel") && !any(n.all(), "getLensDispMode"));
            ok("model " + model + " dynamic black set refused, nothing sent", n.set(FeatureId.PICTURE_DYNAMIC_BLACK, "on").kind
                    == ResultKind.REFUSED && !any(n.all(), "setDynamicBlackType"));
        }
        Rig u = new Rig("G0111");
        u.clear();
        ok("lamp 11 (a Boost step) refused as a bad value", u.set(FeatureId.LAMP, "11").kind == ResultKind.FAILED && !any(u.hal.log, "setDlpLumensLevel"));
        ok("lamp 0 refused as a bad value", u.set(FeatureId.LAMP, "0").kind == ResultKind.FAILED && !any(u.hal.log, "setDlpLumensLevel"));
    }

    /**
     * x50-iris: the stock iris row (tree nodes picture_iris_ring_adjustment_diana / _athena3ultramax) on GmTvManager
     * 199 / 200, the values of the tree map, every pick read back, where the model's stock has it (StockLight), the
     * stock light level refusal while the iris reads dynamic, f/5.5 or f/7.0 (IrisRule) and the stock iris refusals by
     * picture mode (SettingMutexManager: office and performance, the RS30 vendor: only f/2.0 in 5, 25, 40).
     */
    static void iris() {
        String[] tokens = {"dynamic", "f2", "f3", "f4", "f5_5", "f7"};
        int[] wire = {0, 20, 30, 40, 55, 70};
        ok("iris tokens = the stock tree map order, then the single iris' f/3.5 and f/5.0", Arrays.equals(X50MenuTokens.IRIS_TOKENS,
                new String[] {"dynamic", "f2", "f3", "f4", "f5_5", "f7", "f3_5", "f5"})
                && Arrays.equals(Sequences.IRIS_LEVELS, new int[] {0, 20, 30, 40, 55, 70, 35, 50}));
        // g0170: the RS30 Ultra's single iris (picture_iris_ring_adjustment_athena3: 20, 35, 50, 0 in that order), only
        // its own four values go out, f/5.0 holds the light level as stock does
        Rig ru = new Rig("G0170");
        ok("RS30 Ultra iris options = the athena3 map order", ru.f.implemented().contains(FeatureId.PICTURE_IRIS)
                && Arrays.equals(X50MenuTokens.IRIS_ATHENA3, new String[] {"f2", "f3_5", "f5", "dynamic"}));
        String[] single = {"f2", "f3_5", "f5", "dynamic"};
        int[] singleWire = {20, 35, 50, 0};
        for (int i = 0; i < single.length; i++) {
            ru.clear();
            Result rs = ru.set(FeatureId.PICTURE_IRIS, single[i]);
            ok("RS30 Ultra iris " + single[i] + " = SetIrisLevel(" + singleWire[i] + "), read back", rs.kind == ResultKind.DONE
                    && ru.hal.log.contains("SetIrisLevel(" + singleWire[i] + ")") && single[i].equals(rs.after.get(FeatureId.PICTURE_IRIS)));
        }
        for (String other : new String[] {"f3", "f4", "f5_5", "f7"}) {
            ru.clear();
            ok("RS30 Ultra iris " + other + " (another model's stop) sends nothing", ru.set(FeatureId.PICTURE_IRIS, other).kind
                    == ResultKind.FAILED && !any(ru.hal.log, "SetIrisLevel"));
        }
        ru.hal.iris = 50;
        ru.clear();
        Result rh = ru.set(FeatureId.LAMP, "4");
        ok("RS30 Ultra lamp under iris f5: refused lumen_m_iris_lamp_held, no 6", rh.kind == ResultKind.REFUSED
                && "lumen_m_iris_lamp_held".equals(rh.reason) && !any(ru.hal.log, "setDlpLumensLevel"));
        ru.hal.iris = 35;
        ru.clear();
        ok("RS30 Ultra lamp under iris f3_5: sent", ru.set(FeatureId.LAMP, "4").kind == ResultKind.DONE
                && ru.hal.log.contains("setDlpLumensLevel(4)"));
        Rig u = new Rig("G0111");
        ok("Ultra implements the iris", u.f.implemented().contains(FeatureId.PICTURE_IRIS));
        for (int i = 0; i < wire.length; i++) {
            u.hal.iris = wire[i];
            u.clear();
            MenuState s = u.read();
            ok("iris read " + wire[i] + " = " + tokens[i] + " (GetIrisLevel)", tokens[i].equals(s.get(FeatureId.PICTURE_IRIS))
                    && u.hal.log.contains("GetIrisLevel()"));
        }
        u.hal.iris = 22;
        ok("iris read of a value outside the stock map: no value invented", !u.read().has(FeatureId.PICTURE_IRIS));
        u.hal.iris = 20;
        for (int i = 0; i < wire.length; i++) {
            u.clear();
            Result r = u.set(FeatureId.PICTURE_IRIS, tokens[i]);
            int set = u.hal.log.indexOf("SetIrisLevel(" + wire[i] + ")");
            ok("iris " + tokens[i] + " = SetIrisLevel(" + wire[i] + ") then GetIrisLevel, read back", r.kind == ResultKind.DONE
                    && set >= 0 && u.hal.log.subList(set, u.hal.log.size()).contains("GetIrisLevel()") && tokens[i].equals(r.after.get(FeatureId.PICTURE_IRIS))
                    && u.hal.log.stream().filter(l -> l.startsWith("SetIrisLevel(")).count() == 1);
        }
        u.hal.iris = 30;
        u.hal.irisTakes = false;
        u.clear();
        Result r = u.set(FeatureId.PICTURE_IRIS, "f7");
        ok("iris refused by the vendor: failed, the row shows the read-back", r.kind == ResultKind.FAILED
                && u.hal.log.contains("SetIrisLevel(70)") && "f3".equals(r.after.get(FeatureId.PICTURE_IRIS)));
        u.hal.irisTakes = true;
        u.clear();
        ok("iris token outside the profile sends nothing", u.set(FeatureId.PICTURE_IRIS, "f5").kind == ResultKind.FAILED
                && !any(u.hal.log, "SetIrisLevel"));
        // the light level and the iris (stock DisplayMutexManager.setDlpLumenLevel, IrisRule)
        String[][] held = {{"dynamic", "lumen_m_iris_lamp_dynamic"}, {"f5_5", "lumen_m_iris_lamp_held"}, {"f7", "lumen_m_iris_lamp_held"}};
        for (String[] h : held) {
            u.hal.iris = X50MenuTokens.irisValue(h[0]);
            u.clear();
            r = u.set(FeatureId.LAMP, "4");
            ok("lamp under iris " + h[0] + ": refused " + h[1] + ", no 6", r.kind == ResultKind.REFUSED && h[1].equals(r.reason)
                    && !any(u.hal.log, "setDlpLumensLevel"));
        }
        for (String free : new String[] {"f2", "f3", "f4"}) {
            u.hal.iris = X50MenuTokens.irisValue(free);
            u.clear();
            r = u.set(FeatureId.LAMP, "4");
            ok("lamp under iris " + free + ": sent", r.kind == ResultKind.DONE && u.hal.log.contains("setDlpLumensLevel(4)"));
        }
        u.hal.iris = 22;
        u.clear();
        ok("lamp under an iris read outside the stock map: sent (nothing invented)", u.set(FeatureId.LAMP, "4").kind == ResultKind.DONE);
        // stock SettingMutexManager: no iris in the office (6, 25) or performance (5) picture mode, nothing sent
        String[][] byMode = {{"25", X50MenuTokens.R_IRIS_OFFICE}, {"6", X50MenuTokens.R_IRIS_OFFICE},
                {"5", X50MenuTokens.R_IRIS_PERFORMANCE}};
        for (String[] c : FAMILY) {
            Rig m = new Rig(c[1]);
            String[] stop = FamilyModels.irisStops(FamilyModels.iris(c[1], ATHENA3_ULTRA_MAX, DIANA));
            int read = X50MenuTokens.irisValue(stop[0]), set = X50MenuTokens.irisValue(stop[1]);
            for (String[] b : byMode) {
                m.hal.picMode = Integer.parseInt(b[0]);
                m.hal.iris = read;
                for (String t : new String[] {"f2", stop[1], "dynamic"}) {
                    m.clear();
                    r = m.set(FeatureId.PICTURE_IRIS, t);
                    ok(c[1] + " iris " + t + " in picture mode " + b[0] + ": refused " + b[1] + ", nothing sent", r.kind == ResultKind.REFUSED
                            && b[1].equals(r.reason) && !any(m.hal.log, "SetIrisLevel") && stop[0].equals(r.after.get(FeatureId.PICTURE_IRIS)));
                }
            }
            for (int mode : new int[] {10, 9, 1, 29, 35, 27, 38, 39, 24, 40}) {
                m.hal.picMode = mode;
                m.hal.iris = read;
                m.clear();
                r = m.set(FeatureId.PICTURE_IRIS, "f2");
                ok(c[1] + " iris f2 in picture mode " + mode + ": sent", r.kind == ResultKind.DONE && m.hal.log.contains("SetIrisLevel(20)"));
                m.hal.iris = read;
                m.clear();
                r = m.set(FeatureId.PICTURE_IRIS, stop[1]);
                boolean rs30Bright = FamilyModels.rs30(c[1]) && mode == 40;
                ok(c[1] + " iris " + stop[1] + " in picture mode " + mode + (rs30Bright ? ": refused, the RS30 vendor takes only f/2.0" : ": sent"),
                        rs30Bright ? r.kind == ResultKind.REFUSED && X50MenuTokens.R_IRIS_PICTURE_MODE.equals(r.reason)
                                && !any(m.hal.log, "SetIrisLevel") : r.kind == ResultKind.DONE && m.hal.log.contains("SetIrisLevel(" + set + ")"));
            }
        }
        ok("irisRefusal: stock ids only (6, 25 office, 5 performance), the RS30 rule from its StockLight row",
                Sequences.irisRefusal(25, 20, StockLight.X50) == X50MenuTokens.R_IRIS_OFFICE
                        && Sequences.irisRefusal(5, 20, null) == X50MenuTokens.R_IRIS_PERFORMANCE
                        && Sequences.irisRefusal(40, 30, StockLight.RS30_IRIS) == X50MenuTokens.R_IRIS_PICTURE_MODE
                        && Sequences.irisRefusal(40, 20, StockLight.RS30_IRIS) == null
                        && Sequences.irisRefusal(40, 30, StockLight.X50) == null
                        && Sequences.irisRefusal(10, 0, StockLight.RS30_IRIS) == null);
        // a model without a StockLight row: not implemented, not read, refused
        for (String model : new String[] {"", "G0082", "H0064", "g0155"}) {
            Rig m = new Rig(model);
            ok(model + ": no iris feature", !m.f.implemented().contains(FeatureId.PICTURE_IRIS));
            MenuState s = m.read();
            ok(model + ": no iris read", !s.has(FeatureId.PICTURE_IRIS) && !any(m.hal.log, "GetIrisLevel"));
            m.clear();
            ok(model + ": iris set refused, nothing sent", m.set(FeatureId.PICTURE_IRIS, "f2").kind == ResultKind.REFUSED
                    && !any(m.hal.log, "SetIrisLevel") && !any(m.hal.log, "GetIrisLevel"));
        }
    }

    /** the profile features the X50 adapter serves: all but the module screens the menu opens itself */
    /**
     * 3D (quick-3d-x50): each family model's stock options (X50ThreeD.options = its profile), the read-back as stock
     * get3dModeToResult, every mode sent as stock (22 enable3D 1..4, 23 enable3DTo2D 2 | 3) and read back after the
     * vendor's black frame, the stock refusal list in its order with the stock notes and nothing sent, Off never refused
     * (no refusal read either, on every model), the end-of-video watch, no 3D on a model outside the family table.
     */
    static void threeD(File gsi) throws Exception {
        List<String> six = List.of("off", "sbs", "tb", "sbs_2d", "tb_2d", "frame_packing");
        List<String> five = List.of("off", "sbs", "tb", "sbs_2d", "tb_2d");
        for (String[] c : FAMILY) {
            MenuProfile p = profile(gsi, c[0]);
            List<String> want = FamilyModels.rs30(c[1]) ? five : six;
            ok(c[1] + ": 3D options = its stock tree = X50ThreeD.options", want.equals(p.options(FeatureId.PICTURE_3D))
                    && want.equals(X50ThreeD.options(c[1])) && Mt9681Features.featuresOf(c[1]).contains(FeatureId.PICTURE_3D));
            List<FeatureId> pic = MenuSpec.of(p).rowsOf(MenuSpec.PICTURE);
            int at = pic.indexOf(FeatureId.PICTURE_3D);
            List<FeatureId> more = new ArrayList<>(List.of(FeatureId.PICTURE_3D));
            for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_DBLE_OFF_3D, FeatureId.PICTURE_NATIVE_FPS_OFF_3D,
                    FeatureId.PICTURE_ANTI_RBE_OFF_3D, FeatureId.PICTURE_STYLE_FILTER, FeatureId.PICTURE_ANTI_RBE,
                    FeatureId.PICTURE_ANTI_RBE_MODE}) {
                if (p.has(f)) more.add(f);
            }
            more.addAll(List.of(FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT));
            ok(c[1] + ": 3D opens the stock More group (then Lumen's Turn off DBLE, Turn off Original frame rate and Turn"
                    + " off rainbow reduction in 3D under it, style filter, anti-RBE and its TITAN mode), the HDMI rows after it "
                    + pic, at > 0
                    && pic.get(at - 1) == FeatureId.PICTURE_RESET_ALL && pic.subList(at, pic.size()).equals(more));
            ok(c[1] + ": Turn off rainbow reduction in 3D exactly where the profile and the adapter have rainbow reduction",
                    p.has(FeatureId.PICTURE_ANTI_RBE_OFF_3D) == p.has(FeatureId.PICTURE_ANTI_RBE)
                    && Mt9681Features.featuresOf(c[1]).contains(FeatureId.PICTURE_ANTI_RBE_OFF_3D)
                    == Mt9681Features.featuresOf(c[1]).contains(FeatureId.PICTURE_ANTI_RBE));
            boolean original = p.options(FeatureId.PICTURE_MEMC).contains("original");
            ok(c[1] + ": Turn off Original frame rate in 3D exactly where motion compensation offers the original frame",
                    p.has(FeatureId.PICTURE_NATIVE_FPS_OFF_3D) == original
                    && original == ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(c[1])));
        }
        for (String other : new String[]{"G0082", "", " G0111x", null}) {
            ok("no 3D on model " + other, X50ThreeD.options(other).isEmpty() && !Mt9681Features.featuresOf(other).contains(FeatureId.PICTURE_3D));
        }
        ok("model name trimmed as the other model tables", X50ThreeD.options(" G0111 ").equals(six));
        ok("BASE has no 3D", !Arrays.asList(Mt9681Features.BASE).contains(FeatureId.PICTURE_3D));

        // read-back (24 / 25) = stock get3dModeToResult
        Rig u = new Rig("G0111");
        Object[][] reads = {{1, false, "off"}, {1, true, "off"}, {2, false, "sbs"}, {3, false, "tb"}, {2, true, "sbs_2d"},
                {3, true, "tb_2d"}, {4, false, "frame_packing"}, {4, true, "frame_packing"}, {6, false, "off"}, {0, true, "off"}};
        for (Object[] r : reads) {
            u.td.format = (Integer) r[0];
            u.td.to2d = (Boolean) r[1];
            u.clear();
            MenuState s = u.read();
            ok("3D read " + r[0] + (((Boolean) r[1]) ? " to 2D" : "") + " = " + r[2], r[2].equals(s.get(FeatureId.PICTURE_3D))
                    && u.td.log.containsAll(List.of("getCurrent3DFormat()", "is3DTo2DEnabled()")) && !u.td.sent());
            u.host.timers.clear();
            u.host.delays.clear();
        }
        u.td.readFails = true;
        u.td.format = 2;
        ok("3D read failing: no value invented", !u.read().has(FeatureId.PICTURE_3D));
        u.td.readFails = false;
        u.host.timers.clear();
        u.host.delays.clear();
        Rig rs = new Rig("G0155");
        rs.td.format = 4;
        ok("RS30 reading frame packing (not in its tree): no value", !rs.read().has(FeatureId.PICTURE_3D));

        // every mode as stock sends it, read back only after the vendor's black frame
        String[][] sends = {{"sbs", "enable3D(2)"}, {"tb", "enable3D(3)"}, {"frame_packing", "enable3D(4)"},
                {"sbs_2d", "enable3DTo2D(2)"}, {"tb_2d", "enable3DTo2D(3)"}, {"off", "enable3D(1)"}};
        for (String[] m : sends) {
            u.td.video = true;
            u.clear();
            u.host.timers.clear();
            u.host.delays.clear();
            Set3d r = u.set3d(m[0]);
            ok("3D " + m[0] + " = " + m[1] + " once, no answer before the read-back " + X50ThreeD.READBACK_DELAY_MS + " ms later",
                    r.now == null && r.delays.equals(List.of(X50ThreeD.READBACK_DELAY_MS)) && u.td.log.contains(m[1])
                            && u.td.log.stream().filter(l -> l.startsWith("enable3D")).count() == 1);
            int sent = u.td.log.indexOf(m[1]);
            ok("3D " + m[0] + ": done, the row reads the mode back after the send", r.answers == 1 && r.later != null
                    && r.later.kind == ResultKind.DONE && m[0].equals(r.later.after.get(FeatureId.PICTURE_3D))
                    && u.td.log.subList(sent, u.td.log.size()).contains("getCurrent3DFormat()"));
        }
        ok("3D read-back delay = the Z9X one (1.5 s)", X50ThreeD.READBACK_DELAY_MS == 1_500);
        ok("3D watch interval = the Z9X one (5 s)", org.lumen.menu.ThreeDMode.WATCH_MS == 5_000);
        u.td.format = 1;
        u.td.takes = false;
        u.clear();
        Set3d nt = u.set3d("tb");
        ok("3D refused by the vendor: failed, the row shows the read-back", nt.later != null && nt.later.kind == ResultKind.FAILED
                && u.td.log.contains("enable3D(3)") && "off".equals(nt.later.after.get(FeatureId.PICTURE_3D)));
        u.td.takes = true;
        u.clear();
        Set3d bad = u.set3d("side");
        ok("3D token outside the profile sends nothing", bad.later != null && bad.later.kind == ResultKind.FAILED && !u.td.sent());
        rs.clear();
        rs.td.format = 1;
        Set3d fp = rs.set3d("frame_packing");
        ok("RS30: frame packing (not in its tree) sends nothing", fp.later != null && fp.later.kind == ResultKind.FAILED && !rs.td.sent());

        // the stock refusal list (PictureRepository.setImage3D), in its order, nothing sent
        String[][] rules = {{"picture", X50ThreeD.R_GAME}, {"game", X50ThreeD.R_GAME}, {"video", X50ThreeD.R_NO_VIDEO},
                {"4k", X50ThreeD.R_4K}, {"hdr", X50ThreeD.R_HDR}, {"timing", X50ThreeD.R_HIGH_FPS}, {"hdmi120", X50ThreeD.R_HDMI_120}};
        for (String model : new String[]{"G0111", "G0155", "H0062"}) {
            for (int k = 0; k < rules.length; k++) {
                Rig r = new Rig(model);
                for (int j = k; j < rules.length; j++) breakRule(r.td, rules[j][0]);   // this rule and every later one
                r.clear();
                Set3d s = r.set3d("tb");
                ok(model + " 3D refused by rule " + rules[k][0] + " first: " + rules[k][1] + " titled 3D Settings, at once, nothing sent",
                        s.now != null && s.now.kind == ResultKind.REFUSED && rules[k][1].equals(s.now.reason) && s.now.note != null
                                && ("@" + X50ThreeD.TITLE).equals(s.now.note.title) && s.answers == 1 && !r.td.sent()
                                && s.delays.isEmpty());
            }
            for (String[] rule : rules) {
                Rig one = new Rig(model);
                breakRule(one.td, rule[0]);
                Set3d s = one.set3d("sbs");
                ok(model + " 3D refused by rule " + rule[0] + " alone: " + rule[1], s.now != null && rule[1].equals(s.now.reason)
                        && !one.td.sent());
            }
            Rig r = new Rig(model);
            for (String[] rule : rules) breakRule(r.td, rule[0]);
            r.clear();
            Set3d off = r.set3d("off");
            ok(model + " 3D Off with every rule broken: sent, no refusal read", off.now == null && r.td.log.contains("enable3D(1)")
                    && !any(r.td.log, "isVideoPlaying") && !any(r.td.log, "getGameModeProp") && !any(r.td.log, "getHdrType")
                    && off.later != null && off.later.kind == ResultKind.DONE);
        }
        Rig ok3 = new Rig("G0111");
        ok3.td.source = HdmiHal.SOURCE_HDMI1;
        ok3.td.hdmiFps = ThreeDHal.HDMI_120_CENTI;
        Set3d s95 = ok3.set3d("sbs");
        ok("HDMI at exactly 95 Hz (stock: above 9500) is not refused", s95.now == null && ok3.td.log.contains("enable3D(2)"));
        Rig media = new Rig("G0111");
        media.td.source = HdmiHal.SOURCE_MEDIA;
        media.td.hdmiFps = 12000;
        Set3d sm = media.set3d("sbs");
        ok("off HDMI the HDMI frame rate is not read and does not refuse", sm.now == null && !any(media.td.log, "getHdmiInfo")
                && media.td.log.contains("enable3D(2)"));
        Rig failing = new Rig("G0111");
        failing.td.readFails = true;
        ok("a refusal read that fails skips its rule (as the Z9X)", X50ThreeD.refusal(org.lumen.menu.ThreeDMode.TB,
                X50ThreeD.readIn(failing.td)) == null);
        ok("stock notes: picture mode 4 and game three_d_game_mode_tip, no video, 4K, HDR, high frame rate output hz120_not_3d,"
                + " HDMI 120 Hz hight_not_3d, titled 3D Settings", X50ThreeD.R_GAME.equals("lumen_m_3d_game")
                && X50ThreeD.R_NO_VIDEO.equals("lumen_m_3d_no_video") && X50ThreeD.R_4K.equals("lumen_m_3d_4k")
                && X50ThreeD.R_HDR.equals("lumen_m_3d_hdr") && X50ThreeD.R_HIGH_FPS.equals("lumen_m_3d_120hz")
                && X50ThreeD.R_HDMI_120.equals("lumen_m_3d_high_fps") && X50ThreeD.TITLE.equals("lumen_m_3d_title"));
        String en3d = new String(Files.readAllBytes(new File(gsi, "apps/core/lumen-menu/res/values/lumen_strings_3d.xml").toPath()), StandardCharsets.UTF_8);
        for (String n : new String[]{X50ThreeD.R_GAME, X50ThreeD.R_NO_VIDEO, X50ThreeD.R_4K, X50ThreeD.R_HDR, X50ThreeD.R_HIGH_FPS,
                X50ThreeD.R_HDMI_120, X50ThreeD.TITLE}) {
            ok("lumen-menu has the string " + n, en3d.contains("<string name=\"" + n + "\">"));
        }
        ok("stock values: picture mode 4, game running 0, HDMI 120 above 9500, high frame rate timing 4, SDR 0",
                X50ThreeD.PICTURE_MODE_NO_3D == 4 && X50ThreeD.GAME_RUNNING == 0 && ThreeDHal.HDMI_120_CENTI == 9500
                        && ThreeDHal.TIMING_HIGH_FPS == 4 && ThreeDHal.HDR_SDR == 0);
        X50ThreeD.In mediaFast = new X50ThreeD.In();
        mediaFast.source = HdmiHal.SOURCE_MEDIA;
        mediaFast.hdmiFrameRate = 12000;
        ok("an HDMI frame rate refuses only on an HDMI input", X50ThreeD.refusal(org.lumen.menu.ThreeDMode.SBS, mediaFast) == null);
        ok("Off is never refused, whatever the reads", X50ThreeD.refusal(org.lumen.menu.ThreeDMode.OFF, broken()) == null);
        ok("stock order: picture mode 4 before the game, both the game note", X50ThreeD.refusal(org.lumen.menu.ThreeDMode.SBS, broken())
                .equals(X50ThreeD.R_GAME));

        // the end-of-video watch: no vendor turns 3D off when the video ends
        Rig w = new Rig("G0111");
        w.td.format = 1;
        w.read();
        ok("watch: nothing while 3D is off", w.host.timers.isEmpty());
        w.td.format = 2;
        w.read();
        w.read();
        ok("watch: one look queued every " + org.lumen.menu.ThreeDMode.WATCH_MS + " ms once 3D reads on, not one per read",
                w.host.delays.equals(List.of(org.lumen.menu.ThreeDMode.WATCH_MS)));
        w.clear();
        w.td.video = true;
        w.host.tick();
        ok("watch: a video still plays, 3D stays, looks again", !w.td.sent() && w.td.log.contains("isVideoPlaying()")
                && w.host.delays.equals(List.of(org.lumen.menu.ThreeDMode.WATCH_MS)));
        ok("watch: a video still plays, the menu is left alone", !w.host.log.contains("menu changed"));
        w.clear();
        w.td.video = false;
        w.host.tick();
        ok("watch: the video ended, 3D off (enable3D(1)) and the watch ends; one read after the black frame hands the end"
                + " of 3D on (Turn off DBLE in 3D)", w.td.log.contains("enable3D(1)") && w.td.format == 1
                && w.host.delays.equals(List.of(X50ThreeD.READBACK_DELAY_MS)));
        ok("watch: the open menu reads again once, after Off was sent (its tile and popup follow)",
                w.host.log.equals(List.of("menu changed")) && w.td.log.indexOf("enable3D(1)") >= 0);
        w.clear();
        w.host.tick();
        ok("watch: that read is the 3D only, the watch stays ended", w.td.log.equals(List.of("getCurrent3DFormat()",
                "is3DTo2DEnabled()")) && w.host.timers.isEmpty());
        w.td.format = 3;
        w.read();
        w.td.takes = false;
        w.clear();
        w.host.tick();
        ok("watch: the vendor refuses Off, looks again (the watch, no end of 3D handed on)", w.td.log.contains("enable3D(1)")
                && w.host.delays.equals(List.of(org.lumen.menu.ThreeDMode.WATCH_MS)));
        ok("watch: a refused Off reads the menu again too (it shows what the projector reads)", w.host.log.equals(List.of("menu changed")));
        w.td.takes = true;
        w.td.readFails = true;
        w.clear();
        w.host.tick();
        ok("watch: a failed read ends it (the next menu read starts it again)", !w.td.sent() && w.host.timers.isEmpty());
        ok("watch: a failed read leaves the menu alone", w.host.log.isEmpty());
        w.td.readFails = false;
        w.read();
        ok("watch: started again by the next read", w.host.timers.size() == 1);

        // no 3D on a model outside the family table: not implemented, not read, nothing sent
        Rig none = new Rig("G0082");
        none.td.format = 2;
        MenuState ns = none.read();
        ok("model outside the table: no 3D read", !ns.has(FeatureId.PICTURE_3D) && none.td.log.isEmpty());
        Set3d nr = none.set3d("sbs");
        ok("model outside the table: 3D refused unavailable, nothing sent", nr.now != null && nr.now.kind == ResultKind.REFUSED
                && X50MenuTokens.R_UNAVAILABLE.equals(nr.now.reason) && none.td.log.isEmpty());
    }

    /** Breaks one stock 3D rule on the fake. */
    static void breakRule(ThreeDFake t, String rule) {
        switch (rule) {
            case "picture": t.picture = X50ThreeD.PICTURE_MODE_NO_3D; break;
            case "game": t.game = new int[]{X50ThreeD.GAME_RUNNING, 1, 0}; break;
            case "video": t.video = false; break;
            case "4k": t.support4k = false; break;
            case "hdr": t.hdr = 1; break;
            case "timing": t.timing = ThreeDHal.TIMING_HIGH_FPS; break;
            case "hdmi120": t.source = HdmiHal.SOURCE_HDMI3; t.hdmiFps = 12000; break;
            default: throw new IllegalArgumentException(rule);
        }
    }

    /** Every refusal read set to refuse. */
    static X50ThreeD.In broken() {
        X50ThreeD.In in = new X50ThreeD.In();
        in.pictureMode = X50ThreeD.PICTURE_MODE_NO_3D;
        in.gameState = X50ThreeD.GAME_RUNNING;
        in.videoPlaying = false;
        in.support4k = false;
        in.hdrType = 2;
        in.userTiming = ThreeDHal.TIMING_HIGH_FPS;
        in.source = HdmiHal.SOURCE_HDMI1;
        in.hdmiFrameRate = 12000;
        return in;
    }

    /**
     * x50-1338-menu: the adapter implements exactly the profile on the newest stock firmware it knows (v1.3.38: the
     * firmware rows of the profile it offers there, X50FirmwareRows.firmwareOf), and on v1.2.64 and an unknown
     * firmware the profile less every firmware row that firmware's hash does not offer (x50-1338-menu2: the colour
     * uniformity adjustment is on v1.2.64 too). x50-dble-mask-fix: where the dynamic black page is offered the picture
     * settings' own dynamic black switch is not (stock 1.3.38 bindPicture hides it on supportDynamicBlackArea).
     */
    static boolean exact(String model, MenuProfile p) {
        Set<FeatureId> newest = new HashSet<>(Mt9681Features.featuresOf(model, "v1.3.38"));
        Set<FeatureId> want = new HashSet<>(), old = new HashSet<>();
        boolean page = newest.contains(FeatureId.PICTURE_DB_PAGE);
        for (FeatureId f : served(p)) {
            org.lumen.hal.GmpfFirmware fw = X50FirmwareRows.firmwareOf(f);
            if (fw == null && !(page && f == FeatureId.PICTURE_DYNAMIC_BLACK) || newest.contains(f)) want.add(f);
            if (fw == null || newest.contains(f) && fw.offered(org.lumen.hal.GmpfModel.ruleOf(model), "v1.2.64")) old.add(f);
        }
        return newest.equals(want) && new HashSet<>(Mt9681Features.featuresOf(model, "v1.2.64")).equals(old)
                && new HashSet<>(Mt9681Features.featuresOf(model)).equals(old);
    }

    static Set<FeatureId> served(MenuProfile p) {
        Set<FeatureId> out = new HashSet<>(p.features());
        out.removeIf(MenuSpec::module);                  // the menu's own screens, settings and info rows
        return out;
    }

    /** RS30 Ultra Max (G0155): its profile, the eye switch (stock more_eye) and its own picture modes (ModelMenu.RS30). */
    static void rs30(File gsi) throws Exception {
        MenuProfile p = profile(gsi, "g0155");
        ok("g0155 profile valid " + p.problems(), p.ok());
        ok("g0155 profile is device g0155 / model G0155, adapter Mt9681Features", "g0155".equals(p.device()) && "G0155".equals(p.model())
                && p.adapter().endsWith("/Mt9681Features.java"));
        ok("RS30: the adapter implements exactly the profile", new HashSet<>(Mt9681Features.featuresOf("G0155")).equals(served(p)));
        ok("screen mirroring tile on every model (casting is shared, 2026-11-21)", p.has(FeatureId.MIRRORING)
                && Mt9681Features.featuresOf("G0111").contains(FeatureId.MIRRORING) && Mt9681Features.featuresOf("G0100").contains(FeatureId.MIRRORING)
                && Mt9681Features.featuresOf("H0061").contains(FeatureId.MIRRORING) && Mt9681Features.featuresOf("H0063").contains(FeatureId.MIRRORING));
        // G0171 live a user report (beta3, 2026-12-07): 126(0) stored (127 read 0) and the vendor's detector, HumanDetect.ini
        // SOURCE_MODE 4 (multi-point ToF), still turned the picture off with its own card (setHumanDetectScreenOnOffMultTof,
        // nativeui generalGraphics HDNativeUI_MultTof.bmp): no follow mode runs on the RS30 3.5 line, so its eye row is the
        // stock switch (more_eye) again, like the old line
        ok("RS30 3.5 eye = the stock switch (no follow mode runs on its detector)", p.options(FeatureId.EYE).equals(List.of("off", "on"))
                && profile(gsi, "g0171").options(FeatureId.EYE).equals(List.of("off", "on"))
                && profile(gsi, "g0170").options(FeatureId.EYE).equals(List.of("off", "on")) && p.stockOption(FeatureId.EYE) == null
                && profile(gsi, "g0171").stockOption(FeatureId.EYE) == null);
        ok("the X50 and TITAN eye has no factory mode (their stock menu has the mode row)", profile(gsi, "g0111").stockOption(FeatureId.EYE) == null
                && profile(gsi, "h0063").stockOption(FeatureId.EYE) == null);
        ok("the RS30 old line keeps its stock switch", profile(gsi, "g0115").options(FeatureId.EYE).equals(List.of("off", "on"))
                && profile(gsi, "g0115").stockOption(FeatureId.EYE) == null);
        ok("RS30 eye has no hint picture (more_eye has no tipsImg)", p.hint(FeatureId.EYE) == null);
        ok("RS30 Flagship lens memory row on G0155 and G0171, not on the G0170", p.has(FeatureId.ZOOM_MEMORY)
                && profile(gsi, "g0171").has(FeatureId.ZOOM_MEMORY) && !profile(gsi, "g0170").has(FeatureId.ZOOM_MEMORY));
        ok("G0168 (the G0170 build): no lens memory row, the G0170 light rows, its iris f/2.0 only in 5, 25 and 40",
                !profile(gsi, "g0168").has(FeatureId.ZOOM_MEMORY) && StockLight.of("G0168") != null
                && StockLight.of("G0168") == StockLight.of("G0170") && Sequences.irisRefusal(40, 35, StockLight.of("G0168")) != null
                && Sequences.irisRefusal(4, 35, StockLight.of("G0168")) == null);
        ok("RS30 picture.mode tokens = its tree list in its order", p.options(FeatureId.PICTURE_MODE).equals(ModelMenu.RS30.listTokens()));
        ok("RS30: nothing pending", p.pending().isEmpty());
        ok("RS30 game menu: VRR only at top speed (stock support_vrr_only_at_top_speed), the X50s without the rule", p.gameVrrTopSpeed()
                && !profile(gsi, "g0111").gameVrrTopSpeed() && !profile(gsi, "g0100").gameVrrTopSpeed());
        for (String m : new String[]{"G0155", "G0171", "G0170"}) {
            Rig r = new Rig(m);
            r.hal.eye = true;
            r.hal.eyeMode = Hal.EYE_MODE_FOLLOW;
            r.clear();
            ok(m + " eye read on = on, the mode never read", "on".equals(r.read().get(FeatureId.EYE))
                    && !r.hal.log.contains("getHumanDetectMode()") && !any(r.hal.log, "setHumanDetect"));
            r.clear();
            ok(m + " eye follow (no mode on this detector) sends nothing", r.set(FeatureId.EYE, "follow").kind == ResultKind.FAILED
                    && !any(r.hal.log, "setHumanDetect"));
            r.clear();
            ok(m + " eye rest sends nothing either", r.set(FeatureId.EYE, "rest").kind == ResultKind.FAILED
                    && !any(r.hal.log, "setHumanDetect"));
            r.hal.eye = false;
            r.clear();
            Result x = r.set(FeatureId.EYE, "on");
            x = x.kind == ResultKind.ASK ? r.setConfirmed(FeatureId.EYE, "on") : x;
            ok(m + " eye on = 61(true) + prop, never the mode", x.kind == ResultKind.DONE && r.hal.log.contains("setHumanDetectOnOff(true)")
                    && "true".equals(r.props.get(Sequences.EYE_PROP)) && !any(r.hal.log, "setHumanDetectMode"));
        }
        Rig r = new Rig("G0155");
        Result x;
        Rig old = new Rig("G0115");
        old.hal.eye = true;
        old.hal.eyeMode = Hal.EYE_MODE_FULL;
        old.clear();
        ok("RS30 old line eye read on = on, the mode never read", "on".equals(old.read().get(FeatureId.EYE)) && !old.hal.log.contains("getHumanDetectMode()"));
        old.clear();
        ok("RS30 old line eye follow (a mode it does not offer) sends nothing", old.set(FeatureId.EYE, "follow").kind == ResultKind.FAILED
                && !any(old.hal.log, "setHumanDetect"));
        Rig u = new Rig("G0111");
        u.clear();
        ok("X50 eye on (not an X50 option) sends nothing", u.set(FeatureId.EYE, "on").kind == ResultKind.FAILED && !any(u.hal.log, "setHumanDetect"));
        r.hal.picMode = 10;
        r.clear();
        x = r.set(FeatureId.PICTURE_MODE, "movie");
        ok("RS30 picture movie = setPictureMode(0,1), read back movie", x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,1)")
                && "movie".equals(x.after.get(FeatureId.PICTURE_MODE)));
        r.clear();
        x = r.set(FeatureId.PICTURE_MODE, "bright");
        ok("RS30 picture bright = setPictureMode(0,40), read back bright", x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,40)")
                && "bright".equals(x.after.get(FeatureId.PICTURE_MODE)));
        r.clear();
        ok("RS30 picture soft (X50 only) sends nothing", r.set(FeatureId.PICTURE_MODE, "soft").kind == ResultKind.FAILED
                && !any(r.hal.log, "setPictureMode"));
        r.hal.picMode = 10;
        r.host.asked.clear();
        r.host.answer = false;
        r.clear();
        x = r.set(FeatureId.PICTURE_MODE, "performance");
        ok("RS30 performance answered no: asked the stock warning, nothing sent, still AI", r.host.asked.equals(List.of("pm_performance_desc"))
                && !any(r.hal.log, "setPictureMode") && "ai".equals(x.after.get(FeatureId.PICTURE_MODE)));
        r.host.answer = true;
        r.host.asked.clear();
        r.clear();
        x = r.set(FeatureId.PICTURE_MODE, "performance");
        ok("RS30 performance = the stock warning, then setPictureMode(0,5), read back performance", r.host.asked.equals(List.of("pm_performance_desc"))
                && x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,5)") && "performance".equals(x.after.get(FeatureId.PICTURE_MODE)));
        ok("RS30 performance: only the picture mode is sent (no Boost on this model)", r.hal.log.stream()
                .filter(l -> l.startsWith("set")).allMatch(l -> l.equals("setPictureMode(0,5)")));
        r.host.asked.clear();
        r.clear();
        x = r.set(FeatureId.PICTURE_MODE, "performance");
        ok("RS30 performance while in it: not asked, nothing sent", r.host.asked.isEmpty() && !any(r.hal.log, "setPictureMode")
                && "performance".equals(x.after.get(FeatureId.PICTURE_MODE)));
        ok("performance warning only when the vendor reports another mode", "pm_performance_desc".equals(
                Mt9681Features.confirmFor(FeatureId.PICTURE_MODE, "performance", null, null, 10))
                && Mt9681Features.confirmFor(FeatureId.PICTURE_MODE, "performance", null, null, Sequences.PERFORMANCE_MODE) == null
                && "pm_performance_desc".equals(Mt9681Features.confirmFor(FeatureId.PICTURE_MODE, "performance", null, null, null))
                && Mt9681Features.confirmFor(FeatureId.PICTURE_MODE, "bright", null, null, 10) == null);
        ok("the performance warning has a stock dialog", java.util.Arrays.equals(Menu.question("pm_performance_desc"),
                new String[] {"pm_performance", "pm_performance_desc", "pm_performance_confirm"}));
        ok("the performance question opens on OK as on stock, every other one on Cancel", Menu.okFirst("pm_performance_desc")
                && !Menu.okFirst("eye_off_desc") && !Menu.okFirst("eye_on_desc") && !Menu.okFirst("speed_top_confirm")
                && !Menu.okFirst("ceiling_desc") && !Menu.okFirst(null));
        u.hal.picMode = 10;
        u.host.asked.clear();
        u.clear();
        ok("X50 performance (not in its list) sends nothing", u.set(FeatureId.PICTURE_MODE, "performance").kind == ResultKind.FAILED
                && !any(u.hal.log, "setPictureMode"));
        u.hal.picMode = 1;
        u.clear();
        ok("X50 movie sends nothing", u.set(FeatureId.PICTURE_MODE, "movie").kind == ResultKind.FAILED && !any(u.hal.log, "setPictureMode"));
        ok("X50 reads its id 1 (standard there) as no token", u.read().get(FeatureId.PICTURE_MODE) == null);
    }

    /**
     * rs30-menu, x50-parity-gaps: the RS30's light level without Boost and its screen displacement; motion compensation,
     * gamut, AI contrast, super resolution, rainbow reduction and the aspect ratio on every family model, each model's
     * own gamut list and the stock rules around them.
     */
    static void rs30Extras() {
        FeatureId[] family = {FeatureId.PICTURE_MEMC, FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_SUPER_RES,
                FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ASPECT};
        for (FeatureId f : family) {
            for (String model : new String[] {"G0111", "G0100", "G0155"}) ok(model + " has " + f.id, Mt9681Features.featuresOf(model).contains(f));
            ok("no " + f.id + " for an unknown model", !Mt9681Features.featuresOf("G0082").contains(f) || ModelMenu.of("G0082") == ModelMenu.X50);
        }
        ok("screen displacement on the RS30 only", Mt9681Features.featuresOf("G0155").contains(FeatureId.ZOOM_MOVE)
                && !Mt9681Features.featuresOf("G0111").contains(FeatureId.ZOOM_MOVE) && !Mt9681Features.featuresOf("G0100").contains(FeatureId.ZOOM_MOVE));
        ok("RS30 light level and dynamic black", Mt9681Features.featuresOf("G0155").contains(FeatureId.LAMP)
                && Mt9681Features.featuresOf("G0155").contains(FeatureId.PICTURE_DYNAMIC_BLACK) && !Mt9681Features.featuresOf("G0155").contains(FeatureId.BOOST));
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        Rig r = new Rig("G0155", pic);
        r.hal.picMode = 9;  // sport: the stock picture settings page opens (PictureSettingsRule)
        r.hal.lensDisp = Hal.LENS_DISP_BOOST;
        pic.memc = 2;
        pic.gamut = PictureHal.GAMUT_BT709;
        pic.ai = 1;
        pic.mode = 10;
        r.clear();
        MenuState s = r.read();
        ok("RS30 read: lamp from 7 alone (no Boost step, 152 never read)", "7".equals(s.get(FeatureId.LAMP))
                && !r.hal.log.contains("getLensDispMode()"));
        ok("RS30 read: memc medium, gamut bt709, AI contrast on, super resolution off, rainbow reduction off",
                "medium".equals(s.get(FeatureId.PICTURE_MEMC)) && "bt709".equals(s.get(FeatureId.PICTURE_GAMUT))
                        && "on".equals(s.get(FeatureId.PICTURE_AI_CONTRAST)) && "off".equals(s.get(FeatureId.PICTURE_SUPER_RES))
                        && "off".equals(s.get(FeatureId.PICTURE_ANTI_RBE)));
        r.clear();
        pic.log.clear();
        Result x = r.set(FeatureId.LAMP, "4");
        ok("RS30 lamp 4: 6(4), read back, 152 never read", x.kind == ResultKind.DONE && r.hal.log.contains("setDlpLumensLevel(4)")
                && !r.hal.log.contains("getLensDispMode()"));
        x = r.set(FeatureId.PICTURE_MEMC, "high");
        ok("RS30 memc high: 160(0,0), 31(0,3), read back high", x.kind == ResultKind.DONE && pic.log.contains("toggleFDBoost(0,0)")
                && pic.log.contains("setMemcLevel(0,3)") && "high".equals(x.after.get(FeatureId.PICTURE_MEMC)));
        pic.log.clear();
        r.clear();
        x = r.set(FeatureId.PICTURE_GAMUT, "adobe");
        ok("RS30 gamut adobe: 102(7), read back adobe, 152 never read (no Boost here)", x.kind == ResultKind.DONE
                && pic.log.contains("switchDispColorSpace(7)") && "adobe".equals(x.after.get(FeatureId.PICTURE_GAMUT))
                && !r.hal.log.contains("getLensDispMode()"));
        pic.mode = PictureSequences.OFFICE_MODE;
        pic.log.clear();
        x = r.set(FeatureId.PICTURE_GAMUT, "p3");
        ok("RS30 gamut in the office mode: refused with the office note, 102 not sent", x.kind == ResultKind.REFUSED
                && X50MenuTokens.R_NOT_OFFICE.equals(x.reason) && !any(pic.log, "switchDispColorSpace"));
        pic.mode = 10;
        pic.log.clear();
        ok("RS30 gamut with an unknown token: nothing sent", r.set(FeatureId.PICTURE_GAMUT, "srgb").kind == ResultKind.FAILED
                && !any(pic.log, "switchDispColorSpace"));
        ok("RS30 memc original (4, rs30-parity-picture2): toggleFDBoost(0, 1), no setMemcLevel",
                r.set(FeatureId.PICTURE_MEMC, "original").kind == ResultKind.DONE
                && !any(pic.log, "setMemcLevel") && pic.log.contains("toggleFDBoost(0,1)"));
        x = r.set(FeatureId.PICTURE_ANTI_RBE, "on");
        ok("RS30 rainbow reduction on: 205(1), read back on", x.kind == ResultKind.DONE && pic.log.contains("setRainbowReductionStatus(1)")
                && "on".equals(x.after.get(FeatureId.PICTURE_ANTI_RBE)));
        x = r.set(FeatureId.PICTURE_SUPER_RES, "on");
        ok("RS30 super resolution on: 120(1), read back on", x.kind == ResultKind.DONE && pic.log.contains("setAisrType(1)")
                && "on".equals(x.after.get(FeatureId.PICTURE_SUPER_RES)));
        x = r.set(FeatureId.PICTURE_AI_CONTRAST, "off");
        ok("RS30 AI contrast off: 156(0,0), read back off", x.kind == ResultKind.DONE && pic.log.contains("toggleAIContrast(0,0)")
                && "off".equals(x.after.get(FeatureId.PICTURE_AI_CONTRAST)));
        pic.takes = false;
        x = r.set(FeatureId.PICTURE_AI_CONTRAST, "on");
        ok("RS30 AI contrast the vendor keeps: not done, reads off", x.kind != ResultKind.DONE && "off".equals(x.after.get(FeatureId.PICTURE_AI_CONTRAST)));
        pic.takes = true;
        r.clear();
        ok("RS30 screen displacement opens its page", r.f.open(FeatureId.ZOOM_MOVE, () -> { }) && r.host.log.contains("open zoom.move"));
        Rig noClient = new Rig("G0155");
        noClient.hal.picMode = 9;
        noClient.clear();
        ok("family rows without a client: refused, no value invented", noClient.set(FeatureId.PICTURE_MEMC, "low").kind == ResultKind.REFUSED
                && !noClient.read().has(FeatureId.PICTURE_MEMC));

        // the X50 Ultra: the same rows and calls, its own gamut list (picture_gamut_diana: no Adobe RGB) and the Boost rule
        Rs30RowsTest.FakePicture xpic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Rig u = new Rig("G0111", xpic, pro);
        u.hal.picMode = 9;
        xpic.memc = 1;
        xpic.gamut = PictureHal.GAMUT_P3;
        xpic.aisr = -1;
        xpic.rbe = 1;
        u.clear();
        MenuState us = u.read();
        ok("X50 read: memc low, gamut p3, AI contrast off, super resolution off (getAisrType -1), rainbow reduction on",
                "low".equals(us.get(FeatureId.PICTURE_MEMC)) && "p3".equals(us.get(FeatureId.PICTURE_GAMUT))
                        && "off".equals(us.get(FeatureId.PICTURE_AI_CONTRAST)) && "off".equals(us.get(FeatureId.PICTURE_SUPER_RES))
                        && "on".equals(us.get(FeatureId.PICTURE_ANTI_RBE)) && !us.hidden(FeatureId.PICTURE_AI_CONTRAST));
        xpic.aisr = 2;
        ok("X50 super resolution: any getAisrType but 0 and -1 reads on (stock switch)", "on".equals(u.read().get(FeatureId.PICTURE_SUPER_RES)));
        xpic.gamut = PictureHal.GAMUT_ADOBE;
        ok("X50 gamut read 7 (Adobe RGB, not on the diana list): no value invented", !u.read().has(FeatureId.PICTURE_GAMUT));
        xpic.gamut = PictureHal.GAMUT_NATIVE;
        u.clear();
        xpic.log.clear();
        ok("X50 gamut adobe: not its gamut, nothing sent", u.set(FeatureId.PICTURE_GAMUT, "adobe").kind == ResultKind.FAILED
                && !any(xpic.log, "switchDispColorSpace"));
        u.clear();
        x = u.set(FeatureId.PICTURE_GAMUT, "bt2020");
        ok("X50 gamut bt2020: 34 office check, 152 Boost check, 102(1), read back bt2020", x.kind == ResultKind.DONE
                && u.hal.log.contains("getLensDispMode()") && xpic.log.contains("switchDispColorSpace(1)")
                && "bt2020".equals(x.after.get(FeatureId.PICTURE_GAMUT)));
        u.hal.lensDisp = Hal.LENS_DISP_BOOST;
        xpic.log.clear();
        x = u.set(FeatureId.PICTURE_GAMUT, "p3");
        ok("X50 gamut under Boost: refused rules_not_boost, 102 not sent (support_colorspace_boost absent)", x.kind == ResultKind.REFUSED
                && X50MenuTokens.R_NOT_BOOST.equals(x.reason) && !any(xpic.log, "switchDispColorSpace"));
        u.hal.lensDisp = 0;
        x = u.set(FeatureId.PICTURE_MEMC, "medium");
        ok("X50 memc medium: 160(0,0), 31(0,2)", x.kind == ResultKind.DONE && xpic.log.contains("setMemcLevel(0,2)"));
        x = u.set(FeatureId.PICTURE_ANTI_RBE, "off");
        ok("X50 rainbow reduction off: 205(0), read back off", x.kind == ResultKind.DONE && xpic.log.contains("setRainbowReductionStatus(0)")
                && "off".equals(x.after.get(FeatureId.PICTURE_ANTI_RBE)));
        pro.hdrType = 1;
        us = u.read();
        ok("X50 AI contrast gone while HDR plays (stock isPlayingHdr)", us.hidden(FeatureId.PICTURE_AI_CONTRAST));
        xpic.log.clear();
        x = u.set(FeatureId.PICTURE_AI_CONTRAST, "on");
        ok("X50 AI contrast set while HDR plays: refused, 156 not sent", x.kind == ResultKind.REFUSED && !any(xpic.log, "toggleAIContrast"));
        pro.hdrType = 0;
        x = u.set(FeatureId.PICTURE_AI_CONTRAST, "on");
        ok("X50 AI contrast on in SDR: 156(0,1), read back on", x.kind == ResultKind.DONE && xpic.log.contains("toggleAIContrast(0,1)")
                && "on".equals(x.after.get(FeatureId.PICTURE_AI_CONTRAST)));
        // the Ultra Max: its stock reads the Boost before the light level as the Ultra does (StockLight, x50-iris), so
        // the gamut takes the same Boost rule
        Rs30RowsTest.FakePicture mpic = new Rs30RowsTest.FakePicture();
        Rig m = new Rig("G0100", mpic);
        m.hal.picMode = 9;
        m.hal.lensDisp = Hal.LENS_DISP_BOOST;
        m.clear();
        x = m.set(FeatureId.PICTURE_GAMUT, "bt709");
        ok("Ultra Max gamut under Boost: refused rules_not_boost after the 152 read, 102 not sent", x.kind == ResultKind.REFUSED
                && X50MenuTokens.R_NOT_BOOST.equals(x.reason) && m.hal.log.contains("getLensDispMode()")
                && !any(mpic.log, "switchDispColorSpace"));
        m.hal.lensDisp = 0;
        x = m.set(FeatureId.PICTURE_GAMUT, "bt709");
        ok("Ultra Max gamut bt709 without Boost: 102(3)", x.kind == ResultKind.DONE && mpic.log.contains("switchDispColorSpace(3)"));
        ok("Ultra Max reads the family rows", "on".equals(m.read().get(FeatureId.PICTURE_SUPER_RES)) || m.read().has(FeatureId.PICTURE_MEMC));
    }

    /**
     * The user's report (2026-11-30, X50 family): HDR10, picture mode Cinema (2) with motion compensation, game mode on.
     * Stock newsettings refuses the picture mode list (image_mode_4_state, image_mode_mutex_game_run) and the page with
     * motion compensation while 148 reads state 0; the vendor refuses only mode 4 itself, so the menu must close both.
     * With the game mode on: the picture mode and motion compensation are refused with the game text, no 33 / 31 goes
     * out, the rows read closed; game mode off: the picture mode is sent again.
     */
    static void gamePictureMode(Rig r, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) throws Exception {
        int hdr = pro.hdrType, mode = r.hal.picMode;
        int[] prop = r.hdmi.prop;
        pro.hdrType = 1;                                   // HDR10
        r.hal.picMode = 2;                                 // Cinema
        r.hdmi.prop = new int[] {0, 0, 1};                 // game mode on (148 state 0), manual, basic with HFR
        r.clear();
        pic.log.clear();
        pro.log.clear();
        Result x = r.set(FeatureId.PICTURE_MODE, "sport");
        ok("HDR10 Cinema, game mode on: the picture mode refused with the stock game text, no 33",
                x.kind == ResultKind.REFUSED && PictureSettingsRule.NOTE_GAME.equals(x.reason)
                && !any(r.hal.log, "setPictureMode") && !anySet(r, pic, pro));
        r.clear();
        pic.log.clear();
        x = r.set(FeatureId.PICTURE_MEMC, "medium");
        ok("HDR10 Cinema, game mode on: motion compensation refused, no 31", x.kind == ResultKind.REFUSED
                && PictureSettingsRule.NOTE_GAME.equals(x.reason) && !any(pic.log, "setMemcLevel"));
        MenuState s = r.read();
        ok("game mode on: the picture mode row reads closed with the game text",
                r.f.locked(FeatureId.PICTURE_MODE, s) != null
                && PictureSettingsRule.NOTE_GAME.equals(r.f.locked(FeatureId.PICTURE_MODE, s).res));
        ok("game mode on: the motion compensation row reads closed", r.f.locked(FeatureId.PICTURE_MEMC, s) != null);
        ok("game mode on: the press is refused before anything moves",
                r.f.blocked(FeatureId.PICTURE_MODE, "sport", s) != null);
        r.hdmi.prop = new int[] {1, 0, 1};                 // game mode off (Off)
        r.clear();
        s = r.read();
        ok("game mode off: the picture mode row open again", r.f.locked(FeatureId.PICTURE_MODE, s) == null);
        x = r.set(FeatureId.PICTURE_MODE, "sport");
        ok("game mode off: the picture mode sent", x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,9)"));
        // TITAN beta26, 2026-12-24: a game on HDMI, the menu opened there, then Home. The row went on naming the game picture
        // after every pick, and the game mode itself can be switched only on HDMI. Also if the vendor keeps 148 on out there.
        for (int[] kept : new int[][] {{1, 0, 1}, {0, 0, 1}}) {
            r.hdmi.source = 2;
            r.hdmi.prop = new int[] {0, 0, 1};
            r.hal.picMode = 2;
            ok("the game on HDMI: the row names the game picture", org.lumen.projector.game.GamePicture.GAME_TOKEN.equals(r.read().get(FeatureId.PICTURE_MODE)));
            r.hdmi.source = 0;
            r.hdmi.prop = kept;
            s = r.read();
            ok("Home after the game, 148 state " + kept[0] + ": the row names the user's mode (" + s.get(FeatureId.PICTURE_MODE) + ")",
                    !org.lumen.projector.game.GamePicture.GAME_TOKEN.equals(s.get(FeatureId.PICTURE_MODE)) && s.has(FeatureId.PICTURE_MODE));
            ok("Home after the game: the list is open", r.f.locked(FeatureId.PICTURE_MODE, s) == null);
            r.clear();
            x = r.set(FeatureId.PICTURE_MODE, "sport");
            ok("Home after the game: a pick is sent and named", x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,9)")
                    && "sport".equals(x.after.get(FeatureId.PICTURE_MODE)));
        }
        // AI or Performance chosen before the game: the game picture runs now, so its contrast can be switched, and the rows with delay stay closed
        r.hdmi.source = 2;
        r.hdmi.prop = new int[] {0, 0, 1};
        for (int before : new int[] {PictureSettingsRule.MODE_AI, PictureSettingsRule.MODE_PERFORMANCE}) {
            r.hal.picMode = before;
            r.clear();
            pro.log.clear();
            s = r.read();
            ok("game mode after mode " + before + ": dynamic contrast is open", r.f.locked(FeatureId.PICTURE_DYNAMIC_CONTRAST, s) == null);
            x = r.set(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
            ok("game mode after mode " + before + ": dynamic contrast is not refused (" + x.kind + " " + x.reason + ")", x.kind == ResultKind.DONE);
            ok("game mode after mode " + before + ": motion compensation stays closed", r.f.locked(FeatureId.PICTURE_MEMC, s) != null);
        }
        r.hdmi.prop = new int[] {1, 0, 1};
        ok("game mode off in Performance: dynamic contrast closed as stock", r.f.locked(FeatureId.PICTURE_DYNAMIC_CONTRAST, r.read()) != null);
        pro.hdrType = hdr;
        r.hal.picMode = mode;
        r.hdmi.prop = prop;
    }

    /** The app's preferences of core GamePicture on the host. */
    static final class PicStore implements org.lumen.projector.game.GamePicture.Store {
        final Map<String, Integer> v = new HashMap<>();

        @Override public int get(String key) { Integer i = v.get(key); return i == null ? org.lumen.projector.game.GamePicture.NONE : i; }
        @Override public void put(String key, int value) {
            if (value == org.lumen.projector.game.GamePicture.NONE) v.remove(key);
            else v.put(key, value);
        }
        @Override public java.util.Set<String> keys() { return new java.util.HashSet<>(v.keySet()); }
    }

    /**
     * The removed option Allow picture mode in game mode (a report about a TITAN of 2026-12-01, removed since: the vendor
     * runs its low latency game processing only in its game picture, so a pick left it). Game mode on (148 state 0): the
     * picture mode is refused as stock and nothing is written, the picture mode row names the vendor's game picture. A
     * unit that had the option on keeps the user's motion compensation and noise reduction levels Lumen turned off under
     * its pick (core GamePicture): they wait while the game mode runs and come back once it reads off, then nothing is
     * read again.
     */
    static void heldLevelsBack(Rig r, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) throws Exception {
        int hdr = pro.hdrType, mode = r.hal.picMode, memc = pic.memc, noise = pro.noise;
        int[] prop = r.hdmi.prop;
        PicStore store = new PicStore();
        org.lumen.projector.game.GamePicture.install(store);
        try {
            pro.hdrType = 1;                                   // HDR10
            r.hal.picMode = 9;                                 // the mode the old option had picked
            pic.memc = 0;                                      // Lumen's off under that pick
            pro.noise = 0;
            r.hdmi.prop = new int[] {0, 0, 1};                 // game mode on
            store.put("pick_1", 9);
            store.put(GamePicture.heldKey(9, 1, "memc"), 2);
            store.put(GamePicture.heldKey(9, 1, "nr"), 2);
            r.clear();
            pic.log.clear();
            pro.log.clear();
            Result x = r.set(FeatureId.PICTURE_MODE, "sport");
            ok("game mode on: the picture mode refused as stock (" + x.kind + " " + x.reason + ")",
                    x.kind == ResultKind.REFUSED && !r.hal.log.contains("setPictureMode"));
            MenuState s = r.read();
            ok("game mode on: the picture mode row closed", r.f.locked(FeatureId.PICTURE_MODE, s) != null);
            GamePicture.Vendor v = X50GamePicture.vendor(r.hal, r.hdmi, pic, pro, Mt9681Features.featuresOf("G0155"));
            java.util.concurrent.Callable<String> keep = () -> X50GamePicture.keep(v);
            String k = keep.call();
            ok("game mode on: the held levels wait (" + k + ")", k.startsWith("kept: game mode on") && pic.memc == 0
                    && pro.noise == 0 && store.get("pick_1") == GamePicture.NONE
                    && store.get(GamePicture.heldKey(9, 1, "memc")) == 2);
            r.hdmi.prop = new int[] {1, 0, 1};                 // the game mode ends
            r.clear();
            pic.log.clear();
            pro.log.clear();
            k = keep.call();
            ok("game mode off: MEMC and noise reduction back (" + k + ")", pic.memc == 2 && pro.noise == 2
                    && !r.hal.log.contains("setPictureMode"));
            ok("game mode off: the holds are gone", !GamePicture.busy());
            pic.log.clear();
            pro.log.clear();
            ok("nothing held: nothing read", keep.call().equals("kept: nothing held") && pic.log.isEmpty()
                    && pro.log.isEmpty());
        } finally {
            org.lumen.projector.game.GamePicture.install(null);
            pro.hdrType = hdr;
            r.hal.picMode = mode;
            pic.memc = memc;
            pro.noise = noise;
            r.hdmi.prop = prop;
        }
    }

    /**
     * The stock picture settings page rule (PictureSettingsRule, SettingMutexManager image_mode_setting): every row of the page
     * refuses while the game mode is on, in AI and in performance unless Dolby Vision plays; the other rows never.
     */
    static void picturePage() throws Exception {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Rig r = new Rig("G0155", pic, pro);
        String[][] page = {{"picture.pq.brightness", "40"}, {"picture.memc", "low"}, {"picture.color_temp", "movie"},
                {"picture.gamut", "p3"}, {"picture.color_opt", "on"}, {"picture.gamma", "manual"}, {"picture.gamma_index", "g2_2"},
                {"picture.hdr_mapping", "on"}, {"picture.local_contrast", "low"}, {"picture.dynamic_contrast", "on"},
                {"picture.ai_contrast", "on"}, {"picture.dynamic_black", "on"}, {"picture.noise", "low"}, {"picture.super_res", "on"}};
        for (String[] row : page) ok(row[0] + " is on the stock picture settings page", PictureSettingsRule.onPage(X50ProPictureRows.PICTURE_PAGES, FeatureId.of(row[0])));
        ok("reset this mode is on the page", PictureSettingsRule.onPage(X50ProPictureRows.PICTURE_PAGES, FeatureId.PICTURE_RESET));
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MODE, FeatureId.LAMP, FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_ANTI_RBE,
                FeatureId.EYE_ELDER_COLOR, FeatureId.PICTURE_ASPECT, FeatureId.HDMI_RANGE, null}) {
            ok((f == null ? "null" : f.id) + " is not on the page", !PictureSettingsRule.onPage(X50ProPictureRows.PICTURE_PAGES, f));
        }
        int[][] modes = {{10, 0}, {5, 0}};
        String[] why = {PictureSettingsRule.NOTE_AI, PictureSettingsRule.NOTE_PERFORMANCE};
        for (int i = 0; i < modes.length; i++) {
            r.hal.picMode = modes[i][0];
            for (String[] row : page) {
                r.clear();
                pic.log.clear();
                pro.log.clear();
                Result x = r.set(FeatureId.of(row[0]), row[1]);
                ok(row[0] + " in mode " + modes[i][0] + ": refused " + why[i] + ", nothing set",
                        x.kind == ResultKind.REFUSED && why[i].equals(x.reason) && !anySet(r, pic, pro));
            }
            r.clear();
            Result x = r.run(FeatureId.PICTURE_RESET);
            ok("reset this mode in mode " + modes[i][0] + ": refused " + why[i], x.kind == ResultKind.REFUSED && why[i].equals(x.reason)
                    && !any(pro.log, "164"));
        }
        r.hal.picMode = 10;
        pro.hdrType = PictureSettingsRule.HDR_DOLBY_VISION;
        r.clear();
        Result x = r.set(FeatureId.PICTURE_MEMC, "low");
        ok("AI while Dolby Vision plays: the page opens (stock isDolbyPlaying), memc sent", x.kind == ResultKind.DONE
                && pic.log.contains("setMemcLevel(0,1)"));
        r.hal.picMode = 5;
        pic.log.clear();
        x = r.set(FeatureId.PICTURE_SUPER_RES, "off");
        ok("performance while Dolby Vision plays: the page opens", x.kind == ResultKind.DONE && pic.log.contains("setAisrType(0)"));
        pro.hdrType = 0;
        r.hal.picMode = 9;
        r.hdmi.prop = new int[] {0, 0, 1};
        for (String[] row : page) {
            r.clear();
            pic.log.clear();
            pro.log.clear();
            x = r.set(FeatureId.of(row[0]), row[1]);
            if (PictureSettingsRule.gameLatency(FeatureId.of(row[0]))) {
                ok(row[0] + " while the game mode is on: refused with the stock game text, nothing set", x.kind == ResultKind.REFUSED
                        && PictureSettingsRule.NOTE_GAME.equals(x.reason) && !anySet(r, pic, pro));
            } else {
                ok(row[0] + " while the game mode is on: not refused for the game, a done write sent (TITAN testers 2026-11-19)",
                        !PictureSettingsRule.NOTE_GAME.equals(x.reason) && (x.kind != ResultKind.DONE || anySet(r, pic, pro)));
            }
        }
        r.hal.picMode = 10;
        r.clear();
        x = r.set(FeatureId.PICTURE_MEMC, "low");
        ok("game mode and AI: the game note first (stock order)", PictureSettingsRule.NOTE_GAME.equals(x.reason));
        r.hdmi.prop = new int[] {1, 1, 1};
        r.hal.picMode = 10;
        r.clear();
        pic.log.clear();
        x = r.set(FeatureId.PICTURE_ANTI_RBE, "on");
        ok("rainbow reduction (image page, not the settings page) in AI: sent", x.kind == ResultKind.DONE
                && pic.log.contains("setRainbowReductionStatus(1)"));
        r.clear();
        x = r.set(FeatureId.PICTURE_MODE, "sport");
        ok("picture mode in AI: sent (the mode row is outside the page)", x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,9)"));
        gamePictureMode(r, pic, pro);
        heldLevelsBack(r, pic, pro);
        r.hal.picMode = 9;
        r.clear();
        pic.log.clear();
        x = r.set(FeatureId.PICTURE_MEMC, "low");
        ok("sport, no game: memc sent, the rule read 148 first, then 34", x.kind == ResultKind.DONE && pic.log.contains("setMemcLevel(0,1)")
                && r.hdmi.log.indexOf("148") == 0 && r.hal.log.indexOf("getPictureMode(0)") == 0);
        ok("the 148 game state as stock tests it", HdmiSequences.gameOn(new int[] {0, 1, 2}) && !HdmiSequences.gameOn(new int[] {1, 0, 2})
                && !HdmiSequences.gameOn(null) && !HdmiSequences.gameOn(new int[0]));
        ok("the family trees are one image_mode_setting page with the professional texts",
                PictureSettingsRule.NOTE_AI.equals(PictureSettingsRule.why(X50ProPictureRows.PICTURE_PAGES, FeatureId.PQ_BRIGHTNESS, false, 10, 0))
                && PictureSettingsRule.NOTE_PERFORMANCE.equals(PictureSettingsRule.why(X50ProPictureRows.PICTURE_PAGES, FeatureId.PICTURE_MEMC, false, 5, 0)));
        // pageRule alone (no read after a refusal): 148 first, 34 only with the game mode off, 78 only in AI / performance
        X50ProPictureRows rows = new X50ProPictureRows(new X50RowsEnv(r.hal, r.hdmi, pic, pro, null, null, null, (k, v) -> { },
                "G0155", DIRECT, DIRECT, r.host, Mt9681Features.featuresOf("G0155"), () -> MenuState.builder().build()));
        r.hdmi.prop = new int[] {0, 0, 1};
        r.hal.picMode = 10;
        r.clear();
        pro.log.clear();
        Result g = rows.pageRule(FeatureId.PICTURE_MEMC);
        ok("game on: refused after 148 and the input (4), 34 and 78 not read", g != null && PictureSettingsRule.NOTE_GAME.equals(g.reason)
                && r.hdmi.log.equals(List.of("148", "4")) && r.hal.log.isEmpty() && !any(pro.log, "78"));
        r.hdmi.prop = new int[] {1, 1, 1};
        r.hal.picMode = 9;
        r.clear();
        pro.log.clear();
        ok("sport: the page opens after 148 and 34, 78 not read", rows.pageRule(FeatureId.PICTURE_MEMC) == null
                && r.hdmi.log.equals(List.of("148")) && r.hal.log.equals(List.of("getPictureMode(0)")) && !any(pro.log, "78"));
        r.hal.picMode = 5;
        r.clear();
        pro.log.clear();
        g = rows.pageRule(FeatureId.PICTURE_NOISE);
        ok("performance: 148, 34, then 78", g != null && PictureSettingsRule.NOTE_PERFORMANCE.equals(g.reason)
                && r.hal.log.equals(List.of("getPictureMode(0)")) && pro.log.equals(List.of("78 getHdrType()")));
        r.clear();
        pro.log.clear();
        ok("a row off the page: nothing read", rows.pageRule(FeatureId.PICTURE_ANTI_RBE) == null && r.all().isEmpty()
                && pro.log.isEmpty());
        // the press before anything moves (blocked, main thread, from the last state read): the same rule, so a locked
        // row neither steps nor slides and says the stock toast, the rows off the page stay free, nothing read refuses nothing
        r.hdmi.prop = new int[] {1, 1, 1};
        r.hal.picMode = 10;
        pro.hdrType = 0;
        Rig unread = new Rig("G0155", pic, pro);
        ok("no state read yet: nothing refused before a row moves, nothing drawn closed",
                unread.f.blocked(FeatureId.PICTURE_COLOR_TEMP, null, null) == null && unread.f.locked(FeatureId.PQ_BRIGHTNESS, null) == null);
        r.read();
        for (String[] row : page) {
            org.lumen.menu.ProjectorFeatures.Note n = r.f.blocked(FeatureId.of(row[0]), null, null);
            ok(row[0] + " in AI: refused before it moves, the stock toast", n != null && n.toast && n.title == null
                    && PictureSettingsRule.NOTE_AI.equals(n.res));
            org.lumen.menu.ProjectorFeatures.Note l = r.f.locked(FeatureId.of(row[0]), null);
            ok(row[0] + " in AI: drawn closed (locked) by the same rule", l != null && PictureSettingsRule.NOTE_AI.equals(l.res));
        }
        org.lumen.menu.ProjectorFeatures.Note rn = r.f.blocked(FeatureId.PICTURE_RESET, null, null);
        ok("reset this mode in AI: refused before the question", rn != null && PictureSettingsRule.NOTE_AI.equals(rn.res));
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MODE, FeatureId.LAMP, FeatureId.PICTURE_RESET_ALL,
                FeatureId.PICTURE_ANTI_RBE, FeatureId.PICTURE_ASPECT}) {
            ok(f.id + " in AI: free before it moves (outside the page)", r.f.blocked(f, null, null) == null);
            ok(f.id + " in AI: drawn open (outside the page)", r.f.locked(f, null) == null);
        }
        r.hal.picMode = 9;
        r.read();
        ok("sport after the next read: the page rows free and drawn open", r.f.blocked(FeatureId.PQ_BRIGHTNESS, null, null) == null
                && r.f.blocked(FeatureId.PICTURE_COLOR_TEMP, null, null) == null && r.f.locked(FeatureId.PQ_BRIGHTNESS, null) == null);
        r.hal.picMode = 5;
        r.read();
        org.lumen.menu.ProjectorFeatures.Note pn = r.f.blocked(FeatureId.PICTURE_MEMC, null, null);
        ok("performance: the performance toast", pn != null && PictureSettingsRule.NOTE_PERFORMANCE.equals(pn.res));
        r.hdmi.prop = new int[] {0, 0, 1};
        r.hal.picMode = 10;
        r.read();
        org.lumen.menu.ProjectorFeatures.Note gn = r.f.blocked(FeatureId.PQ_CONTRAST, null, null);
        ok("game mode and AI: contrast is open, the vendor runs the game picture and not AI", gn == null);
        gn = r.f.blocked(FeatureId.PICTURE_MEMC, null, null);
        ok("game mode and AI: motion compensation takes the game toast first", gn != null && PictureSettingsRule.NOTE_GAME.equals(gn.res));
        r.hdmi.prop = new int[] {1, 1, 1};
        pro.hdrType = PictureSettingsRule.HDR_DOLBY_VISION;
        r.read();
        ok("AI while Dolby Vision plays: free", r.f.blocked(FeatureId.PICTURE_MEMC, null, null) == null);
        pro.hdrType = 0;
        r.hal.picMode = 9;
        r.read();
        // a family row the profile does not list: never read, never written (X50PictureRows.extra), whatever the model
        Set<FeatureId> some = java.util.EnumSet.copyOf(Mt9681Features.featuresOf("G0111"));
        some.remove(FeatureId.PICTURE_MEMC);
        Rs30RowsTest.FakePicture lone = new Rs30RowsTest.FakePicture();
        Rig u = new Rig("G0111");
        X50PictureRows extras = new X50PictureRows(new X50RowsEnv(u.hal, u.hdmi, lone, null, null, null, null, (k, v) -> { }, "G0111",
                DIRECT, DIRECT, u.host, some, () -> MenuState.builder().build()));
        MenuState.Builder b = MenuState.builder();
        extras.readExtras(b);
        lone.log.clear();
        Result m = extras.set(FeatureId.PICTURE_MEMC, "low");
        ok("a family row outside the profile: not read, refused, nothing sent", b.build().get(FeatureId.PICTURE_MEMC) == null
                && "native".equals(b.build().get(FeatureId.PICTURE_GAMUT)) && m.kind == ResultKind.REFUSED && lone.log.isEmpty());
    }

    /** Did any write reach the vendor (a set, toggle, switch or reset of the picture clients or the base HAL)? */
    static boolean anySet(Rig r, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) {
        for (List<String> l : List.of(r.hal.log, pic.log, pro.log)) {
            for (String c : l) {
                String n = c.replaceFirst("^[0-9]+ ", "").toLowerCase(java.util.Locale.ROOT);
                if (n.startsWith("set") || n.startsWith("toggle") || n.startsWith("switch") || n.startsWith("reset")
                        || n.startsWith("choice")) return true;
            }
        }
        return false;
    }

    /** The HDMI aspect ratio (stock image_ratio_info): 35 / 36 with the GMPF2 values, HDMI only, never in game mode. */
    static void aspect() {
        for (String model : new String[] {"G0111", "G0100", "G0155"}) {
            Rig r = new Rig(model);
            r.hdmi.source = 2;
            r.hdmi.aspect = HdmiHal.ASPECT_16_9;
            r.clear();
            ok(model + " aspect read 36 = 1: r16_9", "r16_9".equals(r.read().get(FeatureId.PICTURE_ASPECT)) && r.hdmi.log.contains("36"));
            String[] tokens = {"auto", "r4_3", "r16_9", "original"};
            int[] values = {2, 0, 1, 4};
            for (int i = 0; i < tokens.length; i++) {
                r.hdmi.aspect = values[(i + 1) % values.length];
                r.hal.picMode = 9;
                r.clear();
                Result x = r.set(FeatureId.PICTURE_ASPECT, tokens[i]);
                ok(model + " aspect " + tokens[i] + ": 4, 36, 35(" + values[i] + "), 36", x.kind == ResultKind.DONE
                        && r.hdmi.log.contains("35(" + values[i] + ")") && tokens[i].equals(x.after.get(FeatureId.PICTURE_ASPECT)));
            }
            r.clear();
            Result x = r.set(FeatureId.PICTURE_ASPECT, "original");
            ok(model + " aspect already original: no 35 (stock setImageRatio skips an equal value)", x.kind == ResultKind.DONE
                    && !any(r.hdmi.log, "35("));
            r.hal.picMode = HdmiSequences.GAME_PICTURE_MODE;
            r.clear();
            x = r.set(FeatureId.PICTURE_ASPECT, "auto");
            ok(model + " aspect in the game picture mode: refused blocked_game, no 35", x.kind == ResultKind.REFUSED
                    && X50MenuTokens.R_GAME.equals(x.reason) && !any(r.hdmi.log, "35("));
            r.hal.picMode = 9;
            r.hdmi.prop = new int[] {0, 0, 1};
            r.clear();
            x = r.set(FeatureId.PICTURE_ASPECT, "auto");
            ok(model + " aspect while the game mode is on: refused, no 35", x.kind == ResultKind.REFUSED && !any(r.hdmi.log, "35("));
            r.hdmi.prop = new int[] {1, 0, 1};
            r.hal.picMode = 10;
            r.clear();
            x = r.set(FeatureId.PICTURE_ASPECT, "auto");
            ok(model + " aspect in AI: sent (the HDMI page is outside the picture settings page)", x.kind == ResultKind.DONE
                    && r.hdmi.log.contains("35(2)"));
            r.hdmi.source = HdmiHal.SOURCE_MEDIA;
            r.clear();
            x = r.set(FeatureId.PICTURE_ASPECT, "r4_3");
            ok(model + " aspect off HDMI: refused, no 35", x.kind == ResultKind.REFUSED && !any(r.hdmi.log, "35("));
            ok(model + " aspect off HDMI: no value read", !r.read().has(FeatureId.PICTURE_ASPECT));
            r.hdmi.source = 2;
            r.clear();
            ok(model + " aspect with a foreign token: nothing sent", r.set(FeatureId.PICTURE_ASPECT, "r21_9").kind == ResultKind.FAILED
                    && !any(r.hdmi.log, "35("));
            r.hdmi.aspect = 3;
            ok(model + " aspect read 3 (no stock option): no value invented", !r.read().has(FeatureId.PICTURE_ASPECT));
        }
        ok("aspect tokens and values: the stock list order and the GMPF2 map", java.util.Arrays.equals(X50MenuTokens.ASPECT_TOKENS,
                new String[] {"auto", "r4_3", "r16_9", "original"}) && java.util.Arrays.equals(X50MenuTokens.ASPECT_VALUES, new int[] {2, 0, 1, 4})
                && X50HdmiRows.aspectToken(3) == null && X50HdmiRows.aspectValue("x") == -1);
    }

    static void eye() {
        Rig r = new Rig("G0111");
        r.hal.eye = true;
        r.hal.eyeMode = Hal.EYE_MODE_FOLLOW;
        ok("eye read on + follow", "follow".equals(r.read().get(FeatureId.EYE)));
        ok("eye read publishes on for the installer (sys.lumen.eye 1)", "1".equals(r.props.get(Sequences.EYE_STATE_PROP)));
        r.hal.eyeMode = Hal.EYE_MODE_FULL;
        ok("eye read on + full screen = rest", "rest".equals(r.read().get(FeatureId.EYE)));
        ok("eye on in the be at ease mode counts as on for the installer", "1".equals(r.props.get(Sequences.EYE_STATE_PROP)));
        r.hal.eye = false;
        ok("eye read off", "off".equals(r.read().get(FeatureId.EYE)));
        ok("eye read off publishes 0", "0".equals(r.props.get(Sequences.EYE_STATE_PROP)));
        r.hal.eye = true;
        r.hal.eyeMode = Hal.EYE_MODE_FOLLOW;
        r.clear();
        Result x = r.set(FeatureId.EYE, "off");
        ok("eye off while on: the menu's own question (Result.ask) with the stock texts, nothing sent, the rows keep on",
                x.kind == ResultKind.ASK && x.confirm != null && "eye_off_title".equals(x.confirm.title)
                        && "eye_off_desc".equals(x.confirm.message) && "eye_off_confirm".equals(x.confirm.ok)
                        && !any(r.hal.log, "setHumanDetect") && "follow".equals(x.after.get(FeatureId.EYE))
                        && r.host.asked.isEmpty());
        r.clear();
        x = r.setConfirmed(FeatureId.EYE, "off");
        ok("eye off after yes = 61(false) + persist.sys.humandetect.enable=false, read back off, published 0, no second question",
                x.kind == ResultKind.DONE && r.hal.log.contains("setHumanDetectOnOff(false)")
                        && "false".equals(r.props.get(Sequences.EYE_PROP)) && "off".equals(x.after.get(FeatureId.EYE))
                        && "0".equals(r.props.get(Sequences.EYE_STATE_PROP)) && r.host.asked.isEmpty());
        r.clear();
        x = r.set(FeatureId.EYE, "follow");
        ok("eye follow from off: asked eye_on first, nothing sent", x.kind == ResultKind.ASK && "eye_on_title".equals(x.confirm.title)
                && "eye_on_confirm".equals(x.confirm.ok) && !any(r.hal.log, "setHumanDetect") && "off".equals(x.after.get(FeatureId.EYE)));
        ok("cancel leaves the installer copy off", "0".equals(r.props.get(Sequences.EYE_STATE_PROP)));
        r.clear();
        x = r.setConfirmed(FeatureId.EYE, "follow");
        ok("eye follow after yes = 61(true) + prop, then 126(0), published 1 (the installer sees it at once)", x.kind == ResultKind.DONE
                && r.hal.log.contains("setHumanDetectOnOff(true)") && "true".equals(r.props.get(Sequences.EYE_PROP))
                && any(r.hal.log, "setHumanDetectMode(0") && "1".equals(r.props.get(Sequences.EYE_STATE_PROP))
                && "follow".equals(x.after.get(FeatureId.EYE)));
        r.clear();
        x = r.set(FeatureId.EYE, "rest");
        ok("eye rest while on = 126(1) only, no question", x.kind == ResultKind.DONE && any(r.hal.log, "setHumanDetectMode(1")
                && !any(r.hal.log, "setHumanDetectOnOff") && "rest".equals(x.after.get(FeatureId.EYE)));
        r.clear();
        ok("eye with a foreign value sends nothing", r.set(FeatureId.EYE, "on").kind == ResultKind.FAILED
                && !any(r.hal.log, "setHumanDetect"));
        r.clear();
        r.hal.eye = false;
        x = r.setConfirmed(FeatureId.EYE, "rest");
        ok("eye rest from off after yes = 61(true) then 126(1)", x.kind == ResultKind.DONE && r.hal.log.contains("setHumanDetectOnOff(true)")
                && any(r.hal.log, "setHumanDetectMode(1") && "rest".equals(x.after.get(FeatureId.EYE)));
        r.hal.eye = true;
        r.props.remove(Sequences.EYE_STATE_PROP);
        r.clear();
        x = r.set(FeatureId.EYE, "off");
        ok("the question's own switch read publishes too", x.kind == ResultKind.ASK && "1".equals(r.props.get(Sequences.EYE_STATE_PROP)));
        ok("the eye question never goes through the host dialog", r.host.asked.isEmpty());
        ok("confirm before eye off", "eye_off_desc".equals(Mt9681Features.confirmFor(FeatureId.EYE, "off", true, null, null)));
        ok("confirm before eye on", "eye_on_desc".equals(Mt9681Features.confirmFor(FeatureId.EYE, "follow", false, null, null)));
        ok("no confirm for a mode change while on", Mt9681Features.confirmFor(FeatureId.EYE, "rest", true, null, null) == null);
        ok("eye off while off: no question", Mt9681Features.confirmFor(FeatureId.EYE, "off", false, null, null) == null);
        ok("question texts of the eye", Mt9681Features.question("eye_off_desc").ok.equals("eye_off_confirm")
                && Mt9681Features.question("eye_on_desc").title.equals("eye_on_title") && Mt9681Features.question("nope") == null);
    }

    static void toggles() {
        Rig r = new Rig("G0100");
        Object[][] map = {{FeatureId.KEYSTONE_REALTIME, "MOVE_AK"}, {FeatureId.KEYSTONE_ON_POWER, "POWER_ON_AK"},
                {FeatureId.KEYSTONE_CURTAIN, "SCREEN_ALIGN"}, {FeatureId.KEYSTONE_OBSTACLE, "OBSTACLE"}, {FeatureId.FOCUS_SMART, "SMART_AF"}};
        for (Object[] m : map) {
            r.clear();
            Result x = r.set((FeatureId) m[0], "on");
            ok(m[0] + " on = set " + m[1] + " true, read back", x.kind == ResultKind.DONE && r.hal.log.contains("set " + m[1] + " true")
                    && Boolean.TRUE.equals(x.after.on((FeatureId) m[0])));
        }
        r.clear();
        r.set(FeatureId.FOCUS_SMART, "off");
        ok("smart AF also sends MotionDetection 4 (stock pair)", r.hal.log.contains("setAngTriggerAF(false)"));
    }

    /**
     * Power On Auto Boot (2026-11-19): every X50 family model has the stock row; the menu read sends only the
     * getter (GmFactoryManager 37), the setter (36) goes out only for the user's flip, with a read-back.
     */
    static void powerOnAc(File gsi) throws Exception {
        for (String[] m : FAMILY) {
            ok(m[0] + " profile names power.on_ac", profile(gsi, m[0]).has(FeatureId.POWER_ON_AC));
            Rig r = new Rig(m[1]);
            ok(m[1] + " implements power.on_ac", r.f.implemented().contains(FeatureId.POWER_ON_AC));
            r.hal.sw.put(HalToggle.POWER_ON_AC, true);
            r.clear();
            MenuState s = r.read();
            ok(m[1] + " read shows the stored value (set in stock)", Boolean.TRUE.equals(s.on(FeatureId.POWER_ON_AC)));
            ok(m[1] + " read sends the getter only", r.hal.log.contains("get POWER_ON_AC") && !any(r.hal.log, "set POWER_ON_AC"));
            r.clear();
            Result x = r.set(FeatureId.POWER_ON_AC, "off");
            ok(m[1] + " the user's flip writes once and reads back", x.kind == ResultKind.DONE
                    && r.hal.log.stream().filter(l -> l.equals("set POWER_ON_AC false")).count() == 1
                    && Boolean.FALSE.equals(x.after.on(FeatureId.POWER_ON_AC)));
        }
    }

    static void picture() {
        Rig r = new Rig("G0100");
        for (ModelMenu mm : ModelMenu.values()) {
            List<String> t = mm.pictureTokens();
            int[] ids = mm.pictureModes();
            for (int i = 0; i < t.size(); i++) {
                ok(mm + " picture token " + t.get(i) + " <-> id " + ids[i], mm.pictureId(t.get(i)) == ids[i] && t.get(i).equals(mm.pictureToken(ids[i])));
            }
        }
        ok("a picture id outside the model's list has no token (never the raw number)", ModelMenu.X50.pictureToken(6) == null
                && ModelMenu.X50.pictureToken(1) == null && ModelMenu.X50.pictureToken(40) == null && ModelMenu.RS30.pictureToken(24) == null);
        ok("a token outside the model's list has no id", ModelMenu.X50.pictureId("movie") == -1 && ModelMenu.X50.pictureId("bright") == -1
                && ModelMenu.RS30.pictureId("soft") == -1 && ModelMenu.RS30.pictureId("office") == -1);
        r.clear();
        Result x = r.set(FeatureId.PICTURE_MODE, "soft");
        ok("picture soft = setPictureMode(0,24)", x.kind == ResultKind.DONE && r.hal.log.contains("setPictureMode(0,24)"));
        r.clear();
        x = r.set(FeatureId.PQ_CONTRAST, "61");
        ok("picture.pq.contrast 61 = setCONTRAST(0,61), read back", x.kind == ResultKind.DONE && r.hal.log.contains("setCONTRAST(0,61)")
                && Integer.valueOf(61).equals(x.after.number(FeatureId.PQ_CONTRAST)));
        r.clear();
        ok("picture.pq above 100 refused, nothing sent", r.set(FeatureId.PQ_SHARPNESS, "101").kind == ResultKind.FAILED
                && !any(r.hal.log, "setSHARPNESS"));
        MenuState s = r.read();
        ok("read: all four picture items", s.has(FeatureId.PQ_BRIGHTNESS) && s.has(FeatureId.PQ_CONTRAST)
                && s.has(FeatureId.PQ_SATURATION) && s.has(FeatureId.PQ_SHARPNESS));
        // the user's sequence (Z9X HB 2026-11-30: the sharpness showed 13, then 50 after the brightness moved), on every
        // model of the family: sharpness 50 -> 13, then the brightness; both reach the projector and the sharpness stays
        // 13 in the brightness read-back and in the next read (a slider passes the gate by its picture.pq row)
        for (String[] m : FamilyModels.PAIRS) {
            Rig q = new Rig(m[1]);
            q.hal.picMode = 9;          // sport: the stock picture settings page opens (PictureSettingsRule)
            Result sh = q.set(FeatureId.PQ_SHARPNESS, "13");
            boolean sent = q.hal.log.contains("setSHARPNESS(0,13)");
            q.clear();
            Result br = q.set(FeatureId.PQ_BRIGHTNESS, "49");
            MenuState now = q.read();
            ok(m[0] + ": sharpness 13, then brightness 49: both sent, the sharpness stays 13 (" + sh.kind + " " + sent + " "
                    + br.kind + " " + (br.after == null ? null : br.after.number(FeatureId.PQ_SHARPNESS)) + " "
                    + (now == null ? null : now.number(FeatureId.PQ_SHARPNESS)) + ")", sh.kind == ResultKind.DONE
                    && sent && br.kind == ResultKind.DONE && q.hal.log.contains("setBRIGHTNESS(0,49)")
                    && !any(q.hal.log, "setSHARPNESS") && Integer.valueOf(13).equals(br.after.number(FeatureId.PQ_SHARPNESS))
                    && Integer.valueOf(13).equals(now.number(FeatureId.PQ_SHARPNESS))
                    && Integer.valueOf(49).equals(now.number(FeatureId.PQ_BRIGHTNESS)));
        }
    }

    static void sound() {
        Rig r = new Rig("G0111");
        for (int i = 0; i < X50MenuTokens.SOUND_TOKENS.length; i++) {
            ok("sound token " + X50MenuTokens.SOUND_TOKENS[i], X50MenuTokens.soundValue(X50MenuTokens.SOUND_TOKENS[i]) == Sequences.SOUND_MODES[i]);
        }
        for (int v : new int[]{5, 21, 22}) ok("sound value " + v + " (no X50 node) has no token", X50MenuTokens.soundToken(v) == null);
        r.clear();
        ok("sound karaoke = setSoundeffect(4)", r.set(FeatureId.SOUND_MODE, "karaoke").kind == ResultKind.DONE
                && r.hal.log.contains("setSoundeffect(4)"));
        r.clear();
        ok("sound output arc via the Android path", r.set(FeatureId.SOUND_OUTPUT, "arc").kind == ResultKind.DONE
                && r.host.log.contains("output ARC"));
        r.clear();
        ok("sound output not offered now: refused, nothing chosen", r.set(FeatureId.SOUND_OUTPUT, "usb").kind == ResultKind.REFUSED
                && r.host.log.isEmpty());
        r.clear();
        ok("sound format passthrough = bypass", r.set(FeatureId.SOUND_FORMAT, "passthrough").kind == ResultKind.DONE
                && r.host.log.contains("format bypass"));
        MenuState s = r.read();
        ok("read: output and format from the Android side", "arc".equals(s.get(FeatureId.SOUND_OUTPUT)) && "passthrough".equals(s.get(FeatureId.SOUND_FORMAT)));
        r.clear();
        ok("eARC off = 65(false), read back 66, EarcLink told", r.set(FeatureId.SOUND_EARC, "off").kind == ResultKind.DONE
                && r.hdmi.log.contains("65(false)") && r.host.log.contains("earc false"));
    }

    static void hdmiRows() {
        Rig r = new Rig("G0111");
        r.hdmi.source = 0;
        MenuState s = r.read();
        ok("off HDMI: no HDMI or game value read", !s.has(FeatureId.HDMI_RANGE) && !s.has(FeatureId.HDMI_EDID)
                && !s.has(FeatureId.GAME_MODE) && !s.has(FeatureId.GAME_SPEED) && !s.has(FeatureId.GAME_ALLM));
        for (Object[] fv : new Object[][]{{FeatureId.HDMI_RANGE, "full"}, {FeatureId.HDMI_EDID, "hdmi_2_0"}, {FeatureId.GAME_MODE, "on"},
                {FeatureId.GAME_SPEED, "top_speed"}, {FeatureId.GAME_ALLM, "signal"}}) {
            r.clear();
            Result x = r.set((FeatureId) fv[0], (String) fv[1]);
            ok("off HDMI: " + fv[0] + " refused hdmi_only, nothing written", x.kind == ResultKind.REFUSED
                    && X50MenuTokens.R_HDMI_ONLY.equals(x.reason) && !any(r.hdmi.log, "63(") && !any(r.hdmi.log, "40(")
                    && !any(r.hdmi.log, "76(") && !any(r.hdmi.log, "146(") && !any(r.hdmi.log, "147(") && !any(r.hdmi.log, "129(")
                    && !any(r.hal.log, "correctKeystoneReset"));
        }
        r.hdmi.source = 2;
        r.clear();
        ok("HDMI range full = 63(1)", r.set(FeatureId.HDMI_RANGE, "full").kind == ResultKind.DONE && r.hdmi.log.contains("63(1)"));
        r.clear();
        ok("TV 39 1 (the stock default) reads Enhanced", "hdmi_2_0".equals(r.read().get(FeatureId.HDMI_EDID)));
        r.clear();
        r.set(FeatureId.HDMI_EDID, "hdmi_2_0");
        ok("Enhanced already: nothing written", !any(r.hdmi.log, "40("));
        r.clear();
        ok("Compatible (HDMI 1.4) = 40(0)", r.set(FeatureId.HDMI_EDID, "hdmi_1_4").kind == ResultKind.DONE && r.hdmi.log.contains("40(0)")
                && "hdmi_1_4".equals(r.read().get(FeatureId.HDMI_EDID)));
        r.clear();
        ok("Enhanced (HDMI 2.0) = 40(1)", r.set(FeatureId.HDMI_EDID, "hdmi_2_0").kind == ResultKind.DONE && r.hdmi.log.contains("40(1)"));
        r.hdmi.edid = 2;
        ok("the beta 7 value 2 reads Compatible", "hdmi_1_4".equals(r.read().get(FeatureId.HDMI_EDID)));
        r.clear();
        ok("Compatible over the beta 7 value 2 writes 0", r.set(FeatureId.HDMI_EDID, "hdmi_1_4").kind == ResultKind.DONE
                && r.hdmi.log.contains("40(0)"));
    }

    static void game() {
        Rig r = new Rig("G0111");
        r.hdmi.prop = new int[]{0, 0, r.hdmi.option};
        MenuState s = r.read();
        ok("game on: no ALLM value (stock shows ALLM only in Auto)", "on".equals(s.get(FeatureId.GAME_MODE)) && !s.has(FeatureId.GAME_ALLM));
        r.clear();
        ok("ALLM outside Auto refused, no 129", r.set(FeatureId.GAME_ALLM, "signal").kind == ResultKind.REFUSED && !any(r.hdmi.log, "129("));
        r.clear();
        ok("game auto = 147(1)", r.set(FeatureId.GAME_MODE, "auto").kind == ResultKind.DONE && r.hdmi.log.contains("147(1)"));
        r.clear();
        ok("ALLM in Auto: signal = 129(true)", r.set(FeatureId.GAME_ALLM, "signal").kind == ResultKind.DONE && r.hdmi.log.contains("129(true)"));
        // stock PictureFactory.handleGameModeState: the level radios only while the game mode reads On (isGameMode4)
        r.hdmi.option = 1;
        r.clear();
        ok("game speed in Auto: refused, no 76", r.set(FeatureId.GAME_SPEED, "top_speed").kind == ResultKind.REFUSED
                && !any(r.hdmi.log, "76("));
        ok("game speed in Auto: no value", !r.read().has(FeatureId.GAME_SPEED));
        r.clear();
        ok("game on = 147(0) + 146(0)", r.set(FeatureId.GAME_MODE, "on").kind == ResultKind.DONE && r.hdmi.log.contains("147(0)"));
        ok("game on: the game speed value is read", r.read().has(FeatureId.GAME_SPEED));
        r.hdmi.option = 1;
        r.clear();
        Result x = r.set(FeatureId.GAME_SPEED, "top_speed");
        ok("top speed from option 1 = 76(2) then the corner reset", x.kind == ResultKind.DONE && r.hdmi.log.contains("76(2)")
                && r.hal.log.contains("correctKeystoneReset(0)"));
        r.clear();
        ok("basic from option 2 = 76(1), no reset", r.set(FeatureId.GAME_SPEED, "basic").kind == ResultKind.DONE
                && r.hdmi.log.contains("76(1)") && !any(r.hal.log, "correctKeystoneReset"));
        ok("confirm before top speed", "speed_top_confirm".equals(Mt9681Features.confirmFor(FeatureId.GAME_SPEED, "top_speed", null, null, null)));
        r.hdmi.option = 1;
        r.host.answer = false;
        r.host.asked.clear();
        r.clear();
        r.set(FeatureId.GAME_SPEED, "top_speed");
        ok("top speed answered no: asked, no 76, no reset", r.host.asked.equals(List.of("speed_top_confirm"))
                && !any(r.hdmi.log, "76(") && !any(r.hal.log, "correctKeystoneReset"));
        r.host.answer = true;
        ok("no confirm for basic", Mt9681Features.confirmFor(FeatureId.GAME_SPEED, "basic", null, null, null) == null);
    }

    static void projection() {
        Rig r = new Rig("G0111");
        r.hal.put = Placement.FRONT_DESK;
        r.clear();
        Result x = r.set(FeatureId.PROJECTION_MODE, "ceiling");
        ok("ceiling from desk = put 1 + push-pull screen off (the confirmed stock path)", x.kind == ResultKind.DONE
                && r.hal.log.contains("setProjectorPutMode(1)") && r.hal.log.contains("setPushPullScreenOnOff(false)"));
        r.hal.put = Placement.FRONT_DESK;
        r.host.answer = false;
        r.host.asked.clear();
        r.clear();
        r.set(FeatureId.PROJECTION_MODE, "ceiling");
        ok("ceiling answered no: asked ceiling_desc, no put", r.host.asked.equals(List.of("ceiling_desc")) && !any(r.hal.log, "setProjectorPutMode"));
        r.host.answer = true;
        r.hal.put = 1;
        ok("confirm before the ceiling from desk", "ceiling_desc".equals(Mt9681Features.confirmFor(FeatureId.PROJECTION_MODE, "ceiling", null, 0, null)));
        ok("no confirm when already on the ceiling", Mt9681Features.confirmFor(FeatureId.PROJECTION_MODE, "ceiling", null, 1, null) == null);
        r.clear();
        x = r.set(FeatureId.PROJECTION_MODE, "table");
        ok("table = MD 8(false) + put 0", x.kind == ResultKind.DONE && r.hal.log.contains("setProjectorPutMode(0)"));
        r.clear();
        x = r.set(FeatureId.PROJECTION_REAR, "on");
        ok("rear on from front desk = put 2", x.kind == ResultKind.DONE && r.hal.log.contains("setProjectorPutMode(2)")
                && Boolean.TRUE.equals(x.after.on(FeatureId.PROJECTION_REAR)));
        r.clear();
        x = r.set(FeatureId.PROJECTION_MODE, "auto");
        ok("auto = MD 8(true), read back", x.kind == ResultKind.DONE && "auto".equals(x.after.get(FeatureId.PROJECTION_MODE)));
    }

    /** A Hal that is also the lens memory client {@code lens} (Gmpf is both in the app); the rest is {@code h}. */
    static Hal withLens(Hal h, LensMemoryHal lens) {
        return (Hal) java.lang.reflect.Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {Hal.class, LensMemoryHal.class},
                (px, m, args) -> {
                    try {
                        return m.invoke(m.getDeclaringClass() == LensMemoryHal.class ? lens : h, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    /** The family models whose menu layer and firmware offer the lens memory row, and the ones without it. */
    static final String[] LENS_MODELS = {"G0111", "G0100", "H0061", "H0062", "H0063", "G0155", "G0169", "G0171"};
    static final String[] NO_LENS_MODELS = {"G0170", "G0114", "G0115", "G0124", "G0125", "G0109", "G0110", "G0104"};

    /**
     * an earlier change (AVS user: "you cannot simply change to Lens Memory Slot 3 by command?"): the stored lens
     * positions without the page (ProjectorFeatures.LensPositions, which the network API drives). The list = the page's
     * two reads when it opens (111, then 121), a recall = the one 107 of OK on that row and nothing else, one move at a
     * time with the page's own, the app's lens screens refuse (Host.lensBusy); a model or a HAL without the row has no
     * list, refuses every move and sends nothing.
     */
    /**
     * the lens steps of the network API reach the app's screens' engines through the Host (Focuser,
     * DirectLens), only for a motor the Host names for this model; the screens' check refuses them like a recall.
     */
    static void lensSteps() throws Exception {
        Rig r = new Rig("G0111");
        r.clear();
        ok("steps: no motor named, nothing offered, nothing stepped", r.f.lensMotors().isEmpty()
                && r.f.lensStep("focus", "near", 1).kind == ResultKind.FAILED && r.host.log.isEmpty());
        r.host.motors = new java.util.LinkedHashSet<>(Arrays.asList("focus", "zoom"));
        ok("steps: the Host's motors", r.f.lensMotors().equals(r.host.motors));
        ok("steps: a named motor goes to the Host with its words", r.f.lensStep("zoom", "bigger", 3).kind == ResultKind.DONE
                && r.host.log.equals(Arrays.asList("lensStep zoom bigger 3")));
        r.host.log.clear();
        ok("steps: a motor the Host does not name fails, nothing sent", r.f.lensStep("shift", "up", 1).kind == ResultKind.FAILED
                && r.host.log.isEmpty());
        r.host.busy = ProjectorFeatures.LensPositions.SCREEN_OPEN;
        ok("steps: the screens' check answers for the steps too", ProjectorFeatures.LensPositions.SCREEN_OPEN.equals(r.f.lensBusy()));
        int shiftRows = 0;
        java.util.List<String> all = new ArrayList<>(Arrays.asList(LENS_MODELS));
        all.addAll(Arrays.asList(NO_LENS_MODELS));
        for (String model : all) {
            ModelMenu m = ModelMenu.of(model);
            if (!m.absent().contains(FeatureId.ZOOM) && !m.has(FeatureId.ZOOM_MOVE)) shiftRows++;
        }
        ok("steps: lens shift on the X50 and TITAN lines only (" + shiftRows + " models)", shiftRows == 5);
    }

    /** the Android side of the lens steps (X50Menu.AndroidSide). */
    static void lensStepsWiring(String xm) {
        ok("X50Menu: focus always, zoom with the zoom row, lens shift only on the zoom and optical shift screen (no zoom.move)",
                xm.contains("            boolean zoom = !m.absent().contains(FeatureId.ZOOM);")
                        && xm.contains("            out.add(org.lumen.menu.ProjectorFeatures.LensSteps.FOCUS);\n"
                        + "            if (zoom) out.add(org.lumen.menu.ProjectorFeatures.LensSteps.ZOOM);\n"
                        + "            if (zoom && !m.has(FeatureId.ZOOM_MOVE)) out.add(org.lumen.menu.ProjectorFeatures.LensSteps.SHIFT);"));
        ok("X50Menu: focus steps on Focuser's thread, zoom and shift on the lens screen's (DirectLens)",
                xm.contains("                return Focuser.pulse(d, steps) == steps ? Result.done(null) : Result.failed(null);")
                        && xm.contains("            return LensActivity.direct(motor, dir, steps);"));
    }

    static void lensPositions() {
        for (String model : LENS_MODELS) {
            GeometryTest.FakeLens lens = new GeometryTest.FakeLens();
            Rig r = new Rig(model, null, null, null, "", h -> withLens(h, lens));
            r.clear();
            ok(model + " lens: the row and the list", r.f.implemented().contains(FeatureId.ZOOM_MEMORY)
                    && "[1:Sofa, 3:Bed] at 3".equals(String.valueOf(r.f.lensList())));
            ok(model + " lens: the list = the page's reads 111, 121, nothing else", lens.log.equals(Arrays.asList("111", "121"))
                    && r.all().isEmpty());
            lens.log.clear();
            Result done = r.f.lensRecall(3);
            ok(model + " lens: recall 3 = the one 107(3) of OK on that row", done.kind == ResultKind.DONE
                    && lens.log.equals(Arrays.asList("107(3)")) && r.all().isEmpty() && r.host.log.isEmpty());
        }
        GeometryTest.FakeLens lens = new GeometryTest.FakeLens();
        Rig r = new Rig("G0111", null, null, null, "", h -> withLens(h, lens));
        lens.status = GeometryTest.STATUS_1338_NONE;
        ok("lens: off every position = current -1", "[1:Sofa, 3:Bed] at -1".equals(String.valueOf(r.f.lensList())));
        lens.list = GeometryTest.LIST_1338_EMPTY;
        ok("lens: an empty list", "[] at -1".equals(String.valueOf(r.f.lensList())));
        lens.list = GeometryTest.LIST_1338;
        // the app's lens screens (Host.lensBusy, main thread) refuse before anything moves
        r.host.busy = ProjectorFeatures.LensPositions.SCREEN_OPEN;
        ok("lens: a lens screen of the app in front refuses", ProjectorFeatures.LensPositions.SCREEN_OPEN.equals(r.f.lensBusy()));
        r.host.busy = null;
        ok("lens: no screen, no refusal", r.f.lensBusy() == null && r.host.log.contains("lensBusy"));
        // one move at a time: while the 107 is out, the list shows the move and a second recall sends nothing
        lens.log.clear();
        List<Object> inside = new ArrayList<>();
        lens.during = () -> {
            ProjectorFeatures.LensList now = r.f.lensList();
            inside.add(now == null ? null : now.moving);
            Result again = r.f.lensRecall(1);
            inside.add(again.kind + " " + again.reason);
        };
        ok("lens: the first move runs", r.f.lensRecall(3).kind == ResultKind.DONE);
        ok("lens: ... meanwhile the list shows the move and a second recall is refused lens_moving",
                inside.equals(Arrays.asList(true, "REFUSED lens_moving")));
        ok("lens: ... which sent nothing", lens.log.equals(Arrays.asList("107(3)", "111", "121")));
        lens.during = null;
        ok("lens: after the move the list shows none", !r.f.lensList().moving);
        // the vendor's no and a dead vendor are FAILED, and the next move may run
        lens.takes = false;
        ok("lens: the vendor says no = FAILED", r.f.lensRecall(3).kind == ResultKind.FAILED);
        lens.takes = true;
        // the option "restore without autofocus" on, but no copy with the lens shift: the position stands by the 107
        r.host.store.put(LensMemory.NO_AF + 3, "1");
        r.host.store.put(LensMemory.SNAP + 3, "s1;6;1;0;-;-;40;5;-");
        r.clear();
        lens.log.clear();
        ok("lens: a position that the vendor's recall had to bring is done, no move of Lumen's", r.f.lensRecall(3).kind == ResultKind.DONE
                && lens.log.equals(Arrays.asList("107(3)")) && r.all().isEmpty());
        r.host.store.put(LensMemory.NO_AF + 3, null);
        lens.during = () -> { throw new IllegalStateException("vendor died"); };
        ok("lens: a dead vendor = FAILED", r.f.lensRecall(3).kind == ResultKind.FAILED);
        lens.during = null;
        ok("lens: ... and the next move runs", r.f.lensRecall(1).kind == ResultKind.DONE);
        lens.list = "not json";
        ok("lens: an unreadable list reads empty, as the page shows it", "[] at -1".equals(String.valueOf(r.f.lensList())));
        // models without the row, and a HAL without the calls: nothing offered, nothing sent
        for (String model : NO_LENS_MODELS) {
            GeometryTest.FakeLens none = new GeometryTest.FakeLens();
            Rig n = new Rig(model, null, null, null, "", h -> withLens(h, none));
            n.clear();
            n.host.busy = ProjectorFeatures.LensPositions.SCREEN_OPEN;
            ok(model + " lens: no row, no list, no move, nothing sent", !n.f.implemented().contains(FeatureId.ZOOM_MEMORY)
                    && n.f.lensList() == null && n.f.lensRecall(3).kind == ResultKind.FAILED && none.log.isEmpty()
                    && n.host.log.isEmpty() && ProjectorFeatures.LensPositions.SCREEN_OPEN.equals(n.f.lensBusy()));
        }
        Rig plain = new Rig("G0111");
        ok("lens: a HAL without the lens calls has no list", plain.f.implemented().contains(FeatureId.ZOOM_MEMORY)
                && plain.f.lensList() == null && plain.f.lensRecall(3).kind == ResultKind.FAILED);
    }

    static void actionsAndScreens() {
        Rig r = new Rig("G0111");
        r.hal.kst = 1;
        ok("Auto keystone now = autoKst(), 1 = done", r.run(FeatureId.KEYSTONE_AK_NOW).kind == ResultKind.DONE && r.hal.log.contains("autoKst()"));
        r.hal.kst = 0;
        Result x = r.run(FeatureId.KEYSTONE_AK_NOW);
        ok("autoKst() not 1 = refused ak_not_started", x.kind == ResultKind.REFUSED && X50MenuTokens.R_AK.equals(x.reason));
        r.clear();
        ok("restore = the full stock reset (38, 11(50), zoom home, shift home)", r.run(FeatureId.KEYSTONE_RESTORE).kind == ResultKind.DONE
                && r.hal.log.contains("correctKeystoneReset(0)") && r.hal.log.contains("correctKeystone(50)")
                && r.hal.log.contains("zoomControl(5,10)") && r.hal.log.contains("setTiltShiftMove(13,0.0)"));
        r.clear();
        ok("Autofocus now = the remote's auto focus path", r.run(FeatureId.FOCUS_AF_NOW).kind == ResultKind.DONE && r.host.log.contains("autoFocus"));
        int halBefore = r.hal.log.size();
        ok("Turn off screen = the app's one LampOff (host), no call of the adapter's own",
                r.run(FeatureId.LAMP_OFF).kind == ResultKind.DONE && r.host.log.contains("lampOff") && r.hal.log.size() == halBefore);
        ok("Turn off screen is a feature of every X50 family model", Mt9681Features.featuresOf("G0111").contains(FeatureId.LAMP_OFF)
                && Mt9681Features.featuresOf("G0100").contains(FeatureId.LAMP_OFF) && Mt9681Features.featuresOf("G0155").contains(FeatureId.LAMP_OFF));
        for (FeatureId f : Mt9681Features.OPENED) {
            r.clear();
            if (f == FeatureId.ZOOM_MOVE) {
                ok("open " + f + " refused on the X50 (the RS30's own page)", !r.f.open(f, () -> { }) && r.host.log.isEmpty());
                continue;
            }
            if (X50FirmwareRows.firmwareOf(f) != null && !r.f.implemented().contains(f)) {   // not on this firmware
                ok("open " + f + " refused without its firmware", !r.f.open(f, () -> { }) && r.host.log.isEmpty());
                continue;
            }
            ok("open " + f, r.f.open(f, () -> { }) && r.host.log.contains("open " + f));
        }
        r.clear();
        ok("open of a non-screen feature refused", !r.f.open(FeatureId.LAMP, () -> { }) && !r.f.open(FeatureId.BOOST, () -> { }) && r.host.log.isEmpty());
        ok("Bluetooth and Network tiles: the shared menu opens them, never the adapter",
                !r.f.open(FeatureId.BLUETOOTH, () -> { }) && !r.f.open(FeatureId.NETWORK, () -> { }) && r.host.log.isEmpty());
        ok("Input tile: the shared menu's input picker, never the adapter (no Source key step)",
                !r.f.open(FeatureId.INPUT, () -> { }) && r.host.log.isEmpty());
        ok("an action the X50 lacks refused", r.run(FeatureId.KEYSTONE_FIT_NOW).kind == ResultKind.REFUSED);
        ok("a feature the X50 lacks refused, nothing sent", r.set(FeatureId.LAMP_ECO, "on").kind == ResultKind.REFUSED
                && !Mt9681Features.featuresOf("G0111").contains(FeatureId.LAMP_ECO));
    }

    /** lumen-menu v2.1: dynamic contrast (both models) and dynamic black (the Ultra only, never in PC / office / HDR Vivid). */
    static void dynamicPicture() {
        Rig u = new Rig("G0111");
        u.hal.picMode = 9;  // sport: the stock picture settings page opens (PictureSettingsRule), AI refuses it
        u.hal.dynContrast = true;
        u.hal.black = 1;
        MenuState s = u.read();
        ok("read: dynamic contrast from 114, dynamic black from 174 (on only when 1)", "on".equals(s.get(FeatureId.PICTURE_DYNAMIC_CONTRAST))
                && "on".equals(s.get(FeatureId.PICTURE_DYNAMIC_BLACK)));
        u.hal.black = 2;
        ok("174 reads 2: dynamic black off (stock: on only when 1)", "off".equals(u.read().get(FeatureId.PICTURE_DYNAMIC_BLACK)));
        u.clear();
        Result x = u.set(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
        ok("dynamic contrast off = 113(0,false), 114 read back", x.kind == ResultKind.DONE
                && u.hal.log.contains("setTvDynamicContrastEnable(0,false)") && "off".equals(x.after.get(FeatureId.PICTURE_DYNAMIC_CONTRAST)));
        u.hal.contrastTakes = false;
        u.clear();
        x = u.set(FeatureId.PICTURE_DYNAMIC_CONTRAST, "on");
        ok("vendor keeps the old dynamic contrast: failed (judged by the 114 read-back), off shown", x.kind == ResultKind.FAILED
                && u.hal.log.indexOf("setTvDynamicContrastEnable(0,true)") < u.hal.log.lastIndexOf("getTvDynamicContrastEnable(0)")
                && "off".equals(x.after.get(FeatureId.PICTURE_DYNAMIC_CONTRAST)));
        u.hal.contrastTakes = true;
        u.hal.picMode = 9;
        u.hal.black = 0;
        u.clear();
        x = u.set(FeatureId.PICTURE_DYNAMIC_BLACK, "on");
        ok("dynamic black on in sport: 34 read first, then 172(1), 174 read back", x.kind == ResultKind.DONE
                && u.hal.log.indexOf("getPictureMode(0)") >= 0
                && u.hal.log.indexOf("getPictureMode(0)") < u.hal.log.indexOf("setDynamicBlackType(1)")
                && "on".equals(x.after.get(FeatureId.PICTURE_DYNAMIC_BLACK)));
        for (int mode : new int[]{6, 25, 26}) {
            u.hal.picMode = mode;
            u.clear();
            x = u.set(FeatureId.PICTURE_DYNAMIC_BLACK, "off");
            ok("dynamic black in mode " + mode + ": refused " + Menu.dynamicBlackBlockedKey(mode) + ", no 172", x.kind == ResultKind.REFUSED
                    && Menu.dynamicBlackBlockedKey(mode).equals(x.reason) && !any(u.hal.log, "setDynamicBlackType"));
        }
        u.hal.picMode = 9;
        u.hal.blackTakes = false;
        u.clear();
        x = u.set(FeatureId.PICTURE_DYNAMIC_BLACK, "off");
        ok("vendor keeps the old dynamic black: failed, the read-back shown", x.kind == ResultKind.FAILED
                && "on".equals(x.after.get(FeatureId.PICTURE_DYNAMIC_BLACK)));
        u.clear();
        ok("dynamic black with a foreign value sends nothing", u.set(FeatureId.PICTURE_DYNAMIC_BLACK, "1").kind == ResultKind.FAILED
                && !any(u.hal.log, "setDynamicBlackType"));
        // the Ultra Max: its stock tree dianamax has the node (2026-11-14: open what stock has)
        Rig m = new Rig("G0100");
        m.hal.picMode = 9;
        m.hal.black = 1;
        m.clear();
        ok("Ultra Max: dynamic black read from 174", "on".equals(m.read().get(FeatureId.PICTURE_DYNAMIC_BLACK))
                && any(m.hal.log, "getDynamicBlackType"));
        m.hal.black = 0;
        m.clear();
        x = m.set(FeatureId.PICTURE_DYNAMIC_BLACK, "on");
        ok("Ultra Max: dynamic black on = 172(1), 174 read back", x.kind == ResultKind.DONE && m.hal.log.contains("setDynamicBlackType(1)"));
        // a model without a StockLight row: nothing read, nothing sent
        Rig n = new Rig("G0082");
        n.hal.black = 1;
        n.clear();
        ok("no StockLight row: no dynamic black read (174 never asked)", !n.read().has(FeatureId.PICTURE_DYNAMIC_BLACK)
                && !any(n.hal.log, "getDynamicBlackType"));
        n.clear();
        x = n.set(FeatureId.PICTURE_DYNAMIC_BLACK, "on");
        ok("no StockLight row: dynamic black refused, no 34 / 172 / 174", x.kind == ResultKind.REFUSED
                && !any(n.hal.log, "setDynamicBlackType") && !any(n.hal.log, "getDynamicBlackType"));
        n.hal.picMode = 9;
        ok("no StockLight row: dynamic contrast works", n.set(FeatureId.PICTURE_DYNAMIC_CONTRAST, "on").kind == ResultKind.DONE
                && n.hal.log.contains("setTvDynamicContrastEnable(0,true)"));
    }

    /** lumen-menu v2.1 level angles: the stock AngleMonitorDialog calls only while the keystone page is on screen. */
    static void angles() {
        Rig r = new Rig("G0111");
        r.hal.sw.put(HalToggle.MOVE_AK, true);
        r.hal.attitude = new float[]{359.5f, 2.25f};
        MenuState s = r.read();
        ok("no angle read outside the keystone page (no 25, no 24)", !s.has(FeatureId.KEYSTONE_ANGLE_H) && !s.has(FeatureId.KEYSTONE_ANGLE_V)
                && !any(r.hal.log, "getMotionAttitude") && !any(r.hal.log, "setMotionACalEnable"));
        List<MenuState> live = new ArrayList<>();
        r.clear();
        r.f.onScreen(MenuSpec.PICTURE, live::add);
        ok("another page: no angle call, nothing sent", r.hal.log.isEmpty() && live.isEmpty() && r.host.timers.isEmpty());
        r.f.onScreen(MenuSpec.KEYSTONE, live::add);
        ok("keystone page: stock show = 7 read, 15(2,false) (move AK on), 24(true), then 25",
                r.hal.log.equals(List.of("get MOVE_AK", "temporarySwitchTrigger(2,false)", "setMotionACalEnable(true)", "getMotionAttitude()")));
        ok("the angles go to the open page as the old row's text", live.size() == 1
                && Menu.angleText(-0.5f).equals(live.get(0).get(FeatureId.KEYSTONE_ANGLE_H))
                && Menu.angleText(2.25f).equals(live.get(0).get(FeatureId.KEYSTONE_ANGLE_V)));
        ok("next read in 500 ms and the heartbeat in 5 s", r.host.delays.contains(Menu.ANGLE_REFRESH_MS)
                && r.host.delays.contains(Sequences.ANGLE_HEARTBEAT_MS) && r.host.timers.size() == 2);
        ok("a full read on the keystone page keeps the angles", Menu.angleText(2.25f).equals(r.read().get(FeatureId.KEYSTONE_ANGLE_V)));
        r.clear();
        r.host.tick();
        ok("tick: one more 25 read and one 24 heartbeat", r.hal.log.contains("getMotionAttitude()") && r.hal.log.contains("setMotionACalEnable(true)")
                && live.size() == 2 && r.host.timers.size() == 2);
        r.clear();
        r.f.onScreen(MenuSpec.KEYSTONE, live::add);
        ok("the same page again: no second start (no 15 / 7)", !any(r.hal.log, "temporarySwitchTrigger") && !any(r.hal.log, "get MOVE_AK"));
        r.clear();
        r.host.tick();
        ok("after a new onScreen only the new reads go on: one 25, one 24 per tick", r.hal.log.stream()
                .filter("getMotionAttitude()"::equals).count() == 1 && r.hal.log.stream().filter("setMotionACalEnable(true)"::equals).count() == 1);
        r.clear();
        r.f.onScreen(null, null);
        ok("page gone: stock dismiss = 24(false), then 15(2,true) because it paused move AK",
                r.hal.log.equals(List.of("setMotionACalEnable(false)", "temporarySwitchTrigger(2,true)")));
        int before = live.size();
        r.clear();
        r.host.tick();
        ok("after the page: no read, no heartbeat, nothing sent to the menu", r.hal.log.isEmpty() && live.size() == before);
        Rig q = new Rig("G0100");
        q.hal.sw.put(HalToggle.MOVE_AK, false);
        List<MenuState> l2 = new ArrayList<>();
        q.f.onScreen(MenuSpec.KEYSTONE, l2::add);
        q.clear();
        q.f.onScreen(MenuSpec.FOCUS, l2::add);
        ok("move AK was off: the stop sends 24(false) only (15 never)", q.hal.log.equals(List.of("setMotionACalEnable(false)")));
        Rig n = new Rig("G0111");
        n.hal.attitude = null;
        List<MenuState> l3 = new ArrayList<>();
        n.f.onScreen(MenuSpec.KEYSTONE, l3::add);
        ok("no reading: nothing sent to the menu (never an invented angle), reads go on", l3.isEmpty() && n.host.delays.contains(Menu.ANGLE_REFRESH_MS));
        ok("set of an angle refused, nothing sent", n.set(FeatureId.KEYSTONE_ANGLE_H, "1").kind == ResultKind.REFUSED);
        ok("anglesState: two texts, null without a reading", X50MenuTokens.anglesState(null) == null
                && X50MenuTokens.anglesState(new float[]{1f}) == null && X50MenuTokens.anglesState(new float[]{1f, 2f}).asMap().size() == 2);
    }

    /** Which menu a key opens, the gear, the row to page map, the questions (Menu, plain Java). */
    static void openMenus() {
        String own = "org.lumen.x50.projector", home = "org.lumen.home", cover = Menu.EYEGUARD_PKG;
        ok("unknown front: no menu (fail closed)", Menu.menuOver(null) == GearOpen.NOTHING && Menu.menuOver("") == GearOpen.NOTHING);
        ok("over the eye-protection cover: the old menu", Menu.menuOver(cover) == GearOpen.COVER);
        ok("everywhere else: the quick menu D", Menu.menuOver(home) == GearOpen.QUICK && Menu.menuOver(own) == GearOpen.QUICK
                && Menu.menuOver("com.android.tv.settings") == GearOpen.QUICK);
        ok("gear over the cover, short and long: the old menu on the eye row", Menu.gear(cover, "x", own, false) == GearAction.COVER_MENU
                && Menu.gear(cover, "x", own, true) == GearAction.COVER_MENU && Menu.rowOver(cover, null) == MenuRow.EYE);
        ok("gear short on Home: the quick menu D", Menu.gear(home, "org.lumen.home.Main", own, false) == GearAction.QUICK_MENU);
        ok("gear short with the quick menu in front: the quick menu toggles it", Menu.gear(own, "org.lumen.projector.ui.PanelActivity", own, false)
                == GearAction.QUICK_MENU);
        ok("gear short with the old menu in front: closes it", Menu.gear(own, Menu.MENU_ACTIVITY, own, false) == GearAction.CLOSE_OLD_MENU);
        ok("gear long elsewhere: the profile's long action", Menu.gear(home, "x", own, true) == GearAction.LONG
                && Menu.gear(own, Menu.MENU_ACTIVITY, own, true) == GearAction.LONG);
        ok("gear with an unknown front: nothing", Menu.gear(null, null, own, false) == GearAction.NOTHING
                && Menu.gear(null, null, own, true) == GearAction.NOTHING);
        ok("MENU_ACTIVITY is the old menu class", Menu.MENU_ACTIVITY.equals(own + ".MenuActivity"));
        // rows -> pages of D: every page a key, a Home tile or a screen's BACK names is a MenuSpec section
        Set<String> sections = new HashSet<>(Arrays.asList(MenuSpec.KEYSTONE, MenuSpec.FOCUS, MenuSpec.PICTURE, MenuSpec.SOUND,
                MenuSpec.PROJECTION, MenuSpec.GAME, MenuSpec.EYE, MenuSpec.GENERAL, MenuSpec.LAMP));
        for (MenuRow r : MenuRow.values()) {
            String sec = Menu.sectionOf(r);
            ok("row " + r + " opens a page of D (" + sec + ")", sec == null ? r == MenuRow.HDMI_INPUTS : sections.contains(sec));
        }
        ok("no row: the card", Menu.sectionOf(null) == null);
        ok("the screens' BACK rows: corners, zoom, manual focus", MenuSpec.KEYSTONE.equals(Menu.sectionOf(MenuRow.MANUAL_KEYSTONE))
                && MenuSpec.KEYSTONE.equals(Menu.sectionOf(MenuRow.ZOOM_SHIFT)) && MenuSpec.FOCUS.equals(Menu.sectionOf(MenuRow.MANUAL_FOCUS)));
        ok("keystone key: the keystone page", MenuSpec.KEYSTONE.equals(Menu.sectionOf(MenuRow.AUTO_KEYSTONE)));
        ok("HDMI rows on D's picture page, game rows on its game page", MenuSpec.PICTURE.equals(Menu.sectionOf(MenuRow.HDMI_VERSION))
                && MenuSpec.PICTURE.equals(Menu.sectionOf(MenuRow.HDMI_RANGE)) && MenuSpec.GAME.equals(Menu.sectionOf(MenuRow.GAME_MODE))
                && MenuSpec.GAME.equals(Menu.sectionOf(MenuRow.ALLM)) && MenuSpec.GAME.equals(Menu.sectionOf(MenuRow.GAME_SPEED)));
        ok("light row = D's light bar, system rows = All settings, eye = the eye popup", MenuSpec.LAMP.equals(Menu.sectionOf(MenuRow.LIGHT))
                && MenuSpec.GENERAL.equals(Menu.sectionOf(MenuRow.SLEEP_TIMER)) && MenuSpec.EYE.equals(Menu.sectionOf(MenuRow.EYE)));
        for (String t : new String[]{"eye_off_desc", "eye_on_desc", "speed_top_confirm", "ceiling_desc"}) {
            String[] q = Menu.question(t);
            ok("question " + t + ": title, the same message, OK", q != null && q.length == 3 && t.equals(q[1]));
        }
        ok("every adapter question has a stock dialog", Menu.question(Mt9681Features.confirmFor(FeatureId.EYE, "off", true, null, null)) != null
                && Menu.question(Mt9681Features.confirmFor(FeatureId.EYE, "rest", false, null, null)) != null
                && Menu.question(Mt9681Features.confirmFor(FeatureId.GAME_SPEED, "top_speed", null, null, null)) != null
                && Menu.question(Mt9681Features.confirmFor(FeatureId.PROJECTION_MODE, "ceiling", null, 0, null)) != null);
        ok("an unknown question: none (nothing asked, nothing written)", Menu.question("lens.warp") == null && Menu.question(null) == null);
    }

    /**
     * The quick menu D wiring (sources): the shared MenuController in the ACTIVITY host only (never OverlayHost, never an
     * overlay window or permission), the old MenuActivity only over LumenEyeGuard's cover, the module's PanelActivity
     * declared, the X50 pages and texts reused.
     */
    static void wiring(File app, File gsi) throws Exception {
        List<File> src = new ArrayList<>();
        collect(new File(app, "src"), src);
        int controllers = 0;
        for (File f : src) {
            String code = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)
                    .replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
            for (String b : new String[]{"OverlayHost", "OverlayPanelHost", "TYPE_APPLICATION_OVERLAY", "addStatic("}) {
                ok(f.getName() + " never uses an overlay window (" + b + ")", !code.contains(b));
            }
            controllers += code.split("new MenuController\\(", -1).length - 1;
            if (!f.getName().equals("X50Menu.java")) ok(f.getName() + " builds no MenuController", !code.contains("new MenuController("));
        }
        // step 4: the core's panel/ProjectorMenu builds the one MenuController with the family's window host (Family.menuHost)
        String pm = new String(Files.readAllBytes(new File(gsi, "apps/LumenProjector/core/src/org/lumen/projector/panel/ProjectorMenu.java").toPath()), StandardCharsets.UTF_8);
        String fam = new String(Files.readAllBytes(new File(gsi, "vendors/xgimi/hal/mt9681-aidl/src/org/lumen/projector/Family.java").toPath()), StandardCharsets.UTF_8);
        ok("one MenuController in the app: the core's ProjectorMenu, none in the host", controllers == 0
                && pm.contains("            sMenu = host == null ? new MenuController(app, f, Family.menuPages(app, f))\n                    : new MenuController(app, f, Family.menuPages(app, f), host);"));
        String xm = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/X50Menu.java").toPath()), StandardCharsets.UTF_8);
        lensStepsWiring(xm);
        ok("X50Menu: the menu in the activity host", pm.contains("            PanelHost host = Family.menuHost(app);")
                && fam.contains("        return org.lumen.x50.projector.X50Menu.host(app);")
                && xm.contains("        ActivityPanelHost h = ActivityPanelHost.install(app, (ctx, text) -> TvFocus.toast(ctx, text, false),")
                && xm.contains("        if (!h.hasStaticLayers()) h.setLayers(new CoverLayers(app, () -> eyeCoverUp(KeyReceiver.topPackage(app))));")
                && xm.contains("    static Boolean eyeCoverUp(String top) { return top == null ? null : EYE_GUARD.equals(top); }")
                && xm.contains("    static final String EYE_GUARD = \"org.lumen.x50.eyeguard\";")
                && fam.contains("        return new org.lumen.x50.projector.X50MenuPages(app);")
                && xm.contains("    static MenuController get(Context c) {\n        return ProjectorMenu.get(c);\n    }"));
        ok("ProjectorMenu: a new menu on the first use in a new locale where the family asks for it (the MT9681 one)",
                fam.contains("    public static final boolean MENU_LOCALE_REBUILD = true;")
                && pm.contains("        if (Family.MENU_LOCALE_REBUILD && sMenu != null\n                && !app.getResources().getConfiguration().getLocales().get(0).equals(sLocale)) {\n            sMenu.close();")
                && pm.contains("            if (Family.MENU_LOCALE_REBUILD) sLocale = app.getResources().getConfiguration().getLocales().get(0);"));
        ok("X50Menu: every new panel past the front check (never over the cover, nothing when unknown)",
                xm.contains("@Override public boolean mayShow() { return Menu.menuOver(KeyReceiver.topPackage(app)) == GearOpen.QUICK; }")
                        && xm.contains("@Override public String front() { return KeyReceiver.topPackage(app); }"));
        // G1: the game menu with the X50 calls in the same activity host and gate, from App
        ok("X50Menu: the game menu with X50GameIo in the activity host", xm.contains("        ProjectorMenu.installGameMenu(app);")
                && pm.contains("            GameMenu.install(c, io, Family.menuHost(c));")
                && fam.contains("        return new org.lumen.projector.panel.X50GameIo();"));
        ok("X50Menu: the adapter gets Gmpf as its 3D HAL and the eye options of the model's menu profile", xm.contains(
                "new Mt9681Features(g, g, g, g, g, g, g, SystemProperties::set, App.bootModel(),\n                SystemProperties.get(HashRule.FIRMWARE_PROP, \"\"), HAL, MAIN::post, side,\n"
                + "                MenuController.profile(app).options(FeatureId.EYE));")
                && fam.contains("        return org.lumen.x50.projector.X50Menu.newFeatures(app);"));
        // a stored lens position is not recalled while a lens, keystone or focus screen of the app holds
        // the motors (KeyTools tool screens, a geometry close still owed, the focus motor), and the network API reaches the
        // adapter's positions only where the menu offers the lens memory row, the screens check on the main thread
        ok("X50Menu: the lens screens refuse a recall", xm.contains(
                "            boolean busy = org.lumen.menu.KeyTools.front() != null || GeometryOwed.any() || Focuser.isMoving();\n"
                + "            return busy ? org.lumen.menu.ProjectorFeatures.LensPositions.SCREEN_OPEN : null;"));
        String remote = new String(Files.readAllBytes(new File(gsi, "apps/core/lumen-menu/src/org/lumen/projector/panel/MenuRemote.java").toPath()),
                StandardCharsets.UTF_8);
        ok("MenuRemote: the lens positions only with the lens memory row, the screens check on main, a silent main refuses",
                remote.contains("        return dev instanceof ProjectorFeatures.LensPositions && has(FeatureId.ZOOM_MEMORY)\n")
                && remote.contains("        String why = onMain(() -> {\n            String b = l != null ? l.lensBusy() : st.lensBusy();\n")
                && remote.contains("        return why == null ? \"not_ready\" : why.isEmpty() ? null : why;")
                && remote.contains("        return l == null ? Outcome.FAILED : after(outcome(l.lensRecall(id)));"));
        ok("X50Menu: a value changed by itself re-reads the shown menu on the main thread (MenuController.refreshIfShowing)",
                xm.contains("            MAIN.post(() -> { MenuController menu = menu(); if (menu != null) menu.refreshIfShowing(); });")
                        && xm.contains("            MenuController m = menu();")
                        && xm.contains("            return menu != null ? menu : ProjectorMenu.built();"));
        // the remote's 3D key (MenuRequest.QUICK_3D): the panel receiver takes it and opens the 3D popup past the front check
        String pr = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/PanelReceiver.java").toPath()), StandardCharsets.UTF_8);
        int q3 = pr.indexOf("if (MenuRequest.ours(i.getAction())) {");
        ok("PanelReceiver: the 3D key and the other key actions open their place through KeyReceiver.openMenu, only on an X50 family model", q3 > 0
                && pr.indexOf("if (i == null || !App.isX50()) return;") < q3
                && pr.indexOf("String place = MenuRequest.place(i.getAction(), null);", q3) > q3
                && pr.indexOf("KeyReceiver.openMenu(c, null, place);", q3) > q3
                && pr.indexOf("if (!ACTION.equals(i.getAction())) return;") > q3);
        String kr = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/KeyReceiver.java").toPath()), StandardCharsets.UTF_8);
        ok("KeyReceiver.openMenu: a row opens its section, every section past the same front check",
                kr.contains("        openMenu(c, asked, Menu.sectionOf(asked), false);") && kr.contains("                else X50Menu.show(c, section);")
                        && !kr.contains("X50Menu.show(c, Menu.sectionOf(asked));"));
        String mf = new String(Files.readAllBytes(new File(app, "AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        int rcv = mf.indexOf("android:name=\".PanelReceiver\"");
        String rcvDecl = rcv < 0 ? "" : mf.substring(rcv, mf.indexOf("</receiver>", rcv));
        ok("manifest: PanelReceiver takes QUICK_3D under the SHOW_PANEL permission", rcvDecl.contains("<action android:name=\"org.lumen.projector.action.QUICK_3D\" />")
                && rcvDecl.contains("android:permission=\"org.lumen.projector.permission.SHOW_PANEL\""));
        String appCode = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/App.java").toPath()), StandardCharsets.UTF_8);
        ok("App installs the game menu at process start", appCode.contains("            X50Menu.installGameMenu(this);")
                && appCode.indexOf("X50Menu.installGameMenu(this);") > appCode.indexOf("if (!isX50()) {"));
        int installs = 0;
        for (File f : src) {
            String code = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
            installs += code.split("GameMenu\\.install\\(", -1).length - 1;
        }
        String owner = new String(Files.readAllBytes(new File(gsi, "apps/LumenProjector/core/src/org/lumen/projector/panel/ProjectorMenu.java").toPath()), StandardCharsets.UTF_8);
        int core = owner.split("GameMenu\\.install\\(", -1).length - 1;
        ok("one GameMenu.install in the app, in the core's ProjectorMenu (" + installs + " host, " + core + " core)", installs == 0 && core == 1);
        ok("X50Menu: questions inside the menu, no menu = no", xm.contains("if (q == null || m == null || !m.isShowing()) {")
                && xm.contains("m.confirm(str(q[0]), str(q[1]), str(q[2]), yes);") && xm.contains("no.run();"));
        ok("X50Menu: an okFirst question is the same confirm page with the focus on OK",
                xm.contains("if (Menu.okFirst(text) && shown instanceof PagedPanel) {")
                && xm.contains("m.push(okFirstPage((PagedPanel) shown, str(q[0]), str(q[1]), str(q[2]), yes));")
                && xm.contains("DialogPanel.confirmPage(app, panel, title, msg, ok, app.getString(R.string.lumen_m_cancel), () -> {")
                && xm.contains("return p.setInitialFocus(msg != null ? 1 : 0);"));
        String key = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/KeyReceiver.java").toPath()), StandardCharsets.UTF_8);
        ok("gear: Menu.gear decides", key.contains("GearAction a = Menu.gear(top, front == null ? null : front.getClassName(), c.getPackageName(), longPress);"));
        ok("gear short = the quick menu D", key.contains("X50Menu.gearShort(c);"));
        ok("gear long = the profile's long action, the old long press as fallback", key.contains("X50Menu.gearLong(c, () -> gearLongFallback(c));"));
        ok("keys / Home / BACK: the quick menu on the row's page", key.contains("openMenu(c, asked, Menu.sectionOf(asked), false);")
                && key.contains("else X50Menu.show(c, section);")
                && key.contains("switch (Menu.menuOver(top)) {"));
        // the old menu opens only from openCoverMenu (and its own close) and only on the eye row
        int oldOpens = key.split("new Intent\\(c, MenuActivity\\.class\\)", -1).length - 1;
        ok("the old menu: only over the cover (openCoverMenu) and its close", oldOpens == 2
                && key.contains("MenuRow row = Menu.rowOver(Menu.EYEGUARD_PKG, asked);"));
        for (File f : src) {
            if (f.getName().equals("KeyReceiver.java") || f.getName().equals("MenuActivity.java")) continue;
            String code = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            ok(f.getName() + " never opens the old menu", !code.contains("MenuActivity.class"));
        }
        String fa = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/FocusActivity.java").toPath()), StandardCharsets.UTF_8);
        ok("manual focus from D: BACK back to D's focus page", fa.contains("KeyReceiver.openMenu(getApplicationContext(), MenuRow.MANUAL_FOCUS);")
                && fa.contains(".putExtra(EXTRA_FROM_MENU, fromMenu)"));
        String manifest = new String(Files.readAllBytes(new File(app, "AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        ok("LumenProjector does not ask for overlay windows", !manifest.contains("SYSTEM_ALERT_WINDOW")
                && !manifest.contains("INTERNAL_SYSTEM_WINDOW"));
        int pa = manifest.indexOf("android:name=\"org.lumen.projector.ui.PanelActivity\"");
        String paDecl = pa < 0 ? "" : manifest.substring(pa, manifest.indexOf("/>", pa));
        ok("the module's PanelActivity declared: not exported, translucent MenuTheme, own task, no history", pa > 0
                && paDecl.contains("android:exported=\"false\"") && paDecl.contains("android:theme=\"@style/MenuTheme\"")
                && paDecl.contains("android:taskAffinity=") && paDecl.contains("android:noHistory=\"true\""));
        String styles = new String(Files.readAllBytes(new File(app, "res/values/styles.xml").toPath()), StandardCharsets.UTF_8);
        ok("MenuTheme is translucent, no dim, no window animation", styles.contains("<item name=\"android:windowIsTranslucent\">true</item>")
                && styles.contains("<item name=\"android:backgroundDimEnabled\">false</item>")
                && styles.contains("<item name=\"android:windowAnimationStyle\">@null</item>"));
        String ah = new String(Files.readAllBytes(new File(gsi, "apps/core/lumen-menu/src/org/lumen/projector/ui/ActivityPanelHost.java").toPath()),
                StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
        ok("the activity host adds no window of its own (no WindowManager.addView, no overlay type)", !ah.contains("TYPE_APPLICATION_OVERLAY")
                && !ah.contains(".addView(root, lp)") && !ah.contains("getSystemService(WindowManager") && ah.contains("frame.addView(root, place("));
        String show = ah.substring(ah.indexOf("public boolean show(Panel p) {"));
        ok("the activity host asks the device's gate before a new panel, before it closes the shown one",
                show.indexOf("if (!allowed()) {") > 0 && show.indexOf("if (!allowed()) {") < show.indexOf("if (current != null) dismiss(current, false);")
                && show.indexOf("if (!allowed()) {") < show.indexOf("return mount(p);"));
        String gateCode = ah.substring(ah.indexOf("private boolean allowed() {"));
        gateCode = gateCode.substring(0, gateCode.indexOf("\n    }\n") + 6);
        ok("a failing gate answers no (fail closed)", gateCode.contains("return gate.mayShow();")
                && gateCode.replaceAll("\\s+", " ").contains("} catch (Throwable t) { Log.w(TAG, \"gate: \" + t); return false; }"));
        ok("the activity host draws no static layer", ah.contains("@Override public boolean addStatic(View v, WindowManager.LayoutParams lp) {")
                && ah.substring(ah.indexOf("public boolean addStatic(")).indexOf("return false;") < ah.substring(ah.indexOf("public boolean addStatic(")).indexOf("}"));
        // the sleep page's choices: the shared power_timer_min text in every locale (no new translation)
        String[] locales = {"", "-ar", "-be", "-de", "-es", "-fr", "-it", "-ja", "-kk", "-ko", "-pl", "-pt", "-pt-rBR", "-ru",
                "-tr", "-uk", "-zh-rCN", "-zh-rTW"};
        for (String loc : locales) {
            String mine = stringIn(new File(app, "res/values" + loc + "/strings_sleep.xml"), "sleep_minutes");
            String shared = stringIn(new File(gsi, "apps/LumenProjector/core/res/values" + loc + "/strings_power.xml"), "power_timer_min");
            ok("sleep_minutes = apps/LumenProjector/core power_timer_min in values" + loc, mine != null && mine.equals(shared));
        }
        String pages = new String(Files.readAllBytes(new File(app, "src/org/lumen/x50/projector/X50MenuPages.java").toPath()), StandardCharsets.UTF_8);
        ok("sleep page: the old row's steps, SleepAlarm only", pages.contains("for (int m : Menu.SLEEP_MINUTES) {")
                && pages.contains("SleepAlarm.set(app, m);") && !pages.contains("Gmpf") && !pages.contains("hal."));
        ok("no remote page of its own: Pair remote and Remote buttons are module rows of the shared menu (ModuleScreens)",
                !pages.contains("RemotePairing") && !pages.contains("KeyBindActivity"));
    }

    /** The text of NAME as the APK resolves it (ProjectorTest.stringOf: aliases of lumen-common-strings followed). */
    static String stringIn(File f, String name) throws Exception {
        return ProjectorTest.stringOf(f, name);
    }

    /** Static checks of the sources: no ambient light, laser current or boost setter anywhere in the app. */
    static void statics(File app) throws Exception {
        List<File> src = new ArrayList<>();
        collect(new File(app, "src"), src);
        String[] banned = {"setALOnOff", "getALOnOff", "getAmbientLight", "AL_ON_OFF", "AMBIENT_LIGHT", "setDlpLumensComponentRGBLevel",
                "getDlpLumensComponentRGBLevel", "LUMENS_COMPONENT", "setLensDispMode", "SET_LENS_DISP_MODE", "setDispLumensLevel",
                "getDispLumensLevel", "setHumanDetectOnOffEx", "setHumanDetectScreenOnOff", "Xlab"};
        for (File f : src) {
            String t = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            String code = t.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
            // rs30-power: the one 66 Call (true only, the stock power key relight) is named by GmpfCall alone
            if (f.getName().equals("GmpfCall.java")) {
                ok("GmpfCall names 66 once, true only", Check.count(code, "\"setHumanDetectScreenOnOff\"") == 1
                        && code.contains("HalCodes.DM_SET_HUMAN_DETECT_SCREEN_ON_OFF, \"setHumanDetectScreenOnOff\", \"1\")"));
                code = code.replace("\"setHumanDetectScreenOnOff\", \"1\")", "");
                // x50-picture-stock: the stock Boost switch 151, one Call, 0 / 1 only
                String boost = "SET_LENS_DISP_MODE(GmpfIface.DISPLAY, HalCodes.DM_SET_LENS_DISP_MODE, \"setLensDispMode\", \"0..1\")";
                ok("GmpfCall names 151 once, 0..1 only", Check.count(code, "\"setLensDispMode\"") == 1 && code.contains(boost));
                code = code.replace(boost, "");
            }
            // and only its constant (HalCodes) and its one sender (Gmpf.lensDispModeSet, behind the Boost guard)
            if (f.getName().equals("HalCodes.java")) {
                ok("HalCodes names 151 once", Check.count(code, "DM_SET_LENS_DISP_MODE = 151;") == 1 && Check.count(code, "SET_LENS_DISP_MODE") == 1);
                code = code.replace("DM_SET_LENS_DISP_MODE = 151;", "");
            }
            if (f.getName().equals("Gmpf.java")) {
                String send = "return call(GmpfCall.SET_LENS_DISP_MODE, p -> p.writeInt(mode), Parcel::readBoolean);";
                ok("Gmpf sends 151 once", Check.count(code, "SET_LENS_DISP_MODE") == 1 && code.contains(send));
                code = code.replace(send, "");
            }
            for (String b : banned) ok(f.getName() + " never names " + b, !code.contains(b));
        }
        // the adapter: Mt9681Features and its sections (X50*Rows, X50MenuTokens)
        StringBuilder adb = new StringBuilder();
        for (File f : new File(app, "src/org/lumen/x50/projector").listFiles()) {
            if (f.getName().matches("Mt9681Features\\.java|X50MenuTokens\\.java|X50\\w*Rows\\w*\\.java")) {
                adb.append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            }
        }
        String ad = adb.toString().replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
        ok("the adapter implements ProjectorFeatures", ad.contains("implements ProjectorFeatures"));
        ok("the adapter checks every light row against the model's StockLight row",
                ad.contains("return features.contains(row) && env.light != null && env.light.has(row);")
                        && ad.contains("boolean lamp() { return stock(FeatureId.LAMP); }")
                        && ad.contains("boolean dynamicBlack() { return stock(FeatureId.PICTURE_DYNAMIC_BLACK); }")
                        && ad.contains("boolean iris() { return stock(FeatureId.PICTURE_IRIS); }"));
        ok("the adapter asks the stock iris refusal before the iris is sent", ad.indexOf("Sequences.irisRefusal(hal.pictureMode(), v, env.light)")
                < ad.indexOf("Sequences.irisSend(hal, v)") && ad.contains("Sequences.irisRefusal(hal.pictureMode(), v, env.light)"));
        ok("the adapter never touches the eye guard", !ad.contains("eyeguard") && !ad.contains("EyeGuard") && !ad.contains("Cover"));
        // x50-1338-menu: the plain Java firmware data of lumen-hal (GmpfFirmware, GmpfModel) is no transport
        ok("the adapter sends nothing on its own (no Gmpf, no transport)",
                !java.util.regex.Pattern.compile("\\bGmpf\\b").matcher(ad).find() && !ad.contains("AidlTransport"));
        Set<FeatureId> names = Arrays.stream(Mt9681Features.BASE).collect(Collectors.toSet());
        ok("BASE has no lamp and no dynamic black", !names.contains(FeatureId.LAMP) && !names.contains(FeatureId.PICTURE_DYNAMIC_BLACK));
    }

    static void collect(File d, List<File> out) {
        File[] l = d.listFiles();
        if (l == null) return;
        for (File f : l) {
            if (f.isDirectory()) collect(f, out);
            else if (f.getName().endsWith(".java")) out.add(f);
        }
    }
}
