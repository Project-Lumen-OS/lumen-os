// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * Where a Lumen picture option keeps the user's choice (the family's picture store; lumen-aipq PictureHold.Store is
 * one): an int per key, a default for an unset key. The light rules' options (BlackFrame.Option, DynamicLight.Option)
 * read and write only through this, so the rules carry no family or vendor code.
 */
public interface OptionStore {
    int get(String key, int none);

    boolean put(String key, int value);
}
