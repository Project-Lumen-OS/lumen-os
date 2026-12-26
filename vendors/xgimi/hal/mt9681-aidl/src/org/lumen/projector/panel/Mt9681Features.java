// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.audio.OutputState;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.menu.TemperatureText;
import org.lumen.menu.sound.OutputRows;
import org.lumen.menu.utils.MenuValues;
import org.lumen.projector.display.StereoRun;
import org.lumen.projector.eye.EyeSequences;
import org.lumen.projector.game.GamePicture;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.GameWrites;
import org.lumen.projector.geometry.GeometrySession;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.ModelRows;
import org.lumen.projector.picture.NarrowLight;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.source.HdmiSequences;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.projector.panel.MenuTokens.*;

/**
 * The X50 adapter of the shared projector menu (apps/core/lumen-menu): the features of
 * devices/g0111/menu.json (X50 Ultra), devices/g0100/menu.json (X50 Ultra Max), devices/g0155/menu.json (RS30 Ultra
 * Max, its own picture modes and eye switch: ModelMenu) and devices/h0062, h0063 (TITAN Noir Pro and Max), each mapped
 * onto the X50 stock
 * sequences this app already sends ({@link Sequences}, {@link HdmiSequences}) through its own allow-listed transport
 * ({@code Gmpf}, research/allowed_lumenprojector.tsv). Plain Java (host-tested by the X50*Test classes): the Android side
 * (screens, Android pages, the audio output path) is the {@link Host}.
 *
 * Built by composition: one section per menu area reads and writes its rows ({@link Mt9681Rows}: Mt9681EyeRows,
 * Mt9681KeystoneRows, Mt9681PictureRows, Mt9681SoundRows, Mt9681ProjectionRows, Mt9681HdmiRows), the tokens and their wire values
 * are {@link MenuTokens}; this class holds the model's features, the threads, the stock confirmations and the
 * Android side.
 *
 * Rules kept in the sections, not in the menu:
 * - The light source level (DisplayManager 6 / 7, the Boost read 152), the dynamic black (172 / 174) and the iris
 *   (GmTvManager 199 / 200) exist where this model's stock has them ({@link StockLight}, one row per model of the
 *   family table, the iris options in its tree order). A model without a row has none: not implemented, not read and
 *   refused (Gmpf.stockGuard refuses the calls as well). While the iris reads dynamic, f5.5 or f7 the light level is
 *   refused (IrisRule), the iris is refused in the office and performance picture modes and where the vendor takes only
 *   f/2.0 (PicturePageSequences.irisRefusal). The Boost step where the model's stock has it (StockLight: support_brightness_boost
 *   2): two RIGHT presses at 10 send the stock setLensDispMode(1) and the level 11, two LEFT presses on Boost
 *   setLensDispMode(0) and 10 (BoostRows), refused in 3D and, switching on, during an IMAX video; a model
 *   without the Boost never reads or sends 151 / 152. The dynamic black level tuning (192 / 193) only under the dynamic
 *   black of the models whose stock tree has it, gone while the dynamic black is off. The dynamic black
 *   sends nothing in a picture mode where the vendor refuses it (PC, office, HDR Vivid): refused with the old row's
 *   reason (MenuTokens.dynamicBlackBlocked).
 * - Level angles (MotionDetectionManager 25, read only): only while the keystone page is on screen
 *   ({@link ProjectorFeatures.Live}), inside the stock AngleMonitorDialog calls of {@link GeometrySequences.AngleWatch} (move AK
 *   paused, 24 heartbeat every 5 s, both undone when the page goes), read again every 500 ms as the stock dialog.
 * - Strong effect (Harman Kardon / DTS Virtual:X) and volume balance: the stock sound page calls (SoundHal, SoundSequences),
 *   on every X50 family model (the node is on each tree). The key sounds, colour vision and the focus picture are
 *   the shared menu's own rows ({@link FeatureId#own}). The temperature row reads
 *   TemperatureManager 6 (read only, the stock About page row) on every X50 family tree.
 * - Sleep timer and remote pairing send no vendor call: pages of the shared menu (lumen-menu SleepTimerPage, RemotePairing of apps/core/lumen-remote).
 * - Eye protection: only the stock user-row calls (DisplayManager 61 + persist.sys.humandetect.enable, 126; reads 62,
 *   127); 126 / 127 only where the eye row of the model's menu profile offers the modes (MenuTokens.eyeModes: the
 *   x50 and rs30 line layers; the RS30 old line keeps the switch). The safety cover is LumenEyeGuard's and is not part
 *   of this interface.
 * - HDMI rows send nothing off HDMI ({@link HdmiSequences#needHdmi}); ALLM only while the game mode reads Auto; the
 *   aspect ratio not in the game picture mode or while the game mode is on (stock checkImageRatioMutex).
 * - The rows of the stock picture settings page refuse every write while the game mode is on and in the AI or performance
 *   picture mode unless Dolby Vision plays (shared PictureSettingsRule, Mt9681ProRows.pageRule), as the stock page refuses
 *   to open.
 * - 3D ({@link Mt9681Stereo}): the modes of this model's stock tree, the stock refusal list before any mode but Off, the
 *   read-back after the vendor's black frame, and while 3D is on a watch that turns it off once no video plays.
 * - Values whose stock menu asks first (eye protection, top game speed, ceiling, the performance picture mode): {@link #set}
 *   answers with the question ({@link Mt9681Rules#question}, Result.ask) and sends nothing, {@link #setConfirmed} writes. Whoever has
 *   no screen for a question (the network, a Store module, the serial port) comes through setConfirmed at once.
 */
