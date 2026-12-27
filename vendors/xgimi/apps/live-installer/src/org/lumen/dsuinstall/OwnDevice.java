// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

/** The device-mapper devices through which the install writes its new partitions: each over the planned place of one partition and nothing else. */
enum OwnDevice {
    SYSTEM("lumen_dsu_system", Profile.SYSTEM),
    BLOBS("lumen_dsu_blobs", Profile.BLOBS),
    GOOGLE("lumen_dsu_gapps", Google.PART);

    final String device;
    /** without its slot */
    final String partition;

    OwnDevice(String device, String partition) { this.device = device; this.partition = partition; }

    /** null when the installer has none of that name */
    static OwnDevice of(String device) {
        for (OwnDevice o : values()) if (o.device.equals(device)) return o;
        return null;
    }
}
