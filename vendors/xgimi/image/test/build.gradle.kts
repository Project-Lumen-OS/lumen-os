// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// :xgimi-image, the tests of the scripts, init files and stock facts that the images of XGIMI projectors share (vendors/xgimi/image): ./gradlew :xgimi-image:check
plugins { id("lumen.shell-test") }

scripts.reads("vendors/xgimi/image", "vendors/xgimi/trial.sh.in", "image-plan/layer/plans/g0058.tsv", "image-plan/layer/plans/g0113.tsv", "image-plan/layer/plans/g0130.tsv", "image-plan/layer/plans/g0147.tsv", "image-plan/bases/arm32/sources.tsv",
    "lineage/patches/bt", "devices/g0058", "devices/g0113/model.toml", "devices/g0130/model.toml", "devices/g0147/model.toml")
