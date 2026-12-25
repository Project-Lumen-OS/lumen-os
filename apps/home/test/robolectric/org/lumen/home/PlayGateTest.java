// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.provider.Settings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Google Play opened without a Google account starts the sign-in of Google instead (PlayGate), because Play for TV crashes
 * without an account on a projector that Google has not certified. Every other app, and every case where Home cannot tell,
 * opens as it was asked to.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class PlayGateTest {
    private static final Intent PLAY = new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName("com.android.vending", "com.android.vending.Main"));
    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void aProjectorWithGoogle() throws Exception {
        shadowOf(app).grantPermissions("android.permission.GET_ACCOUNTS_PRIVILEGED");
        ComponentName signIn = new ComponentName("com.android.tv.settings", "com.android.tv.settings.AddAccount");
        shadowOf(app.getPackageManager()).addActivityIfNotPresent(signIn);
        IntentFilter f = new IntentFilter(Settings.ACTION_ADD_ACCOUNT);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        shadowOf(app.getPackageManager()).addIntentFilterForActivity(signIn, f);
    }

    private void account(String type) { shadowOf(AccountManager.get(app)).addAccount(new Account("somebody", type)); }

    @Test
    public void withoutAnAccountTheSignInOpens() {
        Intent i = PlayGate.signInInstead(app, PLAY);
        assertThat(i.getAction()).isEqualTo(Settings.ACTION_ADD_ACCOUNT);
        assertWithMessage("no list of account types first").that(i.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE)).isEqualTo("com.google");
        assertThat(PlayGate.signInInstead(app, new Intent(Intent.ACTION_VIEW).setPackage("com.android.vending"))).isNotNull();
        Launch.start(app, PLAY, "a tile of Home");
        assertWithMessage("every way to Play goes there").that(shadowOf(app).getNextStartedActivity().getAction()).isEqualTo(Settings.ACTION_ADD_ACCOUNT);
        account("com.example.mail");
        assertWithMessage("another account does not help Play").that(PlayGate.signInInstead(app, PLAY)).isNotNull();
    }

    @Test
    public void withAnAccountPlayOpens() {
        account("com.google");
        assertThat(PlayGate.signInInstead(app, PLAY)).isNull();
        Launch.start(app, PLAY, "a tile of Home");
        assertThat(shadowOf(app).getNextStartedActivity().getComponent()).isEqualTo(PLAY.getComponent());
    }

    @Test
    public void withAnAccountOfACompanyPlayOpens() {
        account("com.google.work");
        assertThat(PlayGate.signInInstead(app, PLAY)).isNull();
    }

    @Test
    public void everyOtherAppOpens() {
        for (String p : new String[] {"org.lumen.home", "com.google.android.youtube.tv", "com.google.android.gms", "com.android.vending.billing"})
            assertWithMessage(p).that(PlayGate.signInInstead(app, new Intent().setComponent(new ComponentName(p, p + ".Main")))).isNull();
        assertThat(PlayGate.signInInstead(app, new Intent(Intent.ACTION_VIEW))).isNull();
    }

    @Test
    public void whenHomeCannotTellPlayOpens() {
        shadowOf(app).denyPermissions("android.permission.GET_ACCOUNTS_PRIVILEGED");
        assertWithMessage("the accounts cannot be read").that(PlayGate.signInInstead(app, PLAY)).isNull();
    }

    @Test
    public void withoutASignInScreenPlayOpens() {
        shadowOf(app.getPackageManager()).removeActivity(new ComponentName("com.android.tv.settings", "com.android.tv.settings.AddAccount"));
        assertThat(PlayGate.signInInstead(app, PLAY)).isNull();
    }
}
