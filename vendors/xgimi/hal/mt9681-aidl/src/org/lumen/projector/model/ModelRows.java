// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.NarrowLight;
import org.lumen.projector.picture.PictureHolds;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Which rows of the menu a model has: those of every model, those that its tables add and take away, and the options of Lumen beside the rows they act on. Plain Java. */
public final class ModelRows {
    private ModelRows() {}

    /**
     * Features that open a screen, a device page or act as a tile (CONTRACT: SCREEN and TILE kinds); the Host opens
     * them. HDMI-CEC is a page inside the menu (Mt9681MenuPages), so the menu normally never asks the adapter for them. The Bluetooth and Network tiles are the shared menu's own
     * (apps/core/lumen-system), never the adapter's.
     */
    public static final FeatureId[] OPENED = {FeatureId.KEYSTONE_MANUAL, FeatureId.ZOOM, FeatureId.ZOOM_MOVE, FeatureId.FOCUS_MANUAL,
            FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_CEC, FeatureId.KEYSTONE_ROTATION, FeatureId.ZOOM_MEMORY,
            FeatureId.PICTURE_DB_SUBTITLE_TOP, FeatureId.PICTURE_DB_SUBTITLE_BOTTOM, FeatureId.KEYSTONE_COLOR_UNIFORMITY};

    /**
     * Every feature of the profiles of the family except the light level, the iris and the dynamic black (those where the
     * model's stock has them, {@link StockLight}) and screen mirroring (only where {@link ModelMenu#mirroring}); the
     * lens memory only where the firmware has its calls (FirmwareRows: GmpfFirmware.LENS_MEMORY), shown where the
     * model's menu layer names zoom.memory (the x50 line, the RS30 Flagships). settings.cec is the shared
     * HDMI-CEC page with the stock rows of every tree of the family (Mt9681Cec).
     */
    static final FeatureId[] BASE = {FeatureId.EYE, FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_FIT_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.ZOOM,
            FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_CURTAIN, FeatureId.KEYSTONE_OBSTACLE,
            FeatureId.KEYSTONE_RESTORE, FeatureId.KEYSTONE_ANGLE_H, FeatureId.KEYSTONE_ANGLE_V, FeatureId.FOCUS_AF_NOW,
            FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_SMART, FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ,
            FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.SOUND_MODE,
            FeatureId.SOUND_EARC, FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT, FeatureId.SOUND_ENHANCEMENT,
            FeatureId.SOUND_LEVELING, FeatureId.SOUND_EQ, FeatureId.INPUT, FeatureId.BLUETOOTH,
            FeatureId.NETWORK, FeatureId.MIRRORING, FeatureId.GAME_MODE, FeatureId.GAME_SPEED, FeatureId.GAME_ALLM,
            FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR, FeatureId.SETTINGS_SYSTEM, FeatureId.LAMP_OFF,
            FeatureId.SETTINGS_TEMPERATURE, FeatureId.SETTINGS_CEC, FeatureId.KEYSTONE_ROTATION, FeatureId.ZOOM_MEMORY,
            FeatureId.PICTURE_SETTINGS, FeatureId.POWER_ON_AC,
            FeatureId.PICTURE_CUSTOM_NEW, FeatureId.PICTURE_CUSTOM_BASE, FeatureId.PICTURE_CUSTOM_DELETE};

    /**
     * The features of this model: {@link #BASE}, plus the light rows its stock has ({@link StockLight}, none on a model
     * without a row), 3D where its stock tree has it ({@link ModelMenu#threeD}), plus the family picture
     * rows and the model's own stock rows (ModelMenu.extras: the X50's high altitude, the RS30's screen displacement), less
     * the family rows its stock lacks (ModelMenu.absent: no zoom, no eye protection on MIRA and AURA 3).
     */
    public static Set<FeatureId> of(String bootModel) { return of(bootModel, ""); }

    /**
     * {@link #of(String)} on the stock firmware {@code firmware} (ro.vendor.build.version.incremental, "" =
     * unknown): the rows only some firmwares have (FirmwareRows.firmwareOf) stay only where the hash this
     * model's rule takes on that firmware offers them (org.lumen.hal.GmpfFirmware), the dynamic black page only where
     * this model's stock has the dynamic black.
     */
    public static Set<FeatureId> of(String bootModel, String firmware) {
        // the user's options next to the rows they act on: Same contrast and DBLE everywhere (PictureHolds) and Allow
        // lowering brightness at F5.5 and F7 (where this model's stock locks the narrow stops, StockLight; whether
        // this unit offers it: ofUnit)
        return Collections.unmodifiableSet(withFrameGame(withFrameOff3d(withIrisLight(PictureHolds.withOption(
                FirmwareRows.offered(base(bootModel), bootModel, firmware)), bootModel), bootModel), bootModel));
    }

