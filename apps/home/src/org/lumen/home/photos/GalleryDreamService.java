// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.lumen.home.R;

/**
 * Lumen's Gallery screensaver, the default one (2026-12-07: random photos by itself, nothing to choose), as Google
 * TV's ambient mode: beautiful landscape photos chosen for you (Unsplash's Nature topic, or Wikimedia Commons' featured
 * landscapes), nothing to set, mixed at random with the photos saved for the Photos screensaver and the photos of a USB
 * stick while one is plugged in, read in place for each round ({@link PhotoMix}). The photo screensavers' show ({@link
 * PhotoShowDream}) with the caption bottom left, the place on top and the credit under it ("Photo by NAME on
 * Unsplash", or the author and licence of a Commons file), and the clock bottom right. About 100 photos are kept on
 * the projector and turned daily ({@link GalleryJob}), so it runs offline too. Without photos yet: when they come.
 */
public class GalleryDreamService extends PhotoShowDream {
    @Override
    protected PhotoStore store() {
        return GalleryJob.store(this);
    }

    @Override
    protected boolean clockAtEnd() {
        return true;
    }

    @Override
    protected int emptyText() {
        return R.string.gallery_empty;
    }

    @Override
    protected void started() {
        GalleryJob.keep(this);
    }

    /** Its landscapes, the saved Photos and a plugged-in stick's photos (at most PhotoMix.DRIVE_MAX at random). */
    @Override
    protected List<PhotoMix.Item> photos() {
        List<UsbPick.Found> found = new ArrayList<>();
        for (File root : PhotoJob.drives(this, true)) UsbPick.walk(root, 0, found, () -> false);
        return PhotoMix.mix(PhotoMix.of(store()), PhotoMix.of(PhotoJob.store(this)),
                PhotoMix.drives(UsbPick.sample(found, PhotoMix.DRIVE_MAX, System.currentTimeMillis())));
    }

    @Override
    protected String[] caption(PhotoIndex.Entry e) {
        if (UsbPick.SOURCE.equals(e.source)) return new String[] {"", taken(e)};    // the user's own photo: when
        String author = e.author.isEmpty() ? "" : Unsplash.SOURCE.equals(e.source)
                ? getString(R.string.gallery_by_unsplash, e.author)
                : getString(R.string.gallery_by_commons, e.author, Commons.licenceText(e.licence, getString(R.string.gallery_pd)));
        return new String[] {e.place, author};
    }
}
