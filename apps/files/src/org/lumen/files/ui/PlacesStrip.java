// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.files.R;
import org.lumen.files.data.Volumes;
import org.lumen.files.model.Category;
import org.lumen.files.model.Fit;
import org.lumen.files.model.LocKind;
import org.lumen.files.model.LocalFs;
import org.lumen.files.model.Nav;
import org.lumen.files.model.Place;
import org.lumen.files.model.PlaceKind;
import org.lumen.icons.Icons;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

/**
 * The strip of places: the projector's storage, every USB drive and SD card with its free space, the network, and the
 * files of one kind. The card of the place on screen is marked.
 */
final class PlacesStrip {
    /** What a card leads to. */
    interface Go {
        void drive(Volumes.Volume v);

        void network();

        void kind(Category c);
    }

    /** The widest a card grows (design px) to fit its free space line. */
    private static final int CARD_MAX = 560;
    /** The strip's design height (design px, with its 12 px paddings): the least it takes. */
    static final int HEIGHT = 156;

    private final Context mContext;
    private final Words mWords;
    private final Go mGo;
    private final LinearLayout mCards;
    final HorizontalScrollView view;

    PlacesStrip(Context c, Words words, Go go) {
        mContext = c;
        mWords = words;
        mGo = go;
        view = new HorizontalScrollView(c);
        view.setHorizontalScrollBarEnabled(false);
        view.setClipChildren(false);
        view.setClipToPadding(false);
        view.setPadding(Ui.px(Theme.Space.LIST_PAD), Ui.px(Theme.Space.LIST_PAD_FILES), Ui.px(Theme.Space.LIST_PAD), Ui.px(Theme.Space.LIST_PAD_FILES));
        mCards = new LinearLayout(c);
        mCards.setClipChildren(false);
        view.addView(mCards);
    }

    /**
     * The cards of the drives there are now. When drives come or go while the strip has the focus it stays on the strip, unless the
     * {@code list} waits for it: a picked place sends it there.
     */
    void show(Browser b, FileList list) {
        View f = mCards.findFocus();
        int had = f == null ? -1 : mCards.indexOfChild(f);
        if (f != null) list.hold();
        mCards.removeAllViews();
        Nav.Loc t = b.nav.top();
        Volumes.Volume here = b.here();
        for (Volumes.Volume v : b.volumes) {
            Place p = v.place;
            String sub = p.free >= 0 && p.total > 0 ? mContext.getString(R.string.files_free_of, mWords.size(p.free), mWords.size(p.total)) : "";
            card(icon(p.kind), p.label, sub, p.total > 0 ? p.used() : -1f, 300, b.at(LocKind.FOLDER) && here == v && t.fs.same(v.fs), () -> mGo.drive(v));
        }
        boolean net = t != null && (t.kind == LocKind.NETWORK || (t.fs != null && !(t.fs instanceof LocalFs)));
        card(R.drawable.lumen_ic_server, mContext.getString(R.string.files_network), mContext.getString(R.string.files_network_sub), -1f, 240, net, mGo::network);
        mCards.addView(new View(mContext), new LinearLayout.LayoutParams(Ui.px(24), 1));
        for (Category c : Category.values()) {
            card(Words.icon(c.kind), mWords.category(c), "", -1f, 184, b.at(LocKind.CATEGORY) && t.category == c, () -> mGo.kind(c));
        }
        if (had >= 0 && !list.waits()) {
            View c = mCards.getChildAt(Math.min(had, mCards.getChildCount() - 1));
            if (!c.isFocusable()) c = active();
            if (c != null) c.requestFocus();
            list.release();
        }
        fitHeight();
    }

    private static int icon(PlaceKind k) {
        return k == PlaceKind.INTERNAL ? R.drawable.lumen_ic_storage : k == PlaceKind.SD ? R.drawable.lumen_ic_sd_card : R.drawable.lumen_ic_usb;
    }

