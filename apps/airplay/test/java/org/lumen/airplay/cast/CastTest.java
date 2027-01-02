/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay.cast;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** The rules of the casting screen: what each card says, when Wi-Fi is turned on for screen mirroring, and what a model can show. */
public final class CastTest {
    @Test
    void theCardOfAirPlay() throws Exception {
        // AirPlay card
        assertWithMessage("airplay off wins").that(CastRules.airplay(false, "RUNNING", true, false)).isEqualTo(CardState.OFF);
        assertWithMessage("airplay error").that(CastRules.airplay(true, "ERROR", false, false)).isEqualTo(CardState.ERROR);
        assertWithMessage("airplay starting while stopped").that(CastRules.airplay(true, "STOPPED", false, false)).isEqualTo(CardState.STARTING);
        assertWithMessage("airplay starting while starting").that(CastRules.airplay(true, "STARTING", false, false)).isEqualTo(CardState.STARTING);
        assertWithMessage("airplay starting without a service").that(CastRules.airplay(true, null, false, false)).isEqualTo(CardState.STARTING);
        assertWithMessage("airplay connected").that(CastRules.airplay(true, "RUNNING", true, true)).isEqualTo(CardState.CONNECTED);
        assertWithMessage("airplay not visible").that(CastRules.airplay(true, "RUNNING", false, true)).isEqualTo(CardState.NOT_VISIBLE);
        assertWithMessage("airplay ready").that(CastRules.airplay(true, "RUNNING", false, false)).isEqualTo(CardState.READY);
    }

    @Test
    void theCardOfScreenMirroring() throws Exception {
        // Miracast card
        assertWithMessage("miracast absent").that(CastRules.miracast(false, true, true, "READY", true)).isEqualTo(CardState.ABSENT);
        assertWithMessage("miracast no answer").that(CastRules.miracast(true, false, true, "READY", false)).isEqualTo(CardState.ERROR);
        assertWithMessage("miracast mirroring").that(CastRules.miracast(true, true, true, "READY", true)).isEqualTo(CardState.CONNECTED);
        assertWithMessage("miracast in use").that(CastRules.miracast(true, true, true, "IN_USE", false)).isEqualTo(CardState.CONNECTED);
        assertWithMessage("miracast off by switch").that(CastRules.miracast(true, true, false, "READY", false)).isEqualTo(CardState.OFF);
        assertWithMessage("miracast fault is not working").that(CastRules.miracast(true, true, true, "FAULT", false)).isEqualTo(CardState.ERROR);
        assertWithMessage("mirroring card names the cause while starting")
                .that("cause".equals(CastRules.mirroringBody(CardState.STARTING, "cause", "how"))).isTrue();
        assertWithMessage("mirroring card names the cause while not working")
                .that("cause".equals(CastRules.mirroringBody(CardState.ERROR, "cause", "how"))).isTrue();
        assertWithMessage("mirroring card says how to connect when ready")
                .that(CastRules.mirroringBody(CardState.READY, "", "how")).isEqualTo("how");
        assertWithMessage("mirroring card names the film that keeps phones away")
                .that(CastRules.mirroringBody(CardState.READY, "a film plays", "how")).isEqualTo("a film plays");
        assertWithMessage("mirroring card says how to connect without a cause")
                .that("how".equals(CastRules.mirroringBody(CardState.STARTING, "", "how"))).isTrue();
        assertWithMessage("an old sink without detail keeps the how text")
                .that("how".equals(CastRules.mirroringBody(CardState.ERROR, null, "how"))).isTrue();
        assertWithMessage("miracast off by code").that(CastRules.miracast(true, true, true, "OFF", false)).isEqualTo(CardState.OFF);
        assertWithMessage("miracast unsupported").that(CastRules.miracast(true, true, true, "UNSUPPORTED", false)).isEqualTo(CardState.ABSENT);
        assertWithMessage("miracast no wifi").that(CastRules.miracast(true, true, true, "NO_WIFI", false)).isEqualTo(CardState.NO_WIFI);
    }

