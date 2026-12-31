// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import android.content.Intent;
import android.media.tv.TvContract;
import android.net.Uri;

/**
 * The link to a TV input, {@code content://android.media.tv/passthrough/<input id>}, with which every app opens one. It says its type itself. Without it
 * startActivity asks the TV provider for the type, on the thread of the caller, and waits until the process of the provider is there: in the first minute
 * of a start that took seconds, and Android ended Lumen Home for it. Android asks also when the intent names the viewer
 * (Intent.resolveTypeIfNeeded), and an intent for the child lock is started by Lumen Home, so nobody who makes one leaves the type out.
 */
public final class InputLink {
    private InputLink() {}

    /** Shows the input {@code id}. */
    public static Intent view(String id) { return view(TvContract.buildChannelUriForPassthroughInput(id)); }

    /** The same for a link that is made already. The type is the one that the TV provider gives for each of them. */
    public static Intent view(Uri link) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(link, TvContract.Channels.CONTENT_ITEM_TYPE);
    }
}
