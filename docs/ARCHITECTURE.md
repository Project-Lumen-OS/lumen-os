# How Lumen OS is built up

One page: the parts, who owns what, and the way from a source file to a projector. [STRUCTURE.md](STRUCTURE.md) says in which folder a thing is.

```mermaid
flowchart TB
    subgraph unit["On a projector"]
        modules["Modules of Lumen Store<br/>on the SDK lumen-module-api"]
        apps["Home, Setup, Files, Store, Updater,<br/>inputs, Miracast, keyboard"]
        subgraph app["The projector app"]
            core["Lumen Core<br/>lends to modules, takes back"]
            menu["Menu, keys, light, picture, geometry<br/>the same for every maker"]
            adapter["One adapter for each vendor interface<br/>hidl-gmpf, aidl-gmpf, play6-hidl, mt9681-aidl, jmgo-hidl"]
        end
        base["Android base<br/>LineageOS 21 with our patches"]
        vendor["Kernel and vendor partition of the maker"]
    end
    subgraph tree["In this repository"]
        sources["apps, vendors, platform<br/>the sources"]
        models["devices and the families in vendors<br/>what a model is, as data"]
        plan["image-plan<br/>recipes, the reviewed plan of each model"]
    end
    subgraph way["From a commit to a user"]
        check["check, on GitHub<br/>tests and guards"]
        image["image, on our computers<br/>one image for each model"]
        keys["The computer with the keys<br/>nobody can call it"]
        release["release<br/>GitHub, updates, Lumen OS Live"]
    end
    modules --> core
    apps --> menu
    core --> menu --> adapter --> vendor
    apps --> base --> vendor
    sources --> plan
    models --> plan
    plan --> check --> image --> release
    image <-- "files and signatures" --> keys
    release --> unit
```

## On a projector

