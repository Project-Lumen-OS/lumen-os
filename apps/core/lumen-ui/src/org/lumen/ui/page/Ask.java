// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import org.lumen.ui.Palette;
import org.lumen.ui.page.PillButton.Role;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The question card of every Lumen app: a question with one or two answers, typed fields, a list to pick from, a text to
 * read, facts, the progress of a job with its Cancel, a code to type on another device. One at a time. BACK gives the safe
 * answer (No, Cancel, Close), and a question about a loss starts with the focus on it, so a double OK never deletes.
 *
 * <p>The card lies in the middle of its view over a dimmed screen. An activity that draws its own page adds the view over
 * it; {@link AskDialog} puts it into a window over any activity, {@link AskWindow} into the corner over any app.
 */
public final class Ask extends FrameLayout {
    /** Takes the typed values; an error keeps the card open and is shown on it, null leaves it to the caller. */
    public interface Submit {
        String submit(String[] values);
    }

    /** One typed field. */
    public static final class Field {
        private final CharSequence label, value, hint;
        private int input = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, max;

        /** {@code label} stands over the field, null for the only field of a card whose title says it. */
        public Field(CharSequence label, CharSequence value, CharSequence hint) {
            this.label = label;
            this.value = value;
            this.hint = hint;
        }

        /** A password: dots instead of letters. */
        public Field secret() {
            return input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }

        /** Another kind of text ({@link InputType}). */
        public Field input(int type) {
            input = type;
            return this;
        }

        /** No more than {@code n} characters. */
        public Field max(int n) {
            max = n;
            return this;
        }
    }

    /** One line of a list to pick from. */
    public static final class Choice {
        private final CharSequence title;
        private CharSequence second;
        private Drawable mark;
        private Locale locale;
        private boolean current;

        public Choice(CharSequence title) {
            this.title = title;
        }

        /** Smaller words under it. */
        public Choice second(CharSequence s) {
            second = s;
            return this;
        }

        /** What stands at its end: the radio button of a choice, the chevron of a line that leads to a list of its own. */
        public Choice mark(Drawable d) {
            mark = d;
            return this;
        }

        /** The language of its words, for the shapes of their letters. */
        public Choice in(Locale l) {
            locale = l;
            return this;
        }

        /** The focus starts here. */
        public Choice current() {
            current = true;
            return this;
        }
    }

    private static final int W = 820, READ_W = 1200, READ_H = 620, LABEL_W = 260, BAR_H = 8, LIST_SIDE = 24;

    private final float zoom;
    private final LinearLayout card, body, buttons;
    private final TextView title, text, error;
    private final ProgressBar bar;
    private final List<EditText> fields = new ArrayList<>();
    private Palette pal;
    /** Over a running picture: no dimmed screen behind the card, a hairline around it. */
    private boolean bare;
    /** The view that had the focus when the card came up (it gets it back), and who takes it when that view is gone. */
    private View before;
    private Runnable lost;
    /** Takes the window of the card away; tells the app that the card is gone. */
    private Runnable host, closed;
    private Runnable safe;
    private View first;
    private boolean busy, backDown;

    public Ask(Context c, Palette p) {
        this(c, p, 1f);
    }