    /**
     * {@code rows} with the option Turn off Original frame rate in 3D where the model has the 3D row and its motion
     * compensation offers the original frame (ModelMenu.originalFrame), on every firmware: the unit's stock feature
     * real_cinema_mode only picks the original frame's sequence (RealCinema.timingStep, PictureSequences.originalWrite).
     */
    static Set<FeatureId> withFrameOff3d(Set<FeatureId> rows, String bootModel) {
        if (!ModelMenu.of(bootModel).originalFrame() || !rows.contains(FeatureId.PICTURE_3D)
                || !rows.contains(FeatureId.PICTURE_MEMC)) {
            return rows;
        }
        Set<FeatureId> s = new LinkedHashSet<>(rows);
        s.add(FeatureId.PICTURE_NATIVE_FPS_OFF_3D);
        return s;
    }

    /**
     * {@code rows} with the option Allow original frame rate in game mode where the model has the game mode row and its
     * motion compensation offers the original frame (ModelMenu.originalFrame), on every firmware (as
     * {@link #withFrameOff3d}).
     */
    static Set<FeatureId> withFrameGame(Set<FeatureId> rows, String bootModel) {
        if (!ModelMenu.of(bootModel).originalFrame() || !rows.contains(FeatureId.GAME_MODE)
                || !rows.contains(FeatureId.PICTURE_MEMC)) {
            return rows;
        }
        Set<FeatureId> s = new LinkedHashSet<>(rows);
        s.add(FeatureId.GAME_NATIVE_FPS);
        return s;
    }

    /**
     * {@code rows} with the option Allow lowering brightness at F5.5 and F7 where this model's stock forces the light
     * level 10 at f/5.5 and f/7 and the lumens mode of its picture modes is known (StockLight.narrowLight), with the light level
     * and the iris rows. Whether this
     * unit then offers it is {@link #ofUnit}.
     */
    private static Set<FeatureId> withIrisLight(Set<FeatureId> rows, String bootModel) {
        StockLight l = StockLight.of(bootModel);
        if (l == null || !l.narrowLight() || !rows.contains(FeatureId.LAMP) || !rows.contains(FeatureId.PICTURE_IRIS)) return rows;
        Set<FeatureId> s = new LinkedHashSet<>(rows);
        s.add(FeatureId.PICTURE_IRIS_LIGHT);
        return s;
    }

    /**
     * {@code rows} as this unit offers them: the option row stays only where this unit's own laser tables were read and
     * leave a top level at both stops (IrisLight.offer, UnitLaserTables), else it goes and the stock lock stays.
     */
    public static Set<FeatureId> ofUnit(Set<FeatureId> rows, String bootModel, NarrowLight narrow) {
        boolean has = rows.contains(FeatureId.PICTURE_IRIS_LIGHT);
        if (narrow != null && narrow.offer(has ? bootModel : null) || !has) return rows;
        Set<FeatureId> s = new LinkedHashSet<>(rows);
        s.remove(FeatureId.PICTURE_IRIS_LIGHT);
        return Collections.unmodifiableSet(s);
    }

    /** {@code rows} without the screens that this app does not have. */
    public static Set<FeatureId> withScreens(Set<FeatureId> rows, Set<FeatureId> screens) {
        Set<FeatureId> s = new LinkedHashSet<>(rows);
        for (FeatureId f : OPENED) if (!screens.contains(f)) s.remove(f);
        return Collections.unmodifiableSet(s);
    }

    private static Set<FeatureId> base(String bootModel) {
        LinkedHashSet<FeatureId> s = new LinkedHashSet<>();
        Collections.addAll(s, BASE);
        StockLight light = StockLight.of(bootModel);
        if (light != null) s.addAll(light.rows());
        if (!ModelMenu.threeD(bootModel).isEmpty()) s.add(FeatureId.PICTURE_3D);
        s.addAll(ModelMenu.of(bootModel).extras());
        s.removeAll(ModelMenu.of(bootModel).absent());
        return Collections.unmodifiableSet(s);
    }
}
