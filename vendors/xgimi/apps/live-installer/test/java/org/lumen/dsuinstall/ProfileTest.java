// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** Which image belongs to a projector, and the partitions of each layout. */
final class ProfileTest {
    /** What the running image of a projector says about itself. An RS 20 image says the image family of the Z9X, and the installer does not ask it. */
    private static Device image(Profile p, boolean arm64) {
        return Props.of("ro.lumen.device", p.image, "ro.lumen.image_family", p.imageFamily == null ? "z9x" : p.imageFamily, "ro.lumen.version", "1.0.10",
                "ro.product.cpu.abilist64", arm64 ? "arm64-v8a" : "");
    }

    @Test
    void anImageIsTakenByItsOwnProjectorAlone() {
        for (Profile own : Profile.ALL)
            for (Profile p : Profile.ALL) {
                String no = p.imageMismatch(image(own, own.arm64));
                if (p == own) assertWithMessage("the image of the " + own.name + " on it").that(no).isNull();
                else assertWithMessage("the image of the " + own.name + " on the " + p.name).that(no).contains(p.name);
            }
    }

    @Test
    void anImageOfTheOtherAbiIsRefused() {
        for (Profile p : Profile.ALL)
            assertWithMessage(p.name).that(p.imageMismatch(image(p, !p.arm64))).contains(p.arm64 ? "is 32-bit" : "is 64-bit");
    }

    @Test
    void anImageThatDoesNotSayWhatItIsIsRefused() {
        Profile x50 = Profile.of("G0111"), z9x = Profile.of("G0082"), rs30 = Profile.of("G0171");
        assertThat(x50.imageMismatch(Props.of("ro.lumen.device", "g0111", "ro.product.cpu.abilist64", "arm64-v8a"))).contains("its build says 'x50'");
        assertThat(x50.imageMismatch(Props.of("ro.lumen.image_family", "x50", "ro.product.cpu.abilist64", "arm64-v8a"))).contains("not Lumen OS for the XGIMI X50 Ultra");
        assertThat(rs30.imageMismatch(Props.of("ro.lumen.device", "g0171", "ro.lumen.image_family", "other"))).contains("ro.lumen.image_family=other");
        // the image of the Z9X names no device, so another system of the same ABI must not pass for it
        assertThat(z9x.imageMismatch(Props.of("ro.lumen.image_family", "z9x", "ro.product.cpu.abilist64", "arm64-v8a"))).contains("not Lumen OS for the XGIMI Z9X");
        assertThat(z9x.imageMismatch(Props.of("ro.lumen.version", "1.0.10", "ro.product.cpu.abilist64", "arm64-v8a"))).contains("its build says 'z9x'");
    }

    @Test
    void theLayoutsHaveTheirOwnPartitions() {
        for (String model : new String[] {"G0063", "G0070", "G0111", "H0061", "G0114", "G0171"}) {
            Profile p = Profile.of(model);
            assertWithMessage(model).that(p.share).containsExactly("vendor", "product", "system_ext").inOrder();
            assertWithMessage(model).that(p.drop).containsExactly("lumen_gapps_addon");
            assertWithMessage(model).that(p.hal).isEqualTo("aidl");
            assertWithMessage(model).that(p.marks).isEmpty();
        }
        Profile rs20 = Profile.of("G0063"), rs30 = Profile.of("G0171"), x50 = Profile.of("G0111"), hb = Profile.of("G0130");
        assertThat(rs20.arm64 && x50.arm64 && !rs30.arm64 && !hb.arm64).isTrue();
        assertThat(rs20.blobsSize + " " + rs20.allowList + " " + rs20.eyeSwitch).isEqualTo((4 << 20) + " /system/etc/lumen/blobs_allow.txt false");
        for (Profile p : new Profile[] {rs30, x50})
            assertWithMessage(p.name).that(p.blobsSize + " " + p.allowList + " " + p.eyeSwitch).isEqualTo((16 << 20) + " /system/etc/lumen/x50_blobs_allow.txt true");
        assertThat(hb.hal).isEqualTo("bootctl");
        // one image and one profile for the three codes of the HB
        assertThat(Profile.of("G0148")).isSameInstanceAs(hb);
        assertThat(Profile.of("G0118")).isSameInstanceAs(hb);
    }

    @Test
    void whatStaysOfTheStockIsNeverWritten() {
        for (Profile p : Profile.ALL) {
            if (p.spare == null) assertWithMessage(p.name).that(p.share).contains("vendor");   // with one half the table keeps all that it does not name
            assertWithMessage(p.name).that(Profile.NEVER_WRITE).containsAtLeastElementsIn(p.share);
        }
    }
}
