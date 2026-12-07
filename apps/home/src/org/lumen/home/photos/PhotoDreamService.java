// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import org.lumen.home.R;

/**
 * Lumen's Photos screensaver: the photos the user copied from a USB drive or the projector's own storage ({@link
 * PhotoSetupActivity}) in the photo screensavers' show ({@link PhotoShowDream}): the clock bottom left, when the photo
 * was taken bottom right (month and year). Without photos: how to choose some.
 */
public class PhotoDreamService extends PhotoShowDream {
    @Override
    protected PhotoStore store() {
        return PhotoJob.store(this);
    }

    @Override
    protected boolean clockAtEnd() {
        return false;
    }

    @Override
    protected int emptyText() {
        return R.string.photos_empty;
    }

    /** Month and year the photo was taken, in the locale's words; nothing when unknown. */
    @Override
    protected String[] caption(PhotoIndex.Entry e) {
        return new String[] {"", taken(e)};
    }
}
