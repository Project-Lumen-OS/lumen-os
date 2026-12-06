// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.pm;

/** Host stub: a service's permission and label. */
public class ServiceInfo {
    public String permission;
    public String label;

    public CharSequence loadLabel(PackageManager pm) { return label; }
}