    /** The card of the place on screen, else the first one. */
    View active() {
        for (int i = 0; i < mCards.getChildCount(); i++) {
            View c = mCards.getChildAt(i);
            if (Boolean.TRUE.equals(c.getTag(R.id.files_card))) return c;
        }
        return FileList.firstFocusable(mCards);
    }

    /**
     * The strip is as tall as its tallest card needs (a drive: icon, name, free space line, meter), never less than its
     * design height: a fixed height cut the free space line at the bottom. Cards fill the strip's height.
     */
    private void fitHeight() {
        int h = 0;
        for (int i = 0; i < mCards.getChildCount(); i++) {
            View c = mCards.getChildAt(i);
            if (!(c instanceof Box)) continue;
            c.measure(View.MeasureSpec.makeMeasureSpec(c.getLayoutParams().width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            h = Math.max(h, c.getMeasuredHeight());
        }
        int want = Math.max(Ui.px(HEIGHT), h + view.getPaddingTop() + view.getPaddingBottom());
        ViewGroup.LayoutParams l = view.getLayoutParams();
        if (l != null && l.height != want) {
            l.height = want;
            view.setLayoutParams(l);
        }
    }

    private void card(int icon, CharSequence label, CharSequence sub, float used, int w, boolean on, Runnable then) {
        Palette p = Ui.P;
        Box b = new Box(mContext);
        b.setOrientation(LinearLayout.VERTICAL);
        b.radius = 20;
        b.lift = 1.04f;
        b.setPadding(Ui.px(Theme.Space.CARD_PAD_H_FILES_CARD), Ui.px(Theme.Space.CARD_PAD_V_FILES_CARD_TOP), Ui.px(Theme.Space.CARD_PAD_H_FILES_CARD), Ui.px(Theme.Space.CARD_PAD_V_FILES_CARD));
        ImageView i = Icons.view(mContext, icon, 24);
        i.setImageTintList(ColorStateList.valueOf(on ? p.accentOnBg : p.text2));
        b.addView(i, new LinearLayout.LayoutParams(Ui.px(34), Ui.px(34)));
        TextView t = Ui.line(mContext, label, Theme.Text.LABEL, p.text1);
        b.addView(t, below(Theme.Space.TEXT_GAP_FILES_CARD_TOP));
        float text = t.getPaint().measureText(label.toString());
        if (sub.length() > 0) {
            TextView s = Ui.line(mContext, sub, Theme.Text.CAPTION, p.text3);
            b.addView(s, below(Theme.Space.TEXT_GAP_FILES_CARD));
            text = Math.max(text, s.getPaint().measureText(sub.toString()));
        }
        if (used >= 0f) b.addView(new Meter(mContext, used), new LinearLayout.LayoutParams(-1, Ui.px(14)));
        b.look(on ? p.surface2 : p.surface, p.surface2, p.text1, p.text1);
        b.setOnClickListener(v -> then.run());
        b.setTag(R.id.files_card, on);
        // as wide as the longest line needs (the free space line of a big drive), the strip scrolls
        int width = Fit.width(Ui.px(w), text, b.getPaddingLeft() + b.getPaddingRight() + Ui.px(2), Ui.px(CARD_MAX));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(width, -1);
        l.setMarginEnd(Ui.px(Theme.Space.ITEM_GAP));
        mCards.addView(b, l);
    }

    private static LinearLayout.LayoutParams below(int gap) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = Ui.px(gap);
        return l;
    }

    /** The used share of a drive under its card. */
    private static final class Meter extends View {
        private final float used;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Meter(Context c, float used) {
            super(c);
            this.used = used;
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = Ui.pxf(4), y = getHeight() - h;
            paint.setColor(Ui.P.track);
            c.drawRoundRect(0, y, getWidth(), y + h, h, h, paint);
            paint.setColor(Ui.P.progress);
            c.drawRoundRect(0, y, Math.max(h, getWidth() * used), y + h, h, h, paint);
        }
    }
}
