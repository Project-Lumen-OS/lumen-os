// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.FakeKeystore;
import org.lumen.testkit.PrefsDisk;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** The servers of the former panel: what Home cannot read it says, and it forgets only what Files has named, all of it or nothing. */
@RunWith(RobolectricTestRunner.class)
public final class ServersHandOffTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private SecretKey key;

    @Before public void aKey() throws Exception {
        FakeKeystore.install();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ServersHandOff.KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT).build());
        key = g.generateKey();
    }

    @After public void close() { FakeKeystore.remove(); }

    /** As the panel sealed it: the length of the nonce, the nonce, the password with its tag. */
    private String sealed(String password) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = c.getIV(), text = c.doFinal(password.getBytes(StandardCharsets.UTF_8)), out = new byte[1 + iv.length + text.length];
        out[0] = (byte) iv.length;
        System.arraycopy(iv, 0, out, 1, iv.length);
        System.arraycopy(text, 0, out, 1 + iv.length, text.length);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private void stored(String list) {
        assertThat(app.getSharedPreferences(ServersHandOff.PREFS, Context.MODE_PRIVATE).edit().putString(ServersHandOff.LIST, list).commit()).isTrue();
    }

    private void threeServers() throws Exception {
        stored("[{\"id\":\"nas\",\"name\":\"Basement\",\"host\":\"192.0.2.5\",\"port\":1445,\"login\":\"anna\",\"share\":\"films\",\"pwe\":\"" + sealed("secret") + "\"},"
                + "{\"id\":\"guest\",\"host\":\"pc.local\",\"pw0\":true},{\"id\":\"asks\",\"host\":\"mac.local\"}]");
    }

    private String left() { return app.getSharedPreferences(ServersHandOff.PREFS, Context.MODE_PRIVATE).getString(ServersHandOff.LIST, null); }

    @Test public void theListComesWithItsPasswords() throws Exception {
        threeServers();
        Bundle b = ServersHandOff.take(app);
        assertThat(b.getStringArray("id")).asList().containsExactly("nas", "guest", "asks").inOrder();
        assertThat(b.getStringArray("host")).asList().containsExactly("192.0.2.5", "pc.local", "mac.local").inOrder();
        assertThat(b.getStringArray("password")).asList().containsExactly("secret", "", null).inOrder();
        assertThat(b.getIntArray("port")).asList().containsExactly(1445, 445, 445).inOrder();
        assertThat(b.getBooleanArray(ServersHandOff.LOCKED)).asList().containsExactly(false, false, false);
        assertThat(b.getBoolean(ServersHandOff.WHOLE)).isTrue();
        assertThat(left()).isNotNull();
    }

    @Test public void aPasswordThatCannotBeReadIsSaid() throws Exception {
        threeServers();
        FakeKeystore.refuses = true;
        Bundle b = ServersHandOff.take(app);
        assertThat(b.getStringArray("password")).asList().containsExactly(null, "", null).inOrder();
        assertThat(b.getBooleanArray(ServersHandOff.LOCKED)).asList().containsExactly(true, false, false).inOrder();
    }

    /** Nothing stored is an empty list. A text that is none, and an entry that is no server, are something else. */
    @Test public void emptyAndBrokenAreTwoThings() {
        Bundle none = ServersHandOff.take(app);
        assertThat(none.getStringArray("id")).isEmpty();
        assertThat(none.getBoolean(ServersHandOff.WHOLE)).isTrue();
        stored("[{\"id\":\"nas\"");
        Bundle broken = ServersHandOff.take(app);
        assertThat(broken.getStringArray("id")).isNull();
        assertThat(broken.getBoolean(ServersHandOff.WHOLE)).isFalse();
        assertThat(ServersHandOff.forget(app, new String[0])).isFalse();
        stored("[{\"id\":\"nas\",\"host\":\"nas.local\"},7]");
        Bundle part = ServersHandOff.take(app);
        assertThat(part.getStringArray("id")).asList().containsExactly("nas");
        assertThat(part.getBoolean(ServersHandOff.WHOLE)).isFalse();
        assertThat(ServersHandOff.forget(app, new String[] {"nas"})).isFalse();
        assertThat(left()).contains("nas.local");
        assertThat(FakeKeystore.has(ServersHandOff.KEY_ALIAS)).isTrue();
    }

    @Test public void onlyWhatFilesHasNamedIsForgotten() throws Exception {
        threeServers();
        for (String[] taken : new String[][] {null, {}, {"nas"}, {"nas", "guest", "other"}}) {
            assertThat(ServersHandOff.forget(app, taken)).isFalse();
            assertThat(left()).contains("pc.local");
        }
        assertThat(FakeKeystore.has(ServersHandOff.KEY_ALIAS)).isTrue();
        assertThat(ServersHandOff.forget(app, new String[] {"nas", "guest", "asks"})).isTrue();
        PrefsDisk.powerCut();
        assertThat(left()).isNull();
        assertThat(FakeKeystore.has(ServersHandOff.KEY_ALIAS)).isFalse();
        assertThat(ServersHandOff.forget(app, new String[0])).isTrue();
    }

    /** The disk does not take the end of the list: its passwords need the key. Files asks again, and then both go. */
    @Test public void aListThatStaysKeepsItsKey() throws Exception {
        threeServers();
        PrefsDisk disk = new PrefsDisk(app).refuses();
        assertThat(ServersHandOff.forget(app, new String[] {"nas", "guest", "asks"})).isFalse();
        assertThat(FakeKeystore.has(ServersHandOff.KEY_ALIAS)).isTrue();
        disk.accepts();
        PrefsDisk.powerCut();
        assertThat(ServersHandOff.take(app).getStringArray("password")).asList().containsExactly("secret", "", null).inOrder();
        assertThat(ServersHandOff.forget(app, new String[] {"nas", "guest", "asks"})).isTrue();
        assertThat(FakeKeystore.has(ServersHandOff.KEY_ALIAS)).isFalse();
    }

    @Test public void aKeyThatStaysIsAskedForAgain() throws Exception {
        threeServers();
        FakeKeystore.refuses = true;
        assertThat(ServersHandOff.forget(app, new String[] {"nas", "guest", "asks"})).isFalse();
        FakeKeystore.refuses = false;
        assertThat(ServersHandOff.forget(app, new String[0])).isTrue();
        assertThat(FakeKeystore.has(ServersHandOff.KEY_ALIAS)).isFalse();
    }

    @Test public void nobodyElseIsAnswered() {
        ServersHandOff door = Robolectric.setupContentProvider(ServersHandOff.class);
        assertThrows(SecurityException.class, () -> door.call(ServersHandOff.TAKE, null, null));
        assertThrows(SecurityException.class, () -> door.call(ServersHandOff.TAKEN, null, null));
        assertThat(door.call("other", null, null)).isNull();
    }
}
