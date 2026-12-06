// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.pm;

import android.content.ComponentName;

import java.util.HashMap;
import java.util.Map;

/** Host stub: the installed services as a map ("pkg/cls" -> ServiceInfo); a missing one throws as Android. */
public class PackageManager {
    public static final Map<String, ServiceInfo> SERVICES = new HashMap<>();

    public static class NameNotFoundException extends Exception {
        public NameNotFoundException(String s) { super(s); }
    }

    public ServiceInfo getServiceInfo(ComponentName cn, int flags) throws NameNotFoundException {
        ServiceInfo si = SERVICES.get(cn.flattenToString());
        if (si == null) throw new NameNotFoundException(cn.flattenToString());
        return si;
    }
}
