# Lumen Core API reference (generated)

Generated from `apps/core/lumen-module-api/src/org/lumen/moduleapi/CoreProtocol.java` and the `caps` answer of
Core's own capabilities by `apps/core/lumen-core/test/java/org/lumen/core/CoreApiTest.java`; do not edit by
hand. The design and the family capabilities: `docs/architecture/LUMEN_CORE_API.md`.

API level 20, oldest level answered 1.

## Operations

| constant | value |
|---|---|
| `OP_CAPS` | `caps` |
| `OP_FEATURES` | `features` |
| `OP_INFO` | `info` |
| `OP_OPEN` | `open` |
| `OP_READ` | `read` |
| `OP_RUN` | `run` |
| `OP_SET` | `set` |

## Capabilities

| constant | value |
|---|---|
| `CAP_CEC` | `cec` |
| `CAP_COLOR_SPACE` | `colorspace` |
| `CAP_CONTROL` | `control` |
| `CAP_DBLE` | `dble` |
| `CAP_DV_BLACK` | `dv_black` |
| `CAP_EDID` | `edid` |
| `CAP_EVENTS` | `events` |
| `CAP_FAN` | `fan` |
| `CAP_FRAMES` | `frames` |
| `CAP_GLASSES` | `glasses` |
| `CAP_HDMI_AUDIO` | `hdmi_audio` |
| `CAP_HDMI_DV` | `hdmi_dv` |
| `CAP_HUD` | `hud` |
| `CAP_KMOD` | `kmod` |
| `CAP_LIGHT` | `light` |
| `CAP_OVERLAY` | `overlay` |
| `CAP_ROWS` | `rows` |
| `CAP_SENSORS` | `sensors` |
| `CAP_SESSION` | `session` |
| `CAP_SETTINGS` | `settings` |
| `CAP_SIGNAL` | `signal` |
| `CAP_STEREO` | `stereo` |
| `CAP_SYSTEM` | `system` |

## Events

| constant | value |
|---|---|
| `EV_FEATURE` | `feature` |
| `EV_GLASSES` | `glasses` |
| `EV_HUD` | `hud` |
| `EV_LIGHT_BACK` | `light_back` |
| `EV_PICTURE_MODE` | `picture_mode` |
| `EV_SCREEN` | `screen` |
| `EV_SIGNAL` | `signal` |
| `EV_SOURCE` | `source` |
| `EV_STEREO` | `stereo` |

## Keys

