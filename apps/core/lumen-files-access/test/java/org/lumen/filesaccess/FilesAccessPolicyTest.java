// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.filesaccess;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Who gets all files access, the overlay and the media reads without a question, and when. */
final class FilesAccessPolicyTest {
    private static final String PLAY = "com.xgimiru.player";
    private static final String KEY = "39ab3b9e6436929ef3663681a8e10e78b429cbac53e93bd9e904cb74be4772a0";
    private static final String OTHER = "8adaaa27" + KEY.substring(8);
    /** The time of an install, and that no install was handled yet. */
    private static final long INSTALL = 1000, NONE = -1;

    /** An app that asks for the permission and does not have it, in an install that nobody has looked at. */
    private static boolean granted(String app, String... signers) {
        boolean op = FilesAccessPolicy.shouldGrant(app, Arrays.asList(signers), true, false, INSTALL, NONE);
        assertThat(FilesAccessPolicy.shouldGrantRuntime(app, Arrays.asList(signers), true, false, false, INSTALL, NONE)).isEqualTo(op);
        return op;
    }

    @Test void onlyLumenPlayWithItsOwnCertificate() {
        assertThat(FilesAccessPolicy.packages()).asList().containsExactly(PLAY);
        assertThat(granted(PLAY, KEY)).isTrue();
        assertThat(granted(PLAY, KEY.toUpperCase())).isTrue();
        assertThat(granted("com.example.player", KEY)).isFalse();
        assertThat(granted("com.example.player", "")).isFalse();                   // nor an app whose certificate nobody could read
        assertThat(granted(PLAY, "")).isFalse();
    }

    @Test void neverWithAnotherCertificate() {
        assertThat(granted(PLAY, OTHER)).isFalse();
        assertThat(granted(PLAY, KEY, OTHER)).isFalse();
        assertThat(granted(PLAY, KEY, null)).isFalse();
        assertThat(granted(PLAY)).isFalse();
        assertThat(FilesAccessPolicy.shouldGrant(PLAY, null, true, false, INSTALL, NONE)).isFalse();
    }

    @Test void onlyWhatTheAppAsksForAndDoesNotHave() {
        assertThat(FilesAccessPolicy.shouldGrant(PLAY, List.of(KEY), false, false, INSTALL, NONE)).isFalse();
        assertThat(FilesAccessPolicy.shouldGrant(PLAY, List.of(KEY), true, true, INSTALL, NONE)).isFalse();
        assertThat(FilesAccessPolicy.shouldGrantRuntime(PLAY, List.of(KEY), false, false, false, INSTALL, NONE)).isFalse();
        assertThat(FilesAccessPolicy.shouldGrantRuntime(PLAY, List.of(KEY), true, true, false, INSTALL, NONE)).isFalse();
    }

    @Test void aUserWhoTookItBackKeepsItOffUntilTheNextUpdate() {
        assertThat(FilesAccessPolicy.shouldGrant(PLAY, List.of(KEY), true, false, INSTALL, INSTALL)).isFalse();
        assertThat(FilesAccessPolicy.shouldGrant(PLAY, List.of(KEY), true, false, 2 * INSTALL, INSTALL)).isTrue();
        assertThat(FilesAccessPolicy.shouldGrantRuntime(PLAY, List.of(KEY), true, false, false, INSTALL, INSTALL)).isFalse();
        assertThat(FilesAccessPolicy.shouldGrantRuntime(PLAY, List.of(KEY), true, false, false, 2 * INSTALL, INSTALL)).isTrue();
    }

    @Test void aFixedChoiceIsNeverOverridden() {
        assertThat(FilesAccessPolicy.shouldGrantRuntime(PLAY, List.of(KEY), true, false, true, INSTALL, NONE)).isFalse();
    }

    @Test void whatThereIsToGrant() {
        String[][] ops = FilesAccessPolicy.grants();
        assertThat(ops).isEqualTo(new String[][] {{"android.permission.MANAGE_EXTERNAL_STORAGE", "android:manage_external_storage"},
                {"android.permission.SYSTEM_ALERT_WINDOW", "android:system_alert_window"}});
        ops[1][1] = "android:changed";
        assertThat(FilesAccessPolicy.grants()[1][1]).isEqualTo("android:system_alert_window");
        assertThat(FilesAccessPolicy.runtimeGrants()).asList().containsExactly("android.permission.READ_MEDIA_AUDIO", "android.permission.READ_MEDIA_VIDEO",
                "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VISUAL_USER_SELECTED");
    }

    /** All files access keeps the key that it has on projectors since Lumen Play 2.0. Every other grant has its own. */
    @Test void whereAHandledInstallIsKept() {
        assertThat(FilesAccessPolicy.handledKey(PLAY, FilesAccessPolicy.OP)).isEqualTo(PLAY);
        assertThat(FilesAccessPolicy.handledKey(PLAY, FilesAccessPolicy.OVERLAY_OP)).isEqualTo(PLAY + "|android:system_alert_window");
        assertThat(FilesAccessPolicy.handledKey(PLAY, "android.permission.READ_MEDIA_AUDIO")).isNotEqualTo(PLAY);
    }

    @Test void aCertificateIsNamedByItsSha256() {
        assertThat(FilesAccessPolicy.sha256("abc".getBytes())).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
