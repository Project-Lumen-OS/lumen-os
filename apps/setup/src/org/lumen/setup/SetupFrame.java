// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.icons.StateIcon;
import org.lumen.setup.steps.Step;
import org.lumen.setup.ui.AuroraView;
import org.lumen.setup.ui.Dots;
import org.lumen.setup.ui.Ui;
import org.lumen.setup.ui.Wordmark;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.page.Ask;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;

/**
 * What stands around the steps: the field, the top bar with the logo and "Шаг N из M", the left column with the title, the place of the
 * step's own views, the question card and the "Getting things ready" cover. It draws and moves them; which step it is, is decided by
 * {@link SetupActivity}. A new language, theme or screen size gets a new one or new views.
 */
final class SetupFrame {
    private final Activity a;
    final FrameLayout root;
    private final AuroraView aurora;
    private final boolean reduced;
    private Wordmark wordmark;
    private Dots dots;
    private LinearLayout split, left;
    private TextView title, sub, foot;
    private FrameLayout leftExtra, leftHead, right, full;
    private final Ask ask;
    /** The views of the step on screen, null before the first one. */
    private View content;
    private View working;

    /** The field alone: a finish without a wizard shows only its cover. */
    SetupFrame(Activity a) {
        this.a = a;
        reduced = Ui.reduced(a);
        root = new FrameLayout(a);
        aurora = new AuroraView(a);
        root.addView(aurora, match());
        ask = new Ask(a, Ui.P);
        root.addView(ask, match());
    }

    /**
     * The 2.0 skeleton: the field, a top bar at y 56 (logo 52 / 30 at x 96, "Шаг N из M" at the right
     * margin), SPLIT = left column x 96 width 660 (title from y 300, top aligned) and right column x 880 width 944
     * (content centred between the bar and the bottom margin), WIDE and FULL fill the screen themselves.
     */
    SetupFrame wizard() {
        root.setClipChildren(false);
        split = new LinearLayout(a);
        split.setOrientation(LinearLayout.HORIZONTAL);
        split.setClipChildren(false);   // focused rows scale and cast their shadow past the column edge
        split.setClipToPadding(false);
        split.setPaddingRelative(Ui.px(Theme.Space.MARGIN), 0, Ui.px(Theme.Space.MARGIN), 0);
        left = Ui.vbox(a);
        left.setGravity(Gravity.TOP);
        left.setPadding(0, Ui.px(Theme.Space.PAGE_PAD_V_SETUP_LEFT), 0, Ui.px(Theme.Space.PAGE_PAD_V_SETUP_TITLES));
        leftHead = new FrameLayout(a);
        title = Ui.title(a);
        sub = Ui.subtitle(a);
        leftExtra = new FrameLayout(a);
        left.addView(leftHead, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        left.addView(title, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        left.addView(sub, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TITLE_GAP));
        left.addView(leftExtra, Ui.lpTop(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.SECTION_GAP_SETUP_LIST));
        LinearLayout.LayoutParams lpLeft = new LinearLayout.LayoutParams(Ui.px(660), ViewGroup.LayoutParams.MATCH_PARENT);
        lpLeft.setMarginEnd(Ui.px(Theme.Size.SETUP_SPLIT_X - Theme.Space.MARGIN - Theme.Size.SETUP_LEFT_W));
        split.addView(left, lpLeft);
        right = new FrameLayout(a);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        split.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(split, match());

        full = new FrameLayout(a);
        full.setClipChildren(false);
        full.setVisibility(View.GONE);
        root.addView(full, match());

        LinearLayout top = Ui.hbox(a);
        top.setPaddingRelative(Ui.px(Theme.Space.MARGIN), 0, Ui.px(Theme.Space.MARGIN), 0);
        wordmark = new Wordmark(a);
        top.addView(wordmark);
        top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        dots = new Dots(a);
        top.addView(dots);
        FrameLayout.LayoutParams lt = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.px(56),
                Gravity.TOP);
        lt.topMargin = Ui.px(Theme.Space.ROW_GAP_SETUP_D);
        root.addView(top, lt);
        foot = Ui.text(a, Theme.Text.CAPTION, Ui.TEXT3);
        FrameLayout.LayoutParams lf = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lf.setMarginStart(Ui.px(Theme.Space.MARGIN));
        lf.bottomMargin = Ui.px(Theme.Space.TEXT_GAP_SETUP_E);
        root.addView(foot, lf);
        ask.bringToFront();
        return this;
    }

