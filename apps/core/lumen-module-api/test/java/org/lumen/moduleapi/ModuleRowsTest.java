// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * ModuleRows: the rows a module declares for the menu (assets/lumen_module/rows.tsv, 2026-12-12: a module adds
 * its own rows). Every kind, the attributes (summary, default, pin, run), values, steps; fail-closed like a menu profile:
 * one bad line refuses the whole file, so a module never shows half its rows.
 */
public final class ModuleRowsTest {
    private static final String GOOD = "# rows of a module\n"
            + "row\tpicture\tflag\ttoggle\tt_flag\n"
            + "summary\tflag\ts_flag\n"
            + "default\tflag\ton\n"
            + "pin\tflag\tquick\tkeys\n"
            + "run\tflag\n"
            + "row  picture  preset  choice  t_preset  off=o_off  subtle=o_subtle  deep=o_deep\n"
            + "default preset deep\n"
            + "pin preset keys\n"
            + "row\tsound\tlevel\tslider\tt_level\t0\t20\t5\n"
            + "row\tgeneral\tabout\tscreen\tt_about\t.AboutActivity\n"
            + "pin about quick\n";

    @Test
    public void readsEveryKindAndAttribute() throws Exception {
        ModuleRows r = ModuleRows.parse(GOOD);
        assertThat(r.rows()).hasSize(4);
        ModuleRows.Row t = r.row("flag");
        assertThat(t.section).isEqualTo("picture");
        assertThat(t.kind).isEqualTo(ModuleRows.Kind.TOGGLE);
        assertThat(t.title).isEqualTo("t_flag");
        assertThat(t.summary()).isEqualTo("s_flag");
        assertThat(t.byDefault()).isEqualTo("on");
        assertThat(t.pinnable(ModuleRows.Pin.QUICK)).isTrue();
        assertThat(t.pinnable(ModuleRows.Pin.KEYS)).isTrue();
        assertThat(t.runs()).isTrue();
        ModuleRows.Row c = r.row("preset");
        assertThat(c.kind).isEqualTo(ModuleRows.Kind.CHOICE);
        assertThat(c.tokens()).containsExactly("off", "subtle", "deep").inOrder();
        assertThat(c.options.get("deep")).isEqualTo("o_deep");
        assertThat(c.byDefault()).isEqualTo("deep");
        assertThat(c.pinnable(ModuleRows.Pin.QUICK)).isFalse();
        assertThat(c.pinnable(ModuleRows.Pin.KEYS)).isTrue();
        assertThat(c.runs()).isFalse();
        assertThat(c.summary()).isNull();
        ModuleRows.Row s = r.row("level");
        assertThat(s.kind).isEqualTo(ModuleRows.Kind.SLIDER);
        assertThat(new int[] {s.min, s.max, s.step}).isEqualTo(new int[] {0, 20, 5});
        assertThat(s.byDefault()).isEqualTo("0");
        ModuleRows.Row a = r.row("about");
        assertThat(a.kind).isEqualTo(ModuleRows.Kind.SCREEN);
        assertThat(a.activity("org.lumen.module.x")).isEqualTo("org.lumen.module.x.AboutActivity");
        assertThat(a.byDefault()).isNull();
        assertThat(r.runs()).isTrue();
        assertThat(t.key("org.lumen.module.x")).isEqualTo("org.lumen.module.x/flag");
        assertThat(ModuleRows.Row.pkgOf("org.lumen.module.x/flag")).isEqualTo("org.lumen.module.x");
        assertThat(ModuleRows.Row.idOf("org.lumen.module.x/flag")).isEqualTo("flag");
        for (String none : new String[] {"picture.flag", "/flag", "", null}) {
            assertThat(ModuleRows.Row.pkgOf(none)).isNull();
            assertThat(ModuleRows.Row.idOf(none)).isNull();
        }
        assertThat(ModuleRows.Row.idOf("org.lumen.module.x/")).isNull();
        assertThat(ModuleRows.Row.idOf("a/b")).isEqualTo("b");
    }

