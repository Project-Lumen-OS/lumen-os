# ci

The Kotlin behind the workflows: the plan of a run, what one job hands to the next, whose press opens a stage. How to use them is in [docs/CI.md](../../docs/CI.md).

| | |
|---|---|
| `forms/` | the two forms of a repository with runners, written there by `imageForms` |
| `step.sh`, `hosted.sh` | one Gradle call of a job, the settings of a fresh runner of GitHub |
| `bases.sh` | brings the Android bases of some images from the private repository into the store of a runner |
| `lumen.sh` | does the steps of a job that the owner has pressed the button for on the computers of the project: starts a form of the private repository, waits, starts again what has failed or has waited for a signature, shows the report. The only script that sees a secret |
| `known.sh` | which versions of each model are out |
| `checked.sh` | whether `check` of this commit ended well on `main`, and `thorough` for it, for a beta or a stable. The button waits for them with it |
| `signed.sh` | the signed files of the images of a beta or a stable, or the questions for them |
| `made.sh`, `approval.sh`, `before.sh` | what GitHub says about the run that made the images, about the run of the button and whoever has pressed it, and about the stages before and what they have kept |
| `release.sh` | the programs of a stage, behind the task `imageStage` |
| `seed.sh` | what `plan` leaves for the later jobs: the sources, the downloads of Gradle and the compiled build scripts. And the same of a stage of a release for the next ones |
| `shared.init.gradle.kts` | the caches of the workflows and the count of their tasks |
| `image-run.gradle.kts`, `local.gradle.kts` | the tasks of a run, and the rehearsal of the workflows on one's own computer |
| `private-words.tsv` | what looks like a private word in this repository and is none |

The tests of all this are in [../test](../test/kotlin/org/lumen/ci): what a run plans, hands over, lets in and refuses, a class for each subject, and `CheckWorkflowsTest`, which holds `check.yml` and `thorough.yml` to their rules.
