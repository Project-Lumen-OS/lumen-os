// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Values;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;

import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Light level, picture mode, the Custom picture items, colour temperature, MEMC, dynamic contrast, picture reset, and the
 * professional settings: noise reduction, white balance, gamma, local contrast, HDR, the picture style with its light per colour.
 */
final class Play6PictureRows extends Play6Rows {
    /** Custom picture item range (stock 0..100). */
    private static final int PQ_MIN = 0, PQ_MAX = 100;
    /** What the stock's light_reset sends. */
    private static final int LIGHT_DEFAULT = 10;

    Play6PictureRows(Play6Features menu) { super(menu); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, Play6Gmpf g, Play6Gmpf2 g2) throws Exception {
        int gain = Play6MenuGates.GAINS.indexOf(feature), light = Play6MenuGates.LIGHTS.indexOf(feature);
        if (gain >= 0) return gain(WbItem.values()[gain], value, g);
        if (light >= 0) return light(light, value, g);
        switch (feature) {
            case LAMP: {
                int v = Integer.parseInt(value.trim());
                if (!Play6MenuGates.lampValue(v)) throw new IllegalArgumentException("lamp " + v);
                g.setLampLevel(v);                                                   // 176
                return null;
            }
            case PICTURE_COLOR_TEMP: {
                Integer w = PictureModes.model().wire(feature, value);
                if (w == null) throw new IllegalArgumentException("colour temperature " + value);
                if (!Play6MenuGates.custom(g.getPictureModeRaw())) return "";
                g.setColorTemperature(w);                                            // 685
                return null;
            }
            case PICTURE_MEMC: {
                Integer w = Play6MenuGates.MEMC.wire(value);
                if (w == null) throw new IllegalArgumentException("memc " + value);
                if (!Play6MenuGates.memcMode(g.getPictureModeRaw())) return "";
                if (!g.setMemcLevel(Play6Values.memc(w))) throw new IllegalStateException("669 returned false");
                return null;
            }
            case PICTURE_DYNAMIC_CONTRAST:
                if (!g2.isIdentityOpen() || !Play6MenuGates.custom(g.getPictureModeRaw())) return "";
                g2.setDynamicContrast(on);                                           // IGmpf2 231
                // the held value of the user's option Same contrast and DBLE everywhere
                ContrastHold.chose(ContrastHold.DYNAMIC, g, g2);
                return null;
            case PICTURE_NOISE: {
                int w = wire(Play6MenuGates.NOISE, feature, value);
                if (!Play6MenuGates.custom(g.getPictureModeRaw())) return "";
                g.setNoiseReduction(Play6Values.noiseReduction(w));                  // 671
                return null;
            }
            case PICTURE_GAMMA_INDEX: {
                int w = wire(Play6MenuGates.GAMMA, feature, value);
                if (!g2.isIdentityOpen() || !Play6MenuGates.custom(g.getPictureModeRaw())) return "";
                g2.setGamma(w);                                                      // IGmpf2 229
                return null;
            }
            case PICTURE_LOCAL_CONTRAST: {
                int w = wire(Play6MenuGates.LOCAL_CONTRAST, feature, value);
                if (!Play6MenuGates.memcMode(g.getPictureModeRaw())) return "";
                g.setLocalContrast(w);                                               // 655
                ContrastHold.chose(ContrastHold.LOCAL, g, g2);
                return null;
            }
            case PICTURE_HDR_AUTO:
                // stock PictureViewModel: no change on the HDMI input in HDMI 1.4 mode (EDID 1), a notice instead
                if (g.getCurrentInputSource() == Play6Gmpf.SOURCE_HDMI1 && g.getEdidVersion() == Play6Gmpf.EDID_V14) return "p6_hdr_hdmi_compat";
                g.setHdrAuto(on);                                                    // 650
                return null;
            case PICTURE_STYLE: {
                int w = wire(Play6MenuGates.STYLE, feature, value);
                if (!Play6MenuGates.custom(g.getPictureModeRaw())) return "";
                g.setColorTemp(w);                                                   // 174
                return null;
            }
            default:
                return OTHER;
        }
    }

