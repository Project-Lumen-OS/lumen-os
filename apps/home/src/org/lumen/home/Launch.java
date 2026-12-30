// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

import org.lumen.hdmiports.InputLink;
import org.lumen.home.data.AppSource;
import org.lumen.home.data.Card;
import org.lumen.home.data.InputSource;
import org.lumen.home.data.IntentGuard;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.parental.Parental;
import org.lumen.parental.ParentalRules;
import org.lumen.ui.TvFocus;

/** Opens what a card stands for. Untrusted program intents always go through IntentGuard. */
public final class Launch {
    private Launch() {}

    /** Returns false if the card needs UI of the caller (cast how-to, features, customize). */
    public static boolean open(Context c, Card k) {
        if (k == null) return true;
        try {
            switch (k.kind) {
                case Card.APP: {
                    ComponentName cn = ComponentName.unflattenFromString(k.intent);
                    if (cn == null) return true;
                    Intent i = new Intent(Intent.ACTION_MAIN).setComponent(cn)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    app(c, cn.getPackageName(), i, "app " + cn.getPackageName());
                    return true;
                }
                case Card.PROGRAM: {
                    Intent i = IntentGuard.forRow(c, k.intent, k.pkg);
                    if (i == null) i = IntentGuard.appLaunch(c, k.pkg);
                    if (i != null) app(c, k.pkg, i, "program pkg=" + k.pkg);
                    return true;
                }
                case Card.INPUT: {
                    Intent i = InputLink.view(Uri.parse(k.intent)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (InputSource.TVINPUT_PKG.equals(k.pkg)) i.setPackage(InputSource.TVINPUT_PKG);
                    if (!Parental.guard(c, ParentalRules.INPUT_PREFIX + k.id, i)) start(c, i, "input " + k.id);
                    return true;
                }
                case Card.TILE:
                    if ("customize".equals(k.intent)) return false;
                    ProjectorBridge.showPanel(c, k.intent);
                    return true;
                case Card.MORE_APPS: {
                    if ("usb".equals(k.intent)) {
                        app(c, FilesLink.PKG, FilesLink.apps(), "files apps");
                        return true;
                    }
                    if (k.intent != null && k.intent.startsWith(FilesLink.FILES)) {
                        app(c, FilesLink.PKG, FilesLink.open(FilesLink.path(k.intent)), "files");
                        return true;
                    }
                    Intent i = IntentGuard.appLaunch(c, AppSource.PKG_PLAY);
                    if (i != null) app(c, AppSource.PKG_PLAY, i, "play store");
                    return true;
                }
                default:
                    return false;
            }
        } catch (Throwable t) {
            Log.w(App.TAG, "open " + k.id + ": " + t);
            TvFocus.toast(c, R.string.cannot_open, false);
            return true;
        }
    }

    public static void openApp(Context c, String pkg) {
        Intent i = IntentGuard.appLaunch(c, pkg);
        if (i != null) app(c, pkg, i, "app " + pkg);
    }

    /**
     * Starts {@code i} of the app {@code pkg}, whatever led to it (a tile, a film, the search, a drive): the child lock is asked first and starts it
     * after the password.
     */
    public static void app(Context c, String pkg, Intent i, String what) {
        Intent signIn = PlayGate.signInInstead(c, i);                          // the password screen starts what it was given, and knows no Google
        if (!Parental.guard(c, pkg, signIn != null ? signIn : i)) start(c, i, what);
    }

    /** Android's page of an app. */
    public static void appInfo(Context c, String pkg) {
        start(c, about(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg), "app info");
    }

    /** Android asks whether the app shall go. */
    public static void uninstall(Context c, String pkg) {
        start(c, about(Intent.ACTION_DELETE, pkg), "uninstall");
    }

    private static Intent about(String action, String pkg) {
        return new Intent(action, Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Starts something that the child lock has no say in: a screen of Android or of Lumen OS. An app goes through {@link #app}. */
    public static void start(Context c, Intent i, String what) {
        Intent signIn = PlayGate.signInInstead(c, i);
        if (signIn != null) {
            i = signIn;
            what = what + " (no Google account: Google sign-in first)";
        }
        try {
            c.startActivity(i, ActivityOptions.makeBasic().toBundle());
            Log.i(App.TAG, "launch " + what);
        } catch (Throwable t) {
            Log.w(App.TAG, "launch " + what + " failed: " + t);
            TvFocus.toast(c, R.string.cannot_open, false);
        }
    }
}