    @Test
    void wifiForScreenMirroringOnACable() throws Exception {
        // Wi-Fi for screen mirroring on a cable (TITAN Noir Pro user, beta24: Starting until he turned Wi-Fi on)
        assertWithMessage("wifi: on a cable with Wi-Fi off the open screen turns it on")
                .that(CastRules.wifiForMirroring(CardState.NO_WIFI, false, false)).isTrue();
        assertWithMessage("wifi: a receiver still starting gets it too").that(CastRules.wifiForMirroring(CardState.STARTING, false, false)).isTrue();
        assertWithMessage("wifi: a receiver that did not answer gets it too").that(CastRules.wifiForMirroring(CardState.ERROR, false, false)).isTrue();
        assertWithMessage("wifi: already on, nothing to do").that(CastRules.wifiForMirroring(CardState.STARTING, true, false)).isFalse();
        assertWithMessage("wifi: once per opening, the user may turn it off again")
                .that(CastRules.wifiForMirroring(CardState.NO_WIFI, false, true)).isFalse();
        assertWithMessage("wifi: screen mirroring switched off, Wi-Fi stays off")
                .that(CastRules.wifiForMirroring(CardState.OFF, false, false)).isFalse();
        assertWithMessage("wifi: no receiver on this unit, Wi-Fi stays off")
                .that(CastRules.wifiForMirroring(CardState.ABSENT, false, false)).isFalse();
        assertWithMessage("miracast starting").that(CastRules.miracast(true, true, true, "STARTING", false)).isEqualTo(CardState.STARTING);
        assertWithMessage("miracast ready").that(CastRules.miracast(true, true, true, "READY", false)).isEqualTo(CardState.READY);
        assertWithMessage("miracast unknown code").that(CastRules.miracast(true, true, true, "WHAT", false)).isEqualTo(CardState.ERROR);
    }

    @Test
    void theCardOfDlna() throws Exception {
        // DLNA card
        assertWithMessage("dlna renderer answers").that(CastRules.dlna(true, true, true, true)).isEqualTo(CardState.READY);
        assertWithMessage("dlna without Lumen Play").that(CastRules.dlna(false, true, true, true)).isEqualTo(CardState.ABSENT);
        assertWithMessage("dlna app disabled").that(CastRules.dlna(true, false, true, true)).isEqualTo(CardState.OFF);
        assertWithMessage("dlna switched off in Lumen Play").that(CastRules.dlna(true, true, true, false)).isEqualTo(CardState.OFF);
        assertWithMessage("dlna without a network").that(CastRules.dlna(true, true, false, true)).isEqualTo(CardState.NO_WIFI);
    }

    @Test
    void theAnswerOfTheRenderer() throws Exception {
        // the renderer's answer on this unit (Lumen Play's DLNA HTTP server and descriptions)
        String desc = "HTTP/1.1 200 OK\r\nServer: Android/14 UPnP/1.0 LumenPlay/2.0\r\nConnection: close\r\n\r\n"
                + "<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>"
                + "<friendlyName>Lumen Play on Tom &amp; Ann's</friendlyName></device></root>";
        assertWithMessage("renderer answer").that(DlnaProbe.renderer(desc)).isTrue();
        assertWithMessage("renderer name unescaped").that("Lumen Play on Tom & Ann's".equals(DlnaProbe.name(desc))).isTrue();
        assertWithMessage("no answer").that(!DlnaProbe.renderer(null) && DlnaProbe.name(null) == null && !DlnaProbe.renderer("")).isTrue();
        assertWithMessage("error status is no renderer").that(!DlnaProbe.renderer(desc.replace("200 OK", "404 Not Found"))).isTrue();
        assertWithMessage("status 2000 is no renderer").that(!DlnaProbe.renderer(desc.replace("200 OK", "2000 OK"))).isTrue();
        assertWithMessage("another device type is no renderer").that(!DlnaProbe.renderer(desc.replace("MediaRenderer", "MediaServer"))).isTrue();
        assertWithMessage("not http is no renderer").that(DlnaProbe.renderer("SSH-2.0-x 200 urn:schemas-upnp-org:device:MediaRenderer:1")).isFalse();
        assertWithMessage("renderer without a name").that(DlnaProbe.name(desc.replaceAll("<friendlyName>.*</friendlyName>", "")) == null
                && DlnaProbe.name(desc.replaceAll("<friendlyName>.*</friendlyName>", "<friendlyName> </friendlyName>")) == null).isTrue();
        assertWithMessage("probe asks the fixed port").that(DlnaProbe.PORT == 49595 && DlnaProbe.REQUEST.startsWith("GET /description.xml HTTP/1.0\r\n")
                && DlnaProbe.REQUEST.endsWith("\r\n\r\n")).isTrue();
    }

