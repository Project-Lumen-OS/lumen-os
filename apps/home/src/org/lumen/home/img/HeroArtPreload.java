// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.img;

import android.graphics.Bitmap;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.data.Card;
import org.lumen.home.model.ArtRule;
import org.lumen.home.model.HeroWindow;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Keeps every Витрина page ready before it is shown: each page's art is fetched to the disk cache (its size probed,
 * the next page first), the pages of {@link HeroWindow} are decoded at screen size into the loader's small hero LRU
 * together with their blurred copy. {@link #now} then hands the art to the backdrop at once, so a page change never
 * waits for the network or a decode. Main thread only.
 */
public final class HeroArtPreload {
    /** Art the backdrop can show right now. */
    public static final class Art {
        public final int mode, w, h;
        public final Bitmap sharp, blur;

        Art(int mode, Bitmap sharp, Bitmap blur, int w, int h) {
            this.mode = mode;
            this.sharp = sharp;
            this.blur = blur;
            this.w = w;
            this.h = h;
        }
    }

    /** The plain field: no card, or none of its pictures can be had. */
    public static final Art NO_ART = new Art(ArtRule.NONE, null, null, 0, 0);

    private final ImageLoader mImg;
    private final int mScreenW, mScreenH, mBoxW, mBoxH;
    private List<Card> mPages = Collections.emptyList();
    private int mCurrent;

    /** {@code boxW x boxH}: the framed still's box (FRAME art is decoded at or below its own pixels inside it). */
    public HeroArtPreload(ImageLoader img, int screenW, int screenH, int boxW, int boxH) {
        mImg = img;
        mScreenW = screenW;
        mScreenH = screenH;
        mBoxW = boxW;
        mBoxH = boxH;
    }

    /** The art URIs of a hero card in the order {@link ArtRule} weighs them (published art first). */
    public static String[] uris(Card k, int screenW) {
        return k.kind == Card.FEATURE ? new String[] { ArtUrl.backdrop(k.image, screenW) }
                : new String[] { ArtUrl.backdrop(k.image, screenW), ArtUrl.backdrop(k.image2, screenW) };
    }

    /** New pages (a reload) with the one on screen. */
    public void pages(List<Card> pages, int current) {
        mPages = pages == null ? Collections.<Card>emptyList() : pages;
        moved(current);
    }

    /** The page on screen changed: fetch what is missing, decode the window around it. */
    public void moved(int current) {
        int n = mPages.size();
        if (n == 0) return;
        mCurrent = Math.floorMod(current, n);
        // the loader runs the newest request first: ask in reverse, so the next page comes first
        int[] fetch = HeroWindow.fetchOrder(mCurrent, n);
        for (int i = fetch.length - 1; i >= 0; i--) prepare(fetch[i]);
    }

    /** Whether a card has any picture to ask for. */
    public static boolean has(String[] uris) {
        for (String u : uris) if (u != null && !u.isEmpty()) return true;
        return false;
    }

    /** The art of {@code k} when every size is known and the picture is decoded, else null. */
    public Art now(Card k) {
        if (k == null) return null;
        String[] uris = uris(k, mScreenW);
        for (String u : uris) if (u != null && !u.isEmpty() && mImg.peekSize(u) == null) return null;
        ArtRule.Pick p = pick(uris);
        if (p.mode == ArtRule.NONE) return NO_ART;
        Bitmap sharp = mImg.peekHero(uris[p.index], sharpW(p), sharpH(p));
        return sharp == null ? null : art(p, uris[p.index], sharp);
    }

    /**
     * The art of {@code k} as soon as it can be had: {@code sharp} gets the picture, or {@link #NO_ART}, {@code blurred} its
     * blurred copy, which can come before or after it.
     */
    public void load(Card k, Consumer<Art> sharp, Consumer<Bitmap> blurred) {
        String[] uris = uris(k, mScreenW);
        sizes(k, uris, false, () -> {
            ArtRule.Pick p = pick(uris);
            Log.i(App.TAG, "hero art " + p + " " + k.id);
            if (p.mode == ArtRule.NONE) {
                sharp.accept(NO_ART);
                return;
            }
            String uri = uris[p.index];
            mImg.loadHero(uri, sharpW(p), sharpH(p), k.pkg, (b, c) -> sharp.accept(art(p, uri, b)));
            mImg.loadBlur(uri, k.pkg, (b, c) -> blurred.accept(b));
        });
    }

    /** True when page {@code i}'s art can be shown without waiting. */
    public boolean ready(int i) {
        return i >= 0 && i < mPages.size() && now(mPages.get(i)) != null;
    }

    /** Asks for the sizes of every art of page {@code i} (downloads its master); in the window also decodes the picked one. */
    private void prepare(int i) {
        final Card k = mPages.get(i);
        final boolean decode = HeroWindow.keep(i, mCurrent, mPages.size(), HeroWindow.SLOTS);
        sizes(k, uris(k, mScreenW), true, () -> {
            if (decode) decode(k);
        });
    }

    private void decode(Card k) {
        if (now(k) != null) return;
        String[] uris = uris(k, mScreenW);
        ArtRule.Pick p = pick(uris);
        if (p.mode == ArtRule.NONE) return;
        mImg.loadBlur(uris[p.index], k.pkg, (b, c) -> { });
        mImg.loadHero(uris[p.index], sharpW(p), sharpH(p), k.pkg, (b, c) -> { });
    }

    /** Runs {@code then} once when the size of every picture was asked for ({@code known}: but for those that are known), never for a card without any. */
    private void sizes(Card k, String[] uris, boolean known, Runnable then) {
        final int[] left = { 0 };
        for (String u : uris) if (u != null && !u.isEmpty()) left[0]++;
        for (String u : uris) {
            if (u == null || u.isEmpty()) continue;
            if (known && mImg.peekSize(u) != null) {
                if (--left[0] == 0) then.run();
                continue;
            }
            mImg.probe(u, k.pkg, (w, h) -> {
                if (--left[0] == 0) then.run();
            });
        }
    }

    /** Which picture is shown, and how: by the sizes that are known now. */
    private ArtRule.Pick pick(String[] uris) {
        int[] sizes = new int[uris.length * 2];
        for (int i = 0; i < uris.length; i++) {
            int[] s = uris[i] == null || uris[i].isEmpty() ? null : mImg.peekSize(uris[i]);
            if (s == null) continue;
            sizes[2 * i] = s[0];
            sizes[2 * i + 1] = s[1];
        }
        return ArtRule.pick(sizes, mBoxW, mBoxH);
    }

    private int sharpW(ArtRule.Pick p) {
        return p.mode == ArtRule.FULL ? mScreenW : p.w;
    }

    private int sharpH(ArtRule.Pick p) {
        return p.mode == ArtRule.FULL ? mScreenH : p.h;
    }

    private Art art(ArtRule.Pick p, String uri, Bitmap sharp) {
        return new Art(p.mode, sharp, mImg.peekBlur(uri), p.w, p.h);
    }
}