| layer | what it does | where |
|---|---|---|
| **Modules of the Store** | An algorithm, a page or a row more in the menu. A module is a plain app without a right of its own to the hardware. It comes and goes without a new image | [lumen-modules](https://github.com/Project-Lumen-OS/lumen-modules) |
| **Apps** | What people see beside the menu. One package for all models where the hardware makes no difference | `apps` |
| **Lumen Core** | The door for the modules. It lends them the light, the frames, the sound format and more, keeps the limits, and puts everything back when a module ends or dies. The Store can bring a newer one | [LUMEN_CORE_API.md](architecture/LUMEN_CORE_API.md) |
| **Menu and parts** | The rules that are the same for every maker. They ask the adapter through an interface and name no model | [LumenProjector](../apps/LumenProjector/README.md), [lumen-menu](../apps/core/lumen-menu/README.md) |
| **Adapter** | The calls of one vendor interface, in one class that sends and from one list of calls that somebody has read in the stock | [the table below](#the-adapters) |
| **Android base** | One of three builds of LineageOS 21, by the kind of vendor partition | [BASE.md](BASE.md) |
| **The maker's part** | Lumen OS keeps the kernel and the vendor partition that are there | |

Beside the projector app two apps speak to the vendor: the [eye protection](../vendors/xgimi/apps/eyeguard/README.md) of the MT9681, so that it stands when the menu does not, and the
[installer](../vendors/xgimi/apps/live-installer/README.md) inside of Lumen OS Live.

### The adapters

| adapter | projectors | how it speaks |
|---|---|---|
| `hidl-gmpf` | XGIMI Z9X, RS 20, T10 | HIDL |
| `aidl-gmpf` | XGIMI Z9X HB | AIDL |
| `play6-hidl` | XGIMI Play 6 | HIDL |
| `mt9681-aidl` | XGIMI X50, TITAN, RS30, MIRA and AURA, Dangbei S9 Ultra Max | AIDL |
| `jmgo-hidl` | JMGO N5S Ultra Max | HIDL, and the TV service of the chip over AIDL |

The first three share what is the same in the service of XGIMI ([vendors/xgimi/hal](../vendors/xgimi/hal/README.md)). A new model with one of these interfaces is data and no code ([ADD_A_MODEL.md](ADD_A_MODEL.md)).

### Who may know whom

```mermaid
flowchart LR
    adapters["Adapters<br/>vendors/*/hal"] --> projector["The projector app and its parts<br/>apps/LumenProjector"]
    adapters --> vmods["Modules of a maker<br/>vendors/*/modules"]
    projector --> shared["Shared modules<br/>apps/core"]
    vmods --> shared
    apps2["Other apps<br/>apps/*"] --> shared
    vapps["Apps of a maker<br/>vendors/*/apps"] --> vmods
    shared --> look["lumen-panel, lumen-ui<br/>windows and look, no feature"]
```

An arrow means "names its types". There is no way back and no circle: what a shared module needs from the hardware is an interface that the adapter brings. The rules stand in one file,
[tools/kt/architecture.toml](../tools/kt/architecture.toml), and `./gradlew :kt:guardArchitecture` reads the types that every class names and holds them to it.

## Rules that hold it together

| rule | what keeps it |
|---|---|
| **A value has one owner.** The menu, a key, a module and the network ask `FeatureStore`. It shows what was read from the hardware and not what was pressed, and an answer that comes too late counts for nothing. A value that is not known is never replaced by a likely one: [every value with its owner](STATE.md) | [lumen-menu](../apps/core/lumen-menu/README.md#one-change-from-the-key-to-the-hardware), `FeatureStoreOrdersTest` |
| **A model is data.** `model.toml` says only what differs from its family, and every table about models is made of it | `./gradlew guards` |
| **Shared code asks for a property, never for a model or a maker** | `./gradlew :kt:guardArchitecture`. `./gradlew :image-plan:isolation` refuses a part that a model does not need, and one that it lacks |
| **No call goes out that nobody has read** in the stock of that projector | `./gradlew :image-plan:appRules`, and on the projector the version and the checksum of the vendor's interface before the first call |
| **A protection stays whole.** What guards over the heat is the vendor's service or, where the stock had an app for it, a guard of Lumen with the numbers of that app. The end of a projector that is too hot is one for all of them: [who guards what](STATE.md#who-guards-over-the-heat) | `HeatEndTest`, and `HeatQuestions` on every adapter |
| **An image is what a person has reviewed.** Its plan is a text, and a release differs in nothing from it | [how a review works](../image-plan/README.md#how-a-review-works) |
| **The same commit gives the same bytes**, so a result can be kept, compared and proven. An image is made in one task and compared node by node before anybody sees it, and it is made again if anything that decides it has changed | [CACHE.md](CACHE.md), [image-plan/CACHE.md](../image-plan/CACHE.md) |
| **No build sees a key.** The files go to the computer that has them, and the build proves what comes back | [CI.md](CI.md#signatures) |
| **GitHub Releases say what is out.** The channels and the lists of Lumen OS Live follow from them | [RELEASE.md](RELEASE.md#what-users-really-get) |

## From a commit to a user

1. A pull request runs `check`: guards, the plan of every model, the tests that the change touches, and all packages if it touches an app, but no image. `main` is asked everything, and for each merge and every night `thorough` asks it anew, with code that is broken on purpose.
2. The owner presses the button `release` once, with the models, the kind and the way of delivery. For a beta or a stable it waits for a green `check` and a green `thorough` of this commit. Our computers make the packages once and then the images, about four in a job.
3. The computer with the keys looks for questions by itself, asks GitHub whether the owner has pressed the button for exactly these, and signs.
4. The finished images go to GitHub, into the update channels and into the lists of Lumen OS Live. Then the run asks all of these places what a user gets, and lays the change for the next betas ready.

[CI.md](CI.md) has the workflows, [RELEASE.md](RELEASE.md) the kinds of a build and the same steps by hand. A module of the Store has a way of its own, in lumen-modules, and needs no image.
