# lumen-voice

The voice of Lumen, once for everything that listens.

- `SpeechTurn` (plain Java): one turn of speaking, from the key going down to the text. The key ends it, not silence. A
  language is heard offline, else once online, and a missing language pack is found and fetched. The final text counts, else
  the last words that were shown. Every turn ends once.
- `SystemRecognizer`: the turn over Android's speech recogniser. It takes the one that the system names, else the next one that
  is installed, never Google's Assistant app. It asks for the microphone permission and writes no spoken words into the log.
- `MicKey`: the mic key of the remote, one rule for every projector app. A key receiver calls `MicKey.key` through its family.
- `Assistant`: the capsule over the picture (`OrbView`), what the projector does by itself (`Commands`, `AppMatcher`) and the
  answers (`Speaker`, `Chime`). Anything that it does not know becomes a search in Lumen Home. An app is opened through the child lock
  (`ParentalClient.door` of lumen-parental), as its tile in Lumen Home is.
- `VoiceHost`: what a projector app gives. Autofocus, keystone, the menu, the layer for the capsule and Lumen Home's search.
  `covered` says that the picture belongs to the eye protection or to an auto keystone: then the key does nothing, and what
  was said before is not carried out.
  `Assistant.install(app, host)` at its start is all that an app calls.
- `VoiceSettings`: the three rows of the menu (`voice.language`, `voice.speak`, `voice.key`). They are module rows of lumen-menu
  (`VoiceRows`), there while the projector has a recogniser.

Who takes it: the projector app of every XGIMI family as a module (Z9X, RS 20, T10, HB, Z6X, Play 6 and the MT9681 models);
its `AssistantHost` is the same in all of them. Lumen Home takes only the two files
`SpeechTurn` and `SystemRecognizer` for its search (`apps/home/app.layers`). A projector app without the module has no assistant:
its family answers the mic key with Lumen Home's search (JMGO).

What stays as it is on projectors in use: the preferences file `assistant` with `lang`, `speak_replies`, `gemini_key` and
`gemini_voice`.

The microphone listens only during a turn, and only a press starts one (`tools/privacy/mic_uses.tsv`).

Tests: `./gradlew :lumen-voice:check`.
