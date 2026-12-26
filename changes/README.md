# What changes for users, one file per change

Whoever changes what users see adds a file `changes/<name>.md`: one or more lines `- ...` in plain English (which models, what changed, "Checked by tests,
not yet on a projector" where that is so). A file of its own never conflicts with the one of another branch, so nobody writes into
[CHANGELOG-next.md](../CHANGELOG-next.md) itself. When a later change makes a line untrue, that line is changed too.

The notes of a release are shorter, in Russian and English, and only about what is new for that model. They stand in [notes.toml](notes.toml), whose head says how.
Whoever adds a file here adds its note there, or a line in `[left_out]` with the reason.

```sh
python3 -B tools/release/changes.py check     # every file here is a list
python3 -B tools/release/notes.py check       # every file here has its note, both languages, and the room of the update screen
python3 -B tools/release/changes.py show      # everything that the next release brings, the newest first
python3 -B tools/release/changes.py fold      # after a release: moves all files into CHANGELOG-next.md and deletes them
```

Nothing starts `fold` by itself. Somebody does it once the betas of a wave are out, enters them as `last` and `day` in [wave.tsv](../tools/release/wave.tsv),
and takes the notes of the folded files out of `notes.toml`.
