// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hal.GmpfFirmware;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HashRule;
import org.lumen.menu.FeatureId;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The stock rows only some XGIMI firmwares have (org.lumen.hal.GmpfFirmware, stock analysis): which
 * firmware row a feature is, and the profile less the rows the running firmware does not offer. The dynamic black page
 * (X50DynamicBlackRows) also needs this model's stock dynamic black; the colour uniformity adjustment
 * (ColorUniformityActivity) and the lens memory (LensMemoryActivity) are screens of their own. Gmpf.firmwareGuard refuses
 * their calls on any other hash.
 */
final class X50FirmwareRows {
    private X50FirmwareRows() {}

    /** The firmware row a feature needs, null for any other feature. */
    static GmpfFirmware firmwareOf(FeatureId f) {
        switch (f) {
            case PICTURE_DB_PAGE:
            case PICTURE_DB_SWITCH:
            case PICTURE_DB_LEVEL:
                return GmpfFirmware.DYNAMIC_BLACK_LEVEL;
            case PICTURE_DB_SUBTITLE_TOP:
            case PICTURE_DB_SUBTITLE_BOTTOM:
            case PICTURE_DB_RESET:
                return GmpfFirmware.SUBTITLE_MASK;
            case KEYSTONE_COLOR_UNIFORMITY:
                return GmpfFirmware.COLOR_UNIFORMITY;
            case PICTURE_ANTI_RBE:
            case PICTURE_ANTI_RBE_MODE:
                return GmpfFirmware.RAINBOW_REDUCTION;
            case ZOOM_MEMORY:
                return GmpfFirmware.LENS_MEMORY;
            default:
                return null;
        }
    }

    /** Does the stock menu of this model on {@code firmware} keep the AI contrast switch while HDR content plays? */
    static boolean aiContrastInHdr(String bootModel, String firmware) {
        return ModelMenu.AI_CONTRAST_IN_HDR.contains(ModelMenu.of(bootModel))
                && GmpfFirmware.AI_CONTRAST_IN_HDR.offered(GmpfModel.ruleOf(bootModel), firmware);
    }

    /** Is {@code f} a row of the v1.3.38 dynamic black page? */
    static boolean dynamicBlack(FeatureId f) {
        GmpfFirmware fw = firmwareOf(f);
        return fw == GmpfFirmware.DYNAMIC_BLACK_LEVEL || fw == GmpfFirmware.SUBTITLE_MASK;
    }

    /**
     * {@code rows} without the firmware rows the running firmware does not offer: each stays only where the hash this
     * model's rule takes on {@code firmware} (ro.vendor.build.version.incremental, "" unknown) offers it, the dynamic
     * black page only where this model's stock has the dynamic black (StockLight). Where the page stays, the picture
     * settings' own dynamic black switch goes: stock 1.3.38 PictureFactory.bindPicture shows the page row and hides
     * image_dynamic_black_bit_enhancement on supportDynamicBlackArea (DisplayManager 236(1) "true", live on the X50
     * v1.3.38), so the switch lives on the page only and the state has one row.
     */
    static LinkedHashSet<FeatureId> offered(Set<FeatureId> rows, String bootModel, String firmware) {
        LinkedHashSet<FeatureId> s = new LinkedHashSet<>(rows);
        HashRule rule = GmpfModel.ruleOf(bootModel);
        boolean black = s.contains(FeatureId.PICTURE_DYNAMIC_BLACK);
        s.removeIf(f -> {
            GmpfFirmware fw = firmwareOf(f);
            return fw != null && (dynamicBlack(f) && !black || !fw.offered(rule, firmware));
        });
        if (s.contains(FeatureId.PICTURE_DB_PAGE)) s.remove(FeatureId.PICTURE_DYNAMIC_BLACK);
        return s;
    }
}
