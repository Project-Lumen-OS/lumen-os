# How to change something

Bugs and wishes go to the [issues](https://github.com/Project-Lumen-OS/lumen-os/issues), questions to [Discord](https://discord.gg/9sTYayZhs4). For a larger change open an issue first, so that nobody works in vain.

1. Fork the repository and make a branch from `main`.
2. Prepare the computer: `./gradlew doctor` says what it lacks ([docs/ENVIRONMENT.md](docs/ENVIRONMENT.md)). For the checks a JDK 21 and Git are enough. [docs/STRUCTURE.md](docs/STRUCTURE.md) shows where things are, [docs/TABLES.md](docs/TABLES.md) which file to edit.
3. Change it, with a test ([docs/TESTING.md](docs/TESTING.md)). A repaired bug gets a test that fails without the repair. What users notice gets a file in [changes](changes/README.md), and a page of `docs` that says something else now is corrected in the same commit.
4. Run `./gradlew check`. It takes up to ten minutes the first time on a fast computer, and then as long as your change needs.
5. Send a pull request.

## The pull request

One change for one reason. Write what is different for the user or the developer, how you have tested it, and on which projector if you have one. Say it too if you could not test something. A screenshot helps for everything that can be seen.

GitHub asks every pull request what your `./gradlew check` asks, as far as your change touches it, and two things more: the packages and the modules of Lumen Store ([docs/CI.md](docs/CI.md#what-a-pull-request-runs)). It has no access to a key, to our computers or to a release. The names there:

| check | what it asks |
|---|---|
| `tree` | `./gradlew guards`: no key, private address or file of a manufacturer, a licence for each file, one theme, every text in every language, every network address listed in `docs/privacy/endpoints.tsv`, no new permission for a camera or a microphone without its row, no dead path in a document, no module that knows one it must not know. And `:image-plan:check`: every model can still be planned. A changed plan in `image-plan/layer/plans` shows the reviewer which image gets what |
| `images` | `./gradlew :image-plan-test:check`: the programs that plan, pack and check an image, and the workflows that start them, with neutral files |
| `modules` | the tests of the modules that the change touches. Whether they notice code that is broken on purpose is asked every night (`./gradlew mutants`, `./gradlew plantedFaults`) |
| `apps` | every package can be built, if the change touches an app |
| `store-modules` | the modules of Lumen Store work with the change, if it touches something that they read. A merge does not wait for it. If they have to follow, the change is made [in both repositories](docs/STRUCTURE.md#the-modules-of-the-store) |

A change of the content of an image is not merged before somebody has seen it on a projector.

## Commits

Plain English, one line that says what changes, and below it why, if that is not clear by itself. Small commits, each of which passes the checks. Sign them with your own name and an address that may be public: GitHub gives everybody a `users.noreply.github.com` address.

A guard on your computer looks at each push for keys, firmware and private data before it leaves:

```sh
git config core.hooksPath .githooks
```

It takes a `users.noreply.github.com` address as the author of a commit, or one that has a commit here already ([docs/ENVIRONMENT.md](docs/ENVIRONMENT.md#a-push)).

## Texts

Users read every text on a television, in English, Russian and other languages. Write short and plain words. English is in `res/values`, each other language in `res/values-<locale>` with the same keys, and `guards` names a language that lacks one. If you do not speak it, translate as well as you can and name the language in the pull request. A text of the manufacturer is never copied.

## What never goes into the repository

* A key, a password or a token. One that was in a commit is no longer secret: replace it, it is not enough to delete it.
* Firmware of a manufacturer or a file out of it: apps, libraries, pictures, texts. Names, sizes and SHA-256 are fine.
* Built things: images, packages, libraries. What the build needs from outside is listed in `inputs.lock` with its address and licence.
* Private data: serial numbers, addresses of computers and networks, logs of a user, home directories.
* Files over 5 MB.

## Licence

The code of Lumen OS is under the [PolyForm Noncommercial License 1.0.0](LICENSE). Your contribution becomes a part of the project under this licence, and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) keeps your copyright line in its section of the contributors.

Code of somebody else keeps its own licence. Say in the pull request where it is from. Give its part a row in [LICENSES/parts.toml](LICENSES/parts.toml), then `./gradlew notices` writes the notices anew. `./gradlew guardSource` finds a file with a wrong header, and everything else that has no place in a public repository.
