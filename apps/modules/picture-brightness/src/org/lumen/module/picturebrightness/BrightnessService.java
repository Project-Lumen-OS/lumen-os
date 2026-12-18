// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.picturebrightness;

import org.lumen.scopes.ScopeService;
import org.lumen.scopes.Scopes;

/**
 * Brightness meter's run service: Lumen Core binds it while the Brightness meter row is on (lumen-scopes
 * ScopeService, BrightnessScope).
 */
public final class BrightnessService extends ScopeService {
    @Override protected String tag() { return "LumenPictureBrightness"; }

    @Override protected String titleKey() { return "brightness_row"; }

    @Override protected Scopes.Scope scope(String title) { return new Scopes.BrightnessScope(title); }
}