    @Test
    public void valuesDefaultsAndSteps() throws Exception {
        ModuleRows r = ModuleRows.parse(GOOD);
        ModuleRows.Row t = r.row("flag"), c = r.row("preset"), s = r.row("level");
        assertThat(t.value(null)).isEqualTo("on");                       // nothing stored: the default
        assertThat(t.value("garbage")).isEqualTo("on");                  // a value the row no longer has: the default
        assertThat(t.on("off")).isFalse();
        assertThat(t.on("on")).isTrue();
        assertThat(t.next("on")).isEqualTo("off");
        assertThat(c.on("off")).isFalse();
        assertThat(c.on("subtle")).isTrue();
        assertThat(c.next("deep")).isEqualTo("off");                     // a choice steps round
        assertThat(c.accepts("subtle")).isTrue();
        assertThat(c.accepts("strong")).isFalse();
        assertThat(s.accepts("15")).isTrue();
        assertThat(s.accepts("7")).isFalse();                            // off the step
        assertThat(s.accepts("25")).isFalse();
        assertThat(s.accepts("0")).isTrue();                             // both ends are values
        assertThat(s.accepts("20")).isTrue();
        assertThat(s.next("15")).isEqualTo("20");
        assertThat(s.next("20")).isEqualTo("0");
        assertThat(s.on("0")).isFalse();
        assertThat(s.on("5")).isTrue();
        ModuleRows plain = ModuleRows.parse("row picture x toggle t\nrow picture y choice t a=b c=d\n");
        assertThat(plain.row("x").byDefault()).isEqualTo("off");        // no default: off, the first token
        assertThat(plain.row("y").byDefault()).isEqualTo("a");
        assertThat(plain.runs()).isFalse();
    }

    /** A range that does not begin at 0 counts its steps from its own beginning; without a step every number is one. */
    @Test
    public void rangeOfASlider() throws Exception {
        ModuleRows r = ModuleRows.parse("row picture x slider t 1 10 3\nrow picture y slider t 0 10\nrow picture z slider t -5 5 1\n");
        ModuleRows.Row x = r.row("x"), y = r.row("y");
        assertThat(x.accepts("4")).isTrue();
        assertThat(x.accepts("5")).isFalse();
        assertThat(x.accepts("0")).isFalse();
        assertThat(x.accepts("13")).isFalse();
        assertThat(x.next("7")).isEqualTo("10");
        assertThat(y.step).isEqualTo(1);
        assertThat(y.accepts("7")).isTrue();
        assertThat(r.row("z").byDefault()).isEqualTo("-5");
    }

    /** A screen has no value, and only a screen opens something. */
    @Test
    public void screenAndValueAreTwoThings() throws Exception {
        ModuleRows r = ModuleRows.parse(GOOD);
        ModuleRows.Row a = r.row("about");
        assertThat(a.accepts("on")).isFalse();
        assertThat(a.on("on")).isFalse();
        assertThat(a.next("on")).isNull();
        assertThat(r.row("flag").activity("org.lumen.module.x")).isNull();
        assertThat(ModuleRows.parse("row general about screen t org.other.A\n").row("about").activity("org.lumen.module.x")).isNull();
    }

    @Test
    public void asManyRowsAsAModuleMayHave() throws Exception {
        StringBuilder most = new StringBuilder();
        for (int i = 0; i < ModuleRows.MAX_ROWS; i++) most.append("row picture r").append(i).append(" toggle t\n");
        assertThat(ModuleRows.parse(most.toString()).rows()).hasSize(ModuleRows.MAX_ROWS);
    }

    /** Whoever writes a module finds the line by its number. */
    @Test
    public void theErrorNamesItsLine() throws Exception {
        ModuleRows.Bad e = assertThrows(ModuleRows.Bad.class, () -> ModuleRows.parse("# rows\nrow picture x toggle t\ndefault x maybe\n"));
        assertThat(e).hasMessageThat().isEqualTo("line 3: default of x: maybe");
        assertThat(ModuleRows.parse(GOOD, "\nbeside nope picture.hdr\n").placesError()).isEqualTo("line 2: beside names no row of the rows file: nope");
    }

    @Test
    public void emptyFileHasNoRows() throws Exception {
        assertThat(ModuleRows.parse("# nothing\n\n").rows()).isEmpty();
        assertThat(ModuleRows.parse(null).rows()).isEmpty();
        assertThat(ModuleRows.none().rows()).isEmpty();
    }