    static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** The field moves while somebody is there. */
    void poke() { aurora.poke(); }

    // ------------------------------------------------------------------ the step

    /** {@code s} comes in with its views {@code v}, from the side it lies on; {@code animate} false: it is there at once. */
    void show(Step s, View v, boolean forward, boolean animate) {
        int mode = s.layout();
        boolean fills = mode == Step.FULL;
        full.setVisibility(fills ? View.VISIBLE : View.GONE);
        split.setVisibility(fills ? View.INVISIBLE : View.VISIBLE);
        wordmark.setVisibility(s.showsLogo() ? View.VISIBLE : View.INVISIBLE);
        dots.setVisibility(View.VISIBLE);
        aurora.setAuroraEnabled(!fills);
        left.setVisibility(mode == Step.SPLIT ? View.VISIBLE : View.GONE);
        titles(s, animate);
        swap(v, fills ? full : right, fills ? -1 : s.rightTop(), forward, animate);
    }

    /** "Шаг N из M", null: the wizard is one step only and does not count. */
    void progress(Progress p) {
        if (p == null) dots.setVisibility(View.INVISIBLE);
        else dots.set(p.count(), p.current());
    }

    /** The left column of {@code s}. */
    void titles(Step s, boolean animate) {
        CharSequence t = s.title(), under = s.subtitle(), line = s.footer();
        View extra = s.leftExtra(), head = s.leftHead();
        Runnable apply = () -> {
            title.setMaxLines(s.titleLines());
            title.setText(t);
            sub.setText(under);
            sub.setVisibility(under == null ? View.GONE : View.VISIBLE);
            left.setPadding(0, Ui.px(s.leftTop()), 0, Ui.px(Theme.Space.PAGE_PAD_V_SETUP_TITLES));
            leftHead.removeAllViews();
            if (head != null) leftHead.addView(head);
            leftExtra.removeAllViews();
            if (extra != null) leftExtra.addView(extra);
            foot.setText(line);
            foot.setVisibility(line == null ? View.GONE : View.VISIBLE);
        };
        if (!animate || s.layout() != Step.SPLIT) {
            apply.run();
            left.setAlpha(1f);
            return;
        }
        left.animate().cancel();
        left.animate().alpha(0f).setDuration(Theme.Motion.MS110).withEndAction(() -> {
            apply.run();
            left.animate().alpha(1f).setDuration(Theme.Motion.MS200).setInterpolator(Curves.EMPHASIZED).start();
        }).start();
    }

    /** The right column of SPLIT: centred content sits between these design y (top bar, bottom margin). */
    private static final int RIGHT_TOP = 150, RIGHT_BOTTOM = 90;

