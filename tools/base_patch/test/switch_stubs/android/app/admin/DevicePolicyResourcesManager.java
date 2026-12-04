// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.app.admin;

import java.util.function.Supplier;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class DevicePolicyResourcesManager {
    public String getString(String id, Supplier<String> fallback) { return fallback.get(); }
}
