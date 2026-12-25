// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Locale;

import org.junit.jupiter.api.Test;

/** One rate whatever unit the vendor speaks: 1/100 Hz for an input, mHz for a film, whole Hz for the chip and the panel. */
class RateTest {
    private static Rate centi(int c) { return Rate.centi(c, Rate.TENTH_HZ); }

    @Test
    void theThreeUnitsOfTheVendorsAreOneValue() {
        assertThat(centi(2397).milli).isEqualTo(23976);
        assertWithMessage("rounded, as Android's display mode").that(centi(2398).milli).isEqualTo(23976);
        assertThat(centi(5994).milli).isEqualTo(59940);
        assertThat(centi(6000).milli).isEqualTo(60000);
        assertWithMessage("59.9 is no 1000/1001 rate").that(centi(5990).milli).isEqualTo(59900);
        assertThat(Rate.milli(23976).milli).isEqualTo(23976);
        assertThat(Rate.wholeHz(24).milli).isEqualTo(24000);
        assertWithMessage("a film's 24000 can not become 240 Hz").that(Rate.milli(24000)).isNotEqualTo(centi(24000));
        for (Rate r : new Rate[] {centi(0), centi(-1), Rate.milli(0), Rate.wholeHz(0), Rate.wholeHz(-5)}) {
            assertThat(r).isEqualTo(Rate.NONE);
            assertThat(r.known()).isFalse();
        }
    }

    @Test
    void backInTheVendorsNotation() {
        for (int c : new int[] {2397, 2400, 2500, 2997, 4795, 5990, 5994, 6000, 11988, 12000, 23976}) {
            assertWithMessage("%s", c).that(centi(c).centi()).isEqualTo(c);
        }
        assertThat(Rate.NONE.centi()).isEqualTo(0);
    }

    @Test
    void theEdgesOfThe1001Rates() {
        assertWithMessage("20 / 1.001 Hz read as 19.99").that(centi(1999).milli).isEqualTo(19980);
        assertWithMessage("300 / 1.001 Hz read as 299.71").that(centi(29971).milli).isEqualTo(299700);
        assertWithMessage("301 / 1.001 Hz is past the range: as read").that(centi(30070).milli).isEqualTo(300700);
    }

    /** What a source at that rate reads on the gmpf vendors (cut to 0.1 Hz), and the rate everybody shows for it. */
    @Test
    void theNominalRateOfACutRead() {
        int[][] reads = {{2390, 2397}, {2400, 2400}, {2500, 2500}, {2990, 2997}, {3000, 3000}, {5000, 5000}, {5990, 5994},
                {6000, 6000}, {11980, 11988}, {12000, 12000}, {5995, 5994}, {12030, 12000}, {2412, 2400}};
        for (int[] r : reads) assertWithMessage("read %s", r[0]).that(centi(r[0]).nominal().centi()).isEqualTo(r[1]);
        assertWithMessage("halfway between two table rates: the lower").that(centi(5997).nominal().centi()).isEqualTo(5994);
        for (int none : new int[] {13300, 13342, 30000, 2000, 0}) assertWithMessage("%s is no table rate", none)
                .that(centi(none).nominal()).isEqualTo(Rate.NONE);
        assertWithMessage("the step of the read stays").that(centi(2390).nominal().stepMilli).isEqualTo(Rate.TENTH_HZ);
    }

    @Test
    void sameRate() {
        assertThat(centi(2390).same(centi(2397))).isTrue();
        assertThat(centi(5990).same(centi(6000))).isFalse();
        assertWithMessage("outside the table within 0.5 %").that(centi(4000).same(centi(3980))).isTrue();
        assertThat(centi(4000).same(centi(3979))).isFalse();
        assertThat(Rate.NONE.same(centi(6000))).isFalse();
        assertThat(Rate.NONE.same(Rate.NONE)).isFalse();
    }

    @Test
    void aRateIsAValue() {
        assertThat(centi(2398)).isEqualTo(centi(2397));
        assertThat(centi(2398).hashCode()).isEqualTo(centi(2397).hashCode());
        assertWithMessage("an exact 60 Hz and a rounded one").that(Rate.milli(60_000)).isNotEqualTo(centi(6000));
        assertThat(Rate.milli(60_000).hashCode()).isNotEqualTo(centi(6000).hashCode());
    }

    @Test
    void text() {
        String[][] want = {{"2397", "23.976"}, {"4795", "47.952"}, {"2997", "29.97"}, {"11988", "119.88"}, {"2400", "24"},
                {"12000", "120"}, {"5994", "59.94"}, {"2390", "23.9"}, {"2305", "23.05"}, {"0", ""}};
        for (String[] w : want) assertThat(centi(Integer.parseInt(w[0])).text('.')).isEqualTo(w[1]);
        assertWithMessage("the language's separator").that(centi(5994).text(',')).isEqualTo("59,94");
        assertThat(Rate.milli(23976).text('.')).isEqualTo("23.976");
        assertThat(Rate.NONE.toString()).isEqualTo("unknown");
    }

    @Test
    void aRateIsWrittenAsTheLanguageWritesNumbers() {
        assertThat(SignalText.decimal(Locale.ENGLISH)).isEqualTo('.');
        assertThat(SignalText.decimal(Locale.forLanguageTag("ru"))).isEqualTo(',');
        assertThat(SignalText.decimal(Locale.forLanguageTag("pt-BR"))).isEqualTo(',');
        assertWithMessage("the digits are 0 to 9 there too").that(SignalText.decimal(Locale.forLanguageTag("ar"))).isAnyOf('.', ',');
    }
}
