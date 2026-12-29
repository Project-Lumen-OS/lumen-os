// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The USB sticks and memory cards that are in the projector. */
public final class RemovableVolumes {
    private RemovableVolumes() {}

    /** Where each of them begins that Android can read now. Whoever reads files there holds MANAGE_EXTERNAL_STORAGE. */
    public static List<File> roots(Context c) {
        List<File> out = new ArrayList<>();
        StorageManager sm = c.getSystemService(StorageManager.class);
        if (sm == null) return out;
        for (StorageVolume v : sm.getStorageVolumes()) {
            if (!v.isRemovable() || !Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
            File root = v.getDirectory();
            if (root != null) out.add(root);
        }
        return out;
    }
}
