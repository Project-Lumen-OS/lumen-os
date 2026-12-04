package androidx.preference;

import android.content.Context;
import android.graphics.drawable.Drawable;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public class Preference {
    public interface OnPreferenceChangeListener {
        boolean onPreferenceChange(Preference preference, Object newValue);
    }

    public Preference(Context context) {}
    public void setKey(String key) {}
    public void setTitle(CharSequence title) {}
    public void setTitle(int titleResId) {}
    public void setSummary(int summaryResId) {}
    public void setIcon(Drawable icon) {}
    public void setEnabled(boolean enabled) {}
    public void setOnPreferenceChangeListener(OnPreferenceChangeListener l) {}
}
