# What changes for users, one file per change

Whoever changes what users see adds a file `changes/<name>.md`: one or more lines `- ...` in plain English (which models, what changed, "Checked by tests,
not yet on a projector" where that is so). A file of its own never conflicts with the one of another branch, so nobody writes into
[CHANGELOG-next.md](../CHANGELOG-next.md) itself. When a later change makes a line untrue, that line is changed too.

The notes of a release are shorter, in Russian and English, and only about what is new for that model. They stand in [notes.toml](notes.toml), whose head says how.
Whoever adds a file here adds its note there, or a line in `[left_out]` with the reason.

```sh
./gradlew guardNotes                    # every file here is a list and has its note, both languages, and the room of the update screen (a part of guards)
./gradlew releaseNotes -Pmodel=g0111    # what the next release of a model tells its users
./gradlew releaseAfter                  # behind a wave: what everybody was told goes into CHANGELOG-next.md
```

`releaseAfter` asks GitHub what is out, moves the rows of [wave.tsv](../tools/release/wave.tsv) on, and takes the files and notes away that have nothing new for anybody any more. The run of the button
`release` does it by itself and leaves a branch with the link to its pull request ([docs/RELEASE.md](../docs/RELEASE.md#the-next-releases)). `./gradlew foldChanges` moves all files at once, whoever was told.
