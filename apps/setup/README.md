# Lumen Setup (org.lumen.setup)

The first start of a projector: remote, language, theme, network, Google account, picture, launcher, and a summary with the name. While it runs it is the HOME of the
projector. When it is done it turns itself off, and Lumen Home or the Android TV launcher takes over.

| class | what |
|---|---|
| `SetupActivity` | the only screen: its life cycle, the keys, the step on screen. It builds the steps in their order |
| `StepPath` | which step comes next and which one BACK leads to, plain Java. `Progress` counts them for "Step 3 of 8" |
| `SetupState` | what is stored: the step, the answers, the end. It is readable before the first unlock and survives a power cut |
| `steps/*Step` | one class for each step: what it shows and what an answer does. The base is `Step` |
| `UnitWatch` | what is found out in the background: the projector app (asked until it answers), the remote, Alice, the time zone |
| `steps/WifiJoin`, `steps/*Page` | joining one network, and the pages of the network step |
| `SetupFrame`, `ui/*` | what stands around the steps, and the views. They decide nothing |
| `net/NetMon`, `net/WifiAttempt`, `net/WifiUtil`, `net/ListState` | the networks: what is connected, one try to join, the list. The rules are plain Java |
| `Bridge` | the only way to the hardware: named calls to the projector app, which looks for the remote and drives autofocus and keystone |
| `Finisher` | the end, step by step: the home screen, the answer about the statistics, then the flags that the setup is over, all read back. While one of them is missing the wizard stays on and asks: once more, or on without it. A power cut in the middle is made good at the next start, by the projector app when HOME leads elsewhere already (`FirstSetupRescue`) |

The last step asks whether anonymous statistics may be sent. The projector app says what the switch shows and is asked until it answers, and where
nothing can be sent the question is not there. The setup itself stores the answer where every sender looks for it
([lumen-stats](../core/lumen-stats/README.md)), at the press and once more before the end. An answer that cannot be stored holds the end back, so nothing is sent. The end of the setup
is told to the projector app and to the updater, for whichever of them sends waits for it.

The setup asks the projector app for everything that moves or shines, so no limit and no motor rule is here.

`./gradlew :setup:check` has the rules, and the steps on a made-up projector.
