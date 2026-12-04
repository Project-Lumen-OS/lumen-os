// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import org.lumen.home.R;

/**
 * Lumen's Gallery screensaver, as Google TV's ambient mode: beautiful landscape photos chosen for you (Unsplash's
 * Nature topic, or Wikimedia Commons' featured landscapes), nothing to set. The photo screensavers' show ({@link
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

    @Override
    protected String[] caption(PhotoIndex.Entry e) {
        String author = e.author.isEmpty() ? "" : Unsplash.SOURCE.equals(e.source)
                ? getString(R.string.gallery_by_unsplash, e.author)
                : getString(R.string.gallery_by_commons, e.author, Commons.licenceText(e.licence, getString(R.string.gallery_pd)));
        return new String[] {e.place, author};
    }
}
