// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.format.Formatter;
import android.util.Log;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.Ask;

/**
 * The languages of the speech recognition: which are here, and the download of one after a question that says how large it is. An app that
 * listens opens it with the language that it lacks ({@link RecognizerIntent#EXTRA_LANGUAGE}), the launcher with none, and then it is a list.
 * Before the first download Android asks for the microphone. One card after the other over what is on the screen; without one it closes.
 */
public final class LanguageActivity extends Activity {
    private static final String TAG = "LumenSpeech";
    private static final int MICROPHONE = 1;

    private Ask card;
    private Packs packs;
    /** What the answer about the microphone is waited for. */
    private Language wanted;
    private boolean asking;
    /** The download that runs; another one, or none, stops it. */
    private volatile Object job;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        packs = new Packs(SpeechService.root(this), new Net(this));
        card = new Ask(this, LumenTheme.palette(this));
        setContentView(card, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        show(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (job == null) show(i);
    }

    @Override protected void onDestroy() {
        job = null;
        super.onDestroy();
    }

    private void show(Intent i) {
        String tag = i.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
        Language l = tag == null ? null : Language.of(tag);
        if (l != null) ask(l);
        else list(tag != null);
    }

    /** Shows a card. When it goes and no other one has come in its place, nothing is left to see. */
    private void open(Runnable next) {
        next.run();
        card.whenClosed(() -> card.post(() -> { if (!card.shown() && !asking) finish(); }));
    }

    private String name(Language l) {
        Locale ui = getResources().getConfiguration().getLocales().get(0);
        String n = Locale.forLanguageTag(l.code).getDisplayLanguage(ui);
        return n.substring(0, 1).toUpperCase(ui) + n.substring(1);
    }

    private boolean usable(Language l) { return packs.ready(l.pack) && SpeechService.mayListen(this); }

    /** {@code unknown}: it was asked for a language that is not among them. */
    private void list(boolean unknown) {
        List<Ask.Choice> rows = new ArrayList<>();
        for (Language l : Language.values()) rows.add(new Ask.Choice(name(l)).second(usable(l) ? getString(R.string.downloaded) : Formatter.formatShortFileSize(this, l.pack.size())));
        open(() -> card.choose(getString(R.string.app_name), getString(unknown ? R.string.not_offered : R.string.about), rows, getString(R.string.lumen_close), n -> {
            Language l = Language.values()[n];
            if (usable(l)) delete(l); else ask(l);
        }));
    }

    private void ask(Language l) {
        if (usable(l)) {
            tell(R.string.done);
            return;
        }
        open(() -> card.question(getString(R.string.ask, name(l)), getString(R.string.ask_words, Formatter.formatShortFileSize(this, l.pack.size())), getString(R.string.download),
                getString(R.string.lumen_cancel), false, yes -> { if (yes) microphone(l); }));
    }

    private void delete(Language l) {
        open(() -> card.question(getString(R.string.delete, name(l)), null, getString(R.string.delete_yes), getString(R.string.lumen_cancel), true, yes -> {
            if (yes) packs.delete(l.pack);
        }));
    }

    private void microphone(Language l) {
        wanted = l;
        asking = !SpeechService.mayListen(this);
        if (asking) requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MICROPHONE);
        else bring(l);
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] answers) {
        asking = false;
        if (request != MICROPHONE || wanted == null || answers.length == 0) {
            finish();
        } else if (answers[0] == PackageManager.PERMISSION_GRANTED) {
            bring(wanted);
        } else {
            tell(R.string.no_microphone);
        }
    }

    private void tell(int words) {
        open(() -> card.info(getString(words), new CharSequence[0][], getString(R.string.lumen_close)));
    }

    private void bring(Language l) {
        Object mine = new Object();
        job = mine;
        open(() -> card.progress(getString(R.string.downloading, name(l)), getString(R.string.lumen_cancel), () -> job = null));
        new Thread(() -> {
            int words = R.string.done;
            try {
                int[] last = {-1};
                packs.bring(l.pack, percent -> {
                    if (percent != last[0]) runOnUiThread(() -> { if (job == mine) card.update(percent, percent + " %"); });
                    last[0] = percent;
                    return job == mine;
                });
            } catch (Packs.Trouble e) {
                Log.w(TAG, "pack " + l.code + ": " + e.getMessage());
                words = e.kind == Packs.Trouble.Kind.STOPPED ? 0 : e.kind == Packs.Trouble.Kind.ROOM ? R.string.no_room : R.string.failed;
            }
            final int end = words;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                job = null;
                if (end == 0) finish(); else tell(end);
            });
        }, "speech-pack").start();
    }
}