    /**
     * Puts a step's content in place: FULL and WIDE fill the screen, SPLIT content starts at the step's {@code top} (a
     * design y) or, with -1, fills the column between the top bar and the bottom margin.
     */
    private void swap(View content, ViewGroup target, int top, boolean forward, boolean animate) {
        View old = this.content;
        this.content = content;
        float dir = forward ? 1f : -1f;
        if (Ui.isRtl(root)) dir = -dir;
        if (old != null) {
            ViewGroup op = (ViewGroup) old.getParent();
            if (old instanceof ViewGroup) ((ViewGroup) old).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            old.animate().cancel();
            old.animate().alpha(0f).translationX(reduced ? 0f : -Ui.pxf(Theme.Space.STEP_SLIDE) * dir)
                    .setDuration(reduced ? Theme.Motion.REDUCED : Theme.Motion.SETUP_STEP / 2).withLayer()
                    .setInterpolator(Curves.EMPHASIZED)
                    .withEndAction(() -> {
                        if (op != null) op.removeView(old);
                    }).start();
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        if (target == right) {
            lp.topMargin = Ui.px(top >= 0 ? top : RIGHT_TOP);
            lp.bottomMargin = Ui.px(RIGHT_BOTTOM);
        }
        target.addView(content, lp);
        if (animate) {
            content.setAlpha(0f);
            content.setTranslationX(reduced ? 0f : Ui.pxf(Theme.Space.STEP_SLIDE) * dir);
            content.animate().alpha(1f).translationX(0f)
                    .setDuration(reduced ? Theme.Motion.REDUCED : Theme.Motion.SETUP_STEP)
                    .setStartDelay(Theme.Motion.MS60).withLayer()
                    .setInterpolator(Curves.EMPHASIZED).start();
        }
    }

    /** The same step with new views in the same place, after a new language. */
    void rebind(Step s, View v) {
        View old = content;
        ViewGroup parent = (ViewGroup) old.getParent();
        content = v;
        titles(s, false);
        if (parent != null) {
            parent.addView(content, new FrameLayout.LayoutParams((FrameLayout.LayoutParams) old.getLayoutParams()));
            content.setAlpha(0f);
            content.animate().alpha(1f).setDuration(Theme.Motion.MS200).start();
            if (old instanceof ViewGroup) ((ViewGroup) old).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            old.animate().alpha(0f).setDuration(Theme.Motion.MS200).withEndAction(() -> parent.removeView(old)).start();
        }
        left.setAlpha(0f);
        left.animate().alpha(1f).setDuration(Theme.Motion.MS200).start();
    }

    /**
     * The focus goes to where {@code s} wants it, once the views {@code v} are laid out and still those of the step; before that to the
     * view at {@code place} of the views that they replace ({@link ThemeFade#focusPath}), null for none.
     */
    void focus(Step s, View v, int[] place) {
        v.post(() -> {
            if (content != v || place != null && ThemeFade.refocus(root, place)) return;
            View f = s.initialFocus();
            if (f != null && f.isAttachedToWindow()) f.requestFocus();
            else v.requestFocus();
        });
    }

    /** The wordmark grows from the centre (last boot-animation frame) to its corner. */
    void intro() {
        split.setAlpha(0f);
        dots.setAlpha(0f);
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                float sc = 2.6f;
                int[] loc = new int[2];
                wordmark.getLocationInWindow(loc);
                float w = wordmark.getWidth() * sc, h = wordmark.getHeight() * sc;
                wordmark.setPivotX(0);
                wordmark.setPivotY(0);
                wordmark.setScaleX(sc);
                wordmark.setScaleY(sc);
                wordmark.setTranslationX((root.getWidth() - w) / 2f - loc[0]);
                wordmark.setTranslationY((root.getHeight() - h) / 2f - loc[1]);
                wordmark.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                        .setStartDelay(Theme.Motion.MS400).setDuration(Theme.Motion.MS500).setInterpolator(Curves.EMPHASIZED).start();
                split.animate().alpha(1f).setStartDelay(Theme.Motion.MS700).setDuration(Theme.Motion.MS420).setInterpolator(Curves.EMPHASIZED).start();
                dots.animate().alpha(1f).setStartDelay(Theme.Motion.MS800).setDuration(Theme.Motion.MS300).start();
                return true;
            }
        });
    }

    // ------------------------------------------------------------------ over the step

    /** The card for the next question. While it is up the step below takes no focus, whatever comes in from the network. */
    Ask ask() {
        ask.hide();
        View before = root.findFocus();
        ViewGroup[] below = {split, full};
        for (ViewGroup g : below) if (g != null) g.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        ask.whenClosed(() -> {
            for (ViewGroup g : below) if (g != null) g.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            Ask.giveBack(before, () -> {
                if (content != null) content.requestFocus();
            });
        });
        return ask;
    }

    void hideAsk() { ask.hide(); }

    /** The question card, null while none is asked. */
    Ask asked() { return ask.shown() ? ask : null; }

    /** Spinner + "Getting things ready…" over everything (finish, headless re-runs). */
    void working() {
        if (working != null) return;
        LinearLayout w = Ui.vbox(a);
        w.setGravity(Gravity.CENTER);
        w.setBackgroundColor(Palette.alpha(Ui.BG, Theme.Alpha.SURFACE_SETUP));
        w.setClickable(true);
        StateIcon sp = new StateIcon(a, R.drawable.lumen_ic_progress, Ui.TEXT);
        w.addView(sp, new LinearLayout.LayoutParams(Ui.px(64), Ui.px(64)));
        TextView t = Ui.text(a, Theme.Text.BODY, Ui.TEXT_DIM);
        t.setText(R.string.working);
        w.addView(t, Ui.lpTop(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Theme.Space.TEXT_GAP_SETUP_WORKING));
        working = w;
        w.setAlpha(0f);
        root.addView(w, match());
        w.animate().alpha(1f).setDuration(Theme.Motion.MS200).start();
        w.requestFocus();
    }

    /** The cover goes: the end of the setup has a question. */
    void waiting() {
        if (working != null) root.removeView(working);
        working = null;
    }
}
