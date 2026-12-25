# ci

The Kotlin behind the workflows: the plan of a run, what one job hands to the next, the queue of the releases, the approvals. How to use them is in [docs/CI.md](../../docs/CI.md).

| | |
|---|---|
| `forms/` | the two forms of a repository with runners, written there by `imageForms` |
| `step.sh`, `hosted.sh` | one Gradle call of a job, the settings of a fresh runner of GitHub |
| `bases.sh` | brings the Android base of an image from the private repository into the store of a runner |
| `lumen.sh` | starts a form of the private repository, waits and shows its report. The only script that sees a secret |
| `made.sh`, `approval.sh`, `before.sh` | what GitHub says about the run that made the images, about an approval, and about the stages before |
| `seed.sh` | the downloads of Gradle for a job with an empty home |
| `shared.init.gradle.kts` | the caches of the workflows and the count of their tasks |
| `suite-cases.tsv` | every suite with its cases. A case that is gone or new is a failure |
| `live-starts.tsv`, `live-published.tsv`, `stable-admitted.tsv` | what Lumen Live may start, what its catalogue offers, which pairs may become stable |

`ciFast` and `ciPublicClone` are two names of one check: everything that `check` asks, without kept answers, and two checks on control trees. A repeat needs a new `-PtreeRun` or none. `CASE synthetic` lines are planted faults and say nothing about a model.
