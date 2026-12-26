// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.models

import org.junit.jupiter.api.assertThrows

// A small tree in memory: two models of one line, one that is only started live, and one without an image. No model and no code of it is real.

internal const val ONE = "devices/one001/model.toml"
internal const val TWO = "devices/two001/model.toml"
internal const val LIVE = "devices/live001/model.toml"
internal const val LINE = "vendors/v/lines/near/near.toml"
internal const val VENDOR = "vendors/v/v.toml"
internal const val PLAN = "image-plan/layer/plans/one001.tsv"

internal val sound: Map<String, String> = mapOf(
    ONE to """
        extends = 'vendors/v/lines/near'
        [facts]
        code = 'ONE001'
        name = 'Neutral One'
        id = 'one'
        slug = 'first'
        [device]
        models = '{code} ONE002 ONE003'
        model_names = 'ONE002:Neutral Other'
        product = 'Product_one'
        model_products = 'ONE002:Product_other'
        [image]
        epoch = '7'
        [release]
        decision = 'OPEN'
        install = [   # each pair has its line
            'ONE001 v1.0.1 live', 'ONE001 v1.0.2 dry',

            'ONE002 v1.0.1 refuse it was never sold with this stock',
            'ONE002 v1.0.2 live', 'ONE003 v1.0.1 live', 'ONE003 v1.0.2 live',
        ]
        starts = ['ONE002 v1.0.2 owner 01.02.2026, a neutral note', 'ONE001 v1.0.1 catalog 1, 1.0.0-beta1']
        candidates = ['1.0.1-beta1 10-NEUTRAL']
    """,
    TWO to """
        extends = 'vendors/v/lines/near'
        without = 'installer'
        [facts]
        code = 'TWO001'
        name = 'Neutral Two'
        id = 'two001'
        slug = 'second'
        [device]
        brand = 'other'
        vendor_firmware = 'v2.0.0'
        ota_engine = 'none'
        ota_wire_id = 'none'
        channel = 'none'
        ota_conf = ''
        [image]
        'word.OTADEV' = ''
        [catalog]
        certs = 'devices/two001/certs/ota.x509.pem'
        [release]
        decision = 'OUTSIDE_WAVE'
        install = ['TWO001 v2.0.0 refuse']
    """,
    LIVE to """
        extends = 'vendors/v'
        [facts]
        code = 'LIVE001'
        name = 'Neutral Live'
        id = 'live'
        slug = 'live'
        [device]
        abi = 'arm32'
        image_fs = 'ext4'
        hal_family = 'far'
        hal_transport = 'aidl'
        install_flow = 'live'
        ota_engine = 'none'
        ota_wire_id = 'none'
        channel = 'none'
        vendor_firmware = '1.1.1.1'
        [release]
        decision = 'LIVE_ONLY'
    """,
    "devices/none001/model.toml" to "extends = 'vendors/v/lines/near'\n[facts]\ncode = 'NONE001'\nname = 'Neutral None'\nid = 'none'\nslug = 'none'\n[device]\nimage = 'none'\n",
    "devices/notes/model.toml" to "[facts]\na = 'b'\n",
    LINE to """
        extends = 'vendors/v/hal-tables/bare'
        [device]
        family = 'neutral_family'
        abi = 'arm64'
        image_fs = 'erofs'
        hal_family = 'near'
        hal_transport = 'hidl'
        install_flow = 'live-install'
        ota_engine = 'update_engine'
        ota_conf = 'yes'
        channel = '{id}-nogms {id}-test'
        vendor_firmware = 'v1.0.1 v1.0.2'
        [installer]
        profile = '{slug}'
        certs = 'devices/{codename}/certs/ota.x509.pem devices/{codename}/certs/ota_next.x509.pem'
        [ota]
        wire_id = '{id}'
        [image]
        recipe = 'line'
        base = 'arm64'
        tag = '{TAGP}-{v}'
        epoch = '{bidepoch}'
        'word.TAGP' = '{slug}'
        'word.OTADEV' = '{id}'
        'word.MPROPF' = 'devices/{codename}/image/{codename}_{code}.txt'
    """,
    "vendors/v/lines/near/signal.tsv" to "near\n", "vendors/v/hal-tables/bare/signal.tsv" to "bare\n", "vendors/v/hal-tables/bare/source.tsv" to "bare\n",
    "vendors/v/hal-tables/bare/bare.toml" to "extends = 'vendors/v'\n[device]\nhal_calls = 'LumenProjector:vendors/v/calls.tsv LumenHome:vendors/v/calls.tsv'\nhal_banned = 'vendors/v/banned.tsv'\n[cast]\nmirror_4k = '1'\n",
    "vendors/v/calls.tsv" to "", "vendors/v/banned.tsv" to "",
    VENDOR to """
        [device]
        vendor = 'v'
        codename = '{codename}'
        name = '{name}'
        models = '{code}'
        platform = 'soc1'
        hardware = 'board1'
        vendor_sdk = '34'
        kernel = 'none'
        slots = 'ab-virtual'
        hal_calls = 'none'
        prop_namespace = 'ro.neutral'
        keys_dir = '{keys}/{codename}'
        installer_id = '{id}'
        ota_wire_id = '{id}'
        fastboot_product = 'board1'
        apps = 'LumenProjector LumenHome'
        [catalog]
        tag = '{slug}-{version}'
    """,
    "vendors/v/vendor.conf" to "# words\nname=V\nfamilies=near far\n",
    Models.FORMER to "# former name, model\nfar_neutral\ttwo001\n",
    PLAN to "layer-plan\t2\nmodel\tone001\nflag\tpub\nflag\tota\nword.TAGP\tfirst\nuuid\t{tag}\noperation\tby\tpath\tsource\tvalue\tmode\tuid\tgid\tlabel\n" +
        "file\t-\tetc/init/a.rc\tplatform/a.rc\t-\t0644\t0\t0\tx\nfile\t-\t/etc/made\tmade/b\t-\t0644\t0\t0\tx\nappend\t-\tetc/init/a.rc\tplatform/b.rc\t-\t-\t-\t-\t-\nedit\tpatch\tbuild.prop\tdevices/c.txt\t-\t-\t-\t-\t-\n",
).mapValues { (name, text) -> if (name.endsWith(".toml")) text.trimIndent() + "\n" else text }

/** The models of the small tree with these files changed, or taken away. */
internal fun models(vararg change: Pair<String, String?>): Models = (sound + change).let { all -> Models(all.keys.filter { it.startsWith("devices/") }.map { it.split('/')[1] }.distinct() + "_none", all::get) }

/** The file [name] with other texts in the place of some. */
internal fun edit(name: String, vararg change: Pair<String, String>): Pair<String, String> = name to change.fold(sound.getValue(name)) { text, (from, to) -> check(text.split(from).size == 2) { "$from in $name" }; text.replace(from, to) }

internal fun refusal(action: () -> Unit): String = assertThrows<IllegalArgumentException>(action).message.orEmpty()
