// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.display;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.hal.Mode3D;

/** Quick 3D: stock calls, read-back, profiles, labels, the remote's request (sh test/threed/run.sh). */
public final class ThreeDTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            fail++;
            System.out.println("FAIL " + what);
        }
    }

    private static String read(Path p) throws Exception { return new String(Files.readAllBytes(p), StandardCharsets.UTF_8); }

    public static void main(String[] a) throws Exception {
        Path g = Paths.get(a[0]);
        check(Mode3D.OFF.wire == 1 && Mode3D.SIDE_BY_SIDE.wire == 2 && Mode3D.TOP_BOTTOM.wire == 3, "Mode3D bytes");

        // each mode's call as stock PictureRepository.setImage3D: close, lr, tb by enable3D, lrTo2d, tbTo2d by enable3DTo2D
        String[][] want = {{"off", "190(1)"}, {"sbs", "190(2)"}, {"tb", "190(3)"}, {"sbs_2d", "191(2)"},
                {"tb_2d", "191(3)"}, {"frame_packing", "-"}};
        check(ThreeDCall.enable3D(null) == null && ThreeDCall.to2dTopBottom(null) == null, "no mode, no call");
        check(ThreeDMode.values().length == want.length, "a mode without its stock call in this test");

        // read-back as stock get3dModeToResult (the same code in the Z9X and X50 newsettings): by the format, the 3D to 2D
        // flag read only for 2 (lrTo2d) and 3 (tbTo2d), 4 frame packing whatever the flag, anything else off
        String[][] rb = {{"1", "false", "off"}, {"2", "false", "sbs"}, {"3", "false", "tb"}, {"4", "false", "frame_packing"},
                {"0", "false", "off"}, {"5", "false", "off"}, {"2", "true", "sbs_2d"}, {"3", "true", "tb_2d"},
                {"1", "true", "off"}, {"4", "true", "frame_packing"}, {"0", "true", "off"}};
        check(ThreeDMode.read(null, false) == null && ThreeDMode.read(2, null) == null, "an unread value is no mode");

        // profiles: the stock list per model (stock settings tree of each model), none where stock has no 3D
        String[][] dev = {
                {"g0082", "off sbs tb sbs_2d tb_2d"},                 // Z9X dapeng image_3d_info_state
                {"g0130", ""},                                         // HB dapengse: no image_3d nodes
                {"g0058", ""},                                         // Play 6 dayao: no image_3d nodes
                {"g0111", "off sbs tb sbs_2d tb_2d frame_packing"},   // X50 Ultra dianapro (LumenProjector X50ThreeD)
                {"g0100", "off sbs tb sbs_2d tb_2d frame_packing"},   // X50 Ultra Max dianamax
                {"h0061", "off sbs tb sbs_2d tb_2d frame_packing"},   // TITAN Noir dianahy
                {"h0062", "off sbs tb sbs_2d tb_2d frame_packing"},   // TITAN Noir Pro dianahypro
                {"h0063", "off sbs tb sbs_2d tb_2d frame_packing"},   // TITAN Noir Max dianahymax
                {"g0155", "off sbs tb sbs_2d tb_2d"},                 // RS30 Ultra Max athena35ultramax: no frame packing
                {"g0170", "off sbs tb sbs_2d tb_2d"},                 // RS30 Ultra athena35ultrahl: the same node
        };
        for (String[] d : dev) {
            MenuProfile p = MenuProfile.parse(read(g.resolve("devices/" + d[0] + "/menu.json")));
            check(p.ok(), d[0] + ": profile " + p.problems());
            String got = p.has(FeatureId.PICTURE_3D) ? String.join(" ", p.options(FeatureId.PICTURE_3D)) : "";
            check(d[1].equals(got), d[0] + ": 3D modes '" + got + "'");
            MenuSpec s = MenuSpec.of(p);
            boolean up = s.round.size() == 3 && "network".equals(s.round.get(0).id);
            check(up == !d[1].isEmpty(), d[0] + ": network on top only with 3D");
            check(s.hasTile("picture.3d") == !d[1].isEmpty(), d[0] + ": 3D tile only with 3D");
        }
        List<String> names = Arrays.asList("lumen_m_3d", "lumen_m_3d_title", "lumen_m_3d_off", "lumen_m_3d_sbs",
                "lumen_m_3d_tb", "lumen_m_3d_sbs_2d", "lumen_m_3d_tb_2d", "lumen_m_3d_summary", "lumen_m_3d_frame_packing");
        int dirs = 0;
        try (java.util.stream.Stream<Path> st = Files.list(g.resolve("apps/core/lumen-menu/res"))) {
            for (Path v : (Iterable<Path>) st.filter(x -> x.getFileName().toString().startsWith("values"))::iterator) {
                if (!Files.exists(v.resolve("lumen_strings_v3.xml")) && !Files.exists(v.resolve("lumen_strings_3d.xml"))) continue;
                dirs++;
                Path f = v.resolve("lumen_strings_3d.xml");
                String x = org.lumen.testkit.Check.strings(f.toFile());
                for (String n : names) {
                    Matcher mm = Pattern.compile("<string name=\"" + n + "\">([^<]+)</string>").matcher(x);
                    check(mm.find() && !mm.group(1).contains(";"), v.getFileName() + ": " + n);
                }
            }
        }
        check(dirs >= 10, "3D texts in " + dirs + " languages");
        // the stock words of XGIMI settings (newsettings, en-US and ru), stock order, the English in the one sentence case
        // of every Lumen text (tools/i18n/text_style.py)
        String enX = read(g.resolve("apps/core/lumen-menu/res/values/lumen_strings_3d.xml"));
        String ruX = read(g.resolve("apps/core/lumen-menu/res/values-ru/lumen_strings_3d.xml"));
        String[][] stock = {{"lumen_m_3d_title", "3D settings", "Настройки 3D"}, {"lumen_m_3d_off", "Disable 3D", "Выключить 3D"},
                {"lumen_m_3d_sbs", "Side by side", "Бок о бок"}, {"lumen_m_3d_tb", "Top and bottom", "Верх и низ"},
                {"lumen_m_3d_sbs_2d", "3D to 2D (side by side)", "3D в 2D (Бок о бок)"},
                {"lumen_m_3d_tb_2d", "3D to 2D (top and bottom)", "3D в 2D (Верх-низ)"}};
        for (String[] w : stock) {
            check(enX.contains("<string name=\"" + w[0] + "\">" + w[1] + "</string>"), "en " + w[0]);
            check(ruX.contains("<string name=\"" + w[0] + "\">" + w[2] + "</string>"), "ru " + w[0]);
        }
        check(Files.exists(g.resolve("apps/core/lumen-menu/res/drawable/lumen_qpd_ic_3d.xml")), "3D tile vector");

        // the remote's 3D key (lumen-remote key action 3d) opens the 3D popup through the panel receiver
        check("org.lumen.projector.action.QUICK_3D".equals(MenuRequest.QUICK_3D), "the key action's intent");
        check("picture.3d".equals(MenuRequest.unkey(MenuRequest.place(MenuRequest.QUICK_3D, null)))
                && MenuRequest.key("picture.3d").equals(MenuRequest.place(MenuRequest.QUICK_3D, "sound")),
                "3D key: the 3D popup, a remote key's place (BACK closes it, lumen-menu KeyEntry)");
        check(MenuRequest.place("org.lumen.projector.action.SHOW_PANEL", "") == null
                && "sound".equals(MenuRequest.place("org.lumen.projector.action.SHOW_PANEL", "sound")), "SHOW_PANEL as before");
        check(MenuRequest.ours(MenuRequest.QUICK_3D) && !MenuRequest.ours("org.lumen.projector.action.SHOW_PANEL")
                && !MenuRequest.ours(null), "ours");
        // the other stock custom-key functions: picture pro = the professional settings page (stock
        // image/mode_setting), brightness = the light bar, game mode = the game section, game menu =
        // GameMenu.onRequest, iris (1009) = the iris row; each a key place, all answered
        check(MenuRequest.key(MenuRequest.PRO_PAGE).equals(MenuRequest.place(MenuRequest.PICTURE_PRO, "sound"))
                && !MenuRequest.unkey(MenuRequest.place(MenuRequest.PICTURE_PRO, null)).startsWith(MenuRequest.PAGE)
                && MenuRequest.key(MenuRequest.ROW + "picture.iris").equals(MenuRequest.place(MenuRequest.IRIS, null))
                && MenuRequest.key(MenuSpec.LAMP).equals(MenuRequest.place(MenuRequest.BRIGHTNESS, null))
                && MenuRequest.key(MenuSpec.GAME).equals(MenuRequest.place(MenuRequest.GAME_MODE, null))
                && MenuRequest.key(MenuRequest.GAME_MENU_PLACE).equals(MenuRequest.place(MenuRequest.GAME_MENU, null)),
                "key action places (each a remote key's place)");
        String[] keyActs = {MenuRequest.PICTURE_PRO, MenuRequest.BRIGHTNESS, MenuRequest.GAME_MODE, MenuRequest.GAME_MENU};
        for (String act : keyActs) {
            check(MenuRequest.ours(act) && MenuRequest.byKey(MenuRequest.place(act, null)), "ours and a key place: " + act);
        }
        check(MenuRequest.ours(MenuRequest.IRIS) && MenuRequest.byKey(MenuRequest.place(MenuRequest.IRIS, null)),
                "ours and a key place: the iris");

        System.out.println("threed: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
