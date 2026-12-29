// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.weather;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Binder;
import android.os.Bundle;

import org.lumen.home.App;
import org.lumen.system.CallProvider;

import java.util.Locale;

/**
 * Tells the voice assistant of the projector app the weather of Home's corner (lumen-voice HomeWeather), in the language that was spoken.
 * Somebody has asked, so an old reading is fetched anew, by the rules of {@link Weather}. Nothing while the user has the weather
 * turned off, and before the unlock. The manifest lets only the projector app call.
 */
public final class WeatherDoor extends CallProvider {
    static final String NOW = "now", LINE = "line";

    @Override public Bundle call(String method, String language, Bundle extras) {
        Context c = getContext();
        if (!NOW.equals(method) || c == null || !App.get().gate().unlocked()) return null;
        long caller = Binder.clearCallingIdentity();
        try {
            Weather.refresh(c);
            Weather.Now n = Weather.current(c);
            if (n == null || n.temp.isEmpty()) return null;
            Bundle b = new Bundle();
            b.putString(LINE, n.temp + ", " + in(c, language).getString(Wmo.label(n.code)));
            return b;
        } finally {
            Binder.restoreCallingIdentity(caller);
        }
    }

    private static Context in(Context c, String language) {
        if (language == null || language.isEmpty()) return c;
        Configuration said = new Configuration(c.getResources().getConfiguration());
        said.setLocale(Locale.forLanguageTag(language));
        return c.createConfigurationContext(said);
    }
}
