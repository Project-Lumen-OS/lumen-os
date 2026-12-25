// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

/**
 * The Play 6 vendor builds whose IGmpf2 the guard accepts: the hash recorded offline from each stock vendor library
 * (stock analysis) and its code table. The constants of HalCodes are the calls of v1.7.116; v1.1.67 has
 * the same methods minus five (getPowerSupplyVoltage and the four MIoT calls), so every later code is one or five lower:
 * the constants with its name behind them. A method without one does not exist there.
 */
enum Gmpf2Vendor {
    V1_7_116("v1.7.116", "6816d9efd3c7da9c522bfa05b090f7a0795081319ee20396d1343c81a6380157", null),
    V1_1_67("v1.1.67", "fa2afea7cb29be93bba20d99a3d60adadbaebe32a9cfa14964b074c781910b37", new HidlCode[][] {
            {HalCodes.GMPF2_GET_GAME_MODE_PROP, HalCodes.GMPF2_GET_GAME_MODE_PROP_V1167},
            {HalCodes.GMPF2_SET_GAME_MODE_TYPE, HalCodes.GMPF2_SET_GAME_MODE_TYPE_V1167},
            {HalCodes.GMPF2_SET_GAME_MODE_STATE, HalCodes.GMPF2_SET_GAME_MODE_STATE_V1167},
            {HalCodes.GMPF2_GET_AUTO_ECO_MODE, HalCodes.GMPF2_GET_AUTO_ECO_MODE_V1167},
            {HalCodes.GMPF2_GET_COPOWER_BATTERY_LEVEL, HalCodes.GMPF2_GET_COPOWER_BATTERY_LEVEL_V1167},
            {HalCodes.GMPF2_GET_COPOWER_DEVICE_TYPE, HalCodes.GMPF2_GET_COPOWER_DEVICE_TYPE_V1167},
            {HalCodes.GMPF2_GET_POWER_ON_AF_USE_DISTANCE, HalCodes.GMPF2_GET_POWER_ON_AF_USE_DISTANCE_V1167},
            {HalCodes.GMPF2_SET_POWER_ON_AF_USE_DISTANCE, HalCodes.GMPF2_SET_POWER_ON_AF_USE_DISTANCE_V1167},
            {HalCodes.GMPF2_SET_SLIDE_FUNC, HalCodes.GMPF2_SET_SLIDE_FUNC_V1167},
            {HalCodes.GMPF2_GET_SLIDE_FUNC, HalCodes.GMPF2_GET_SLIDE_FUNC_V1167},
            {HalCodes.GMPF2_GET_IS_AUTO_ATMOSPHERE_LIGHT, HalCodes.GMPF2_GET_IS_AUTO_ATMOSPHERE_LIGHT_V1167},
            {HalCodes.GMPF2_GET_CONVEX_LENS_TYPE, HalCodes.GMPF2_GET_CONVEX_LENS_TYPE_V1167},
            {HalCodes.GMPF2_GET_STAND_VERTICAL_ANGLE, HalCodes.GMPF2_GET_STAND_VERTICAL_ANGLE_V1167},
            {HalCodes.GMPF2_IS_CONVEX_LENS_IN, HalCodes.GMPF2_IS_CONVEX_LENS_IN_V1167},
            {HalCodes.GMPF2_SET_PUSH_PULL_SCREEN_STATE, HalCodes.GMPF2_SET_PUSH_PULL_SCREEN_STATE_V1167},
            {HalCodes.GMPF2_GET_SCREEN_ROTATION_INFO, HalCodes.GMPF2_GET_SCREEN_ROTATION_INFO_V1167},
            {HalCodes.GMPF2_SET_SCREEN_ROTATION, HalCodes.GMPF2_SET_SCREEN_ROTATION_V1167},
            {HalCodes.GMPF2_GET_ALLM_STATUS, HalCodes.GMPF2_GET_ALLM_STATUS_V1167},
            {HalCodes.GMPF2_GET_ALLM_ENABLE_STATE, HalCodes.GMPF2_GET_ALLM_ENABLE_STATE_V1167},
            {HalCodes.GMPF2_GET_TV_GAMMA_LEVEL, HalCodes.GMPF2_GET_TV_GAMMA_LEVEL_V1167},
            {HalCodes.GMPF2_SET_TV_GAMMA_LEVEL, HalCodes.GMPF2_SET_TV_GAMMA_LEVEL_V1167},
            {HalCodes.GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE, HalCodes.GMPF2_GET_TV_DYNAMIC_CONTRAST_ENABLE_V1167},
            {HalCodes.GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE, HalCodes.GMPF2_SET_TV_DYNAMIC_CONTRAST_ENABLE_V1167},
    });

    final String label;
    final String hash;
    private final HidlCode[][] codes;

    Gmpf2Vendor(String label, String hash, HidlCode[][] codes) {
        this.label = label;
        this.hash = hash;
        this.codes = codes;
    }

    /** The build whose recorded hash this is, or null. */
    static Gmpf2Vendor of(String hash) {
        for (Gmpf2Vendor v : values()) if (v.hash.equals(hash)) return v;
        return null;
    }

    /** The call of this build for one of v1.7.116, or null. */
    HidlCode code(HidlCode v1_7_116) {
        if (codes == null) return v1_7_116;
        for (HidlCode[] row : codes) if (row[0] == v1_7_116) return row[1];
        return null;
    }
}
