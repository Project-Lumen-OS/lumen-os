// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
import android.os.Build;

/** The Build fields and properties a process sees (lineage/gmsprops/test/emu_smoke.sh runs it as app_process). */
public class P {
    public static void main(String[] a) throws Exception {
        java.lang.reflect.Method g = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
        System.out.println("FINGERPRINT=" + Build.FINGERPRINT);
        System.out.println("MODEL=" + Build.MODEL + " MANUFACTURER=" + Build.MANUFACTURER + " BRAND=" + Build.BRAND
                + " DEVICE=" + Build.DEVICE + " PRODUCT=" + Build.PRODUCT);
        System.out.println("ID=" + Build.ID + " TYPE=" + Build.TYPE + " TAGS=" + Build.TAGS + " PATCH="
                + Build.VERSION.SECURITY_PATCH + " SDK_INT=" + Build.VERSION.SDK_INT);
        for (String p : new String[] {"ro.product.first_api_level", "ro.boot.verifiedbootstate", "ro.debuggable",
                "ro.build.version.sdk", "ro.vendor.build.fingerprint"})
            System.out.println(p + "=" + g.invoke(null, p));
    }
}
