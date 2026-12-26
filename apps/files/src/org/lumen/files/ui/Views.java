// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.view.View;

/** Questions about where a view is. */
final class Views {
    private Views() {}

    /** {@code v} is {@code group} or lies in it. */
    static boolean inside(View v, View group) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) if (x == group) return true;
        return false;
    }
}