| constant | value |
|---|---|
| `KEY_AFTER` | `after` |
| `KEY_ALLOWANCE` | `allowance` |
| `KEY_ANDROID_CENTI` | `android_centi` |
| `KEY_API_MIN` | `api_min` |
| `KEY_API` | `api` |
| `KEY_APL` | `apl` |
| `KEY_AREA` | `area` |
| `KEY_BARS_MAX` | `bars_max` |
| `KEY_BARS` | `bars` |
| `KEY_BAR` | `bar` |
| `KEY_BLACK` | `black` |
| `KEY_BOTTOM` | `bottom` |
| `KEY_BUSY` | `busy` |
| `KEY_CAPABILITIES` | `capabilities` |
| `KEY_CB` | `cb` |
| `KEY_CHANNELS` | `channels` |
| `KEY_CLAMPED` | `clamped` |
| `KEY_CORE` | `core` |
| `KEY_CPU_APPS` | `cpu_apps` |
| `KEY_CPU_SHARES` | `cpu_shares` |
| `KEY_CPU` | `cpu` |
| `KEY_CR` | `cr` |
| `KEY_CURRENT` | `current` |
| `KEY_CURVE` | `curve` |
| `KEY_DATA` | `data` |
| `KEY_DBLE_LEVEL` | `dble_level` |
| `KEY_DEVICE` | `device` |
| `KEY_DIRS` | `dirs` |
| `KEY_DISK_WAIT` | `disk_wait` |
| `KEY_EARC` | `earc` |
| `KEY_ERROR` | `error` |
| `KEY_EVENT_SEQ` | `event_seq` |
| `KEY_FEED_MS` | `feed_ms` |
| `KEY_FH` | `fh` |
| `KEY_FIELDS` | `fields` |
| `KEY_FILES` | `files` |
| `KEY_FRAMES` | `frames` |
| `KEY_FRAME_SEQ` | `seq` |
| `KEY_FRAME` | `frame` |
| `KEY_FW` | `fw` |
| `KEY_GAME` | `game` |
| `KEY_GRID` | `grid` |
| `KEY_GUARD_US` | `guard_us` |
| `KEY_HDR_TYPE` | `hdr_type` |
| `KEY_HEIGHT` | `height` |
| `KEY_HELD` | `held` |
| `KEY_HGIG` | `hgig` |
| `KEY_HIDDEN_BY` | `hidden_by` |
| `KEY_HIGH` | `high` |
| `KEY_HIST` | `hist` |
| `KEY_HUB_API` | `hub_api` |
| `KEY_IDS` | `ids` |
| `KEY_ID` | `id` |
| `KEY_IMG_H` | `img_h` |
| `KEY_IMG_INK` | `img_ink` |
| `KEY_IMG_W` | `img_w` |
| `KEY_IMG` | `img` |
| `KEY_INTERLACED` | `interlaced` |
| `KEY_IN_GAME` | `in_game` |
| `KEY_KEYS` | `keys` |
| `KEY_KEY` | `key` |
| `KEY_KINDS` | `kinds` |
| `KEY_LABEL` | `label` |
| `KEY_LEVEL` | `level` |
| `KEY_LIGHT_FULL` | `light_full` |
| `KEY_LIGHT` | `light` |
| `KEY_LIMITED` | `limited` |
| `KEY_LIMITS` | `limits` |
| `KEY_LIT` | `lit` |
| `KEY_LOGICAL` | `logical` |
| `KEY_LUMA` | `luma` |
| `KEY_LUMEN_CODE` | `lumen_code` |
| `KEY_LUMEN` | `lumen` |
| `KEY_MARKS` | `marks` |
| `KEY_MARK_LABELS` | `mark_labels` |
| `KEY_MAX_H` | `max_h` |
| `KEY_MAX_W` | `max_w` |
| `KEY_MAX` | `max` |
| `KEY_MEAN` | `mean` |
| `KEY_MEM_APPS` | `mem_apps` |
| `KEY_MEM_FREE` | `mem_free` |
| `KEY_MEM_LOW` | `mem_low` |
| `KEY_MEM_SIZES` | `mem_sizes` |
| `KEY_MEM_TOTAL` | `mem_total` |
| `KEY_MEM_WAIT` | `mem_wait` |
| `KEY_MIN` | `min` |
| `KEY_MODEL` | `model` |
| `KEY_MODE` | `mode` |
| `KEY_MOVING` | `moving` |
| `KEY_NAMES` | `names` |
| `KEY_NAME` | `name` |
| `KEY_NET_DOWN` | `net_down` |
| `KEY_NET_UP` | `net_up` |
| `KEY_NOISE_MAX` | `noise_max` |
| `KEY_OFF` | `off` |
| `KEY_OK` | `ok` |
| `KEY_ON` | `on` |
| `KEY_OPTIONS` | `options` |
| `KEY_OSD` | `osd` |
| `KEY_OWNER` | `owner` |
| `KEY_P995` | `p995` |
| `KEY_PANEL_HZ` | `panel_hz` |
| `KEY_PAUSED` | `paused` |
| `KEY_PEAK` | `peak` |
| `KEY_PERMILLE` | `permille` |
| `KEY_PHYSICALS` | `physicals` |
| `KEY_PHYSICAL` | `physical` |
| `KEY_PIXELS` | `pixels` |
| `KEY_PLACE` | `place` |
| `KEY_POINTS` | `points` |
| `KEY_POINT` | `point` |
| `KEY_PORTS` | `ports` |
| `KEY_PORT` | `port` |
| `KEY_POWERS` | `powers` |
| `KEY_PRESENT` | `present` |
| `KEY_PROFILE` | `profile` |
| `KEY_RATE_CENTI` | `rate_centi` |
| `KEY_RATE_MILLI` | `rate_milli` |
| `KEY_RATE_MS` | `rate_ms` |
| `KEY_REASONS` | `reasons` |
| `KEY_REASON` | `reason` |
| `KEY_REFUSED` | `refused` |
| `KEY_ROUTE` | `route` |
| `KEY_SEQS` | `seqs` |
| `KEY_SEQ` | `seq` |
| `KEY_SERIAL_SHA256` | `serial_sha256` |
| `KEY_SHOWN` | `shown` |
| `KEY_SINCE` | `since` |
| `KEY_SIZES` | `sizes` |
| `KEY_SLOTS` | `slots` |
| `KEY_SLOT` | `slot` |
| `KEY_STATES` | `states` |
| `KEY_STATE` | `state` |
| `KEY_STEPS` | `steps` |
| `KEY_STOCK` | `stock` |
| `KEY_STRUCTURE` | `structure` |
| `KEY_SUBTITLE` | `subtitle` |
| `KEY_SWAP_EYES` | `swap_eyes` |
| `KEY_SWAP_FREE` | `swap_free` |
| `KEY_SWAP_TOTAL` | `swap_total` |
| `KEY_SWITCHABLE` | `switchable` |
| `KEY_TEMP_SOC` | `temp_soc` |
| `KEY_TEXT` | `text` |
| `KEY_TIMES` | `times` |
| `KEY_TITLE` | `title` |
| `KEY_TMIN` | `tmin` |
| `KEY_TOKEN` | `token` |
| `KEY_TOP` | `top` |
| `KEY_TRANSFER` | `transfer` |
| `KEY_TRIM_US` | `trim_us` |
| `KEY_TYPES` | `types` |
| `KEY_UNIT` | `unit` |
| `KEY_UNREAD` | `unread` |
| `KEY_USER_OFF` | `user_off` |
| `KEY_USER` | `user` |
| `KEY_VALUES` | `values` |
| `KEY_VALUE` | `value` |
| `KEY_VENDORS` | `vendors` |
| `KEY_VERBS` | `verbs` |
| `KEY_VIDEO_MILLI` | `video_milli` |
| `KEY_WAIT_MS` | `wait_ms` |
| `KEY_WANT` | `want` |
| `KEY_WHITE` | `white` |
| `KEY_WIDTH` | `width` |

