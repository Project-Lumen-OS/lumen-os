// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.res;

import android.os.LocaleList;

public class Configuration {
    private final LocaleList locales;

    public Configuration(java.util.Locale l) { locales = new LocaleList(l); }

    public LocaleList getLocales() { return locales; }

    /** View.LAYOUT_DIRECTION_RTL for a right to left language (Android: TextUtils.getLayoutDirectionFromLocale). */
    public int getLayoutDirection() {
        String l = locales.get(0).getLanguage();
        return l.equals("ar") || l.equals("he") || l.equals("iw") || l.equals("fa") || l.equals("ur") ? 1 : 0;
    }
}
