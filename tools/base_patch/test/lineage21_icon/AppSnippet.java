// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2008 The Android Open Source Project
// The shipped class for the host test (test/run.sh): LineageOS 21 PackageUtil.AppSnippet as in PackageInstaller_tv.apk,
// frameworks/base/packages/PackageInstaller/src/com/android/packageinstaller/PackageUtil.java:136-215 (annotations dropped).
package com.android.packageinstaller;

import android.app.ActivityManager;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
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

    private PackageUtil$AppSnippet(Parcel in) {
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
        int origW = drawable.getIntrinsicWidth();
        int origH = drawable.getIntrinsicHeight();

        // resulting bitmap will be transferred over binder, which limits safe transcation size
        // to a few hundred KiB
        final int maxSide = 250; // 250 KB at 4 bytes per pixel

        int w = origW;
        int h = origH;
        if (Math.max(origW, origH) > maxSide) {
            double ratio = Math.min((double) maxSide / origW, (double) maxSide / origH);
            w = (int) (ratio * w);
            h = (int) (ratio * h);
            Log.d("AppSnippet", "getBitmapFromDrawable: downscaling, " +
                    "origW " + origW + " origH " + origH + " scaleRatio " + ratio + " label " +
                    label);
        }

        final Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        // Associate it with a canvas. This canvas will draw the icon on the bitmap
        final Canvas canvas = new Canvas(bmp);
        // Draw the drawable in the canvas. The canvas will ultimately paint the drawable in the
        // bitmap held within
        drawable.draw(canvas);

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
