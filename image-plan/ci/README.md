# ci

The Kotlin behind the workflows: the plan of a run, what one job hands to the next, the approvals. How to use them is in [docs/CI.md](../../docs/CI.md).

| | |
|---|---|
| `forms/` | the two forms of a repository with runners, written there by `imageForms` |
| `step.sh`, `hosted.sh` | one Gradle call of a job, the settings of a fresh runner of GitHub |
| `bases.sh` | brings the Android bases of some images from the private repository into the store of a runner |
| `lumen.sh` | does the steps of an approved job on the computers of the project: starts a form of the private repository, waits, starts again what has failed or has waited for a signature, shows the report. The only script that sees a secret |
| `known.sh` | which versions of each model are out |
| `checked.sh` | whether `check` of this commit ended well on `main`, and `thorough` for it, for a beta or a stable |
| `src/org/lumen/ci/imagerun/cases/` | the cases of `imageRunTest`, a file for each subject |
| `signed.sh` | the signed files of the images of a beta or a stable, or the questions for them |
| `made.sh`, `approval.sh`, `before.sh` | what GitHub says about the run that made the images, about an approval, and about the stages before |
| `release.sh` | the programs of a stage, behind the task `imageStage` |
| `seed.sh` | what `plan` leaves for the later jobs: the sources, the downloads of Gradle and the compiled build scripts |
| `shared.init.gradle.kts` | the caches of the workflows and the count of their tasks |
| `image-run.gradle.kts`, `local.gradle.kts` | the tasks of a run, and the checks and the rehearsal of the workflows on one's own computer |
| `private-words.tsv` | what looks like a private word in this repository and is none |
| `live-starts.tsv`, `stable-admitted.tsv` | what Lumen Live may start, which models may become stable. What its lists really offer now nobody writes down, `releaseOffers` asks |

`ciFast` is what GitHub asks of image-plan: everything that `check` asks, and two checks on control trees. A repeat needs a new `-PtreeRun` or none. `CASE synthetic` lines are planted faults and say nothing about a model.
