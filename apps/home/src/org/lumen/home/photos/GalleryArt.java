// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

/**
 * One photo the Gallery screensaver may keep, as its source describes it ({@link Unsplash}, {@link Commons}): where
 * its bytes are (already sized for the screen), the place it shows, who took it and under which licence, and for
 * Unsplash the address that counts the download. Plain Java.
 */
final class GalleryArt {
    /** {@code source}: {@link Unsplash#SOURCE} or {@link Commons#SOURCE}; {@code track}: Unsplash's download_location or null. */
    final String source, id, url, place, author, licence, track;

    GalleryArt(String source, String id, String url, String place, String author, String licence, String track) {
        this.source = source;
        this.id = id;
        this.url = url;
        this.place = place == null ? "" : place;
        this.author = author == null ? "" : author;
        this.licence = licence == null ? "" : licence;
        this.track = track;
    }
}