    /** {@code zoom}: every size of the card times this. */
    Ask(Context c, Palette p, float zoom) {
        super(c);
        this.zoom = zoom;
        pal = p;
        setVisibility(GONE);
        setClickable(true);
        setClipChildren(false);
        card = column();
        card.setPadding(px(Theme.Space.CARD_PAD_H), px(Theme.Space.CARD_PAD_V_ASK), px(Theme.Space.CARD_PAD_H), px(Theme.Space.CARD_PAD_V_ASK));
        title = new TextView(c);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title);
        text = new TextView(c);
        card.addView(text, below(Theme.Space.TEXT_GAP));
        body = column();
        card.addView(body, below(0));
        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(BAR_H));
        bl.topMargin = px(Theme.Space.SECTION_GAP_ASK_BAR);
        card.addView(bar, bl);
        error = new TextView(c);
        card.addView(error, below(Theme.Space.TEXT_GAP));
        buttons = new LinearLayout(c);
        buttons.setClipChildren(false);
        buttons.setGravity(Gravity.END);
        card.addView(buttons, below(Theme.Space.SECTION_GAP_ASK_BUTTONS));
        addView(card, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(getContext());
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    private int px(float design) {
        return Ui.px(getContext(), design * zoom);
    }

    private LinearLayout.LayoutParams below(float gap) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(gap);
        return l;
    }

    /** A text in its role, as large as the user wants texts to be. */
    private <T extends TextView> T styled(T t, TextStyle role, int color) {
        Ui.textSp(t, role, color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(getContext(), role.size * zoom));
        t.setIncludeFontPadding(false);
        // a file or device name in Latin letters still starts at the card's start in a right to left language
        t.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radius));
        return g;
    }

    // ------------------------------------------------------------------ the card
    /** The colours of the next card (the theme changed). */
    public void palette(Palette p) {
        pal = p;
    }

    /** Who takes the focus when the card goes and the view that had it is gone too. */
    public void whenLost(Runnable r) {
        lost = r;
    }

    /** Runs once when the card on screen is gone, whatever the answer was. */
    public void whenClosed(Runnable r) {
        closed = r;
    }

    void host(Runnable takeAway, boolean overPicture) {
        host = takeAway;
        bare = overPicture;
        paint();
    }

    public boolean shown() {
        return getVisibility() == VISIBLE;
    }

    /** A job runs on the card: BACK and its button stop the job, and the card stays until the app hides it. */
    public boolean busy() {
        return busy;
    }

    private void paint() {
        if (bare) setBackground(null);
        else setBackgroundColor(Palette.alpha(pal.scrim, Theme.Alpha.SCRIM));
        GradientDrawable g = round(pal.panel, Theme.Radius.PANEL);
        if (bare) g.setStroke(Ui.px(getContext(), Theme.Stroke.W2), pal.panelLine);
        card.setBackground(g);
    }

    private void open(CharSequence heading, CharSequence words) {
        open(heading, words, W);
    }

    private void open(CharSequence heading, CharSequence words, int wide) {
        paint();
        card.getLayoutParams().width = Ui.px(getContext(), wide);
        card.requestLayout();
        styled(title, Theme.Text.TITLE, pal.ptext1).setText(heading);
        styled(text, Theme.Text.BODY, pal.ptext2).setText(words);
        text.setLineSpacing(0, 1.3f); // theme: a line height multiplier, not a size (TextStyle has none yet)
        text.setVisibility(TextUtils.isEmpty(words) ? GONE : VISIBLE);
        styled(error, Theme.Text.CAPTION, pal.errorPanel);
        body.removeAllViews();
        buttons.removeAllViews();
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        fields.clear();
        bar.setVisibility(GONE);
        error.setVisibility(GONE);
        busy = backDown = false;
        safe = this::hide;
        first = null;
        if (!shown()) before = getRootView().findFocus();
        setVisibility(VISIBLE);
    }

    /** The buttons of one card, the safe one first; they stand one over the other where the words are too long for a line. */
    private PillButton button(CharSequence label, Role role, Runnable r) {
        PillButton b = new PillButton(getContext(), pal, label, role, zoom);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        if (buttons.getChildCount() > 0) l.setMarginStart(px(Theme.Space.ITEM_GAP));
        buttons.addView(b, l);
        int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        buttons.measure(any, any);
        if (buttons.getMeasuredWidth() > card.getLayoutParams().width - 2 * px(Theme.Space.CARD_PAD_H)) {
            buttons.setOrientation(LinearLayout.VERTICAL);
            l.setMarginStart(0);
            l.topMargin = px(Theme.Space.ITEM_GAP);
        }
        return b;
    }

    /** The focus starts here. A window can come up while Android is in touch mode, where a button takes no focus. */
    private void start(View v) {
        first = v;
        if (v.requestFocus()) return;
        v.setFocusableInTouchMode(true);
        v.requestFocus();
    }

    /** The window of the card is there: its focus is where the card wants it. */
    void focus() {
        if (first != null && !hasFocus()) start(first);
    }

    // ------------------------------------------------------------------ what it asks
    /**
     * A question with two answers: {@code answer} gets true for {@code yes} and false for {@code no} and BACK, the card is
     * gone by then. {@code loss}: Yes cannot be undone, the focus starts on No.
     */
    public void question(CharSequence heading, CharSequence words, CharSequence yes, CharSequence no, boolean loss, Consumer<Boolean> answer) {
        open(heading, words);
        safe = () -> {
            hide();
            answer.accept(false);
        };
        View n = button(no, Role.SECONDARY, () -> safe.run());
        View y = button(yes, loss ? Role.DESTRUCTIVE : Role.PRIMARY, () -> {
            hide();
            answer.accept(true);
        });
        start(loss ? n : y);
    }

    /** A question before {@code ok} runs. */
    public void confirm(CharSequence heading, CharSequence words, CharSequence yes, CharSequence no, Runnable ok) {
        question(heading, words, yes, no, false, a -> { if (a) ok.run(); });
    }

    /** A question before {@code ok} does what cannot be undone. */
    public void confirmLoss(CharSequence heading, CharSequence words, CharSequence yes, CharSequence no, Runnable ok) {
        question(heading, words, yes, no, true, a -> { if (a) ok.run(); });
    }

    /** Typed fields (a name, a server's details). The caller hides the card once the values are taken. */
    public void form(CharSequence heading, CharSequence words, Field[] asked, CharSequence ok, CharSequence cancel, Submit s) {
        open(heading, words);
        for (Field f : asked) {
            if (f.label != null) {
                TextView k = styled(new TextView(getContext()), Theme.Text.CAPTION, pal.ptext2);
                k.setText(f.label);
                body.addView(k, below(Theme.Space.TITLE_GAP));
            }
            EditText e = styled(new EditText(getContext()), Theme.Text.BODY, pal.ptext1);
            e.setHintTextColor(pal.ptext3);
            e.setSingleLine(true);
            if (f.max > 0) e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(f.max)});
            e.setInputType(f.input);
            e.setText(f.value);
            e.setHint(f.hint);
            e.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_FULLSCREEN);
            int h = px(Theme.Space.ROW_PAD_H_ASK_FIELD), v = px(Theme.Space.ROW_PAD_V_ASK_FIELD);
            e.setPadding(h, v, h, v);
            e.setBackground(round(pal.surface, Theme.Radius.FIELD));
            e.setOnFocusChangeListener((x, has) -> x.setBackground(round(has ? pal.surface2 : pal.surface, Theme.Radius.FIELD)));
            body.addView(e, below(f.label != null ? Theme.Space.TEXT_GAP_ASK_FIELD : Theme.Space.TITLE_GAP));
            fields.add(e);
        }
        button(cancel, Role.SECONDARY, this::hide);
        PillButton go = button(ok, Role.PRIMARY, () -> {
            String[] v = new String[fields.size()];
            for (int i = 0; i < v.length; i++) v[i] = fields.get(i).getText().toString();
            String err = s.submit(v);
            if (err != null) error(err);
        });
        EditText last = fields.get(fields.size() - 1);
        last.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        last.setOnEditorActionListener((v, id, ev) -> {
            if (id != EditorInfo.IME_ACTION_DONE) return false;
            go.requestFocus();
            return true;
        });
        start(fields.get(0));
        fields.get(0).setSelection(fields.get(0).length());
    }

    /** Selects the first {@code end} characters of the first field: a new name replaces them, a rename keeps ".mkv". */
    public void select(int end) {
        if (!fields.isEmpty()) fields.get(0).setSelection(0, Math.max(0, Math.min(end, fields.get(0).length())));
    }

    /** What is wrong with the typed values, or what happens with them now; empty takes it away. */
    public void error(CharSequence e) {
        error.setText(e);
        error.setVisibility(TextUtils.isEmpty(e) ? GONE : VISIBLE);
    }

    /** A list to pick one thing from; {@code pick} gets its place, the card is gone by then. */
    public void choose(CharSequence heading, CharSequence[] items, CharSequence close, IntConsumer pick) {
        List<Choice> all = new ArrayList<>();
        for (CharSequence i : items) all.add(new Choice(i));
        choose(heading, null, all, close, pick);
    }

    /** The same with marks and a current choice. A long list scrolls. */
    public void choose(CharSequence heading, CharSequence words, List<Choice> items, CharSequence close, IntConsumer pick) {
        open(heading, words);
        LinearLayout list = column();
        PaneRow start = null;
        for (Choice i : items) {
            final int n = list.getChildCount();
            PaneRow r = new PaneRow(getContext(), pal, PaneRow.Kind.LIST, null, i.title, i.second);
            if (i.mark != null) r.withMark(i.mark);
            if (i.locale != null) r.titleIn(i.locale);
            if (i.current || start == null) start = r;
            r.setOnClickListener(v -> {
                hide();
                pick.accept(n);
            });
            list.addView(r, below(0));
        }
        // the list reaches past the words on both sides, so the row with the focus grows without a cut
        int side = px(LIST_SIDE);
        list.setPadding(side, side, side, side);
        LinearLayout.LayoutParams l = below(Theme.Space.SECTION_GAP);
        l.setMarginStart(-side);
        l.setMarginEnd(-side);
        body.addView(scrolling(list, READ_H), l);
        button(close, Role.SECONDARY, this::hide);
        start(start);
    }

    /** {@code v} behind a frame that is no higher than {@code high}, clips it (which the card does not) and fades its end. */
    private FrameLayout scrolling(View v, int high) {
        ScrollView s = new ScrollView(getContext()) {
            @Override
            protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(Ask.this.px(high), MeasureSpec.AT_MOST));
            }
        };
        s.setDefaultFocusHighlightEnabled(false);
        s.setVerticalScrollBarEnabled(false);
        s.setVerticalFadingEdgeEnabled(true);
        s.addView(v);
        FrameLayout box = new FrameLayout(getContext());
        box.addView(s);
        return box;
    }

    /** A long text that is read to its end with UP and DOWN; {@code columns}: every letter as wide as the others. */
    public void read(CharSequence heading, CharSequence words, boolean columns, CharSequence close) {
        open(heading, null, READ_W);
        TextView t = styled(new TextView(getContext()), Theme.Text.CAPTION, pal.ptext1);
        if (columns) t.setTypeface(Typeface.MONOSPACE); // theme: a text with its own columns keeps them
        t.setText(words);
        FrameLayout box = scrolling(t, READ_H);
        body.addView(box, below(Theme.Space.TITLE_GAP));
        button(close, Role.PRIMARY, this::hide);
        start(box.getChildAt(0));
    }

    /** Facts, a label and a value in each line; {@link #value} changes one later (a folder's size). */
    public void info(CharSequence heading, CharSequence[][] rows, CharSequence close) {
        open(heading, null);
        for (CharSequence[] r : rows) {
            LinearLayout l = new LinearLayout(getContext());
            TextView k = styled(new TextView(getContext()), Theme.Text.CAPTION, pal.ptext2), v = styled(new TextView(getContext()), Theme.Text.VALUE, pal.ptext1);
            k.setSingleLine(true);
            k.setEllipsize(TextUtils.TruncateAt.END);
            k.setText(r[0]);
            v.setText(r[1]);
            l.addView(k, new LinearLayout.LayoutParams(px(LABEL_W), LinearLayout.LayoutParams.WRAP_CONTENT));
            l.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            body.addView(l, below(Theme.Space.SECTION_GAP_ASK_INFO));
        }
        start(button(close, Role.PRIMARY, this::hide));
    }

    public void value(int row, CharSequence v) {
        if (row < 0 || row >= body.getChildCount() || !(body.getChildAt(row) instanceof LinearLayout)) return;
        ((TextView) ((LinearLayout) body.getChildAt(row)).getChildAt(1)).setText(v);
    }

    /** A code that is typed on another device, large and in groups of four. It takes no keys. */
    public void code(CharSequence heading, String digits) {
        open(heading, null);
        TextView t = new TextView(getContext());
        Ui.textSp(t, Theme.Text.DISPLAY_PANE_CODE, pal.ptext1);
        t.setText(digits.replaceAll("(.{4})(?=.)", "$1 "));
        t.setTextDirection(TEXT_DIRECTION_LTR);      // the groups keep their order in a right to left language
        body.addView(t, below(Theme.Space.TEXT_GAP));
    }

    /** A running job: a bar, a line under the title, Cancel. */
    public void progress(CharSequence heading, CharSequence cancel, Runnable onCancel) {
        open(heading, " ");
        busy = true;
        safe = new Runnable() {
            private boolean asked;

            @Override
            public void run() {
                if (!asked) onCancel.run();
                asked = true;
            }
        };
        bar.setVisibility(VISIBLE);
        bar.setIndeterminate(true);
        start(button(cancel, Role.DESTRUCTIVE, () -> safe.run()));
    }

    /** {@code percent} below 0: nobody knows how much is left. */
    public void update(int percent, CharSequence line) {
        bar.setIndeterminate(percent < 0);
        if (percent >= 0) bar.setProgress(percent);
        text.setVisibility(VISIBLE);
        text.setText(line);
    }

    // ------------------------------------------------------------------ the end of it
    public void hide() {
        if (!shown()) return;
        busy = false;
        giveBack(before, lost);
        before = null;
        setVisibility(GONE);
        body.removeAllViews();
        buttons.removeAllViews();
        fields.clear();
        Runnable h = host, c = closed;
        closed = null;
        if (h != null) h.run();
        if (c != null) c.run();
    }

    /**
     * The focus goes back to the view that had it before the views of a panel go, else Android would hand it to the first
     * view of the screen.
     */
    public static void giveBack(View back, Runnable lost) {
        if (back != null && back.isAttachedToWindow() && back.isShown()) back.requestFocus();
        else if (lost != null) lost.run();
    }

    public boolean owns(View focused) {
        for (View v = focused; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) if (v == this) return true;
        return false;
    }

    /** The arrows stay on the card, whatever lies below it. */
    @Override
    public View focusSearch(View focused, int direction) {
        return FocusFinder.getInstance().findNextFocus(this, focused, direction);
    }

    /** BACK is the safe answer. It counts when the key is up, so the screen below never sees half of it. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (!shown() || k != KeyEvent.KEYCODE_BACK && k != KeyEvent.KEYCODE_ESCAPE) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) backDown = true;
        } else if (e.getAction() == KeyEvent.ACTION_UP && backDown) {
            backDown = false;
            if (!e.isCanceled()) safe.run();
        }
        return true;
    }
}