    @Test
    void theCardsOnTheScreen() throws Exception {
        // cards and headline
        assertWithMessage("three cards").that(CastRules.cards(CardState.READY, CardState.READY)
                .equals(Arrays.asList(Receiver.AIRPLAY, Receiver.MIRACAST, Receiver.DLNA))).isTrue();
        assertWithMessage("two cards without a sink")
                .that(CastRules.cards(CardState.ABSENT, CardState.OFF).equals(Arrays.asList(Receiver.AIRPLAY, Receiver.DLNA))).isTrue();
        assertWithMessage("no dlna card without Lumen Play").that(CastRules.cards(CardState.READY, CardState.ABSENT)
                .equals(Arrays.asList(Receiver.AIRPLAY, Receiver.MIRACAST))).isTrue();
        assertWithMessage("off sink keeps its card").that(CastRules.cards(CardState.OFF, CardState.READY).contains(Receiver.MIRACAST)).isTrue();
        assertWithMessage("in use airplay first").that(CastRules.inUse(CardState.CONNECTED, CardState.CONNECTED)).isEqualTo(Receiver.AIRPLAY);
        assertWithMessage("in use miracast").that(CastRules.inUse(CardState.READY, CardState.CONNECTED)).isEqualTo(Receiver.MIRACAST);
        assertWithMessage("in use none").that(CastRules.inUse(CardState.READY, CardState.OFF)).isNull();
        assertWithMessage("all off")
                .that(CastRules.allOff(CardState.OFF, CardState.OFF) && CastRules.allOff(CardState.OFF, CardState.ABSENT)).isTrue();
        assertWithMessage("not all off").that(!CastRules.allOff(CardState.OFF, CardState.READY) && !CastRules.allOff(CardState.STARTING, CardState.OFF)
                && !CastRules.allOff(CardState.READY, CardState.ABSENT)).isTrue();
        assertWithMessage("good ready").that(CastRules.good(CardState.READY) && CastRules.good(CardState.CONNECTED)).isTrue();
        assertWithMessage("not good").that(!CastRules.good(CardState.OFF) && !CastRules.good(CardState.ERROR) && !CastRules.good(CardState.NO_WIFI)
                && !CastRules.good(CardState.STARTING) && !CastRules.good(CardState.NOT_VISIBLE)).isTrue();
        assertWithMessage("mirroring rows follow the card")
                .that(CastRules.mirroringRows(CardState.OFF) && !CastRules.mirroringRows(CardState.ABSENT)).isTrue();
    }

    @Test
    void whatAModelCanShow() throws Exception {
        // the model table: the generated asset of the tree
        CastModels m = CastModels.parse(Files.readString(Path.of(System.getProperty("lumen.root"), "apps/airplay/assets/cast/models.tsv")));
        assertWithMessage("Play 6 (1080p) offers no 4K").that(!m.find("G0058").mirror4k).isTrue();
        assertWithMessage("Z9X offers 4K").that(m.find("G0082").mirror4k && "horse_popular".equals(m.find("G0082").codename)).isTrue();
        assertWithMessage("X50 Ultra offers 4K").that(m.find("G0111").mirror4k).isTrue();
        assertWithMessage("HB is 32-bit").that("arm32".equals(m.find("G0130").abi)).isTrue();
        assertWithMessage("unknown model: no 4K").that(!m.find("G9999").mirror4k && m.find(null) == CastModels.UNKNOWN).isTrue();
        assertWithMessage("model code trimmed").that(m.find(" G0082 ").mirror4k).isTrue();
        assertThrows(IllegalArgumentException.class, () -> CastModels.parse("G0082\thorse_popular\tarm64\n"), "a short line");
        assertThrows(IllegalArgumentException.class, () -> CastModels.parse("G0082\thorse_popular\tarm64\tyes\n"), "a bad 4K flag");
        assertWithMessage("comments and blanks skipped").that(CastModels.parse("# x\n\nG1\tc\tarm64\t1\n").size()).isEqualTo(1);
    }
}
