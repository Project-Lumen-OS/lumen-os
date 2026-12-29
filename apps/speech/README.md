# Lumen Speech (org.lumen.speech)

A speech recogniser that runs on the projector, for images without the one of Google. It is a `RecognitionService` of Android, so the voice assistant
(`lumen-voice`), the search of Lumen Home, the keyboard and any other app use it through the calls that they had before. An app of Lumen Store, in no image: the package has 46 MB,
and a language is downloaded once, when somebody says yes to it.

| class | what |
|---|---|
| `SpeechService` | Android's door: one thread for the microphone from the first moment, one for the recogniser, so nothing is lost while it is loaded. It leaves the memory a minute after the last turn on a projector with less than 2 GB, else after five |
| `Turn` | one turn of speaking, plain Java: the words so far, the level, the end by silence |
| `Hints` | words that an app calls likely (`EXTRA_BIASING_STRINGS`), in the letters of the language. The assistant sends its commands and the names of the apps |
| `Language`, `Pack`, `Packs` | which languages there are, each file with its address at one commit, its size and its SHA-256, and the download. Only a pack whose every file was checked is ever loaded |
| `LanguageActivity` | the cards: the question before a download with its size, the microphone, the progress, the way to delete a language |
| `Engine`, `com.k2fsa.sherpa.onnx` | the library of sherpa-onnx. It finds the classes and fields of that package by their names, so those stay as they are |

## Which recogniser takes the word

`SpeechTurn.recognizer` of lumen-voice decides: the one that the system names, else another one that is installed, and Lumen's only when there is no other. `SystemRecognizer` writes Lumen's into
the setting `voice_recognition_service` as long as nothing else stands there, because the keyboard and other apps ask Android for that one.

## Where a language comes from

First from our copy, a release `speech-packs-1` of this repository with the files `ru-encoder.onnx`, `en-tokens.txt` and so on (`Pack.addresses`), then from the place where the makers give the
models out. The copy is there because the servers behind that place gave one of our computers in Russia 12 KB and then nothing more, while GitHub gave it 23 MB in a second. Both are held to the
same SHA-256. The switch "No contact with Lumen servers" stops the copy. A pack never changes under its name: other files are a release `speech-packs-2` and a new version of the app.

## Why this one

| | sherpa-onnx, streaming zipformer | Vosk 0.3 (Kaldi) |
|---|---|---|
| licence of the library and of the Russian and English models | Apache-2.0 | Apache-2.0 |
| download, Russian and English | 28 MB, 73 MB | 45 MB, 40 MB |
| memory of the process, Russian and English | 97 MB, 145 MB | 222 MB, 178 MB |
| time of one core for a second of speech, Russian | 0.03 to 0.04 s | 0.22 to 0.32 s |
| whole sentences right, Russian, clean and with noise, of 99 | 66 and 65 with hints, 49 and 52 without | 47 and 52 |
| the same in English, of 58 | 42 and 43 with hints, 36 and 34 without | 47 and 42 |

Measured on 2026-12-29 on a computer (Core i9-12900K, one core): 33 Russian sentences by three synthetic voices and 29 English ones by two, commands and searches, clean and with noise 15 dB below the voice.
Of the Russian ones the assistant did the right thing 79 and 76 times of 99, of the English ones 45 and 45 times of 58, because it takes what is almost a command for the command.
**What nobody has measured yet:** a real voice through the remote, and the speed on a projector. The memory is that of the program of sherpa-onnx on a computer.

The library is the one that its makers have compiled (`speech-sherpa-onnx` in `inputs.lock`), with ONNX Runtime inside. `NOTICE` says what it is made of. Since version 2 it has nothing under the GPL.

## Tests

`./gradlew :speech:check` has the turn, the download over a server that cuts, lies and stops, and the cards. `./gradlew app -Papp=LumenSpeech` makes the package.
To add a language: a line in `Language`, its row in `NOTICE` and `assets/licenses/NOTICE.txt`, its code in `SpeechTurn.OWN_LANGUAGES` of lumen-voice, so that the search of
Lumen Home names this app to somebody who speaks it, and sentences for `Commands` of lumen-voice, if the assistant shall understand it.
