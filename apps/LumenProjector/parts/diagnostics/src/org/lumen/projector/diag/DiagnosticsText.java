// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.diag;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemProperties;

import org.lumen.projector.R;

import java.util.concurrent.Callable;

/** The lines of a diagnostics text. They are for whoever repairs the projector: names and values, the same in every language. */
public final class DiagnosticsText {
    private final StringBuilder out = new StringBuilder();

    public DiagnosticsText line(String name, Object value) {
        String v = value == null ? "" : value.toString();
        out.append(name).append(": ").append(v.isEmpty() ? "n/a" : v).append('\n');
        return this;
    }

    /** A property of the system under its own name. */
    public DiagnosticsText prop(String name) { return line(name, SystemProperties.get(name, "")); }

    /** What a call to the vendor answers, or how it failed. */
    public DiagnosticsText read(String name, Callable<?> call) {
        try {
            return line(name, call.call());
        } catch (Exception e) {
            return line(name, "error: " + e);
        }
    }

    /** Text without a name of its own. */
    public DiagnosticsText add(String text) {
        out.append(text).append('\n');
        return this;
    }

    @Override public String toString() { return out.toString().trim(); }

    /** The version of this app, in the language of the menu. */
    public static String appVersion(Context c) {
        String version = "?";
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            version = p.versionName + " (" + p.getLongVersionCode() + ")";
        } catch (PackageManager.NameNotFoundException e) {
            // this app is always there
        }
        return c.getString(R.string.diag_app_version, version);
    }
}
