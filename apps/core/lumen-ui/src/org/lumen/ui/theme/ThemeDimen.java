// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A size in design px of the 1920x1080 interface from the theme ({@link Theme.Type}, {@link Theme.Radius},
 * {@link Theme.Stroke}, {@link Theme.Space}, {@link Theme.Size}, {@link Theme.Elevation}); scale it with
 * {@link Ui#px}. `./gradlew guardTheme` refuses a number at a parameter with it.
 */
@Retention(RetentionPolicy.SOURCE)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD, ElementType.LOCAL_VARIABLE})
public @interface ThemeDimen {
}
