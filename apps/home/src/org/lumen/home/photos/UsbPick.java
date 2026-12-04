// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Which files of a USB stick (or the projector's own storage) the Photos screensaver takes: photo files only (JPEG,
 * PNG, WebP), not empty, outside system and trash folders, the newest first up to the room left. Plain Java (host test
 * PhotosTest); {@link PhotoJob} walks the drives and decodes the chosen files.
 */
final class UsbPick {
    private UsbPick() {}

    static final String SOURCE = "usb";
    /** Folders of a drive walked at most this deep, and files looked at in all (a stick full of documents stays quick). */
    static final int DEPTH = 6, FILES = 20_000;

    static final class Found {
        final String path;
        final long size, modified;

        Found(String path, long size, long modified) {
            this.path = path;
            this.size = size;
            this.modified = modified;
        }
    }

    static boolean image(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        if (dot <= 0) return false;
        String ext = n.substring(dot + 1);
        return ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png") || ext.equals("webp");
    }

    /** Folders never walked: hidden ones (thumbnails, trash), Android's own and the file system's lost files. */
    static boolean skipDir(String name) {
        return name.startsWith(".") || name.equals("Android") || name.equals("LOST.DIR")
                || name.equalsIgnoreCase("System Volume Information") || name.startsWith("$");
    }

    static List<Found> choose(List<Found> all, int room) {
        List<Found> out = new ArrayList<>();
        if (room <= 0) return out;
        for (Found f : all) if (f.size > 0 && image(f.path.substring(f.path.lastIndexOf('/') + 1))) out.add(f);
        out.sort(Comparator.comparingLong((Found f) -> f.modified).reversed());
        return out.size() > room ? new ArrayList<>(out.subList(0, room)) : out;
    }

    /** A USB photo's id in the index: a file changed in place is a new photo. */
    static String id(Found f) {
        return f.path + "|" + f.size + "|" + f.modified;
    }
}
