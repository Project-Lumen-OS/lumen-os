// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package com.android.packageinstaller;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Parcel;

/**
 * The install dialog's app snippet (PackageUtil.AppSnippet.writeToParcel -> getBitmapFromDrawable) over icons of every
 * size: the LineageOS 21 class throws for an icon without a size of its own, no icon or a picture so long that a side
 * rounds to 0 (X50 Ultra beta34, a user report: "width and height must be > 0" at PackageUtil.java:192); the fix gives a
 * bitmap for each and leaves every sized icon as it was. One line per case (test/expected_icon_*.txt).
 */
public final class IconSnippetTest {
    static Drawable icon(int w, int h, int... bounds) {
        Drawable d = new Drawable();
        d.intrinsicW = w;
        d.intrinsicH = h;
        if (bounds.length == 4) d.setBounds(bounds[0], bounds[1], bounds[2], bounds[3]);
        return d;
    }

    static void run(String name, int launcher, Drawable d) {
        ActivityManager.largeIconSize = launcher;
        String r;
        try {
            Parcel p = new Parcel();
            new PackageUtil$AppSnippet("App", d, new Context()).writeToParcel(p, 0);
            Bitmap b = (Bitmap) p.parcelable;
            r = "bitmap " + b.getWidth() + "x" + b.getHeight() + (b.scaled ? " (scaled)" : "")
                    + (d == null ? ", no icon" : ", drew at " + (d.drawn.length() == 0 ? "-" : d.drawn)
                    + ", bounds after " + d.copyBounds()) + ", launcher size " + p.integer;
        } catch (RuntimeException e) {
            // the framework's message only: a NullPointerException's text depends on the JDK
            r = "threw " + e.getClass().getSimpleName() + (e instanceof IllegalArgumentException ? ": " + e.getMessage() : "");
        }
        System.out.println(name + ": " + r);
    }

    public static void main(String[] a) {
        run("sized 192x192", 192, icon(192, 192));
        run("sized 1024x512 (downscaled)", 192, icon(1024, 512));
        run("sized 4000x4000, launcher 100 (scaled to the launcher size)", 100, icon(4000, 4000));
        run("no size of its own (-1)", 192, icon(-1, -1, 5, 6, 7, 8));
        run("size 0x0", 192, icon(0, 0));
        run("width only", 192, icon(48, 0));
        run("no size, launcher 400 (the binder limit)", 400, icon(-1, -1));
        run("no icon", 192, null);
        run("1000x1 (a side rounds to 0)", 192, icon(1000, 1));
    }
}
