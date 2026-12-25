# lumen-common-strings

The shared string module of Lumen: every text that two places show (two apps, an app and a core module, two keys of
one module) is defined here once, in English and all 17 locales (`res/values*/lumen_strings.xml`, keys `lumen_*`).

A translation lives beside its English text, here and in every app and module: `res/values/FILE.xml` is the English,
`res/values-<locale>/FILE.xml` the same names in that language. There is no other copy and no generator: edit these files.

Every other place keeps its own key, so its code and layouts do not change, as an alias in `res/values/` only:
`<string name="section_focus">@string/lumen_focus</string>`. Its recipe names `module lumen-common-strings`, a core
module that holds an alias names it in `depends=`.

`./gradlew :kt:guardTexts`, a part of `./gradlew guards`, asks about every text of every app and module:

- it is there in all 17 languages, with the same placeholders and the plural forms of the language, and every alias names a text;
- it is written like the others: American spelling, one capital in a label, no long dash, no word of the machinery behind an installation
  (`tools/i18n/names.txt` and `tools/i18n/rules.tsv` have the words);
- it does not stand twice with the same translations. The same English with another translation is another text. `tools/kt/kt texts list` shows
  those, for somebody who wants to agree on one.

A new text: if it exists here (same English AND the same meaning), alias it; never add a second copy to an app.
