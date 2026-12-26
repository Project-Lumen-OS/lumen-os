// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** The record of a native program that crashed: whose it is, and that nothing of its memory goes into a report. */
final class TombstoneTest {
    private static final String TEXT = String.join("\n", "*** *** ***", "Build fingerprint: 'Android/x'", "Cmdline: /system/bin/surfaceflinger",
            "pid: 512, tid: 540, name: RenderEngine  >>> /system/bin/surfaceflinger <<<", "signal 11 (SIGSEGV), code 1", "    r0  00000000  r1  0000beef", "",
            "backtrace:", "      #00 pc 000112a0  /system/bin/surfaceflinger (renderLayers+88)", "", "memory near r1 ([anon:scudo:primary]):",
            "    0000beec 616e6e41 73274173 6d6f4820 00000065  Anna's Home.....", "", "memory map (3 entries):", "    00010000-00020000 r-x /system/bin/surfaceflinger", "",
            "open files:", "    fd 9: /data/media/0/Movies/holiday.mkv", "", "--------- tail end of log main", "12-22 20:12:15.271   512   540 I x: Anna's Home",
            "--- --- --- --- ---", "pid: 512, tid: 512, name: surfaceflinger  >>> /system/bin/surfaceflinger <<<", "backtrace:", "      #00 pc 00034c10  /apex/libc.so (__ioctl+8)", "");

    @Test
    void theStacksStayAndTheMemoryGoes() {
        String clean = Tombstone.clean(TEXT);
        assertThat(clean).contains("signal 11 (SIGSEGV)");
        assertThat(clean).contains("surfaceflinger (renderLayers+88)");
        assertThat(clean).contains("__ioctl+8");
        for (String personal : new String[] {"Anna", "616e6e41", "holiday"}) assertThat(clean).doesNotContain(personal);
        assertThat(clean.split("left out", -1)).hasLength(2);
    }

    @Test
    void anotherTextStaysAsItIs() {
        String crash = "Process: org.lumen.home\n\njava.lang.NullPointerException\n\tat org.lumen.home.App.x(App.java:1)\n";
        assertThat(Tombstone.clean(crash)).isEqualTo(crash);
    }

    @Test
    void whichProgramsAreOfTheImage() {
        assertThat(Tombstone.ofSystem(TEXT)).isTrue();
        assertThat(IncidentScan.nativeCrash("SYSTEM_TOMBSTONE", TEXT)).isTrue();
        assertThat(IncidentScan.nativeCrash("SYSTEM_BOOT", TEXT)).isFalse();
        assertThat(Tombstone.ofSystem(TEXT.replace("/system/bin/surfaceflinger <<<", "/vendor/bin/hw/android.hardware.bluetooth@1.1-service <<<"))).isTrue();
        assertThat(Tombstone.ofSystem(TEXT.replace("/system/bin/surfaceflinger <<<", "com.example.player <<<"))).isFalse();
        assertThat(Tombstone.ofSystem(TEXT.replace("/system/bin/surfaceflinger <<<", "/data/local/tmp/tool <<<"))).isFalse();
    }
}
