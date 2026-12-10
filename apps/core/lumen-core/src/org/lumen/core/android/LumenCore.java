// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

import org.lumen.core.CoreCalls;
import org.lumen.moduleapi.Signers;
import org.lumen.netapi.Projector;
import org.lumen.projector.panel.MenuController;
import org.lumen.stats.Device;

/**
 * Lumen Core in the projector app: the one place Store modules reach the projector.
 * The projector app starts it once, next to the network API, with the same menu engine ({@link Projector}, lumen-menu
 * MenuRemote) and the menu it builds; a family adds what only it has with {@link #capability}. Then it serves the
 * provider (LumenCoreProvider) and shows the installed modules' menu rows (ModuleMenu). Main thread for start.
 */
public final class LumenCore {
    private static final String TAG = "LumenCore";

    private static Context sApp;
    private static Supplier<MenuController> sMenu;

    private LumenCore() {}

    /**
     * App start: how to reach the menu engine (built only when first asked) and the menu built now (null before its
     * first build), the same suppliers the network API and the family menu use.
     */
    public static synchronized void start(Context c, Supplier<Projector> projector, Supplier<MenuController> builtMenu) {
        try {
            sApp = c.getApplicationContext();
            CoreHolder.projector = projector;
            CoreHolder.serialSha256 = LumenCore::serialSha256;
            CoreHolder.lumenCode = () -> (long) Device.release().versionCode;
            sMenu = builtMenu;
            ModuleMenu.start(sApp);
        } catch (Throwable t) {
            Log.e(TAG, "start", t);
        }
    }

    /** A family's capability ("light", "frames"): its verbs become the Core operations NAME.VERB. */
    public static void capability(String name, CoreCalls.Capability c) {
        CoreHolder.capability(name, c);
    }

    /** The menu built now, or null. */
    static MenuController builtMenu() {
        Supplier<MenuController> m = sMenu;
        try {
            return m == null ? null : m.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The installed module that implements a feature of this model's menu profile ({@code serves} in its rows), or
     * null: the family's row shows and works only while it is there, in its own place, with the family's own value
     * (Dynamic laser: org.lumen.module.dynamiclight, X50DynamicLight).
     */
    public static String served(String featureId) {
        return ModuleMenu.served(featureId);
    }

    /** {@code w} runs on the main thread at once and whenever the features served by modules change. */
    public static void onServed(Runnable w) {
        try {
            ModuleMenu.watchServed(w);
        } catch (Throwable t) {
            Log.e(TAG, "onServed", t);
        }
    }

    /**
     * The unit's serial as the catalog's tester rows name it: sha256 of "lumen-store:" + serial (the catalog never
     * carries a serial in clear), "" when the serial is unknown.
     */
    static String serialSha256() {
        String s = Device.serial();
        return s.isEmpty() ? "" : Signers.sha256Hex(("lumen-store:" + s).getBytes(StandardCharsets.UTF_8));
    }
}