    private static int wire(Play6MenuGates.Table t, FeatureId f, String value) {
        Integer w = t.wire(value);
        if (w == null) throw new IllegalArgumentException(f + " " + value);
        return w;
    }

    /** p6-hal: a gain or an offset of the white balance (683 681 679, 677 675 673). */
    private static String gain(WbItem i, String value, Play6Gmpf g) throws Exception {
        int v = Integer.parseInt(value.trim());
        if (v < PQ_MIN || v > PQ_MAX) throw new IllegalArgumentException(i + " " + v);
        if (!Play6MenuGates.custom(g.getPictureModeRaw())) return "";
        if (!g.setWb(i, v)) throw new IllegalStateException(i + " returned false");
        return null;
    }

    /** p6-hal: the light of one colour, the other two as 179 has them, then 178 with all three (stock). */
    private static String light(int color, String value, Play6Gmpf g) throws Exception {
        int v = Integer.parseInt(value.trim());
        if (v < Play6MenuGates.COLOR_MIN || v > Play6MenuGates.COLOR_MAX) throw new IllegalArgumentException("light " + v);
        int[] rgb = g.getRgbLevels();
        if (!Play6MenuGates.lights(rgb)) throw new IllegalStateException("179 reply " + Arrays.toString(rgb));
        rgb[color] = v;
        g.setRgbLevels(rgb[0], rgb[1], rgb[2]);
        return null;
    }

    @Override
    boolean run(FeatureId action, Consumer<Result> cb) {
        switch (action) {
            case PICTURE_LIGHT_RESET: {
                Play6MenuGates.Read r = menu.last();
                if (r == null || !Play6MenuGates.customLight(r)) { refuse(cb, null); return true; }
                write("176 light level 10, the stock's reset of the light", cb, (g, g2) -> {
                    g.setLampLevel(LIGHT_DEFAULT);
                    return null;
                });
                return true;
            }
            case PICTURE_RESET: {                                            // asked by the menu
                Play6MenuGates.Read r = menu.last();
                if (r == null || !Play6MenuGates.custom(r.pictureMode)) { refuse(cb, null); return true; }
                write("658 reset custom picture", cb, (g, g2) -> {
                    if (!Play6MenuGates.custom(g.getPictureModeRaw())) return "";
                    g.resetCustomPicture();                                          // 658
                    return null;
                });
                return true;
            }
            default:
                return false;
        }
    }

    /** p6-hal: a Custom picture item (0..100), Custom only (stock image_mode_custom). */
    String setPq(String item, String value, Play6Gmpf g) throws Exception {
        int v = Integer.parseInt(value.trim());
        if (v < PQ_MIN || v > PQ_MAX) throw new IllegalArgumentException("pq " + item + " " + v);
        if (!Play6MenuGates.custom(g.getPictureModeRaw())) return "";
        boolean r;
        switch (item) {
            case "brightness": r = g.setPq(PqItem.BRIGHTNESS, v); break;            // 693
            case "contrast": r = g.setPq(PqItem.CONTRAST, v); break;                // 695
            case "saturation": r = g.setPq(PqItem.SATURATION, v); break;            // 691
            case "sharpness": r = g.setPq(PqItem.SHARPNESS, v); break;              // 689
            default: throw new IllegalArgumentException("pq item " + item);
        }
        if (!r) throw new IllegalStateException("pq " + item + " returned false");
        return null;
    }

    /** Picture mode: locked in Game (refusal; Performance was asked by the menu, Play6MenuGates.confirm), else 667(0, m). */
    void setPictureMode(String value, Play6MenuGates.Read r, Consumer<Result> cb) {
        Integer m = PictureModes.model().wire(FeatureId.PICTURE_MODE, value);
        if (m == null || r.pictureMode != null && PictureNow.plain(r.pictureMode) == m) { refuse(cb, null); return; }
        write("667 picture mode " + m, cb, (g, g2) -> {
            if (Play6MenuGates.gamePicture(g.getPictureModeRaw())) return "p6_pic_game_hint";
            if (!g.setPictureMode(m)) throw new IllegalStateException("667 returned false");
            org.lumen.projector.AiScenePolicy.afterOwnWrite(g, m);
            return null;
        });
    }
}
