// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.Test;

/** SPEC T12: crafted intents and art URIs from foreign TvProvider rows must be rejected. */
public final class IntentGuardTest {
    static final String ROW = "com.example.tvapp";
    static final String VIEW = GuardCore.ACTION_VIEW;

    static GuardCore.Target t(String pkg, boolean exported, String perm, boolean granted) {
        return new GuardCore.Target(pkg, exported, perm, granted);
    }

    @Test
    public void whatAnotherAppMayStart() {
        // own deep link, own component: allowed
        assertWithMessage("own https").that(GuardCore.decide(ROW, VIEW, "https", null, t(ROW, true, null, false), null)).isNull();
        assertWithMessage("own explicit component").that(GuardCore.decide(ROW, null, null, ROW, t(ROW, true, null, false), null)).isNull();
        // a selector is stripped before resolution; what is left targets a foreign explicit component -> rejected
        assertWithMessage("foreign explicit component")
                .that(GuardCore.decide(ROW, null, null, "com.android.settings", t("com.android.settings", true, null, false), null)).isEqualTo("foreign-component");
        // same package but non-exported activity (e.g. an internal debug screen)
        assertWithMessage("non-exported").that(GuardCore.decide(ROW, VIEW, "myapp", ROW, t(ROW, false, null, false), null)).isEqualTo("not-exported");
        // activity protected by a permission the row's app does not hold
        assertWithMessage("protected activity")
                .that(GuardCore.decide(ROW, VIEW, "myapp", null, t(ROW, true, "android.permission.MASTER_CLEAR", false), null)).isEqualTo("permission");
        assertWithMessage("perm held by row app")
                .that(GuardCore.decide(ROW, VIEW, "myapp", null, t(ROW, true, "com.example.PERM", true), null)).isNull();
        // foreign target only as a browsable VIEW deep link without explicit component
        assertWithMessage("foreign browsable https")
                .that(GuardCore.decide(ROW, VIEW, "https", null, t("com.android.chrome", true, null, false), t("com.android.chrome", true, null, false))).isNull();
        assertWithMessage("foreign non-browsable")
                .that(GuardCore.decide(ROW, VIEW, "https", null, t("com.other", true, null, false), null)).isEqualTo("not-browsable");
        assertWithMessage("foreign DELETE").that(GuardCore.decide(ROW, "android.intent.action.DELETE", "package", null, t("com.android.packageinstaller", true, null, false),
                t("com.android.packageinstaller", true, null, false))).isEqualTo("foreign-action");
        assertWithMessage("foreign content:// view")
                .that(GuardCore.decide(ROW, VIEW, "content", null, t("com.other", true, null, false), t("com.other", true, null, false))).isEqualTo("foreign-scheme");
        assertWithMessage("file:// data").that(GuardCore.decide(ROW, VIEW, "file", null, t(ROW, true, null, false), null)).isEqualTo("file-uri");
        assertWithMessage("unresolved").that(GuardCore.decide(ROW, VIEW, "https", null, null, null)).isEqualTo("unresolved");
        assertWithMessage("no owner").that(GuardCore.decide("", VIEW, "https", null, t("x", true, null, false), null)).isEqualTo("no-owner");
        // FLAG_GRANT_READ_URI_PERMISSION and friends are dropped; only NEW_TASK|CLEAR_TOP|SINGLE_TOP survive
        int flags = GuardCore.FLAG_GRANT_READ_URI_PERMISSION | GuardCore.FLAG_GRANT_WRITE_URI_PERMISSION
                | GuardCore.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | GuardCore.FLAG_GRANT_PREFIX_URI_PERMISSION
                | GuardCore.FLAG_ACTIVITY_NEW_TASK | 0x00008000 /* CLEAR_TASK */ | 0x00800000 /* EXCLUDE_FROM_RECENTS */;
        assertWithMessage("flags sanitized").that(GuardCore.sanitizeFlags(flags)).isEqualTo(GuardCore.FLAG_ACTIVITY_NEW_TASK);
        // art URIs
        assertWithMessage("file:// art").that(GuardCore.imageDecision("file", null, null, ROW)).isEqualTo("scheme-file");
        assertWithMessage("https art").that(GuardCore.imageDecision("https", null, null, ROW)).isNull();
        assertWithMessage("foreign content art").that(GuardCore.imageDecision("content", "com.other", null, ROW)).isEqualTo("foreign-authority");
        assertWithMessage("own content art").that(GuardCore.imageDecision("content", ROW, null, ROW)).isNull();
        assertWithMessage("foreign resource art")
                .that(GuardCore.imageDecision("android.resource", null, "android", ROW)).isEqualTo("foreign-resource");
        assertWithMessage("own resource art").that(GuardCore.imageDecision("android.resource", null, ROW, ROW)).isNull();
    }
}
