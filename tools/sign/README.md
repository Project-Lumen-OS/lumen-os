# Signing the files of an image

The build makes unsigned images and never sees a private key. For a release it writes an **order**: the files that need another signature, each once,
and for each model a table with what happens to them ([README of image-plan](../../image-plan/README.md#signed-files)). The program in this folder signs them on the computer that has the keys and
gives back a table of the same form. The build puts the signed files into the image and asks each of them whether anything but its signature is different.

```sh
# on a build computer, once for a new version of this program, of a table of the models or of the base
./gradlew signerArchive -PbaseTools=<base build>/out/host/linux-x86 -PmoduleKeys=<public AOSP module keys>     # build/gradle/signer/signer.tar.gz

# on the computer with the keys. It needs a JDK 21, the build-tools 36.0.0 of Android and rsync, no root and no checkout
tar xf signer.tar.gz
java -jar lumen-signer/signer.jar lumen-handover:/ --work DIR --keys DIR --check     # shows and checks what is asked, signs nothing
java -jar lumen-signer/signer.jar lumen-handover:/ --work DIR --keys DIR
```

`lumen-handover:/` is a folder of a build computer, behind the key that [the watch](#the-watch) has too. A person takes the same way, because `rrsync` stands in front of the folder there and refuses a link that leads out
of it. With the usual login of a person (`HOST:FOLDER`) nothing stands in front, and rsync writes to wherever a link in the place of an answer leads. Whoever needs a signature lays a question into it: an order, the digests of an update package, the sums and channel files of a release,
the lists of Lumen OS Live, packages and lists of Lumen Store. [Handover.kt](src/main/kotlin/org/lumen/sign/Handover.kt) has the form, and both sides use it. **This computer is no runner and no build computer can call it.** The program opens the
connection when a person or its own [watch](#the-watch) starts it, shows every question, signs with the key whose certificate the question names, and brings the answers. A question gets no key of another kind: the key of an
update signs no package, and the key of a package no update. The answer is proven over there with the public certificates.

`BUILD_TOOLS` names the build-tools, without it they are in `~/tools/build-tools-36.0.0`. A new archive takes the place of the folder `lumen-signer` of the old one. Nothing else is kept in it.

Which keys a model has is a row of [keys.tsv](keys.tsv), made by `./gradlew :image-plan:modelTables` of its `model.toml` (`keys_dir`, brand and line) and of
[signing.tsv](../../image-plan/layer/signing.tsv): the folder `KEYS` below `DIR`, the keys that its packages may get, what becomes of its modules, and the words by which a run of the button names it. An order for a model without a row is refused.
Both tables are in the jar, and signing.tsv says too which certificate of AOSP gives way to which key.

| what | which key |
|---|---|
| a package of Lumen OS, a package of the base with the AOSP certificate of a role | `DIR/KEYS/<role>`. All models but the Z9X change nothing but `platform` |
| a module, `modules` is `module` | the packages in it as above, and the module keeps the public AOSP keys that it has in the base |
| a module, `modules` is `changed` | the same, but a module with such a package gets keys of its own, `DIR/KEYS/apex/<module>` |
| a module, `modules` is `release` | every module gets keys of its own, `DIR/KEYS/apex/<module>` |

| a package of a module for Lumen Store, and the two lists of the Store | the key of the modules, anywhere in `DIR` or one folder below it: it is known by its certificate, `keys/public/lumen-module.x509.pem`, which is in the jar |
| a Lumen Core for the Store | `DIR/KEYS/platform` of the model |

For the Store the program says by itself which key signs a package of which name ([StoreKeys.kt](src/main/kotlin/org/lumen/sign/StoreKeys.kt)): the key of the modules only `org.lumen.module.*` without the network control, and a platform key only the two names of Lumen Core. So a change on GitHub gives no key to another package.

A key is `<name>.pk8` with `<name>.x509.pem`, the one of the payload of a module is `<module>.pem` with `<module>.avbpubkey`. The folders have the mode 700,
the private files 600.

The key of the film database lies here too, as `DIR/tmdb_key` in one line. Lumen Home comes without it, and gets it as its last entry `assets/tmdb_key` before it is signed. The build allows this one
file in this one package. An order for a release without that key is refused.

An order with the certificate of another key ends before the first signature. So does one with a file that it does not name. The payload of a module is first rebuilt as it is, and has to come out byte for
byte as the base has it, before a signed package goes into it. At the end every signed file is held to the unsigned one by the same class that the build asks, [SignProof.kt](../../image-plan/src/packaging/kotlin/org/lumen/imageplan/packsign/SignProof.kt).
The program keeps what it has signed in `~/.cache/lumen/signer`, so the same order again takes some seconds. What nobody has asked for 60 days goes, and the folder may be deleted at any time.

## The watch

`signer.jar watch` is one look without a person. It signs only for a run of the button `release` on GitHub that the owner has pressed himself, that nobody else has started again, and that waits for exactly these files. That one press is enough for every signature of the release. [Proof.kt](src/main/kotlin/org/lumen/sign/Proof.kt)
says what it asks there, without a token: who has pressed, where and how, for which models and which kind of version, whether the job is at work, and whether `check` and, but for a trial, `thorough` are green for the commit. It gives no signature for another model or kind than the title of the run has. It cannot see whether the files are really what that commit gives: that is the word of the computer that has made them. A wrong question gets the reason in the place of an answer. For a press of the Store it reads `tools/release/store.toml` and the entry of each module at the approved commit, gets the lists that are out from the server and the release itself, and signs new ones only if they differ from them in nothing but this press ([StoreProof.kt](src/main/kotlin/org/lumen/sign/StoreProof.kt)). If GitHub or the server does not answer, it asks again later and refuses nothing. One that no run of the button asks is left for a person, and one that cannot be read over there is named once (`UNREAD`) and stops none of the others. The units in [watch](watch) start a look every minute, as the
person who has the keys and without root. The archive has them too.

Once, on this computer. It gets a key of its own for the build computer, which can do nothing there but copy files of the one folder:

```sh
ssh-keygen -t ed25519 -N '' -C lumen-signer -f ~/.ssh/lumen_handover      # prints nothing secret. The line of ~/.ssh/lumen_handover.pub goes to the build computer
cat >> ~/.ssh/config <<'END'
Host lumen-handover
    HostName <the build computer with the folder>
    User <the person there whose group the folder has>
    IdentityFile ~/.ssh/lumen_handover
    IdentitiesOnly yes
    BatchMode yes
    ConnectTimeout 20
END
```

On the build computer, in `~/.ssh/authorized_keys` of that person, one line. `rrsync` comes with rsync:

```
restrict,command="/usr/bin/rrsync /srv/lumen/handover" ssh-ed25519 AAAA... lumen-signer
```

That person has to have the group of the folder. If this computer reaches the other one only through a third, `ProxyJump` names that one, and the key gets a line there which lets it through:

```
restrict,port-forwarding,permitopen="<the next computer>:22",permitlisten="localhost:1",command="/bin/false" ssh-ed25519 AAAA... lumen-signer
```

It gets no shell and no files there, and one address behind it. `port-forwarding` alone would also let it open ports on that computer (`ssh -R`), and OpenSSH has no word for none in this place. So `permitlisten`
leaves it port 1 of the computer itself, where nothing listens.

Then, on this computer again, a look by hand, and the watch:

```sh
~/tools/jdk-21/bin/java -jar ~/tools/lumen-signer/signer.jar watch lumen-handover:/ --keys ~/.lumen-keys --work ~/.local/state/lumen-signer && echo good
systemctl --user link ~/tools/lumen-signer/watch/lumen-sign.service && systemctl --user enable --now ~/tools/lumen-signer/watch/lumen-sign.timer && loginctl enable-linger
```

`journalctl --user -u lumen-sign` has what it has signed and refused. A minute without news writes nothing. `systemctl --user disable --now lumen-sign.timer` turns it off. The service names the places of the
JDK, the build-tools, the archive and the keys. Whoever has them elsewhere changes them with `systemctl --user edit lumen-sign`.

It works on questions of one folder at a time, and so does a person: whoever starts signer.jar with the same `--work` while a look is going is told to come back in a minute. A new version of the jar takes the place of the old
one while nothing is signed. The jar has the tables of the models inside, and the login and number of whoever may press the button. So a new model needs a new jar, and a change on GitHub alone gives nobody a signature.

## The keys of a new model

They are made once, on the computer that has the others, when the model has its row in keys.tsv and the archive with it is installed:

```sh
java -jar lumen-signer/signer.jar new-keys g0111 --keys DIR --certs certs          # its packages, its updates and a spare one for the updates
java -jar lumen-signer/signer.jar new-keys g0058 --keys DIR --certs apex com.android.permission    # the keys of a module, for a model that gives its modules keys of their own
```

`certs` is what goes into `devices/<model>/certs`, `apex` into the folder `apex` there: certificates and public keys only. A key that exists is never made again. Whoever lost the platform key of a model could only start
anew on every projector, with all settings and apps gone. So keep two copies of the folder that are not on this computer.

## Tests

`./gradlew :signer:check` asks all of it with made-up packages, modules and questions and with keys that live as long as the test: what is signed, what is not signed twice, what is refused, and what comes over the line.
The payload of a module can only be rebuilt with the programs of a base build, so a person starts that test after a change:

```sh
LUMEN_APEX_TOOLS=<base build>/out/host/linux-x86 LUMEN_MODULE=<com.android.permission.capex of the base> ./gradlew :signer:test --tests '*RealModuleTest'
```

`testcerts` has the public certificates of AOSP that give way.
