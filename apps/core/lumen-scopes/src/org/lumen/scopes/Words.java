// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

/**
 * The texts of a scope card, by the name of a string resource of the module (ModuleService.text on a unit; host tests read the
 * English resource file). Arguments follow the resource's format specifiers.
 */
public interface Words {
    String text(String key, Object... args);
}
