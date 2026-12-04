package androidx.preference;

import android.content.Context;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class Preference {
    public Preference(Context context) {}
    public Context getContext() { return null; }
    public void setLayoutResource(int layoutResId) {}
    protected void notifyChanged() {}
    public void performClick() {}
    public void setEnabled(boolean enabled) {}
    protected void onAttachedToHierarchy(PreferenceManager preferenceManager) {}
    public void onBindViewHolder(PreferenceViewHolder holder) {}
}
