// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.pm;

public class ActivityInfo {
    public String packageName;
    /** What {@link #loadLabel} gives. */
    public CharSequence label;

    public CharSequence loadLabel(PackageManager pm) { return label; }
}
