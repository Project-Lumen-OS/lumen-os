// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.view.View;

import org.lumen.projector.SafeHandler;

import java.io.InputStream;

/**
 * The still picture of the controller of a console (assets/gamemenu/&lt;theme&gt;.webp, 600 x 360 with alpha, decoded at half size:
 * 300 x 180 fills the 250 x 150 slot of the card). It holds the card until the model has drawn its first frame, and stays there when
 * no model comes. Decoded on lumen-gm-picture and freed when the menu closes. Main thread.
 */
final class GmPicture {
    /** One loader thread for every menu shown (a menu is a new view each time). */
    private static SafeHandler sLoader;

    private final View owner;
    private Bitmap picture;
    private int gen;

    GmPicture(View owner) { this.owner = owner; }

    private static synchronized SafeHandler loader() {
        if (sLoader == null) sLoader = SafeHandler.newThread("lumen-gm-picture");
        return sLoader;
    }

    /** Loads the picture of {@code theme}. A computer has none, the card draws an icon for it. */
    void show(String theme) {
        release();
        if (!GmModel.isConsole(theme)) return;
        final int g = gen;
        final AssetManager am = owner.getContext().getAssets();
        loader().post(() -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            try (InputStream in = am.open(GmModel.picturePath(theme))) {
                Bitmap b = BitmapFactory.decodeStream(in, null, o);
                if (b != null) owner.post(() -> {
                    if (g != gen) { b.recycle(); return; }
                    picture = b;
                    owner.invalidate();
                });
            } catch (Throwable e) {
                Log.w(GameMenu.TAG, "picture " + theme + ": " + e);
            }
        });
    }

    /** Null while it loads. */
    Bitmap bitmap() { return picture; }

    void release() {
        gen++;
        if (picture != null) picture.recycle();
        picture = null;
    }
}
