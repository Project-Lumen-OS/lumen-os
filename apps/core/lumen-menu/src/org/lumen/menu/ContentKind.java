// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * The kind of content on screen, as the stock settings name it in the {@code support} lists of their menu tree
 * (PictureUtils.getCurSourceType: DOLBY, IMAX, HdrVivid, Filmmaker, HDR10, HDR, SDR). A profile option with a
 * {@code support} list is offered only for these kinds ({@link SignalRule}).
 */
public enum ContentKind {
    SDR("sdr"), HDR("hdr"), HDR10("hdr10"), DOLBY("dolby"), HDR_VIVID("hdr_vivid"), IMAX("imax"), FILMMAKER("filmmaker");


    public final String token;

    ContentKind(String token) { this.token = token; }

    /** The kind named by a profile token, or null. */
    public static ContentKind of(String token) {
        for (ContentKind s : values()) if (s.token.equals(token)) return s;
        return null;
    }

    /**
     * The kind for a getHdrType read and the stock IMAX Enhanced content flag (getExtDecInfo "format&amp;isimax" = 1), in
     * the stock order of PictureUtils.getCurSourceType: Dolby Vision first, then IMAX Enhanced, then the HDR kind.
     */
    public static ContentKind of(HdrFormat f, boolean imax) {
        if (f != null && f.kind == DOLBY) return DOLBY;
        if (imax) return IMAX;
        return f == null ? null : f.kind;
    }
}
