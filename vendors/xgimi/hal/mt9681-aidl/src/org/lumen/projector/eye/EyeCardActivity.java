// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.Mt9681Features;
import org.lumen.projector.panel.ProjectorMenu;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.Ask;

/**
 * The window of the {@link EyeCard}, the only one of this app that opens over LumenEyeGuard's cover ({@link EyeCover}). Its theme
 * is translucent: the black cover stays started under it and keeps the picture covered. An activity and no overlay, so a cover
 * that comes up later is on top again.
 */
public final class EyeCardActivity extends Activity {
    private static EyeCardActivity sOpen;

    /** The gear key over the cover: opens the card, or closes it again. */
    public static void toggle(Context c) {
        EyeCardActivity a = sOpen;
        if (a != null && !a.isFinishing()) a.finish();
        else open(c);
    }

    public static void open(Context c) {
        c.startActivity(new Intent(c, EyeCardActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Unit.known()) {
            finish();
            return;
        }
        sOpen = this;
        FeatureStore store = ProjectorMenu.store(this);
        Ask ask = new Ask(this, LumenTheme.DARK);
        setContentView(ask);
        new EyeCard(ask, ((Mt9681Features) store.device()).eye(), MenuHost.halThread(), MenuHost.mainThread(),
                v -> store.wrote(FeatureId.EYE, v, FeatureStore.Origin.KEY), this::finish).open();
    }

    @Override protected void onDestroy() {
        if (sOpen == this) sOpen = null;
        super.onDestroy();
    }
}
