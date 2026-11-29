// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An ARGB colour that comes from the theme ({@link Theme.Color}, a Theme ladder step or a
 * {@link org.lumen.ui.Palette} field), never a literal: on a parameter, tools/theme/check_theme.py counts a literal
 * passed there as a raw value.
 */
@Retention(RetentionPolicy.SOURCE)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD, ElementType.LOCAL_VARIABLE})
public @interface ThemeColor {
}
