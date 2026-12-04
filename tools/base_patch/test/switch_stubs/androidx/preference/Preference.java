// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package androidx.preference;

import android.content.Context;

/** Host stand-in for test/SwitchRowsTest.java (tools/base_patch/tvsettings_switch): only what the class uses. */
public class Preference {
    private final Context context;
    public int layout, changed;
    public boolean enabled = true;
    public Preference(Context context) { this.context = context; }
    public Context getContext() { return context; }
    public void setLayoutResource(int layoutResId) { layout = layoutResId; }
    protected void notifyChanged() { changed++; }
    public void performClick() {}
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    protected void onAttachedToHierarchy(PreferenceManager preferenceManager) {}
    public void onBindViewHolder(PreferenceViewHolder holder) {}
}
