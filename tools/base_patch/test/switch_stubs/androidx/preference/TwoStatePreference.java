// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package androidx.preference;

import android.content.Context;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public abstract class TwoStatePreference extends Preference {
    boolean checked;
    public TwoStatePreference(Context context) { super(context); }
    public boolean isChecked() { return checked; }
    public void setChecked(boolean c) { if (checked != c) { checked = c; notifyChanged(); } }
}
