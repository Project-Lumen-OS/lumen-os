// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The picture of the remote on the focus page, before the remote in use has said what it is: every model with that hint has the picture that the
 * rule of the stock gives for the remote it comes with, and a model whose units differ has none of its own.
 */
final class FocusGuideTest {
    /** The rows of a table below the names of its columns. */
    private static List<String[]> table(String name) {
        List<String[]> rows = new ArrayList<>();
        for (String line : Model.file("vendors/xgimi/remotes/" + name).split("\n")) if (!line.isEmpty() && !line.startsWith("#")) rows.add(line.split("\t"));
        return rows.subList(1, rows.size());
    }

    private static String picture(String version) {
        for (String[] rule : table("focus_guide.tsv")) {
            for (String part : rule[0].split("\\|")) if (part.equals("*") || version.contains(part)) return rule[1];
        }
        return "-";
    }

    @Test void everyModelShowsItsOwnRemote() {
        Map<String, String> remotes = new HashMap<>();
        for (String[] row : table("own_remotes.tsv")) remotes.put(row[0], row[1]);
        int checked = 0;
        for (Model x : Model.all()) {
            String hint = x.menu.hints().get(FeatureId.FOCUS_GUIDE), remote = remotes.get(x.menu.model());
            if (hint == null) continue;
            checked++;
            if (hint.equals("focus_guide_remote")) assertWithMessage("%s: its units come with different remotes, and own_remotes.tsv names one", x).that(remote).isNull();
            else assertWithMessage("%s: the picture of the remote %s of own_remotes.tsv", x, remote).that(hint).isEqualTo(remote == null ? "a row there" : picture(remote));
        }
        assertWithMessage("models with the picture").that(checked).isAtLeast(5);
    }
}
