// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;
import org.lumen.testkit.AppTexts;

/** The words of the installer, in each of its languages: people read them before their projector is erased. */
public final class InstallerTextsTest {
    static final File RES = new File(System.getProperty("installer.res")), SHARED = new File(System.getProperty("shared.res"));
    /** The words of the engine for what a person need not know, in the languages of the app. */
    private static final Pattern ENGINE = Pattern.compile("\\b(DSU|GSI|AVB|BCB|LP|vbmeta|slots?|gsid|root|fastboot|misc|image|flags?|footer|checksum|sha-?256)\\b"
            + "|gsi_tool|hash ?tree|boot ?loader|\\bdm-|partition|partici[oó]n|partizion|parti[çc][ãa]o|partycj|bölüm"
            + "|слот|раздел|раздзел|розділ|загрузчик|контрольн|х[еэ]ш|\\bрут\\b|образ|分区|分割區|パーティション|파티션|スロット|插槽|슬롯",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern NOT_PLAIN = Pattern.compile("[;\uFF1B\u2013\u2014]");

    static List<String> languages() { return AppTexts.languages(RES, "strings.xml"); }

    static Map<String, String> texts(String language) throws Exception { return AppTexts.shown(language, SHARED, RES); }

    private static List<String> found(Pattern p, String language) throws Exception {
        List<String> out = new ArrayList<>();
        for (File f : new File(RES, language.isEmpty() ? "values" : "values-" + language).listFiles()) {
            for (Map.Entry<String, String> e : AppTexts.of(RES, f.getName(), language).entrySet()) {
                Matcher m = p.matcher(e.getValue());
                if (!e.getValue().startsWith("@") && m.find()) out.add(language + " " + e.getKey() + ": " + m.group() + " in " + e.getValue());
            }
        }
        return out;
    }

    @Test
    public void plainWordsInEveryLanguage() throws Exception {
        assertThat(languages()).hasSize(18);
        List<String> bad = new ArrayList<>();
        for (String language : languages()) {
            bad.addAll(found(ENGINE, language));
            bad.addAll(found(NOT_PLAIN, language));
        }
        assertThat(bad).isEmpty();
    }

    /** The step on screen is the step the engine names: without a text the progress screen would be silent for minutes. */
    @Test
    public void everyStepOfTheEngineHasItsText() throws Exception {
        for (String step : Engine.STEPS) assertWithMessage(step).that(texts("").get("step_" + step)).isNotEmpty();
    }

    /** A button or a menu row that a text sends people to is called as it is called there. */
    @Test
    public void aTextNamesButtonsAndRowsAsTheyAreCalled() throws Exception {
        for (String language : languages()) {
            Map<String, String> t = texts(language);
            String report = AppTexts.shown(language, SHARED, new File(System.getProperty("report.res"))).get("lumen_report_title");
            for (String key : new String[] {"done_body", "done_body_single"}) names(language, t, key, t.get("btn_restart"));
            names(language, t, "chk_eye", t.get("lumen_eye_protection"));
            for (String key : new String[] {"chk_super", "chk_super_room"}) names(language, t, key, t.get("lumen_all_settings"), t.get("lumen_general"), report);
        }
    }

    private static void names(String language, Map<String, String> t, String key, String... names) {
        String text = t.get(key).replace('\u2019', '\'');
        for (String name : names) assertWithMessage(language + " " + key).that(text).contains(name.replace('\u2019', '\''));
    }
}
