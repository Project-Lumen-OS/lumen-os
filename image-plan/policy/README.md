# What no image may be

One policy for the images of all models. The build asks it of the finished tree of every image, and `release/ota/image_policy.py` asks it of the bytes of the finished image,
EROFS or ext4. The two programs share nothing but the tables here and their cases, so a mistake in one of them does not let an image through. No row of a recipe
starts the policy, so no recipe can lose it, and a new model has it from the first day.

Which file an image has, with which owner, mode and label, is no question of the policy. That is said by the [plan](../layer/FORMAT.md) of the model and by its review.

| file | rows |
| --- | --- |
| `rules.tsv` | `rule kind subject want write why`, see below |
| `exceptions.tsv` | `rule scope path match want reason`: what is right for some images all the same. The scope is `*`, `recipe:<name>` or `flag:<name>`, never a model. A row that no image needs is refused, so the table only shrinks |
| `packages.tsv` | `kind package why`: packages of Google and those that Lumen OS has given up. `*` stands for any part of a name |
| `device_files.tsv` | `kind what why`: the files of the manufacturers. `list` is a table of the checkout whose digests count, `sha256` one digest, `path` a place that no image has, `empty` a place that has to be empty. A new model with a list of its own needs a row here |
| `cases.tsv` | `case scope do path text want says`: trees with one fault and the rule that has to refuse it. `imagePolicyTest` and `release/ota/test/image_policy_test.py` ask them of every kind of image |
| `services.tsv` | `kind name place why`: what happens to every service of our init files, and to every command that init runs by itself, when the memory gets short. No part of the policy: `modelRules` asks it of the plans, see `ServiceRules.kt` |

The tables are UTF-8 with tabs, a kind and the version 1 in the first line, then the names of the columns. `-` is an empty cell.

## The kinds of rules

| kind | what it asks |
| --- | --- |
| `state` | the product file says `subject`, and every line about it in every property file says `want`. With `write` the build puts that there itself, whatever the recipe has left |
| `value` | who says `subject` says `want` |
| `version` | the line of `subject` that is in force is made of `ro.lumen.version`: `{version}`, `{code}` (1.0.12-beta3 is 1001203) or `{number}` (10012) |
| `no-key` `no-line` | no property file has such a key, or such a line written as `key=value` |
| `no-import` | no property file reads another one |
| `no-set` | no init file and no script sets a property of these rules. An exception names the file, the line above the command and what it sets |
| `no-name` | nothing in the image has such a name, no file, link or directory |
| `no-text` | no file below an `etc` directory has such a text |
| `no-package` | no app has such a package name, by the table that `subject` names |
| `no-file` | no file of a manufacturer, by the table that `subject` names |

## How init reads the property files

It decides what a rule has to ask. The sources are `init/property_service.cpp` and the adb daemon of Android 14.

* The order is `system/build.prop`, `system_ext`, the files of the device, then `product`. The product file is the last one, and the only one of ours that stands above those of the device, which say `ro.adb.secure=0`.
* The last line of a key wins, inside of a file and between files, also for a key with `ro.` in front. Blanks around a key and a value do not count.
* `ro.adb.secure` that nobody says means that adb asks for no key. With 0 LineageOS also switches USB debugging on by itself.
* `persist.sys.usb.config` in an image is only the first value. What a user has chosen is in `/data` and wins, also after an update.
* The adb daemon opens a port by `service.adb.listen_addrs` too, and without a USB port of its own it listens even if no property names a port. Nobody can see that in an image. So the question for the key is the rule that counts.
* An image never says `service.adb.tcp.port=-1` for closed: `lumen_adb_net.rc` would take it for the choice of the user.

## What is said

Both programs write the same line for the same fault, and all faults at once:

    POLICY adb-key g0130 1.0.10-beta42 /system/system_ext/etc/build.prop:17 "ro.adb.secure=0", wanted 1: adb asks for the key of a computer. ... (image-plan/policy/rules.tsv line 3)

```sh
./gradlew :image-plan:imagePolicyTest                              # the tables, the cases, and the property files of every recipe on an open base
./gradlew matrixStage -Pall                                        # the finished tree of every model, needs the bases
python3 -B release/ota/image_policy.py --model g0130 system.img    # one finished image
```
