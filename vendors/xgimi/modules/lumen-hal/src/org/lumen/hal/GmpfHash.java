// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

/**
 * What the stable AIDL interface xgimi.hardware.gmpf V1 answers for its hash on the stock firmwares that the code speaks of: those of {@link GmpfFirmware}, which some rows of the menu need. All that somebody has
 * read are in vendors/xgimi/hal-tables/gmpf-aidl/firmwares.tsv. Which of them the guard takes on a projector is said by {@link GmpfModel}.
 */
public final class GmpfHash {
    public static final String X50_V1254 = "ecadd76e79d0cdf0ad9fd7237cba71c772d83729";
    /** v1.2.64: that of v1.2.54 and DisplayManager 217..223. */
    public static final String X50 = "715affd032170b4d256c28c9bbc3c6cbaf5de492";
    /** v1.3.38: that of v1.2.64 and 53 calls more. */
    public static final String X50_V1338 = "dda0c216eced6e8f14cbda50c8d2156a5de168f5";
    /** v1.2.99: that of the X50 v1.2.64 and 20 calls more. */
    public static final String TITAN_V1299 = "ad74d059b11cf5c5816cff11e285f8ec3bdc9270";
    /** v1.3.44: that of the X50 v1.3.38 and 10 calls more. */
    public static final String TITAN_V1344 = "5eae3414edfad2e275214353aac2a3de4093d9bd";
    /** The RS30 Flagships, v1.1.42 to v1.2.28: that of the X50 v1.2.64 and 29 calls more. */
    public static final String RS30 = "3a8aa5e6c42eb994e5922a154ac5a0bae146628f";
    /** The Dangbei S9 Ultra Max, v6.9.26: that of the RS30 Flagships and ProjectorFocusManager 130..134. */
    public static final String DANGBEI = "65c79e5ebae59914709428f41095202c27f40fef";
    /** The RS30 Pro and Ultra Highlight, v1.2.5: an older one, without the ends of five services and with getUitiltShiftSwithStatus at 107 (112 on every other). */
    public static final String RS30_ULTRA = "09e5998d368df12cc6f1662b8a6f3d8a54a5775b";
    /** The old RS30 line, v1.2.27: getUitiltShiftSwithStatus at 107 too. */
    public static final String RS30_OLD = "c7654bc598ee91a1e750fbc0bf84697acb1a3690";
    /** MIRA and AURA 3 Max, v1.3.1. */
    public static final String MIRA = "20a6fcc512dc6f26121c70204d9f90ea90988680";
    /** The Z9X HB line, v6.16.24. */
    public static final String HB = "908de964b7da427ad21df846e629b80ffdc183ab";
    /** v6.17.12 and v6.17.18, and v1.1.1 of the G0113: XGIMI changed the frozen interface into that of the X50 v1.2.64. */
    public static final String HB_V61712 = "715affd032170b4d256c28c9bbc3c6cbaf5de492";

    /** The one rule that the transport of the HB line names itself. */
    public static final HashRule HB_RULE = new HashRule(HB, "v6.17.12", HB_V61712, "v6.17.18", HB_V61712, "v1.1.1", HB_V61712);

    private GmpfHash() {}
}
