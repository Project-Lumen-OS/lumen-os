// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

/** The cards of the languages, as somebody with a remote meets them. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "en-w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SpeechAppTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private ActivityController<LanguageActivity> page;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        NamedResources.texts(Map.of("ask", "ask %1$s", "delete", "delete %1$s"));
    }

    private void open(String language) {
        Intent i = new Intent("com.google.recognition.action.DOWNLOAD_LANGUAGE");
        if (language != null) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
        page = Robolectric.buildActivity(LanguageActivity.class, i).setup();
        idle();
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private List<String> texts() {
        List<String> out = new ArrayList<>();
        collect(page.get().getWindow().getDecorView(), out);
        return out;
    }

    private static void collect(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView t && t.length() > 0) out.add(t.getText().toString());
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
    }

    private static View with(View v, String text) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView t && t.getText().toString().equals(text)) return v;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) {
            View f = with(g.getChildAt(i), text);
            if (f != null) return f;
        }
        return null;
    }

    /** OK on the row or the button that says {@code text}. */
    private void press(String text) {
        View v = with(page.get().getWindow().getDecorView(), text);
        while (v != null && !v.hasOnClickListeners()) v = (View) v.getParent();
        v.performClick();
        idle();
    }

    /** The files of a pack as they lie on the disk after a download, without their contents. */
    private void ready(Language l) throws Exception {
        File dir = new Packs(SpeechService.root(app), new Net(app)).directory(l.pack);
        assertThat(dir.mkdirs()).isTrue();
        for (Pack.Part p : l.pack.parts()) try (RandomAccessFile f = new RandomAccessFile(new File(dir, p.name()), "rw")) { f.setLength(p.size()); }
        Files.writeString(new File(dir, "ready").toPath(), l.pack.fingerprint());
    }

    @Test
    public void aMissingLanguageIsAskedForAndANoClosesThePage() {
        open("ru-RU");
        assertThat(texts()).contains("ask Russian");
        assertThat(texts()).contains("download");
        press("lumen_cancel");
        assertThat(page.get().isFinishing()).isTrue();
        assertThat(SpeechService.root(app).exists()).isFalse();       // nothing is fetched without a yes
    }

    /** Android asks for the microphone before anything is downloaded, and a no is explained. */
    @Test
    public void theMicrophoneComesBeforeTheDownload() {
        open("en-US");
        press("download");
        assertThat(shadowOf(page.get()).getLastRequestedPermission().requestedPermissions).asList().containsExactly(Manifest.permission.RECORD_AUDIO);
        assertThat(page.get().isFinishing()).isFalse();
        page.get().onRequestPermissionsResult(1, new String[] {Manifest.permission.RECORD_AUDIO}, new int[] {-1});
        idle();
        assertThat(texts()).contains("no_microphone");
        press("lumen_close");
        assertThat(page.get().isFinishing()).isTrue();
    }

    @Test
    public void aLanguageThatIsNotOfferedShowsThoseThatAre() {
        open("de-DE");
        assertThat(texts()).containsAtLeast("not_offered", "Russian", "English");
        press("Russian");
        assertThat(texts()).contains("ask Russian");
        assertThat(page.get().isFinishing()).isFalse();
    }

    @Test
    public void aLanguageThatIsHereCanBeDeleted() throws Exception {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        ready(Language.RU);
        open("ru-RU");
        assertThat(texts()).contains("done");
        page.destroy();
        open(null);
        assertThat(texts()).containsAtLeast("about", "downloaded");
        press("Russian");
        assertThat(texts()).contains("delete Russian");
        press("delete_yes");
        assertThat(new Packs(SpeechService.root(app), new Net(app)).ready(Language.RU.pack)).isFalse();
        assertThat(page.get().isFinishing()).isTrue();
    }

    /** "No contact with Lumen servers" stops our own copy, and the place of the makers is left. */
    @Test
    public void theSwitchStopsOurCopyOnly() throws Exception {
        Net net = new Net(app);
        java.net.URL[] at = Language.RU.pack.addresses(Language.RU.pack.parts().get(0)).stream().map(a -> {
            try { return new java.net.URL(a); } catch (java.net.MalformedURLException e) { throw new AssertionError(e); }
        }).toArray(java.net.URL[]::new);
        assertThat(net.allowed(at[0])).isTrue();
        assertThat(net.allowed(at[1])).isTrue();
        assertThat(net.allowed(new java.net.URL("http://huggingface.co/a"))).isFalse();
        android.provider.Settings.Global.putInt(app.getContentResolver(), org.lumen.privacy.NoContact.SETTING, 1);
        assertThat(net.allowed(at[0])).isFalse();
        assertThat(net.allowed(at[1])).isTrue();
    }
}