public final class Mt9681Features implements ProjectorFeatures, ProjectorFeatures.Live, ProjectorFeatures.LensPositions,
        ProjectorFeatures.LensSteps {

    /** The Android side: screens, Android pages, the audio output path. Main thread unless noted. */
    public interface Host {
        /** The sections of the menu that only some models have (the app: Mt9681Parts). */
        default Mt9681Rows[] sections(RowsEnv env) { return new Mt9681Rows[0]; }

        /** The screens that this app has, of {@link ModelRows#OPENED}: a row that would open another one is not offered. */
        default Set<FeatureId> screens() { return EnumSet.copyOf(Arrays.asList(ModelRows.OPENED)); }

        /** The stored lens positions, null in an app without the lens memory. */
        default LensPositions lens() { return null; }

        /** The user's light level at the narrow stops of the iris, null in an app without that option. */
        default NarrowLight narrowLight() { return null; }

        /** Opens a SCREEN or TILE feature in place of the menu; {@code back} brings the menu back. */
        boolean open(FeatureId screen, Runnable back);

        /** The remote's auto focus (Mt9681Keys.autoFocus: stop a manual focus move, then ProjectorFocusManager 8(44)). */
        void autoFocus();

        /** The sound output and its choices (lumen-audio SoundOutput); false: not offered now. */
        OutputState sound();

        boolean chooseOutput(String kind);

        boolean chooseFormat(String format);

        /** eARC switch changed by the user (EarcLink.userChanged). */
        void earcChanged(boolean on);

        /** The writes of the game mode, on the thread of the game menu (Mt9681Game); null in an app without the game mode. */
        default GameWrites game() { return null; }

        /** Sleep on the HAL thread (read-back retries). */
        void pause(long ms);

        /** The HDMI port of the session on screen (1..3, the colour gamut's source), -1 for none. Any thread, no HAL call. */
        default int hdmiPort() { return -1; }

        /** The vendor ids of the user's picture modes (lumen-menu CustomPictures.ids). Any thread. */
        default Set<Integer> userModes() { return Collections.emptySet(); }

        /** The vendor made the user's picture mode {@code id} just now (CustomPictures.made). */
        default void userModeMade(int id) {}

        /** Runs {@code r} on the main thread {@code ms} later (the level angle reads and their heartbeat). */
        void later(Runnable r, long ms);

        /** The stock "Turn off screen" (lamp.off): the app's one shared LampOff (Mt9681LampOff). Main thread. */
        void lampOff(Consumer<Result> cb);

        /**
         * Any thread: a value changed by itself (the 3D watch turned 3D off), the open quick menu reads again
         * (MenuController.refreshIfShowing, the shared path the Z9X panel takes after its 3D watch).
         */
        void menuChanged();

        /**
         * Main thread: why no stored lens position may be recalled now, a lens, keystone or focus screen of the app in
         * front or still holding the vendor ({@link LensPositions#SCREEN_OPEN}), or null.
         */
        default String lensBusy() { return null; }

        /** The lens motors the app's screens move on this model (FocusPanel, ZoomPart). Any thread. */
        default java.util.Set<String> lensMotors() { return java.util.Collections.emptySet(); }

        /** The network API's steps of one motor with the screens' engines (Focuser, Mt9681Zoom); the caller's thread. */
        default Result lensStep(String motor, String dir, int steps) { return Result.failed(null); }
    }

    // ------------------------------------------------------------------ the adapter: the sections, composed

    private final Clients vendor;
    private final Executor halThread, main;
    private final Host host;
    private final Set<FeatureId> features;
    /** this model's picture mode list has IMAX Enhanced (its stock feature.xml support_imax) */
    private final boolean imaxMode;
    /** GeometrySession.gameFast as the last state read found it (HAL thread writes, main thread reads). */
    private volatile boolean gameFast;
    /** The picture settings page reads of the last state read, for the press before a row moves (same threads). */
    private volatile PictureSettingsRule.Reads pageReads;
    private final Mt9681EyeRows eye;
    private final Mt9681KeystoneRows keystone;
    private final Mt9681PictureRows picture;
    private final Mt9681ProRows proRows;
    private final Mt9681ColorRows colorRows;
    private final Mt9681SoundRows sound;
    private final Mt9681ProjectionRows projection;
    private final Mt9681HdmiRows hdmiRows;
    private final Mt9681GameRows gameRows;
    private final Mt9681PowerRows power;
    private final Mt9681CustomRows custom;
    /** The sections that only some models have. */
    private final Mt9681Rows[] parts;
    /** The sections a write goes to; each answers null for a feature that is not its own. */
    private final Mt9681Rows[] writers;
    /** The stored lens positions where this unit offers the lens memory row (zoom.memory), else null. */
    private final LensPositions lens;

    /**
     * {@code firmware}: that of the stock which runs (ro.vendor.build.version.incremental), "" unknown. {@code eyeOptions}: what the eye row of the model's menu
     * offers, null for the switch.
     */
    public Mt9681Features(Clients vendor, EyeSequences.Props props, String bootModel, String firmware, Executor halThread, Executor main, Host host, List<String> eyeOptions) {
        this.vendor = vendor;
        this.halThread = halThread;
        this.main = main;
        this.host = host;
        Set<FeatureId> rows = ModelRows.of(bootModel, firmware);
        this.features = ModelRows.ofUnit(host == null ? rows : ModelRows.withScreens(rows, host.screens()), bootModel, host == null ? null : host.narrowLight());
        PictureHolds.offer(this.features);                  // the settings Same contrast and DBLE everywhere holds
        this.imaxMode = ModelMenu.of(bootModel).pictureTokens().contains(MenuTokens.PM_IMAX);
        RowsEnv env = new RowsEnv(vendor, props, bootModel, firmware, halThread, main, host, features, this::readNow, eyeOptions);
        this.eye = new Mt9681EyeRows(env);
        this.keystone = new Mt9681KeystoneRows(env);
        this.picture = new Mt9681PictureRows(env);
        this.proRows = new Mt9681ProRows(env);
        this.colorRows = new Mt9681ColorRows(env);
        this.sound = new Mt9681SoundRows(env);
        this.projection = new Mt9681ProjectionRows(env);
        this.hdmiRows = new Mt9681HdmiRows(env);
        this.gameRows = new Mt9681GameRows(env, proRows, this::writeGame);
        this.power = new Mt9681PowerRows(env);
        this.custom = new Mt9681CustomRows(env);
        this.parts = host == null ? new Mt9681Rows[0] : host.sections(env);
        Mt9681Rows[] own = {keystone, picture, proRows, colorRows, eye, sound, hdmiRows, gameRows, projection, power, custom};
        this.writers = Arrays.copyOf(own, own.length + parts.length);
        System.arraycopy(parts, 0, writers, own.length, parts.length);
        this.lens = host != null && features.contains(FeatureId.ZOOM_MEMORY) ? host.lens() : null;
    }

    /** The eye protection itself, for the card over LumenEyeGuard's cover (EyeCard). */
    public Mt9681EyeRows eye() { return eye; }

    @Override public Set<FeatureId> implemented() { return features; }

    @Override public boolean ready() { return true; }

    /** The state as the device reads it now (HAL thread), the sections in the stock read order. */
    MenuState readNow() {
        MenuState.Builder b = MenuState.builder();
        eye.readRows(b);
        keystone.readSwitches(b);
        picture.readLightAndModes(b);
        keystone.readAngles(b);
        picture.readPq(b);
        picture.readExtras(b);
        picture.readThreeD(b);
        proRows.readRows(b);
        colorRows.readRows(b);
        sound.readMode(b);
        sound.readEffects(b);
        projection.readRows(b);
        sound.readEarc(b);
        hdmiRows.readRows(b);
        gameRows.readRows(b, hdmiRows.onHdmi());
        power.readRows(b);
        custom.readRows(b);
        b.put(FeatureId.PICTURE_MODE, picture.now(gameRows.gameRuns(), custom.userIds()).token);
        readTemperature(b);
        HdrFormat format = formatNow();
        b.hdr(format, imaxNow(format));                              // the format named and the kind SignalRule greys by
        for (Mt9681Rows p : parts) p.readRows(b);
        gameFast = gameFastNow();
        pageReads = proRows.readPage();
        return b.build();
    }

    /** The stock game check of the geometry entries, read now (HAL thread); a failed read counts as not refused. */
    boolean gameFastNow() {
        try {
            return GeometrySession.gameFast(vendor.game.gameOption(), vendor.picture::pictureMode, vendor.hdmi::gameProp);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * The stock refusals before anything moves (main thread, last read): the toast before any geometry entry while the
     * game mode runs at top speed, the motors taken by an auto keystone or a lens move, then the picture settings page
     * rule (shared PictureSettingsRule). The write checks the page rule again on fresh reads (pageRule).
     */
    @Override public Note blocked(FeatureId feature, String value, MenuState now) {
        if (gameFast && Mt9681Rules.GAME_FAST_REFUSED.contains(feature)) return Note.toast(Mt9681Rules.gameFastText(feature));
        String taken = Mt9681Rules.taken(feature);
        return taken != null ? Note.toast(taken) : locked(feature, now);
    }

    /**
     * The closed look of a row: the iris in the office and performance picture modes (the page row and the quick menu
     * slider, PicturePageSequences.irisLock, the stock toast), the picture settings page rows by the same rule on the page reads
     * of the last state read.
     */
    @Override public Note locked(FeatureId feature, MenuState now) {
        if (FeatureId.PICTURE_IRIS == feature) {
            String why = picture.irisLock();
            return why == null ? null : Note.toast(why);
        }
        return PictureSettingsRule.blocked(Mt9681ProRows.PICTURE_PAGES, feature, pageReads);
    }

    /** The signal format the picture page names (GmTvManager 78), null without a client or when the read fails. HAL thread. */
    private HdrFormat formatNow() {
        try {
            return HdrFormat.ofHdrType(vendor.picture.hdrType());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Stock PictureUtils.isPlayingImaxEnhanced (GmTvManager 163 "format&isimax"), the content kind getCurSourceType
     * asks right after Dolby Vision: read only on a model with the IMAX Enhanced mode and not while Dolby Vision plays;
     * false without a client or when the read fails. HAL thread.
     */
    private boolean imaxNow(HdrFormat format) {
        if (!imaxMode || format == HdrFormat.DOLBY_VISION) return false;
        try {
            return vendor.picture.imaxContent() == 1;
        } catch (Exception e) {
            return false;
        }
    }

    /** The signal format alone, while the menu is open (the picture page follows a new film or input). */
    @Override public void readFormat(Consumer<HdrFormat> cb) {
        halThread.execute(() -> {
            HdrFormat f = formatNow();
            main.execute(() -> cb.accept(f));
        });
    }

    /** The input on screen (TV 4 getCurrentInputSource), InputCopy's key: null when it could not be read. */
    @Override public void readInput(Consumer<Integer> cb) {
        halThread.execute(() -> {
            Integer s;
            try {
                s = vendor.hdmi.currentInputSource();
            } catch (Exception e) {
                s = null;
            }
            Integer in = s;
            main.execute(() -> cb.accept(in));
        });
    }

    /** The General page temperature (TemperatureManager 6, read only) as text; left out when the vendor gives none. */
    private void readTemperature(MenuState.Builder b) {
        if (!features.contains(FeatureId.SETTINGS_TEMPERATURE)) return;
        try {
            b.put(FeatureId.SETTINGS_TEMPERATURE, TemperatureText.of(vendor.unit.systemTemperature()));
        } catch (Exception e) {
            // left out
        }
    }

    /** The Android side's values (main thread): sound output and format, on top of the HAL read
     * (its options kept).
     */
    private MenuState withHost(MenuState s) {
        MenuState.Builder b = MenuState.builder();
        OutputRows.put(b, host.sound());
        return s.with(b.build());
    }

    @Override public void read(Consumer<MenuState> cb) {
        halThread.execute(() -> {
            MenuState s = readNow();
            main.execute(() -> cb.accept(withHost(s)));
        });
    }

    public interface Job { Result run() throws Exception; }

    private void onHal(Consumer<Result> cb, Job j) {
        halThread.execute(() -> {
            Result r;
            try {
                r = j.run();
            } catch (HdmiSequences.NoHdmi e) {
                r = Result.refused(R_HDMI_ONLY, readNow());
            } catch (Exception e) {
                r = Result.failed(readNow());
            }
            final Result out = r;
            main.execute(() -> cb.accept(out.after == null ? out : out.with(withHost(out.after))));   // its note and question kept
        });
    }

    /**
     * Writes one feature (HAL thread): the stock picture settings page rule first for its rows (PictureSettingsRule), then the
     * section whose feature it is. Package-private for the host test.
     */
    Result setNow(FeatureId feature, String value) throws Exception {
        if (!ProjectorFeatures.offers(features, feature)) return Result.refused(R_UNAVAILABLE, readNow());   // a slider by its row
        Result page = proRows.pageRule(feature);
        if (page != null) return page;
        for (Mt9681Rows w : writers) {
            Result r = w.set(feature, value);
            if (r != null) {
                if (r.kind == ResultKind.DONE) {
                    afterWrite(feature);
                    gameValue(feature);
                }
                reported(feature, value, r);
                return r;
            }
        }
        return Result.refused(R_UNAVAILABLE, readNow());
    }

    /** One write of the rows of the game mode (Mt9681GameRows). */
    private void writeGame(FeatureId feature, String value, Job j, Consumer<Result> cb) {
        onHal(cb, () -> {
            Result r = j.run();
            reported(feature, value, r);
            return r;
        });
    }

    private void reported(FeatureId feature, String value, Result r) {
        for (Mt9681Rows p : parts) p.reported(feature, value, r);
    }

    /**
     * After the user's write of a picture settings page row (HAL thread): while the game mode runs, the value is the
     * user's own in the game picture, so the game picture style is not sent over it any more (core GamePicture: the
     * style writes its own table over the values of picture 4; TITAN Noir Max beta25). Nothing read before the app's
     * store is there or for a row of another page.
     */
    private void gameValue(FeatureId feature) {
        // the family's picture settings rows sit on one page (the stock picture page rule, as the menu's lock uses)
        if (!GamePicture.ownKept() || !PictureSettingsRule.onPage(PictureSettingsRule.ONE_PAGE, feature)) return;
        try {
            if (!GameState.running(vendor.hdmi.gameProp())) return;                            // DM 148
            GamePicture.edited(vendor.hdmi.currentInputSource(), vendor.picture.hdrType(), false);   // TV 4, TV 78
        } catch (Exception e) {
            // nothing kept: the style may go out again over this value
        }
    }

    /**
     * After a picture mode or style filter change the stored sharpness goes out again (TITAN testers: some modes come
     * up with heavy sharpening), only where the picture settings page lets the sharpness be written now. A failed
     * resend leaves the change itself done; the next read shows the row.
     */
    private void afterWrite(FeatureId feature) {
        if (FeatureId.PICTURE_MODE != feature && FeatureId.PICTURE_STYLE_FILTER != feature) return;
        try {
            if (proRows.pageRule(FeatureId.PICTURE_PQ) == null) picture.resendSharpness();
        } catch (Exception e) {
            // the row reads what the vendor has
        }
    }

    /**
     * The stock menu asks before some values: what the question depends on is read, then it goes back as the menu's own
     * question. The rows keep the device's value while it is open, Cancel or BACK sends nothing, yes comes back through
     * {@link #setConfirmed}. A row this model does not have reads nothing.
     */
    @Override public void set(FeatureId feature, String value, Consumer<Result> cb) {
        if (!Mt9681Rules.ASKS.contains(feature) || !features.contains(feature)) {
            setConfirmed(feature, value, cb);
            return;
        }
        if (GameRows.has(feature) && Mt9681Rules.question(feature, value, null, null, null) == null) {
            setConfirmed(feature, value, cb);
            return;
        }
        onHal(cb, () -> {
            Confirm ask = questionNow(feature, value);
            return ask == null ? setNow(feature, value) : Result.ask(ask, readNow());
        });
    }

    /** {@link Mt9681Rules#question} with what it depends on read now (HAL thread). */
    private Confirm questionNow(FeatureId feature, String value) {
        Boolean eyeOn = FeatureId.EYE == feature ? eye.switchNow() : null;
        Integer put = null, picture = null;
        try {
            if (FeatureId.PROJECTION_MODE == feature) put = vendor.geometry.putMode();
            if (FeatureId.PICTURE_MODE == feature && PM_PERFORMANCE.equals(value)) picture = vendor.picture.pictureMode();
        } catch (Exception e) {
            // not read: asked
        }
        return Mt9681Rules.question(feature, value, eyeOn, put, picture);
    }

    /** The write itself, without a question: after the user's yes, or for a caller that has nobody to ask. */
    @Override public void setConfirmed(FeatureId feature, String value, Consumer<Result> cb) {
        if (FeatureId.SOUND_OUTPUT == feature || FeatureId.SOUND_FORMAT == feature) main.execute(() -> cb.accept(setHost(feature, value)));
        else if (FeatureId.PICTURE_3D == feature) set3d(value, cb);
        else if (GameRows.has(feature) && features.contains(feature)) {
            if (!gameRows.write(feature, value, cb)) onHal(cb, () -> Result.failed(readNow()));
        }
        else onHal(cb, () -> setNow(feature, value));
    }

    /**
     * 3D (stock PictureRepository.setImage3D): refused or sent on the HAL thread, then the vendor blacks the picture
     * while it switches, so the state is read back {@link StereoRun#SETTLE_MS} later, never at once; the menu
     * keeps the pick marked meanwhile. A refusal answers at once with the state now.
     */
    private void set3d(String value, Consumer<Result> cb) {
        halThread.execute(() -> {
            Result r;
            try {
                r = setNow(FeatureId.PICTURE_3D, value);
            } catch (Exception e) {
                r = Result.failed(null);
            }
            final Result sent = r;
            if (sent.after != null) {
                main.execute(() -> cb.accept(sent.with(withHost(sent.after))));
                return;
            }
            host.later(() -> halThread.execute(() -> {
                MenuState s = readNow();
                main.execute(() -> cb.accept(sent.with(withHost(s))));
            }), StereoRun.SETTLE_MS);
        });
    }

    /** Sound output and format live on the Android side; main thread. */
    Result setHost(FeatureId feature, String value) {
        boolean ok = FeatureId.SOUND_OUTPUT == feature ? host.chooseOutput(OutputRows.kind(value)) : host.chooseFormat(OutputRows.format(value));
        return ok ? Result.done(null) : Result.refused(R_UNAVAILABLE, null);
    }

    /**
     * Runs an ACTION feature (HAL thread), the picture settings page rule first (reset this mode, the white balance and
     * colour correction resets). Package-private for the host test.
     */
    Result runNow(FeatureId action) throws Exception {
        // one gate for every action: a row this model does not have sends nothing
        if (!ProjectorFeatures.offers(features, action)) return Result.refused(R_UNAVAILABLE, null);
        if (Mt9681Rules.GAME_FAST_REFUSED.contains(action) && gameFastNow()) return Result.refused(Mt9681Rules.gameFastText(action), null);
        String taken = Mt9681Rules.taken(action);
        if (taken != null) return Result.refused(taken, null);
        Result r = features.contains(action) ? proRows.pageRule(action) : null;
        for (Mt9681Rows section : writers) if (r == null) r = section.run(action);
        return r != null ? r : Result.refused(R_UNAVAILABLE, null);
    }

    @Override public void run(FeatureId action, Consumer<Result> cb) {
        if (FeatureId.LAMP_OFF == action) {
            main.execute(() -> host.lampOff(cb));
            return;
        }
        if (FeatureId.FOCUS_AF_NOW == action) {
            main.execute(() -> {
                host.autoFocus();
                cb.accept(Result.done(null));
            });
            return;
        }
        onHal(cb, () -> runNow(action));
    }

    /** Both resets of the picture ask first, as on every projector; the stock asks before the one of all picture modes only. */
    @Override public Confirm confirm(FeatureId feature, String value, MenuState now) {
        return features.contains(feature) ? PictureSettingsRule.resetQuestion(feature) : null;
    }

    @Override public boolean open(FeatureId screen, Runnable back) {
        for (FeatureId f : ModelRows.OPENED) if (f == screen && features.contains(f)) return host.open(screen, back);
        return false;
    }

    /** The level angles while the keystone page is on screen (ProjectorFeatures.Live): the keystone section. */
    @Override public void onScreen(String section, Consumer<MenuState> live) {
        keystone.onScreen(section, live);
    }

    // ------------------------------------------------------------------ the stored lens positions (LensPositions)

    @Override public LensList lensList() { return lens == null ? null : lens.lensList(); }

    /**
     * The app's lens, keystone and focus screens (Host.lensBusy), for a recall and for a lens step alike: a model without
     * the lens memory row still has its focus and zoom steps.
     */
    @Override public String lensBusy() {
        return host.lensBusy();
    }

    // ------------------------------------------------------------------ the lens steps (LensSteps)

    /** The motors the app's screens move on this model (Host.lensMotors). */
    @Override public java.util.Set<String> lensMotors() {
        return host.lensMotors();
    }

    /** The network API's steps with the screens' engines (Host.lensStep: Focuser, Mt9681Zoom); a motor not here fails. */
    @Override public Result lensStep(String motor, String dir, int steps) {
        return lensMotors().contains(motor) ? host.lensStep(motor, dir, steps) : Result.failed(null);
    }

    @Override public Result lensRecall(int id) { return lens == null ? Result.failed(null) : lens.lensRecall(id); }
}
