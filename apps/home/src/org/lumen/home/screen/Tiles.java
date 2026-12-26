// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.graphics.Bitmap;

import org.lumen.home.App;
import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.data.HomeLoader;
import org.lumen.home.img.ArtUrl;
import org.lumen.home.img.ImageLoader;
import org.lumen.home.model.ContinueText;
import org.lumen.home.ui.FolderFace;
import org.lumen.home.ui.Theme;
import org.lumen.home.ui.TileView;

import java.util.ArrayList;

/** Makes the tiles of the start page and loads their pictures: an app or a folder of the dock and of the Apps page, a card of the Continue row. */
public final class Tiles {
    private final Context mContext;
    private final App mApp;
    private final ContinueText.Words mWords;
    private final ArrayList<ImageLoader.Request> mWaiting = new ArrayList<>();

    public Tiles(Context c, App app) {
        mContext = c;
        mApp = app;
        mWords = HomeLoader.words(c.getResources());
    }

    /** The pictures that have not come yet belong to tiles that are about to go. */
    public void forget() {
        for (ImageLoader.Request r : mWaiting) r.cancel();
        mWaiting.clear();
    }

    /** An app or a folder of {@code d}. */
    TileView app(Card k, HomeData d) {
        TileView t = new TileView(mContext, TileView.DOCK);
        t.setTitle(k.title, null);
        if (k.kind == Card.FOLDER) FolderFace.bind(t, d.members(k), mApp.images(), mWaiting);
        else picture(t, k.image, ImageLoader.KIND_BANNER, k);
        return t;
    }

    /** A film or a series that somebody has begun. */
    TileView begun(Card k) {
        TileView t = new TileView(mContext, TileView.UPNEXT);
        t.setTitle(k.title, null);
        t.setPlaceholder(k.color);
        t.setProgress(k.progress);
        t.setTag(ContinueText.tag(k.wnType, mWords));
        picture(t, k.image == null ? null : ArtUrl.card(k.image), ImageLoader.KIND_POSTER, k);
        return t;
    }

    private void picture(TileView t, String uri, int kind, Card k) {
        if (uri == null || uri.isEmpty()) return;
        // already in memory (a reload of the same art): set now, the tile never shows its placeholder in between
        Bitmap hit = mApp.images().peek(uri, Theme.px(t.designW()), Theme.px(t.designH()));
        if (hit != null) {
            t.setBitmap(hit);
            return;
        }
        ImageLoader.Request r = mApp.images().load(uri, Theme.px(t.designW()), Theme.px(t.designH()), kind, k.pkg, k.title, (b, col) -> {
            if (b != null) t.setBitmap(b);
        });
        if (r != null) mWaiting.add(r);
    }
}
