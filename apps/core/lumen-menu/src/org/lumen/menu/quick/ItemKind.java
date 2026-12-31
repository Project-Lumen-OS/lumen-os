// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

/** What an item of the quick menu is, the key of the one presentation table ({@link Presentations}). */
public enum ItemKind {
    /** a number or a stepped choice that can slide inline (light level, iris, volume, picture sliders) */
    SLIDER,
    /** a section of the menu: its panel opens on the right */
    SECTION,
    /** a choice (eye protection, picture mode, sound mode, output, aspect) */
    CHOICE,
    /** a switch */
    TOGGLE,
    /** something that runs or opens at once (auto keystone, input, Bluetooth, network, mirroring, autofocus) */
    ACTION,
    /** somewhere to go that is no part of the menu: an HDMI input, an app. They come and go by themselves, so the editor marks none of them as new */
    SHORTCUT,
    /** All settings and the pencil: always in the menu, never removed (else the user locks himself out), and the only circles */
    PINNED
}
