// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

enum MenuSection { FOCUS, KEYSTONE, PROJECTION, PICTURE, SOUND, HDMI, EYE, SYSTEM;
    String key() {
        return "section_" + name().toLowerCase(java.util.Locale.ROOT);
    }
}