    @Test
    public void oneBadLineRefusesTheWholeFile() {
        String[] bad = {
            "serves\tpicture.dynamic_light\n",                           // the 1.0.10 format is gone
            "row picture x toggle t extra\n",                            // a toggle takes nothing more
            "row picture x choice t only=one\n",                         // a choice needs two options
            "row picture x choice t a=b a=c\n",                          // an option twice
            "row picture x choice t a=b c\n",                            // an option without a label, without a token
            "row picture x choice t a=b =c\n",
            "row picture x choice t a=b c=\n",
            "row picture x choice t a=b c=d=e\n",
            "row picture x screen t\n",                                  // a screen needs its activity
            "row picture x slider t 5 5\n",                              // empty range
            "row picture x slider t 0 10 3\n",                           // the step does not divide the range
            "row picture x slider t 0 10 0\n",
            "row picture x slider t 0\n",                                // no range, too much, no number
            "row picture x slider t 0 10 5 5\n",
            "row picture x slider t 0 ten\n",
            "row picture x sliders t\n",                                 // unknown kind
            "row Picture x toggle t\n",                                  // section not lower case
            "row picture x toggle t\nrow picture x toggle u\n",          // id twice
            "summary x s\n",                                             // names no row above
            "row picture x toggle t\ndefault x maybe\n",                 // not a value of the row
            "row picture x toggle t\ndefault x\n",                       // no value at all
            "row picture x toggle t\ndefault x on\ndefault x off\n",     // default twice
            "row picture x screen t .A\ndefault x on\n",                 // a screen has no value
            "row picture x screen t .A\nrun x\n",                        // a screen does not run
            "row picture x toggle t\npin x everywhere\n",                // unknown place
            "row picture x toggle t\npin x quick quick\n",               // a place twice
            "row picture x toggle t\nrun x\nrun x\n",                    // run twice
            "bogus\n",
        };
        for (String b : bad) assertThrows(ModuleRows.Bad.class, () -> ModuleRows.parse(b), b);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= ModuleRows.MAX_ROWS; i++) many.append("row picture r").append(i).append(" toggle t\n");
        assertThrows(ModuleRows.Bad.class, () -> ModuleRows.parse(many.toString()));
    }

    /** Places (assets/lumen_module/places.tsv): each row's anchors in the file's order, rows without a line have none. */
    @Test
    public void placesGiveEachRowItsAnchors() throws Exception {
        ModuleRows r = ModuleRows.parse(GOOD, "# where the rows stand\n"
                + "beside\tflag\tpicture.black_tuning\tpicture.dynamic_black\n"
                + "beside  about  settings.about   # a screen too\n");
        assertThat(r.placesError()).isNull();
        assertThat(r.row("flag").beside()).containsExactly("picture.black_tuning", "picture.dynamic_black").inOrder();
        assertThat(r.row("about").beside()).containsExactly("settings.about");
        assertThat(r.row("preset").beside()).isEmpty();
        assertThat(r.row("level").beside()).isEmpty();
        assertThat(ModuleRows.parse(GOOD, null).row("flag").beside()).isEmpty();
        assertThat(ModuleRows.parse(GOOD, " \n# nothing\n").placesError()).isNull();
        assertThat(ModuleRows.parse(GOOD).row("flag").beside()).isEmpty();
    }

    /**
     * A bad places file costs only the places: every row stays (at its section's end), the module still runs, and the
     * reason is kept for the log; a bad rows file is refused as without places.
     */
    @Test
    public void aBadPlacesFileKeepsEveryRowWithoutPlaces() throws Exception {
        String[] bad = {
            "beside flag\n",                                                 // no anchor
            "beside nope picture.hdr\n",                                     // no such row
            "beside flag Picture.hdr\n",                                     // not a menu row key
            "beside flag picture..hdr\n",
            "beside flag picture._3d\n",
            "beside flag 3d.picture\n",
            "beside flag picture.hdr picture.hdr\n",                         // an anchor twice
            "beside flag a b c d e\n",                                       // more than MAX_ANCHORS
            "beside flag picture.hdr\nbeside flag picture.3d\n",             // a row twice
            "near flag picture.hdr\n",                                       // unknown directive
            "beside flag picture.hdr\nbogus\n",                              // one bad line refuses every place
        };
        for (String b : bad) {
            ModuleRows r = ModuleRows.parse(GOOD, b);
            assertThat(r.placesError()).isNotNull();
            assertThat(r.rows()).hasSize(4);
            assertThat(r.runs()).isTrue();
            for (ModuleRows.Row row : r.rows()) assertThat(row.beside()).isEmpty();
        }
        assertThat(ModuleRows.parse(GOOD, "beside flag a b c d\n").row("flag").beside()).hasSize(ModuleRows.MAX_ANCHORS);
        assertThat(ModuleRows.parse(GOOD, "beside flag picture.3d sound.5_1\n").row("flag").beside()).containsExactly("picture.3d", "sound.5_1").inOrder();
        assertThrows(ModuleRows.Bad.class, () -> ModuleRows.parse("bogus\n", "beside flag picture.hdr\n"));
    }

    @Test
    public void anEventIsAboutOneRowOfOneModule() {
        assertThat(ModuleRows.Row.chosen("org.a", "row", CoreProtocol.EV_FEATURE, "org.a/row=on")).isEqualTo("on");
        assertThat(ModuleRows.Row.chosen("org.a", "row", CoreProtocol.EV_FEATURE, "org.a/row=")).isEmpty();
        for (String other : new String[] {"org.a/rows=on", "org.ab/row=on", "row=on", "org.a/row", null}) {
            assertThat(ModuleRows.Row.chosen("org.a", "row", CoreProtocol.EV_FEATURE, other)).isNull();
        }
        assertThat(ModuleRows.Row.chosen("org.a", "row", CoreProtocol.EV_SOURCE, "org.a/row=on")).isNull();
    }
}
