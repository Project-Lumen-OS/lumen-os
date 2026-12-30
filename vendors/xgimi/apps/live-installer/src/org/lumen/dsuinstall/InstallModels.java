// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Made of the files model.toml by ./gradlew :image-plan:modelTables -PmodelTablesWrite=true. Do not edit it.
package org.lumen.dsuinstall;

import java.util.Arrays;
import java.util.List;

/** The projectors that this installer knows, and what was decided about their stock versions. */
final class InstallModels {
    private InstallModels() {}

    /** One for each image. */
    static List<Profile> profiles() {
        return Arrays.asList(
                Profile.single("play6", "G0058", "XGIMI Play 6"),
                Profile.rs20("g0063", "G0063", "XGIMI RS 20 Plus"),
                Profile.rs20("g0067", "G0067", "XGIMI RS 20 Ultra"),
                Profile.rs20("g0070", "G0070", "XGIMI T10"),
                Profile.rs20("g0077", "G0077", "XGIMI RS 20 Pro Master"),
                Profile.rs20("g0078", "G0078", "XGIMI RS 20 Ultra Master"),
                Profile.rs20("g0079", "G0079", "XGIMI RS 20 Plus Highlight"),
                Profile.z9x("z9x", "G0082", "XGIMI Z9X"),
                Profile.rs20("g0086", "G0086", "XGIMI RS 20 Plus New"),
                Profile.rs20("g0087", "G0087", "XGIMI RS 20"),
                Profile.rs20("g0088", "G0088", "XGIMI RS 20 Pro"),
                Profile.rs20("g0089", "G0089", "XGIMI RS 20 Pro Max Highlight"),
                Profile.x50("x50max", "G0100", "XGIMI X50 Ultra Max"),
                Profile.x50("x50", "G0111", "XGIMI X50 Ultra"),
                Profile.rs30("g0114", "G0114", "XGIMI RS30 Ultra"),
                Profile.rs30("g0115", "G0115", "XGIMI RS30 Ultra Max"),
                Profile.rs30("g0124", "G0124", "XGIMI RS30 Pro Max"),
                Profile.rs30("g0125", "G0125", "XGIMI RS30 Pro"),
                Profile.hb("hb", "G0130", "XGIMI Z9X HB"),
                Profile.rs30("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship"),
                Profile.rs30("g0168", "G0168", "XGIMI RS30 Pro Highlight"),
                Profile.rs30("g0169", "G0169", "XGIMI RS30 Ultra Flagship"),
                Profile.rs30("g0170", "G0170", "XGIMI RS30 Ultra Highlight"),
                Profile.rs30("g0171", "G0171", "XGIMI RS30 Pro Flagship"),
                Profile.x50("titannoir", "H0061", "XGIMI TITAN Noir"),
                Profile.x50("titanpro", "H0062", "XGIMI TITAN Noir Pro"),
                Profile.x50("titanmax", "H0063", "XGIMI TITAN Noir Max")
        );
    }

