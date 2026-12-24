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

## The local laboratory of Lumen Live

On synthetic data, without a network, and never in a workflow. It needs a new private directory (0700, name `lumen-test-…`) outside of the checkout on a temporary volume. The keys in it are for practice only.

1. `:image-plan:ciRecovery` repeats interrupted work in processes of its own, `:image-plan:ciLiveTests -PlabCommit=<SHA>` runs the whole chain.
2. `:image-plan:ciSandbox -PlabDir=<directory> -PlabTag=h0063-beta25 -PlabStock=v1.3.38 -PlabCommit=<SHA>` makes one synthetic release and brings the catalogue up to it. `liveCatalogSync -PlabTag=…` repeats one, `recoverLive` looks for all that were missed.

An operation with an unknown result is never repeated by itself. No real application, catalogue or publication takes part.
