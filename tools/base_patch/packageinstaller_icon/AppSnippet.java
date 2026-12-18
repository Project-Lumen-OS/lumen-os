// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2008 The Android Open Source Project; Lumen OS changes marked "Lumen OS".
// base_patch fix packageinstaller_icon (README.md): PackageUtil.AppSnippet of the LineageOS 21 PackageInstaller
// (frameworks/base/packages/PackageInstaller/src/com/android/packageinstaller/PackageUtil.java:136-215) with the
// icon without a size drawn at the launcher icon size. The members are those of the shipped dex (dexdump of
// PackageInstaller_tv.apk classes.dex a6df5ce1...): the Parcel constructor is package-private here, so the nested
// CREATOR needs no synthetic accessor (the base's PackageUtil$AppSnippet-IA stays in the dex, unused).
package com.android.packageinstaller;

import android.app.ActivityManager;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

/**
 * PackageUtil.AppSnippet under its binary name as a top-level class: the fix dex then holds only this class and its
 * CREATOR (PackageUtil$AppSnippet$1), the two the patches.tsv row swaps.
 */
final class PackageUtil$AppSnippet implements Parcelable {
    public CharSequence label;
    public Drawable icon;
    public int iconSize;

    PackageUtil$AppSnippet(CharSequence label, Drawable icon, Context context) {
        this.label = label;
        this.icon = icon;
        final ActivityManager am = context.getSystemService(ActivityManager.class);
        this.iconSize = am.getLauncherLargeIconSize();
    }

    PackageUtil$AppSnippet(Parcel in) {
        label = in.readString();
        Bitmap bmp = in.readParcelable(getClass().getClassLoader(), Bitmap.class);
        icon = new BitmapDrawable(Resources.getSystem(), bmp);
        iconSize = in.readInt();
    }

    @Override
    public String toString() {
        return "AppSnippet[" + label + (icon != null ? "(has" : "(no ") + " icon)]";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(label.toString());
        Bitmap bmp = getBitmapFromDrawable(icon);
        dest.writeParcelable(bmp, 0);
        dest.writeInt(iconSize);
    }

    private Bitmap getBitmapFromDrawable(Drawable drawable) {
        // Lumen OS: an app icon without a size of its own (getIntrinsicWidth / getIntrinsicHeight -1 or 0: a
        // colour, a shape or an inset drawable, a resource that did not load) or no icon at all stopped the
        // installer before its dialog (Bitmap.createBitmap: width and height must be > 0; X50 Ultra beta34,
        // a user report). Such an icon is drawn into a square of the launcher icon size, and a picture so long that
        // one side rounds to 0 keeps 1 pixel there. An icon with a size goes the LineageOS 21 way unchanged.
        final boolean sized = drawable != null && drawable.getIntrinsicWidth() > 0
                && drawable.getIntrinsicHeight() > 0;
        // resulting bitmap will be transferred over binder, which limits safe transcation size
        // to a few hundred KiB
        final int maxSide = 250; // 250 KB at 4 bytes per pixel
        int origW = sized ? drawable.getIntrinsicWidth() : Math.max(1, iconSize);
        int origH = sized ? drawable.getIntrinsicHeight() : origW;

        int w = origW;
        int h = origH;
        if (Math.max(origW, origH) > maxSide) {
            double ratio = Math.min((double) maxSide / origW, (double) maxSide / origH);
            w = Math.max(1, (int) (ratio * w));
            h = Math.max(1, (int) (ratio * h));
            Log.d("AppSnippet", "getBitmapFromDrawable: downscaling, " +
                    "origW " + origW + " origH " + origH + " scaleRatio " + ratio + " label " +
                    label);
        }

        final Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        // Associate it with a canvas. This canvas will draw the icon on the bitmap
        final Canvas canvas = new Canvas(bmp);
        // Draw the drawable in the canvas. The canvas will ultimately paint the drawable in the
        // bitmap held within; one without a size of its own fills the square, its bounds put back after
        if (sized) {
            drawable.draw(canvas);
        } else if (drawable != null) {
            final Rect bounds = drawable.copyBounds();
            drawable.setBounds(0, 0, w, h);
            drawable.draw(canvas);
            drawable.setBounds(bounds);
        }

        // Scale it down if the icon is too large
        if ((bmp.getWidth() > iconSize * 2) || (bmp.getHeight() > iconSize * 2)) {
            Bitmap scaledBitmap = Bitmap.createScaledBitmap(bmp, iconSize, iconSize, true);
            if (scaledBitmap != bmp) {
                bmp.recycle();
            }
            return scaledBitmap;
        }
        return bmp;
    }

    public static final Parcelable.Creator<PackageUtil$AppSnippet> CREATOR = new Parcelable.Creator<>() {
        public PackageUtil$AppSnippet createFromParcel(Parcel in) {
            return new PackageUtil$AppSnippet(in);
        }

        public PackageUtil$AppSnippet[] newArray(int size) {
            return new PackageUtil$AppSnippet[size];
        }
    };
}
