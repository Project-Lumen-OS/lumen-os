// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The photos of one round of a photo screensaver, each with the file it is read from ({@link PhotoShowDream}). The
 * Gallery, the default screensaver (2026-12-07: "random photos by itself, nothing to choose"), mixes its own
 * landscapes, the photos saved for the Photos screensaver and the photos of any USB stick plugged in now, read in place
 * on the stick for that round (nothing is copied; a stick taken out simply leaves the next round). Plain Java (host test
 * PhotosTest).
 */
final class PhotoMix {
    private PhotoMix() {}

    /** At most this many photos of the plugged-in sticks in one round (picked at random when there are more). */
    static final int DRIVE_MAX = 300;

    /** One photo of a round: what its caption reads and the file its bytes are in. */
    static final class Item {
        final PhotoIndex.Entry entry;
        final File file;

        Item(PhotoIndex.Entry entry, File file) {
            this.entry = entry;
            this.file = file;
        }
    }

    /** The saved photos of {@code store} whose copy is there. */
    static List<Item> of(PhotoStore store) {
        List<Item> out = new ArrayList<>();
        if (store == null) return out;
        for (PhotoIndex.Entry e : store.list()) out.add(new Item(e, store.file(e)));
        return out;
    }

    /** The photos of a stick as they are on it: source usb, taken = the file's time (the Photos caption). */
    static List<Item> drives(List<UsbPick.Found> found) {
        List<Item> out = new ArrayList<>();
        for (UsbPick.Found f : found) {
            String id = UsbPick.id(f);
            out.add(new Item(new PhotoIndex.Entry(UsbPick.SOURCE, id, PhotoIndex.fileFor(UsbPick.SOURCE, id), f.modified),
                    new File(f.path)));
        }
        return out;
    }

    /** Every part in one list (a photo saved from a stick that is plugged in again is shown once, as saved). */
    @SafeVarargs
    static List<Item> mix(List<Item>... parts) {
        List<Item> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (List<Item> part : parts) {
            for (Item i : part) if (seen.add(i.entry.source + "\n" + i.entry.id)) out.add(i);
        }
        return out;
    }
}
