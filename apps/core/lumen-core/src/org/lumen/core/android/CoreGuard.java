// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Binder;
import android.os.Process;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.lumen.core.CoreCalls;
import org.lumen.moduleapi.Signers;

/**
 * Who is calling the Core, by the signer of the calling app: the Lumen module key (the projector's knownCerts, the
 * array resource lumen_core_module_certs, the same list the manifest's knownSigner permission names) or this image's
 * platform key (the projector app's own signer: Lumen Store, the projector itself). The permission on the service is
 * the first wall; this check is the second, in code, on every call. Package manager calls run with the Core's own
 * identity (a module cannot see other packages, the Core can).
 */
final class CoreGuard {
    private static final String TAG = "LumenCore";
    /** The knownCerts array of the projector's manifest (apps/core/lumen-core/res/values/lumen_core_certs.xml). */
    static final String CERTS_ARRAY = "lumen_core_module_certs";

    private final Context app;
    private final Set<String> moduleCerts;
    private final Set<String> platformCerts;

    CoreGuard(Context app, Set<String> moduleCerts) {
        this.app = app;
        this.moduleCerts = moduleCerts;
        this.platformCerts = Signers.set(digests(app, app.getPackageName()));
    }

    /** The module certificate digests this app trusts (its knownCerts resource); empty when it has none. */
    static Set<String> moduleCerts(Context c) {
        int id = c.getResources().getIdentifier(CERTS_ARRAY, "array", c.getPackageName());
        if (id == 0) {
            Log.e(TAG, "no " + CERTS_ARRAY + ": no module is trusted");
            return Collections.emptySet();
        }
        return Signers.set(Arrays.asList(c.getResources().getStringArray(id)));
    }

    Set<String> moduleCerts() { return moduleCerts; }

    /** The caller of uid {@code uid}: module, platform or nobody. */
    CoreCalls.Caller classify(int uid) {
        if (uid == Process.myUid()) return new CoreCalls.Caller(false, true, "self", uid, app.getPackageName());
        long id = Binder.clearCallingIdentity();
        try {
            String[] pkgs = app.getPackageManager().getPackagesForUid(uid);
            if (pkgs == null || pkgs.length == 0) return new CoreCalls.Caller(false, false, "uid:" + uid);
            boolean module = true, platform = true;
            for (String p : pkgs) {                            // a shared uid: every package must be trusted
                List<String> d = digests(app, p);
                module &= Signers.anyTrusted(d, moduleCerts);
                platform &= Signers.anyTrusted(d, platformCerts);
            }
            return new CoreCalls.Caller(module, platform, "uid:" + uid + " " + pkgs[0], uid, pkgs[0]);
        } finally {
            Binder.restoreCallingIdentity(id);
        }
    }

    /** The digests of a package's current signing certificates (all of them for a multi-signer APK); empty if unknown. */
    static List<String> digests(Context c, String pkg) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            return digests(pi.signingInfo);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return Collections.emptyList();
        }
    }

    static List<String> digests(SigningInfo si) {
        List<String> out = new ArrayList<>();
        if (si == null) return out;
        Signature[] sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
        if (sigs == null || sigs.length == 0) return out;
        if (si.hasMultipleSigners()) {
            for (Signature s : sigs) out.add(Signers.sha256Hex(s.toByteArray()));
        } else {
            out.add(Signers.sha256Hex(sigs[sigs.length - 1].toByteArray()));      // the certificate in force
        }
        return out;
    }
}
