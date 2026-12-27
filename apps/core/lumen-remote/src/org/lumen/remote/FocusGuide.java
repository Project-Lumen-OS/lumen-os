// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.content.Context;

/**
 * Which picture shows where the focus key of the user's remote is. The stock goes by the firmware string of the remote that is paired, and so
 * does this ({@link RemoteFirmware}, vendors/&lt;vendor&gt;/remotes/focus_guide.tsv). Until the remote has said it, the hint of the model
 * counts, which knows the remote that the model comes with.
 */
public final class FocusGuide {
    /** The hint "focus.guide" of a model whose units come with different remotes: only the remote itself can say it. */
    public static final String OF_THE_REMOTE = "focus_guide_remote";

    private FocusGuide() {}

    /** The hint with the right picture for the remote in use, null when there is none. {@code ofModel}: the hint of the model's menu. Any thread. */
    public static String hint(Context c, String ofModel) { return hint(ofModel, RemoteFirmware.inUse(c)); }

    static String hint(String ofModel, String firmware) {
        if (firmware == null) return OF_THE_REMOTE.equals(ofModel) ? null : ofModel;
        String[] entry = entry(firmware);
        return entry == null || entry[0].isEmpty() ? null : entry[0];
    }

    /** The table has a row of its own for a remote with this string. */
    static boolean knows(String firmware) { return entry(firmware) != null; }

    private static String[] entry(String firmware) {
        for (String[] e : RemoteCatalog.FOCUS_GUIDE) for (int i = 1; i < e.length; i++) if (firmware.contains(e[i])) return e;
        return null;
    }
}
