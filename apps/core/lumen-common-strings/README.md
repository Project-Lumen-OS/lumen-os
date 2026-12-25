# lumen-common-strings

The shared string module of Lumen: every text that two places show (two apps, an app and a core module, two keys of
one module) is defined here once, in English and all 17 locales (`res/values*/lumen_strings.xml`, keys `lumen_*`).

A translation lives beside its English text, here and in every app and module: `res/values/FILE.xml` is the English,
`res/values-<locale>/FILE.xml` the same names in that language. There is no other copy and no generator: edit these files.

Every other place keeps its own key, so its code and layouts do not change, as an alias in `res/values/` only:
`<string name="section_focus">@string/lumen_focus</string>`. Its recipe names `module lumen-common-strings`, a core
module that holds an alias names it in `depends=`.

- `python3 tools/i18n/texts.py` (a row of tools/suites.tsv): every text of every app and module is there in all 17
  locales with the same placeholders and the right plural forms, and every alias names a text. The few folders with
  fewer languages stand in its list, with the reason.
- `python3 tools/i18n/share.py check` (a row of tools/suites.tsv): fails when one English text is
  defined in two places, unless `known_dups.tsv` names exactly those places with the reason (translations that
  differ, an app with English and Russian only, an app built without a recipe). The list only shrinks.
- `python3 tools/i18n/share.py apply`: folds every set of places with the same English and the same translation in
  all 17 locales into this module, writes the aliases, the recipes and `depends=`; then
  `python3 tools/i18n/share.py known`.

A new text: if it exists here (same English AND the same meaning), alias it; never add a second copy to an app.
