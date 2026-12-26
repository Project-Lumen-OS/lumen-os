# Signing the files of an image

The build makes unsigned images and never sees a private key. For a release it writes an **order**: the files that need another signature, each once,
and for each model a table with what happens to them. `sign_order.py` signs them on the computer that has the keys and gives back an **answer**
of the same form. The build puts the signed files into the image and asks each of them whether anything but its signature is different. Both
forms stand in the head of `sign_order.py`.

```sh
# on a build computer, once for a new version of these files or of the base
tools/sign/pack_signer.sh <base build>/out/host/linux-x86 <public AOSP module keys> signer.tar.xz

# on the computer with the keys. It needs a JDK 21, the build-tools 36.0.0 of Android, openssl, rsync and Python 3, no root and no checkout
tar xf signer.tar.xz
python3 lumen-signer/tools/sign/sign_job.py HOST:HANDOVER --work DIR --keys DIR --check     # shows and checks what is asked, signs nothing
python3 lumen-signer/tools/sign/sign_job.py HOST:HANDOVER --work DIR --keys DIR
```

`HANDOVER` is a folder of a build computer. Whoever needs a signature lays a question into it: an order, the digests of an update package, the sums and channel files of a release,
the lists of Lumen OS Live. The head of [handover.py](handover.py) has the form. **This computer is no runner and no build computer can call it.** `sign_job.py` opens the connection when a person starts
it, shows every question, signs with the key whose certificate the question names, and brings the answers. A question gets no key of another kind: the key of an update
signs no package, and the key of a package no update. The answer is proven over there with the public certificates. `sign_order.py ORDER SIGNED --keys DIR` signs one order alone.

`JAVA_HOME` and `BUILD_TOOLS` name the two tools, without them it is `~/tools/jdk-21` and `~/tools/build-tools-36.0.0`.

Which keys a model has is a row of [keys.tsv](keys.tsv), made by `./gradlew :image-plan:modelTables` of `keys_dir` in its `model.toml` and of
[signing.tsv](../../image-plan/layer/signing.tsv): the folder `KEYS` below `DIR`, the keys that its packages may get, and what becomes of its modules. An order for a model without a row is refused.

| what | which key |
|---|---|
| a package of Lumen OS, a package of the base with the AOSP certificate of a role | `DIR/KEYS/<role>`. All models but the Z9X change nothing but `platform` |
| a module, `modules` is `module` | the packages in it as above, and the module keeps the public AOSP keys that it has in the base |
| a module, `modules` is `changed` | the same, but a module with such a package gets keys of its own, `DIR/KEYS/apex/<module>` |
| a module, `modules` is `release` | every module gets keys of its own, `DIR/KEYS/apex/<module>` |

A key is `<name>.pk8` with `<name>.x509.pem`, the one of the payload of a module is `<module>.pem` with `<module>.avbpubkey`. The folders have the mode 700,
the private files 600.

The key of the film database lies here too, as `DIR/tmdb_key` in one line. Lumen Home comes without it, and gets it as its last entry `assets/tmdb_key` before it is signed. The build allows this one
file in this one package. An order for a release without that key is refused.

An order with the certificate of another key ends before the first signature. So does one with a file that it does not name. The program keeps
what it has signed in `~/.cache/lumen/sign-order`, so the files of a base are signed once for each model. An order for all models with the Z9X takes three to
four minutes on 20 threads, the same one again some seconds. It wants up to 7 GB of disk.

## Tests

| suite | what it asks |
|---|---|
| `./gradlew suite-release-signature` | a question of each small kind from `tools/release/signature.py` to `sign_job.py` and back, with throwaway keys, and what each side refuses |
| `./gradlew suite-sign-job-far` | the same over `rsync`: what comes over the line, and that nobody sees half an answer |
| `./gradlew suite-sign-order` | made-up packages and throwaway keys: the answer, what is not signed twice, what is refused |
| `./gradlew suite-sign-order-module` | a real module of a base with throwaway keys, compared with the original node by node by a reader of its own. The head of the test names the three variables that it needs |
| `./gradlew suite-sign-order-mutate` | whether these two notice code that is broken on purpose. The faults in the part for the modules are only asked when it is started by hand with the three variables |

## The other files here

`apexlib.py` knows what a module is made of. `key_files.py` asks a key pair whether it lies where it should and belongs together, also for the keys of the
updates in `release/ota`. `keymap.json` says which role takes the place of which public certificate of AOSP, `testcerts` has these certificates.
`gen_keys.sh` makes the keys of the Z9X, [gen_device_keys.sh](../devices/gen_device_keys.sh) those of every other model.
