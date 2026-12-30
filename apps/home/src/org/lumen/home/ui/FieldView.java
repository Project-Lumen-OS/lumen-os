// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** The field behind everything: the base tone, soft light in the top right, a lower left edge. */
public class FieldView extends View {
    private final Paint mP = new Paint(Paint.DITHER_FLAG);

    public FieldView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);     // drawn once: two gradients over the whole screen, and the window is drawn anew with every step of the focus
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        c.drawColor(Theme.P.bg);
        mP.setShader(new RadialGradient(w * 0.92f, -h * 0.05f, w * 0.62f, Theme.P.bgGlow, Theme.P.bgGlow & 0x00FFFFFF,
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, mP);
        mP.setShader(new LinearGradient(0, h, w * 0.45f, h * 0.45f, Theme.P.bgLow, Theme.P.bgLow & 0x00FFFFFF,
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, mP);
        mP.setShader(null);
    }
}