    /** One for each model code and stock version. A version without one is refused ({@link Revisions#lookup}). */
    static List<Revisions.Row> rows() {
        return Arrays.asList(
                new Revisions.Row("play6", "G0058", "XGIMI Play 6", "1.7.116", RevisionVerdict.LIVE, "Product_dayao", null, null),
                new Revisions.Row("play6", "G0058", "XGIMI Play 6", "1.8.127", RevisionVerdict.DRY, "Product_dayao", null, "nobody has started Lumen OS Live on a unit with the AIC chip yet, and its boot loader 01.01.260410 was not compared with the one that we know"),
                new Revisions.Row("play6", "G0058", "XGIMI Play 6", "1.1.10", RevisionVerdict.REFUSE, null, null, "it is the firmware of the G0080, so this projector is cross-flashed"),
                new Revisions.Row("play6", "G0066", "XGIMI Play 6e", "1.7.116", RevisionVerdict.DRY, "Product_dayaolite", null, "no G0066 was started from Lumen OS Live yet, and the controller behind its buttons has an older program"),
                new Revisions.Row("play6", "G0066", "XGIMI Play 6e", "1.8.127", RevisionVerdict.REFUSE, null, null, "nobody has read it for a G0066, and XGIMI has no file of it for this code"),
                new Revisions.Row("play6", "G0066", "XGIMI Play 6e", "1.1.10", RevisionVerdict.REFUSE, null, null, "it is the firmware of the G0080, so this projector is cross-flashed"),
                new Revisions.Row("play6", "G0080", "XGIMI Play 6 Speed", "1.7.116", RevisionVerdict.REFUSE, null, null, "it has no settings of a G0080, so this projector is cross-flashed"),
                new Revisions.Row("play6", "G0080", "XGIMI Play 6 Speed", "1.8.127", RevisionVerdict.REFUSE, null, null, "it has no settings of a G0080, so this projector is cross-flashed"),
                new Revisions.Row("play6", "G0080", "XGIMI Play 6 Speed", "1.1.10", RevisionVerdict.DRY, "Product_dayaospeed", null, "nobody has tried the restore stick on a G0080 yet, and without it a system that does not start has no sure way back"),
                new Revisions.Row("g0063", "G0063", "XGIMI RS 20 Plus", "1.6.52", RevisionVerdict.LIVE, "Product_athena", null, null),
                new Revisions.Row("g0067", "G0067", "XGIMI RS 20 Ultra", "1.6.52", RevisionVerdict.LIVE, "Product_athenaultra", null, null),
                new Revisions.Row("g0070", "G0070", "XGIMI T10", "1.6.3", RevisionVerdict.LIVE, "Product_xwgnjy", null, null),
                new Revisions.Row("g0077", "G0077", "XGIMI RS 20 Pro Master", "1.6.52", RevisionVerdict.LIVE, "Product_athenapromaster", null, null),
                new Revisions.Row("g0078", "G0078", "XGIMI RS 20 Ultra Master", "1.6.52", RevisionVerdict.LIVE, "Product_athenaultramax", null, null),
                new Revisions.Row("g0079", "G0079", "XGIMI RS 20 Plus Highlight", "1.6.52", RevisionVerdict.LIVE, "Product_athenasupreme", null, null),
                new Revisions.Row("z9x", "G0082", "XGIMI Z9X", "6.15.58", RevisionVerdict.LIVE, "Product_dapeng", "z9x-v61558-b", null),
                new Revisions.Row("z9x", "G0082", "XGIMI Z9X", "6.15.62", RevisionVerdict.LIVE, "Product_dapeng", "z9x-v61558-b", null),
                new Revisions.Row("z9x", "G0082", "XGIMI Z9X", "6.15.19", RevisionVerdict.DRY, "Product_dapeng", "z9x-v61558-b", "no dump of 6.15.19 was checked against the install from a trial"),
                new Revisions.Row("g0086", "G0086", "XGIMI RS 20 Plus New", "1.6.50", RevisionVerdict.LIVE, "Product_athenamaster", null, null),
                new Revisions.Row("g0087", "G0087", "XGIMI RS 20", "1.6.55", RevisionVerdict.LIVE, "Product_athenayouth", null, null),
                new Revisions.Row("g0088", "G0088", "XGIMI RS 20 Pro", "1.6.50", RevisionVerdict.LIVE, "Product_athenamasterhl", null, null),
                new Revisions.Row("g0089", "G0089", "XGIMI RS 20 Pro Max Highlight", "1.6.50", RevisionVerdict.LIVE, "Product_athenapromasterhl", null, null),
                new Revisions.Row("x50max", "G0100", "XGIMI X50 Ultra Max", "1.2.64", RevisionVerdict.DRY, "Product_dianamax", "x50-v1264-c", null),
                new Revisions.Row("x50max", "G0100", "XGIMI X50 Ultra Max", "1.2.54", RevisionVerdict.DRY, "Product_dianamax", "x50-v1264-c", null),
                new Revisions.Row("x50max", "G0100", "XGIMI X50 Ultra Max", "1.3.38", RevisionVerdict.LIVE, "Product_dianamax", "x50-v1264-c", null),
                new Revisions.Row("x50max", "G0100", "XGIMI X50 Ultra Max", "1.2.66", RevisionVerdict.LIVE, "Product_dianamax", "x50-v1264-c", null),
                new Revisions.Row("x50", "G0111", "XGIMI X50 Ultra", "1.2.64", RevisionVerdict.DRY, "Product_dianapro", "x50-v1264-c", null),
                new Revisions.Row("x50", "G0111", "XGIMI X50 Ultra", "1.2.54", RevisionVerdict.DRY, "Product_dianapro", "x50-v1264-c", null),
                new Revisions.Row("x50", "G0111", "XGIMI X50 Ultra", "1.3.38", RevisionVerdict.LIVE, "Product_dianapro", "x50-v1264-c", null),
                new Revisions.Row("x50", "G0111", "XGIMI X50 Ultra", "1.2.66", RevisionVerdict.LIVE, "Product_dianapro", "x50-v1264-c", null),
                new Revisions.Row("g0114", "G0114", "XGIMI RS30 Ultra", "1.2.27", RevisionVerdict.LIVE, "Product_athena3ultra", null, null),
                new Revisions.Row("g0114", "G0114", "XGIMI RS30 Ultra", "1.1.47", RevisionVerdict.LIVE, "Product_athena3ultra", null, null),
                new Revisions.Row("g0115", "G0115", "XGIMI RS30 Ultra Max", "1.2.27", RevisionVerdict.LIVE, "Product_athena3ultramax", null, null),
                new Revisions.Row("g0115", "G0115", "XGIMI RS30 Ultra Max", "1.1.47", RevisionVerdict.LIVE, "Product_athena3ultramax", null, null),
                new Revisions.Row("g0124", "G0124", "XGIMI RS30 Pro Max", "1.2.27", RevisionVerdict.LIVE, "Product_athena3promax", null, null),
                new Revisions.Row("g0124", "G0124", "XGIMI RS30 Pro Max", "1.1.47", RevisionVerdict.LIVE, "Product_athena3promax", null, null),
                new Revisions.Row("g0125", "G0125", "XGIMI RS30 Pro", "1.2.27", RevisionVerdict.LIVE, "Product_athena3pro", null, null),
                new Revisions.Row("g0125", "G0125", "XGIMI RS30 Pro", "1.1.47", RevisionVerdict.LIVE, "Product_athena3pro", null, null),
                new Revisions.Row("hb", "G0130", "XGIMI Z9X HB", "6.16.24", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61624-a", null),
                new Revisions.Row("hb", "G0130", "XGIMI Z9X HB", "6.17.12", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61624-a", null),
                new Revisions.Row("hb", "G0130", "XGIMI Z9X HB", "6.17.18", RevisionVerdict.LIVE, "Product_dapengse", "hb-v61624-a", null),
                new Revisions.Row("hb", "G0148", "XGIMI Z9X HB", "6.16.24", RevisionVerdict.REFUSE, null, null, "it is cross-flashed, 6.16.24 has no settings of a G0148: put its own stock 6.17.12 back first"),
                new Revisions.Row("hb", "G0148", "XGIMI Z9X HB", "6.17.12", RevisionVerdict.LIVE, "Product_dapengfhm", "hb-v61624-a", null),
                new Revisions.Row("hb", "G0148", "XGIMI Z9X HB", "6.17.18", RevisionVerdict.LIVE, "Product_dapengfhm", "hb-v61624-a", null),
                new Revisions.Row("hb", "G0118", "XGIMI Z9X Flagship", "6.16.24", RevisionVerdict.REFUSE, null, null, "no G0118 on it was ever read: update it to its stock 6.17.12 first"),
                new Revisions.Row("hb", "G0118", "XGIMI Z9X Flagship", "6.17.12", RevisionVerdict.LIVE, "Product_dapenghm", "hb-v61624-a", null),
                new Revisions.Row("hb", "G0118", "XGIMI Z9X Flagship", "6.17.18", RevisionVerdict.LIVE, "Product_dapenghm", "hb-v61624-a", null),
                new Revisions.Row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.2.28", RevisionVerdict.LIVE, "Product_athena35ultramax", null, null),
                new Revisions.Row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.1.42", RevisionVerdict.DRY, "Product_athena35ultramax", null, null),
                new Revisions.Row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.1.78", RevisionVerdict.LIVE, "Product_athena35ultramax", null, null),
                new Revisions.Row("g0155", "G0155", "XGIMI RS30 Ultra Max Flagship", "1.1.66", RevisionVerdict.LIVE, "Product_athena35ultramax", null, null),
                new Revisions.Row("g0168", "G0168", "XGIMI RS30 Pro Highlight", "1.2.5", RevisionVerdict.LIVE, "Product_athena35pro", null, null),
                new Revisions.Row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.2.28", RevisionVerdict.LIVE, "Product_athena35ultrafs", null, null),
                new Revisions.Row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.2.11", RevisionVerdict.LIVE, "Product_athena35ultrafs", null, null),
                new Revisions.Row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.1.78", RevisionVerdict.LIVE, "Product_athena35ultrafs", null, null),
                new Revisions.Row("g0169", "G0169", "XGIMI RS30 Ultra Flagship", "1.1.66", RevisionVerdict.DRY, "Product_athena35ultrafs", null, null),
                new Revisions.Row("g0170", "G0170", "XGIMI RS30 Ultra Highlight", "1.2.5", RevisionVerdict.LIVE, "Product_athena35ultrahl", null, null),
                new Revisions.Row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.2.28", RevisionVerdict.LIVE, "Product_athena35profs", null, null),
                new Revisions.Row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.2.11", RevisionVerdict.LIVE, "Product_athena35profs", null, null),
                new Revisions.Row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.1.78", RevisionVerdict.DRY, "Product_athena35profs", null, null),
                new Revisions.Row("g0171", "G0171", "XGIMI RS30 Pro Flagship", "1.1.66", RevisionVerdict.DRY, "Product_athena35profs", null, null),
                new Revisions.Row("titannoir", "H0061", "XGIMI TITAN Noir", "1.2.99", RevisionVerdict.DRY, "Product_dianahy", "x50-v1264-c", null),
                new Revisions.Row("titannoir", "H0061", "XGIMI TITAN Noir", "1.2.54", RevisionVerdict.DRY, "Product_dianahy", "x50-v1264-c", null),
                new Revisions.Row("titannoir", "H0061", "XGIMI TITAN Noir", "1.3.38", RevisionVerdict.LIVE, "Product_dianahy", "x50-v1264-c", null),
                new Revisions.Row("titannoir", "H0061", "XGIMI TITAN Noir", "1.3.44", RevisionVerdict.LIVE, "Product_dianahy", "x50-v1264-c", null),
                new Revisions.Row("titanpro", "H0062", "XGIMI TITAN Noir Pro", "1.2.99", RevisionVerdict.DRY, "Product_dianahypro", "x50-v1264-c", null),
                new Revisions.Row("titanpro", "H0062", "XGIMI TITAN Noir Pro", "1.2.54", RevisionVerdict.DRY, "Product_dianahypro", "x50-v1264-c", null),
                new Revisions.Row("titanpro", "H0062", "XGIMI TITAN Noir Pro", "1.3.38", RevisionVerdict.LIVE, "Product_dianahypro", "x50-v1264-c", null),
                new Revisions.Row("titanpro", "H0062", "XGIMI TITAN Noir Pro", "1.3.44", RevisionVerdict.LIVE, "Product_dianahypro", "x50-v1264-c", null),
                new Revisions.Row("titanmax", "H0063", "XGIMI TITAN Noir Max", "1.2.99", RevisionVerdict.DRY, "Product_dianahymax", "x50-v1264-c", null),
                new Revisions.Row("titanmax", "H0063", "XGIMI TITAN Noir Max", "1.2.54", RevisionVerdict.DRY, "Product_dianahymax", "x50-v1264-c", null),
                new Revisions.Row("titanmax", "H0063", "XGIMI TITAN Noir Max", "1.3.38", RevisionVerdict.LIVE, "Product_dianahymax", "x50-v1264-c", null),
                new Revisions.Row("titanmax", "H0063", "XGIMI TITAN Noir Max", "1.3.44", RevisionVerdict.LIVE, "Product_dianahymax", "x50-v1264-c", null)
        );
    }
}
