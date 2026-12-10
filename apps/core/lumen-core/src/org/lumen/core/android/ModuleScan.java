// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.lumen.core.ModuleTrust;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleRows;
import org.lumen.moduleapi.Signers;

/**
 * The Store modules installed now: every package ModuleTrust takes (the Lumen module key, CoreGuard's list, or a module
 * the image carries, signed by its platform key) with a rows asset
 * (CoreProtocol.ROWS_ASSET) that parses. A package of another signer is never opened, a module whose rows file is bad
 * shows nothing (ModuleRows is fail-closed). No UI: ModuleMenu turns the result into menu rows.
 */
final class ModuleScan {
    private static final String TAG = "LumenCore";
    /** A rows asset larger than this is not read. */
    static final int MAX_ROWS_BYTES = 16 * 1024;

    /** One installed module and its rows. */
    static final class Module {
        final String pkg;
        final long versionCode;
        final ModuleRows rows;

        Module(String pkg, long versionCode, ModuleRows rows) {
            this.pkg = pkg;
            this.versionCode = versionCode;
            this.rows = rows;
        }

        /** Key of this build of the module (a new version replaces its rows). */
        String build() { return pkg + "@" + versionCode; }
    }

    private ModuleScan() {}

    static List<Module> scan(Context c, Set<String> moduleCerts) {
        List<Module> out = new ArrayList<>();
        Set<String> imageCerts = Signers.set(CoreGuard.digests(c, c.getPackageName()));   // this image's platform key
        if (moduleCerts.isEmpty() && imageCerts.isEmpty()) return out;
        PackageManager pm = c.getPackageManager();
        List<PackageInfo> all = pm.getInstalledPackages(PackageManager.GET_SIGNING_CERTIFICATES);
        for (PackageInfo pi : all) {
            if (pi.packageName.equals(c.getPackageName())) continue;
            boolean system = pi.applicationInfo != null
                    && (pi.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
            if (!ModuleTrust.module(pi.packageName, CoreGuard.digests(pi.signingInfo), system, moduleCerts, imageCerts)) {
                continue;
            }
            Module m = module(c, pi);
            if (m != null) out.add(m);
        }
        out.sort((a, b) -> a.pkg.compareTo(b.pkg));
        return out;
    }

    /** One module package (already known to be module-signed): its rows, or null when it declares none or a bad file. */
    static Module module(Context c, PackageInfo pi) {
        String text;
        try {
            Context mc = c.createPackageContext(pi.packageName, 0);
            try (InputStream in = mc.getAssets().open(CoreProtocol.ROWS_ASSET)) {
                text = read(in);
            }
        } catch (IOException | PackageManager.NameNotFoundException | RuntimeException e) {
            return null;                                              // a module without menu rows
        }
        if (text == null) {
            Log.w(TAG, pi.packageName + ": rows file larger than " + MAX_ROWS_BYTES + " bytes, not shown");
            return null;
        }
        try {
            return new Module(pi.packageName, pi.getLongVersionCode(), ModuleRows.parse(text));
        } catch (ModuleRows.Bad e) {
            Log.w(TAG, pi.packageName + ": rows not shown, " + e.getMessage());
            return null;
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n; (n = in.read(buf)) > 0; ) {
            b.write(buf, 0, n);
            if (b.size() > MAX_ROWS_BYTES) return null;
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