## Errors

| constant | value |
|---|---|
| `ERR_BAD_ARGS` | `bad_args` |
| `ERR_DENIED` | `denied` |
| `ERR_FAILED` | `failed` |
| `ERR_LIMIT` | `limit` |
| `ERR_NOT_READY` | `not_ready` |
| `ERR_REFUSED` | `refused` |
| `ERR_TIMEOUT` | `timeout` |
| `ERR_UNKNOWN_OP` | `unknown_op` |

## Module side

| constant | value |
|---|---|
| `ACTION_RUN` | `org.lumen.module.action.RUN` |
| `AUTHORITY` | `org.lumen.core` |
| `HOST_PERMISSION` | `org.lumen.permission.MODULE_HOST` |
| `PERMISSION` | `org.lumen.permission.CORE` |
| `ROWS_ASSET` | `lumen_module/rows.tsv` |

## Core's own capabilities (every model)

| capability | verbs | limits |
|---|---|---|
| `control` | `key, volume, volume_set, awake, standby, picture_off, picture_off_set, inputs, input, input_set, autofocus, notice, lens_memory, lens_busy, lens_motors, lens_step, lens_recall, corners, corner_step` | `-` |
| `events` | `poll` | `keep=64;names=screen,source,feature,picture_mode,signal,light_back,stereo,hud,glasses` |
| `light` | `info, user, dim, back, off, on, state` | `ceiling=user;floor=0;full=1000;lease_ms=1500;off_ms=40;write_ms=80` |
| `rows` | `value, set` | `-` |
| `session` | `open, close` | `per_module=1;token=binder` |
| `settings` | `get, put, remove, all` | `max_key=64;max_keys=64;max_value=4096` |

## The level of each operation

From `apps/core/lumen-module-api/levels.tsv`. A module needs the highest level of what it asks for. The build of lumen-modules
works it out of the finished classes.

| level | operations |
|---|---|
| 1 | `info`, `features`, `read`, `set`, `run`, `open`, `frames.level`, `dble.off`, `dble.back` |
| 2 | `caps`, `session.open`, `session.close`, `settings.get`, `settings.put`, `settings.remove`, `settings.all`, `events.poll`, `light.info`, `light.user`, `light.dim`, `light.back`, `light.off`, `light.on`, `light.state`, `frames.info`, `frames.lit`, `frames.stats`, `frames.close`, `signal.info`, `sensors.read` |
| 3 | `hdmi_audio.info`, `hdmi_audio.pcm`, `hdmi_audio.back` |
| 4 | `rows.value` |
| 5 | `settings.put` with `note.`, `control.key`, `control.volume`, `control.volume_set`, `control.awake`, `control.standby`, `control.picture_off`, `control.picture_off_set`, `control.inputs`, `control.input`, `control.input_set`, `control.autofocus`, `control.notice`, `control.lens_memory`, `control.lens_busy`, `control.lens_motors`, `control.lens_step`, `control.lens_recall` |
| 6 | `rows.set`, `stereo.info`, `stereo.set`, `stereo.back`, `stereo.receiver` |
| 7 | `kmod.info`, `kmod.load`, `kmod.unload`, `kmod.param` |
| 8 | `cec.info`, `cec.devices`, `cec.history`, `cec.send`, `edid.info`, `edid.read` |
| 9 | `frames.feed`, `overlay.info`, `overlay.show`, `overlay.hide`, `hud.info`, `hud.put` |
| 10 | `hdmi_dv.info`, `hdmi_dv.set`, `hdmi_dv.back` |
| 11 | `dv_black.info`, `dv_black.set`, `dv_black.back` |
| 12 | `colorspace.info`, `colorspace.set`, `colorspace.auto` |
| 13 | `hud.line` |
| 15 | `kmod.param` with `keys` |
| 16 | `control.corners`, `control.corner_step` |
| 17 | `fan.info`, `fan.set` |
| 19 | `system.load`, `system.apps`, `colorspace.label` |
| 20 | `glasses.info`, `glasses.set`, `glasses.back` |
