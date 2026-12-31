# Lumen Store (org.lumen.store)

Installs and updates the modules of Lumen Core, the apps of Lumen and Lumen Core itself. Nothing is installed before the user has confirmed it.

| class | what |
|---|---|
| `Engine` | holds the state that the screens show, and does the work on one thread: reads the catalog, loads a file, checks it, installs it. A download can be cancelled until Android has the file, and one that was interrupted goes on with the next press |
| `SignedCatalog`, `CatalogSig` | which catalog is believed: signed with the key of the modules and not older than the last one |
| `Catalog` | the catalog as data. Its formats are described there |
| `Access`, `CoreUpdate`, `Entitlement` | who may have what: the model, the version of Lumen OS and of Lumen Core, the signer. Plain Java, the program that checks the catalog before it is published uses the same classes |
| `StoreNet` | every request goes out here, a file through `lumen-download`, and none while "No contact with Lumen servers" is on |
| `StoreDates`, `Released` | when the newest version of each entry came out, for its card and its page. The server is asked once for each package, behind the list, and the day decides nothing |
| `Stick` | the folder `lumen-store` of a USB stick, for a projector without the internet: `catalog.json`, `catalog.json.sig` and the packages, each under the name that it has on the server. The list of the server wins, else the one of the stick is shown and the screen says so. The same checks as for the server, and no entitled build |
| `Room` | whether the projector has the room for a file, asked before it is copied from a stick or loaded |
| `Installer`, `InstallReceiver`, `Restart` | the sessions of Android's package installer, their results, the restart that an update of Lumen Core waits for |
| `UpdateJob`, `BootReceiver` | once a day the catalog again, to say that something is new. It installs nothing |
| `Card`, `Shelf`, `Actions`, `Steps`, `ShelfFocus` | what the screens say and offer and where the focus goes, plain Java |
| `StoreActivity`, `ShowcaseView`, `DetailView`, `CardView`, `PassportView` | what is drawn. They ask the classes above and decide nothing |

How a module, a new Lumen Core or a step back comes into the catalog: [docs/CI.md](../../docs/CI.md#the-store).

`./gradlew :store:check` has the rules, the catalog and an installation from the catalog to the installer.
