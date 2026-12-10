// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/**
 * ModuleRows: the rows a module declares for the menu (assets/lumen_module/rows.tsv). Fail-closed like a menu profile:
 * one bad line refuses the whole file, so a module never shows half its rows.
 */
public final class ModuleRowsTest {
    private static final String GOOD = "# rows of the dynamic light module\n"
            + "serves\tpicture.dynamic_light\n"
            + "row\tpicture\tdl_preview\ttoggle\tlumen_dl_preview\n"
            + "row  developer  dl_curve  choice  lumen_dl_curve  subtle=lumen_dl_subtle  deep=lumen_dl_deep\n"
            + "row\tgeneral\tdl_about\tscreen\tlumen_dl_about\t.AboutActivity\n";

    @Test
    public void readsEveryKind() throws Exception {
        ModuleRows r = ModuleRows.parse(GOOD);
        assertThat(r.serves()).containsExactly("picture.dynamic_light");
        assertThat(r.rows()).hasSize(3);
        ModuleRows.Row t = r.rows().get(0);
        assertThat(t.section).isEqualTo("picture");
        assertThat(t.id).isEqualTo("dl_preview");
        assertThat(t.kind).isEqualTo(ModuleRows.Kind.TOGGLE);
        assertThat(t.title).isEqualTo("lumen_dl_preview");
        assertThat(t.options).isEmpty();
        assertThat(t.target).isNull();
        ModuleRows.Row c = r.rows().get(1);
        assertThat(c.kind).isEqualTo(ModuleRows.Kind.CHOICE);
        assertThat(c.tokens()).containsExactly("subtle", "deep").inOrder();
        assertThat(c.options.get("deep")).isEqualTo("lumen_dl_deep");
        ModuleRows.Row s = r.rows().get(2);
        assertThat(s.kind).isEqualTo(ModuleRows.Kind.SCREEN);
        assertThat(s.target).isEqualTo(".AboutActivity");
    }

    @Test
    public void emptyFileIsNoRows() throws Exception {
        assertThat(ModuleRows.parse("").rows()).isEmpty();
        assertThat(ModuleRows.parse("# nothing\n\n").serves()).isEmpty();
        assertThat(ModuleRows.parse(null).rows()).isEmpty();
    }

    @Test
    public void screenTargetIsFullyQualifiedInThePackage() throws Exception {
        ModuleRows.Row s = ModuleRows.parse(GOOD).rows().get(2);
        assertThat(s.activity("org.lumen.module.dl")).isEqualTo("org.lumen.module.dl.AboutActivity");
        ModuleRows.Row full = ModuleRows.parse("row general a screen lumen_a org.lumen.module.dl.ui.Main\n").rows().get(0);
        assertThat(full.activity("org.lumen.module.dl")).isEqualTo("org.lumen.module.dl.ui.Main");
        // an activity of another package is refused: a row opens only its own module
        ModuleRows.Row other = ModuleRows.parse("row general a screen lumen_a com.evil.Main\n").rows().get(0);
        assertThat(other.activity("org.lumen.module.dl")).isNull();
        assertThat(other.activity("org.lumen.module.dlx")).isNull();
        assertThat(ModuleRows.parse(GOOD).rows().get(0).activity("org.lumen.module.dl")).isNull();
    }

    private static void bad(String text) {
        assertThrows(ModuleRows.Bad.class, () -> ModuleRows.parse(text), text);
    }

    @Test
    public void refusesMalformedLines() {
        bad("row picture dl toggle\n");                               // no title
        bad("row picture dl toggle lumen_t extra\n");                 // toggle takes nothing more
        bad("row picture dl slider lumen_t\n");                       // unknown kind
        bad("row picture dl choice lumen_t only=lumen_o\n");          // a choice needs two options
        bad("row picture dl choice lumen_t a=lumen_a a=lumen_b\n");   // duplicate token
        bad("row picture dl choice lumen_t a=lumen_a b\n");           // option without a label
        bad("row picture dl choice lumen_t a=lumen_a B=lumen_b\n");   // token case
        bad("row picture dl screen lumen_t\n");                       // screen without its activity
        bad("row picture dl screen lumen_t .A .B\n");                 // two activities
        bad("row picture dl screen lumen_t a..B\n");                  // not a class name
        bad("row Picture dl toggle lumen_t\n");                       // section case
        bad("row picture 9dl toggle lumen_t\n");                      // id starts with a digit
        bad("row picture dl toggle Lumen_t\n");                       // resource name case
        bad("row picture dl toggle lumen_t\nrow sound dl toggle lumen_u\n");   // duplicate id
        bad("serves\n");                                              // serves without a feature
        bad("serves picture..x\n");                                   // malformed feature id
        bad("serves picture.x\nserves picture.x\n");                  // served twice
        bad("serves a b\n");                                          // one feature a line
        bad("menu picture dl toggle lumen_t\n");                      // unknown directive
    }

    @Test
    public void refusesTooManyRows() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ModuleRows.MAX_ROWS + 1; i++) b.append("row picture r").append(i).append(" toggle lumen_t\n");
        bad(b.toString());
        StringBuilder ok = new StringBuilder();
        for (int i = 0; i < ModuleRows.MAX_ROWS; i++) ok.append("row picture r").append(i).append(" toggle lumen_t\n");
        assertThat(assertDoesNotThrow(ok.toString()).rows()).hasSize(ModuleRows.MAX_ROWS);
    }

    @Test
    public void badNamesTheLine() {
        ModuleRows.Bad e = assertThrows(ModuleRows.Bad.class,
                () -> ModuleRows.parse("# a\nrow picture ok toggle lumen_t\nrow picture x slider lumen_t\n"));
        assertThat(e.getMessage()).contains("line 3");
    }

    @Test
    public void rowKeyIsPackageAndId() throws Exception {
        ModuleRows.Row r = ModuleRows.parse(GOOD).rows().get(0);
        assertThat(r.key("org.lumen.module.dl")).isEqualTo("org.lumen.module.dl/dl_preview");
        assertThat(Arrays.asList(ModuleRows.Kind.values())).hasSize(3);
    }

    private static ModuleRows assertDoesNotThrow(String text) {
        try {
            return ModuleRows.parse(text);
        } catch (ModuleRows.Bad e) {
            throw new AssertionError(e);
        }
    }
}
