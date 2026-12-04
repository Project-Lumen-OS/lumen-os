package androidx.preference;

import android.content.Context;

/**
 * Compile-time stand-in with the signatures of the class in the base TvSettings (LineageOS 21). The real class stays in
 * the base dex; this file never reaches the image.
 */
public abstract class PreferenceGroup extends Preference {
    public PreferenceGroup(Context context) { super(context); }
    public boolean addPreference(Preference preference) { return false; }
}
