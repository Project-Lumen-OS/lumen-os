// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.theme;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.WindowManager;

/**
 * The windows of every Lumen overlay. One that never takes keys (notice cards, the signal and source cards, the
 * menu's own overlays) is {@link #passive}: never focusable, drawn at full colour ({@link OverlayRule}: a trusted
 * overlay when the app holds INTERNAL_SYSTEM_WINDOW, else the window takes the touches on its own area), so no card
 * is dimmed to 0.8. One that may take keys is {@link #panel}. A window that must cover the whole system (the power
 * curtain) is {@link #system}.
 */
public final class Overlays {
    static final String INTERNAL_SYSTEM_WINDOW = "android.permission.INTERNAL_SYSTEM_WINDOW";

    private Overlays() {}

    /** True when the app may mark its overlays trusted (WindowManager refuses the flag without the permission). */
    public static boolean trusted(Context c) {
        return c.checkSelfPermission(INTERNAL_SYSTEM_WINDOW) == PackageManager.PERMISSION_GRANTED;
    }

    /** The flags of a window that never takes keys, plus {@code extra}: focus never, touches by {@link OverlayRule}. */
    public static int passiveFlags(boolean trusted, int extra) {
        return extra | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | (OverlayRule.touchable(trusted) ? WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    }

    /** A translucent app overlay {@code w} x {@code h} that never takes keys, at full colour. */
    public static WindowManager.LayoutParams passive(boolean trusted, int w, int h, int extraFlags) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, passiveFlags(trusted, extraFlags),
                PixelFormat.TRANSLUCENT);
        if (trusted) lp.setTrustedOverlay();
        return lp;
    }

    /**
     * A translucent app overlay {@code w} x {@code h} that may take keys (a panel, a sheet): it takes the touches on
     * its own area only, so it is never dimmed.
     */
    public static WindowManager.LayoutParams panel(int w, int h, int flags) {
        return new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
    }

    /**
     * A system window {@code w} x {@code h} above every app overlay, the shutdown dialog, the voice and the volume UI
     * (TYPE_SYSTEM_OVERLAY, the app needs INTERNAL_SYSTEM_WINDOW): never a key, never a touch (DisplayPolicy forces
     * both on this type), plus {@code extraFlags}.
     */
    public static WindowManager.LayoutParams system(int w, int h, int extraFlags) {
        return new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                extraFlags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
    }

    /**
     * A translucent layer {@code size} x {@code size} at the corner of the screen, above every window and no window itself: never a key, a touch or the focus, and it asks for no refresh rate. For one that draws with
     * every frame and shows nothing, so that Android goes on with the real vsyncs of the screen. Only for the system user, and who takes it removes it.
     */
    public static SurfaceControl layer(String name, int size) {
        SurfaceControl layer = new SurfaceControl.Builder().setName(name).setBufferSize(size, size).setFormat(PixelFormat.TRANSLUCENT).build();
        new SurfaceControl.Transaction().setLayerStack(layer, 0).setLayer(layer, Integer.MAX_VALUE - 1)
                .setFrameRate(layer, 0, Surface.FRAME_RATE_COMPATIBILITY_NO_VOTE).setVisibility(layer, true).apply();
        return layer;
    }

    /** {@link #passive(boolean, int, int, int)} with the app's own trust. */
    public static WindowManager.LayoutParams passive(Context app, int w, int h, int extraFlags) {
        return passive(trusted(app), w, h, extraFlags);
    }
}
