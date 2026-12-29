# lumen-voice

The voice of Lumen, once for everything that listens.

- `SpeechTurn` (plain Java): one turn of speaking, from the key going down to the text. The key ends it, not silence, and only
  words that nothing can follow end it before that ("louder", `Listener.settled`). A
  language is heard offline, else once online, and a missing language pack is found and fetched. The final text counts: the last word often comes
  only after the key has gone up. Without one it is the last words that were shown, but none that may go on: a number, "turn off the projector" ("in an hour"), "stop" ("the timer"). Lumen's own recogniser gets more time for it, it may still come into memory. Every turn ends once.
- `SystemRecognizer`: the turn over Android's speech recogniser. It takes the one that the system names, else the next one that
  is installed, never Google's Assistant app, and Lumen's own ([Lumen Speech](../../speech/README.md)) only where there is no other. It asks for the microphone permission and writes no spoken words into the log.
- `MicKey`: the mic key of the remote, one rule for every projector app. A key receiver calls `MicKey.key` through its family.
- `Commands` (plain Java): what the projector understands, in Russian and English: volume, light, picture and sound modes, inputs by number and by the
  name of the device, apps, playback with a jump by seconds, the sleep timer, sleep, focus, keystone, time, date, weather. `Spoken` brings numbers and HDMI
  to one writing. The measure: a command never does something else than what was said. Nothing, a search or an opened page is better than a wrong deed.
  - A time is read as a whole ("an hour and a half", "минут на двадцать") or not at all: then the sleep timer opens its page ("in a few minutes", "in one"), and a jump is none.
  - A sentence with "not" is never a command, and one with "in an hour" only for the timer.
  - `NearMiss` takes a usual command in which one word was misheard for that command. That word has to sound like the right one and must have no meaning of its own: `NearMiss.OWN` is the list of such words, and
    the words of the usual commands belong to it. A new command brings its words into that list. A word more or less is another sentence, and what fits two commands is none. Never for the sleep of the projector. After "turn on" the words may be the
    name of a film, so there only the end of a word may be different, and an app of that name goes first.
  - An HDMI input in a sentence that is not understood opens the list of the inputs. "Turn off the screensaver" and "turn off movie mode" open the place of the menu where that is chosen.
  - `SwappedWordsTest` exchanges, adds and drops the words of the usual sentences and checks that nothing is done that the words do not say.
- `MenuOrders` and `ProjectorDeeds`: a command about a row of the menu goes through `FeatureStore` with the checks of the menu, and what the capsule says is what was
  read after it. The eye protection can be turned on by voice, and only the menu turns it off.
- `Playback` names the film and jumps in it where the projector app may see the media sessions (`MEDIA_CONTENT_CONTROL`: Z9X, RS 20, T10, HB). Elsewhere a jump is the
  fast forward key of a remote.
- `Assistant`: the capsule over the picture (`OrbView`), what the projector does by itself and the
  answers (`Speaker`, `Chime`). Its rim takes the colors of the voice when the words so far are a command, though most of them are done only when the key goes up, and after a silence it shows an example. Anything that it does not know becomes a search in Lumen Home. An app is opened through the child lock
  (`ParentalClient.door` of lumen-parental), as its tile in Lumen Home is.
- `VoiceHost`: what a projector app gives. The values of the menu, autofocus, keystone, the sleep, the menu, the layer for the capsule and Lumen Home's search.
  `covered` says that the picture belongs to the eye protection or to an auto keystone: then the key does nothing, and what
  was said before is not carried out.
  `Assistant.install(app, host)` at its start is all that an app calls.
- `VoiceSettings`: the three rows of the menu (`voice.language`, `voice.speak`, `voice.key`). They are module rows of lumen-menu
  (`VoiceRows`), there while the projector has a recogniser.

Who takes it: the projector app of every family as a module (Z9X, RS 20, T10, HB, Z6X, Play 6, the MT9681 models and JMGO);
its `AssistantHost` is the same in all of them. Lumen Home takes only the two files
`SpeechTurn` and `SystemRecognizer` for its search (`apps/home/app.layers`).

What stays as it is on projectors in use: the preferences file `assistant` with `lang`, `speak_replies`, `gemini_key` and
`gemini_voice`.

The microphone listens only during a turn, and only a press starts one (`tools/privacy/mic_uses.tsv`).

Tests: `./gradlew :lumen-voice:check`.
