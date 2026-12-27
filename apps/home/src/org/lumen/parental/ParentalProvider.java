// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.function.Predicate;

/**
 * The parental controls of Lumen Home for the projector menu's Parental controls page (lumen-menu ParentalPage), the
 * same on every model: content://org.lumen.parental, permission org.lumen.parental.permission.SETTINGS (signature).
 * Methods: "state" (the state without the password, {@link ParentalSettings#shown}, and "has_pin"), "set" (arg a
 * {@link ParentalSettings} key, extra "value"), "check_pin" and "set_pin" (arg the arrow keys, PinCode letters;
 * set_pin also turns the lock on), "start" (arg the key of an app or an input, extra "then" what starts it: the way of the voice, a key or
 * the network, {@link ParentalClient#door}), "enter" (the same, asked by the HDMI viewer right before it shows the input) and "left" (arg the key: that
 * viewer is gone). Every answer carries "ok". A write says ok when it is on the disk and every app knows it.
 */
public final class ParentalProvider extends ContentProvider {

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        out.putBoolean(ParentalClient.OK, answer(method == null ? "" : method, arg, extras, out));
        return out;
    }

    private boolean answer(String method, String arg, Bundle extras, Bundle out) {
        Context c = getContext();
        switch (method) {
            case ParentalClient.STATE: {
                ParentalState s = Parental.load(c);
                out.putString(ParentalClient.STATE, ParentalSettings.shown(s));
                out.putBoolean(ParentalClient.HAS_PIN, s.hasPin());
                return true;
            }
            case ParentalClient.SET:
                return changed(s -> ParentalSettings.apply(s, arg, extras == null ? null : extras.getString(ParentalClient.VALUE)));
            case ParentalClient.CHECK_PIN:
                return arg != null && Parental.load(c).pin(arg);
            case ParentalClient.SET_PIN:
                return changed(s -> {
                    if (!PinCode.complete(arg)) return false;
                    s.setPin(arg);
                    s.lockOn = true;
                    return true;
                });
            case ParentalClient.START:
            case ParentalClient.ENTER: {
                Intent then = extras == null ? null : extras.getParcelable(ParentalClient.THEN, Intent.class);
                if (arg == null || then == null) return false;
                out.putBoolean(ParentalClient.ASKED, Parental.guard(c, arg, then, ParentalClient.ENTER.equals(method)));
                return true;
            }
            case ParentalClient.LEFT:
                Parental.OPENING.end(arg);
                return true;
            default:
                return false;
        }
    }

    private boolean changed(Predicate<ParentalState> how) {
        if (!Parental.write(getContext(), how)) return false;
        if (ParentalRules.controlled(Parental.load(getContext()))) UsageService.start(getContext());          // refused now: Home starts it when it is in front
        return true;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

    @Override public String getType(Uri u) { return null; }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }

    @Override public int delete(Uri u, String s, String[] a) { return 0; }

    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
