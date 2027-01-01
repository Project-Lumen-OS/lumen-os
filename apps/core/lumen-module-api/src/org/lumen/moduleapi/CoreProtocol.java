// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

/**
 * The wire of Lumen Core (apps/core/lumen-core): one ContentProvider call on authority {@link #AUTHORITY} (the
 * projector app's LumenCoreProvider) carries the operation as the method and a Bundle of arguments as the extras; the
 * answer is a Bundle with {@link #KEY_OK} and either the result keys or {@link #KEY_ERROR}. The provider is exported
 * under {@link #PERMISSION} (signature|knownSigner: the projector's own platform key and the Lumen module key), checks
 * that permission on every call (a provider's call() is not checked by Android) and the caller's signer again itself.
 * No binder or parcel code of its own: the projector app of a stable AIDL family keeps its one HAL transport
 * (the rules of the packages, HalCalls). Plain constants: the same file is compiled into the projector app, Lumen Store
 * and every module.
 */
public final class CoreProtocol {
    private CoreProtocol() {}

    /**
     * The Core API level this file describes; a module names the lowest it needs in the catalog (min_core). Level 2
     *: the capability query ({@link #OP_CAPS}), sessions with a death token (the
     * kill switch), the light under Core's per-model limits, frame statistics, module settings and events. Level 3:
     * {@link #CAP_HDMI_AUDIO} (multichannel PCM in the HDMI inputs' EDID while eARC carries it). Level 4: {@link #CAP_ROWS}
     * (a module's own menu rows). Level 5: {@link #CAP_CONTROL} (the remote's and Lumen Home's requests for the image's
     * own apps: the network API app). Level 6: {@link #CAP_STEREO} (the projector's 3D mode and the HDMI receiver's 3D
     * facts) and {@link #ROWS_SET} (a module writes one of its own rows). Level 7: {@link #CAP_KMOD} (a module's own
     * kernel modules into the stock kernel through the image's root loader). Level 8: {@link #CAP_CEC} (the HDMI-CEC
     * bus as the framework sees it) and {@link #CAP_EDID} (the EDID files of the HDMI inputs, read only). Level 10:
     * {@link #CAP_HDMI_DV} (Dolby Vision off per HDMI input, in the same EDID copies as hdmi_audio). Level 9
     * (2026-12-15, kept free for the HUD while levels 10 to 12 landed): one analysis feed of the one capture for every
     * overlay ({@link #FRAMES_FEED}), one overlay host drawing modules' declarative cards ({@link #CAP_OVERLAY}) and the
     * fields modules give the picture HUD ({@link #CAP_HUD}); the door's typed Bundle takes byte[] (at most
     * {@link #MAX_BYTES}). A Core lists in {@link #OP_CAPS} only what it has.
     * Level 11: {@link #CAP_DV_BLACK} (the black floor of the Dolby Vision display target, from RAM).
     * Level 12: {@link #CAP_COLOR_SPACE} (the HDMI signal's colour space label and the projector's colour space row, for
     * the Auto colour space module) and {@link #EV_SIGNAL} posted for the vendor's signal and HDR type events.
     * Level 13: {@link #HUD_LINE} (the module Picture HUD gives the line that was Core's own until then).
     * Level 14: the rates of signal.info one by one ({@link #KEY_RATE_MILLI}, {@link #KEY_VIDEO_MILLI},
     * {@link #KEY_PANEL_HZ}, {@link #KEY_ANDROID_CENTI}).
     * Level 15: several parameters in one {@link #KMOD_PARAM}; OP_READ tells what the projector did not say ({@link #KEY_UNREAD}, and for one id
     * {@link #ERR_NOT_READY}); OP_SET answers the value that is there after it ({@link #KEY_VALUE}).
     * Level 16: the four corners of the picture ({@link #CONTROL_CORNERS}, {@link #CONTROL_CORNER_STEP}).
     * Level 17: {@link #CAP_FAN} (the fans of the projector, as the menu of the stock has them).
     * Level 18: light.state says why the light is paused ({@link #LIGHT_IRIS} and the others). The light of the MT9681 projectors can be dimmed in 2D and comes back at
     * the user's level, and what the user has of the vendor's dynamic black outlives a hold in every picture. A module that dims asks for this level: a Core before it
     * paused the light for good.
     * Level 19: signal.info answers a few things that the module names ({@link #KEY_WANT}), and says then whether HGiG is on ({@link #KEY_HGIG}), for a module with a
     * tone curve of its own.
     * And {@link #COLORSPACE_LABEL} (the label of the input alone, for one call of the vendor) and {@link #KEY_IN_GAME} in colorspace.info. A module that asks for
     * them gets along without: a Core before it does not know the operation, and its answer does not have the key.
     * And {@link #CAP_SYSTEM} (how busy the projector is, and which apps take the most).
     * Level 20: {@link #CAP_GLASSES} (3D glasses with Bluetooth, which the projector's own Bluetooth chip tells when each eye is to open).
     */
    public static final int API = 20;
    /** The oldest level this Core still answers: a level 1 module (frames.level, dble.off / dble.back) keeps working. */
    public static final int API_MIN = 1;
    /** The Core's provider authority (the one projector app of the image; a second provider of it cannot install). */
    public static final String AUTHORITY = "org.lumen.core";
    /** Needed to call the Core: signature|knownSigner (the projector's platform key, the Lumen module key). */
    public static final String PERMISSION = "org.lumen.permission.CORE";
    /**
     * Held only by the platform-signed apps of the image (the projector app, Lumen Store): a module protects its row
     * provider with it, so only the menu reads and writes a module's rows.
     */
    public static final String HOST_PERMISSION = "org.lumen.permission.MODULE_HOST";

    // ---- operations
    /** Unit facts: model, Lumen version, serial hash, Core API, capabilities. Every caller. */
    public static final String OP_INFO = "info";
    /** The menu's features of this unit (ids, kinds, options, ranges). Modules. */
    public static final String OP_FEATURES = "features";
    /** The value of one feature ({@link #KEY_ID}), or of every readable feature without an id. Modules. */
    public static final String OP_READ = "read";
    /** Writes a feature: {@link #KEY_ID} + {@link #KEY_VALUE}, after the menu's stock refusals. Modules. */
    public static final String OP_SET = "set";
    /** Runs an action feature ({@link #KEY_ID}). Modules. */
    public static final String OP_RUN = "run";
    /** Opens a screen feature ({@link #KEY_ID}) as its menu row does. Modules. */
    public static final String OP_OPEN = "open";
    /**
     * Every capability of this unit with its verbs and limits (parallel arrays {@link #KEY_NAMES}, {@link #KEY_VERBS}
     * joined by '|', {@link #KEY_LIMITS} as "key=value;key=value"). What a module may ask on THIS model. Modules.
     */
    public static final String OP_CAPS = "caps";
    /** Prefix of the operations a family capability serves (capability name + "." + verb, e.g. "light.set"). */
    public static final char CAPABILITY_SEPARATOR = '.';

    // ---- capabilities (level 2). Core's own (every model): session, settings, events; light when the family has a
    // light it may dim; the family's: frames, dble, signal, sensors (caps says which this unit has)
    /** session.open {@link #KEY_TOKEN} (a Binder of the module): Core watches it and undoes everything the module holds
     *  the moment its process dies; session.close. */
    public static final String CAP_SESSION = "session";
    /** settings.get / put / remove / all: a small store per module kept by Core ({@link #KEY_KEY}, {@link #KEY_VALUE}). */
    public static final String CAP_SETTINGS = "settings";
    /** events.poll {@link #KEY_SINCE}: what happened since that sequence number (names and values below). */
    public static final String CAP_EVENTS = "events";
    /** light.info / user / dim / off / on / back / state: the light under Core's limits (floor, ceiling = the user's own
     *  light, write rate, lease); everything the module holds comes back when it stops calling, dies or is removed. */
    public static final String CAP_LIGHT = "light";
    /** frames.info / stats / lit / level: statistics of the frame on screen, never the frame itself. */
    public static final String CAP_FRAMES = "frames";
    /**
     * dble.off / back: the vendor's dynamic black off as a lease per module: DBLE comes back as the user had it when the
     * last holder lets go, in every picture (input, picture mode, kind of signal) that it was held off in. {@link #KEY_OWNER} on off: the module drives the laser
     * itself and owns DBLE while it holds it (another module's off answers {@link #KEY_BUSY}). Every answer carries
     * {@link #KEY_DBLE_LEVEL}, the user's DBLE strength.
     */
    public static final String CAP_DBLE = "dble";
    /**
     * rows.value {@link #KEY_ID} (level 4): the value of one of the caller's own menu rows (ModuleRows), as the user set
     * it or its default; every change is also an event {@link #EV_FEATURE} "PACKAGE/ID=VALUE".
     */
    public static final String CAP_ROWS = "rows";
    /** rows.value: the caller's row's value. */
    public static final String ROWS_VALUE = "value";
    /**
     * rows.set {@link #KEY_ID} {@link #KEY_VALUE} (level 6): the caller writes one of its own rows (a value the row
     * has); the menu shows it, the run follows it and the change is an event, as when the user writes it (a 3D module
     * puts its row back to off when the vendor ended 3D).
     */
    public static final String ROWS_SET = "set";
    /**
     * signal.info: the signal on screen now, what the signal panel shows: {@link #KEY_PORT} (0 = the projector's apps),
     * {@link #KEY_WIDTH}, {@link #KEY_HEIGHT} and {@link #KEY_RATE_CENTI} of the HDMI input (0 over the apps and without a
     * signal), {@link #KEY_HDR_TYPE} (of a film an app plays too), the rates of level 14 and the source's flags.
     * Level 19: with {@link #KEY_WANT} only the items that it names are read, by their names in the limit "items" of this capability; for a module that has to
     * know one thing for hours. An older Core does not look at it and answers everything.
     */
    public static final String CAP_SIGNAL = "signal";
    /** sensors.read: temperatures and fans the family reads. */
    public static final String CAP_SENSORS = "sensors";
    /**
     * system.VERB (level 19): how busy the projector is, read only, from the files of the kernel and from Android, never from the vendor. Every model. All who ask share one
     * look, and nothing is looked at while nobody asks. What this projector does not tell is not in the answer.
     */
    public static final String CAP_SYSTEM = "system";
    /**
     * system.load, a new look at most once per the limit min_ms: {@link #KEY_CPU} and {@link #KEY_CORE} (percent: the whole processor, its busiest core),
     * {@link #KEY_TEMP_SOC} (degrees C), {@link #KEY_MEM_TOTAL}, {@link #KEY_MEM_FREE}, {@link #KEY_SWAP_TOTAL}, {@link #KEY_SWAP_FREE} (MB), {@link #KEY_MEM_LOW} (the
     * memory is short: Android says so, or something waits for it so long that Android begins to close apps on this projector), {@link #KEY_MEM_WAIT} and
     * {@link #KEY_DISK_WAIT} (percent of the time in which something stood still for want of memory, or for the storage), {@link #KEY_NET_DOWN} and {@link #KEY_NET_UP} (kbit/s). A share is one of the time since the last look, so the first one after a pause has none.
     */
    public static final String SYSTEM_LOAD = "load";
    /**
     * system.apps, a new look at most once per the limit apps_ms: who takes the most, the first few. {@link #KEY_CPU_APPS} with {@link #KEY_CPU_SHARES} (percent of the
     * whole processor), {@link #KEY_MEM_APPS} with {@link #KEY_MEM_SIZES} (MB, as Android last measured them), parallel arrays. A name is that of Lumen Home in the
     * language of the projector, "" is the system itself. Only the first list has it, for Android does not say what all of its services and those of the vendor have of the memory.
     */
    public static final String SYSTEM_APPS = "apps";
    public static final String KEY_CPU = "cpu", KEY_CORE = "core", KEY_TEMP_SOC = "temp_soc", KEY_MEM_TOTAL = "mem_total", KEY_MEM_FREE = "mem_free",
            KEY_MEM_LOW = "mem_low", KEY_MEM_WAIT = "mem_wait", KEY_SWAP_TOTAL = "swap_total", KEY_SWAP_FREE = "swap_free", KEY_DISK_WAIT = "disk_wait",
            KEY_NET_DOWN = "net_down", KEY_NET_UP = "net_up", KEY_CPU_APPS = "cpu_apps", KEY_CPU_SHARES = "cpu_shares", KEY_MEM_APPS = "mem_apps",
            KEY_MEM_SIZES = "mem_sizes";
    /**
     * hdmi_audio.info / pcm / back (level 3): the HDMI inputs' EDID says LPCM 5.1 or 7.1 ({@link #KEY_CHANNELS} 6 or 8)
     * while the sound output is HDMI eARC with the link up; Core refuses it without eARC, takes it back when eARC
     * goes, when the module stops, dies or is removed, and changes nothing else in the EDID.
     */
    public static final String CAP_HDMI_AUDIO = "hdmi_audio";
    /**
     * control.VERB (level 5): what the remote and Lumen Home ask of the projector besides the menu's rows, for the
     * image's own apps only (signed by this image's platform key; a module-key caller is denied): the network API app
     * (netapi of lumen-modules) answers its HTTP clients with these and the menu operations. Verbs {@link #CONTROL_KEY} ...
     * {@link #CONTROL_CORNER_STEP}; a verb that moves or switches answers like OP_SET (ok, or refused with
     * {@link #KEY_REASON}, timeout, not_ready, failed). No HAL call of its own: the menu engine's (lumen-menu MenuRemote).
     */
    public static final String CAP_CONTROL = "control";
    /** control.key {@link #KEY_ID} (a remote key name, lower case) {@link #KEY_VALUE} (click, down or up). */
    public static final String CONTROL_KEY = "key";
    /** control.volume: {@link #KEY_MAX}, {@link #KEY_VALUE} (current step) and {@link #KEY_ON} = muted (absent: unknown). */
    public static final String CONTROL_VOLUME = "volume";
    /** control.volume_set {@link #KEY_VALUE} (the step, an int): the remote's volume. */
    public static final String CONTROL_VOLUME_SET = "volume_set";
    /** control.awake: {@link #KEY_ON} true while the projector is on and awake. */
    public static final String CONTROL_AWAKE = "awake";
    /** control.standby: the sleep of the remote's power key. */
    public static final String CONTROL_STANDBY = "standby";
    /** control.picture_off: {@link #KEY_ON} true while Turn off screen holds the picture off; absent without that row. */
    public static final String CONTROL_PICTURE_OFF = "picture_off";
    /** control.picture_off_set {@link #KEY_ON}: Turn off screen on, or the picture back. */
    public static final String CONTROL_PICTURE_OFF_SET = "picture_off_set";
    /** control.inputs: {@link #KEY_IDS} "home" and the HDMI ports ("hdmi1" ...). */
    public static final String CONTROL_INPUTS = "inputs";
    /** control.input: {@link #KEY_VALUE} the input on screen (absent: unknown). */
    public static final String CONTROL_INPUT = "input";
    /** control.input_set {@link #KEY_VALUE}: the Source key's switch to that input. */
    public static final String CONTROL_INPUT_SET = "input_set";
    /** control.autofocus: the remote's focus key's autofocus. */
    public static final String CONTROL_AUTOFOCUS = "autofocus";
    /** control.notice {@link #KEY_ID} (pair_code, paired, paired_link) {@link #KEY_VALUE}: a short notice on screen. */
    public static final String CONTROL_NOTICE = "notice";
    /**
     * control.lens_memory: {@link #KEY_ON} true where the unit keeps stored lens positions; with them (absent when they
     * could not be read now) {@link #KEY_SLOTS}, {@link #KEY_NAMES}, {@link #KEY_CURRENT}, {@link #KEY_MOVING}.
     */
    public static final String CONTROL_LENS_MEMORY = "lens_memory";
    /** control.lens_busy: {@link #KEY_REASON} why no lens move may start now (absent: free). */
    public static final String CONTROL_LENS_BUSY = "lens_busy";
    /** control.lens_motors: {@link #KEY_NAMES} the motors moved by steps without a screen (focus, zoom, shift, shift_fine). */
    public static final String CONTROL_LENS_MOTORS = "lens_motors";
    /** control.lens_step {@link #KEY_ID} (motor) {@link #KEY_VALUE} (direction) {@link #KEY_STEPS}: blocks until it stopped. */
    public static final String CONTROL_LENS_STEP = "lens_step";
    /** control.lens_recall {@link #KEY_SLOT}: moves to a stored lens position; blocks until the vendor answered. */
    public static final String CONTROL_LENS_RECALL = "lens_recall";
    /**
     * control.corners (level 16): {@link #KEY_ON} true where the unit has the manual keystone by four corners, which asks the vendor nothing.
     * With {@link #KEY_POINTS} true in the call they are read too: the panel {@link #KEY_WIDTH}, {@link #KEY_HEIGHT} and {@link #KEY_POINTS}, absent
     * when they could not be read now.
     */
    public static final String CONTROL_CORNERS = "corners";
    /**
     * control.corner_step (level 16) {@link #KEY_ID} (top_left, top_right, bottom_right, bottom_left) {@link #KEY_VALUE} (up, down, left,
     * right) {@link #KEY_STEPS} (pixels of the panel): blocks until the vendor has it.
     */
    public static final String CONTROL_CORNER_STEP = "corner_step";

    /**
     * stereo.VERB (level 6): the projector's 3D mode, on the models whose hardware shows 3D (the stock 3D row of the
     * menu, or a family's own runtime path where the stock hides it). Core owns the vendor calls, the stock refusals,
     * the read-back and the kill switch: the mode a module turned on goes off when it lets go, stops, dies or is removed
     * (and only while it is still the mode that module set: the user's own choice stays). Modes are the menu's 3D
     * tokens (lumen-menu ThreeDMode: sbs, tb, sbs_2d, tb_2d, frame_packing) and {@link #STEREO_OFF}.
     * Verbs {@link #STEREO_INFO} ... {@link #STEREO_RECEIVER}; Core posts {@link #EV_STEREO} on every change it sees.
     */
    public static final String CAP_STEREO = "stereo";
    /** stereo.info: {@link #KEY_OPTIONS} (the modes this unit takes), {@link #KEY_VALUE} (the mode now, absent:
     *  unknown), {@link #KEY_HELD} (this module set it), {@link #KEY_BUSY} (another module set it). */
    public static final String STEREO_INFO = "info";
    /** stereo.set {@link #KEY_VALUE}: a mode or off; refused with {@link #KEY_REFUSED} and {@link #KEY_REASON}. */
    public static final String STEREO_SET = "set";
    /** stereo.back: the mode this module set goes off (nothing happens when it no longer shows). */
    public static final String STEREO_BACK = "back";
    /**
     * stereo.receiver: what the HDMI receiver says about the input on screen, at most once per the limit receiver_ms:
     * {@link #KEY_PORT}, {@link #KEY_WIDTH}, {@link #KEY_HEIGHT}, {@link #KEY_INTERLACED} and {@link #KEY_STRUCTURE}
     * (the HDMI 3D_Structure the source announces in its Vendor Specific InfoFrame, -1 when it announces none); refused
     * where the image has no receiver bridge.
     */
    public static final String STEREO_RECEIVER = "receiver";
    /** The 2D mode of stereo.set and stereo.info. */
    public static final String STEREO_OFF = "off";
    /** stereo refusals (KEY_REASON) of Core's own; the menu's stock refusals come as the menu names them. */
    public static final String STEREO_NO_VIDEO = "no_video", STEREO_HDR = "hdr", STEREO_UHD = "uhd",
            STEREO_NOT_A_MODE = "mode", STEREO_VENDOR = "vendor", STEREO_NO_RECEIVER = "no_receiver",
            STEREO_NO_SIGNAL = "no_signal";

    /**
     * Level 7: the calling module's own kernel modules into the running stock kernel (the design notes
     * "Kernel modules"). The module declares its built kernel modules in {@link #KMOD_ASSET}; Core checks them (the
     * kernel's profile in the image's table, sha256, vermagic and module_layout against a stock vendor module, imports
     * only of the kernel and the Lumen port hub) and the image's root loader (lumen_kmod) loads them after the boot as
     * one transaction with rollback and a crash guard. Only modules signed by the Lumen module key; a refusal is
     * {@link #KEY_REFUSED} with {@link #KEY_REASON} (the KMOD_ reasons). Limits: {@link #KEY_PROFILE} (empty: this
     * kernel loads nothing), {@link #KEY_HUB_API} (the image's hub API major for it, 0 none).
     */
    public static final String CAP_KMOD = "kmod";

    // ---- level 9: the analysis feed, the overlay host, the picture HUD
    /**
     * frames.feed (level 9): the ONE capture reduced once per {@link #KEY_FEED_MS} for every subscriber: asks
     * {@link #KEY_WANT} ({@link #FEED_STATS}, {@link #FEED_LUMA}, {@link #FEED_CHROMA}), {@link #KEY_AFTER},
     * {@link #KEY_WAIT_MS}; answers {@link #KEY_SEQ}, {@link #KEY_HIST} (int[256] Y' codes), {@link #KEY_MAX},
     * {@link #KEY_PEAK} (the brightest channel of the brightest 0.05 %, as frames.stats), {@link #KEY_APL} (per mille
     * of 255), {@link #KEY_P995}, {@link #KEY_TRANSFER}, {@link #KEY_POINT} / {@link #KEY_OSD} (the capture point: VSS 8,
     * before the OSD), the thumbnail {@link #KEY_LUMA} ({@link #KEY_FW} x {@link #KEY_FH}) and {@link #KEY_CB} /
     * {@link #KEY_CR} (half size); none came: {@link #KEY_REFUSED} = {@link #WHY_SECURE} | {@link #WHY_NO_VIDEO}.
     * Never a full frame. MT9681 only (the one family with a frame capture).
     */
    public static final String FRAMES_FEED = "feed";
    /** frames.feed: how long a call may wait for a feed frame newer than {@link #KEY_AFTER} (default 300, at most 600). */
    public static final String KEY_WAIT_MS = "wait_ms";
    public static final int FEED_WAIT_MS = 300, FEED_WAIT_MAX_MS = 600;
    public static final String KEY_WANT = "want", FEED_STATS = "stats", FEED_LUMA = "luma", FEED_CHROMA = "chroma";
    public static final String KEY_APL = "apl", KEY_P995 = "p995",
            KEY_LUMA = "luma", KEY_CB = "cb", KEY_CR = "cr", KEY_FW = "fw", KEY_FH = "fh", KEY_FEED_MS = "feed_ms",
            KEY_TRANSFER = "transfer";
    /** {@link #KEY_TRANSFER} values: the signal's transfer, so a module maps codes to nits (unknown: ""). */
    public static final String TRANSFER_SDR = "sdr", TRANSFER_PQ = "pq", TRANSFER_HLG = "hlg";
    /** The feed's default pace (4 a second) and thumbnail size (the luma plane; chroma planes are half each way). */
    public static final int FEED_MS = 250, FEED_W = 160, FEED_H = 90;
    /** A byte[] value larger than this is refused by the door (level 9: the feed's planes, a card's image). */
    public static final int MAX_BYTES = 64 * 1024;
    /**
     * overlay.info / show / hide (level 9): Core's one overlay window draws a module's declarative card (never a window
     * of the module): {@link #SLOT_PANEL} one card at a time (the newest show of a module whose row is on), hidden while
     * any Lumen panel, menu, tool screen or notice is up and at screen off, removed with the module (kill switch).
     */
    public static final String CAP_OVERLAY = "overlay";
    public static final String OVERLAY_INFO = "info", OVERLAY_SHOW = "show", OVERLAY_HIDE = "hide";
    public static final String SLOT_LINE = "line", SLOT_PANEL = "panel";
    /** Card keys: title, text lines, an alpha8 image with its ink, bars with markers, a polyline, a grid. */
    public static final String KEY_TITLE = "title", KEY_TEXT = "text", KEY_IMG = "img",
            KEY_IMG_W = "img_w", KEY_IMG_H = "img_h", KEY_IMG_INK = "img_ink", KEY_BARS = "bars", KEY_BARS_MAX = "bars_max",
            KEY_MARKS = "marks", KEY_MARK_LABELS = "mark_labels", KEY_CURVE = "curve", KEY_GRID = "grid",
            KEY_SHOWN = "shown", KEY_HIDDEN_BY = "hidden_by", KEY_MAX_W = "max_w", KEY_MAX_H = "max_h",
            KEY_RATE_MS = "rate_ms";
    /**
     * A card's place ({@link #KEY_PLACE}): a corner (top right by default) or a full-width strip at the bottom edge;
     * an unknown value is the default.
     */
    public static final String KEY_PLACE = "place", PLACE_TR = "tr", PLACE_TL = "tl", PLACE_BR = "br", PLACE_BL = "bl",
            PLACE_BOTTOM = "bottom";
    /** frames.feed: the capture point of the feed's frames and whether Lumen's own UI is blended into them. */
    public static final String KEY_POINT = "point", KEY_OSD = "osd";
    /** {@link #KEY_HIDDEN_BY} values: a Lumen panel, menu, tool screen or notice is up; the screen is off or dreams. */
    public static final String HIDDEN_MENU = "menu", HIDDEN_SCREEN = "screen";
    /** Grids Core draws under a card's image. */
    public static final String GRID_NONE = "none", GRID_IRE = "ire", GRID_VECTOR = "vector";
    /** Inks (theme roles) of a card's image. */
    public static final String INK_ACCENT = "accent", INK_ON_SURFACE = "on_surface", INK_WARNING = "warning", INK_MUTED = "muted";
    /** Card limits: text lines and their length, the image, bars, markers, curve points, the update pace. */
    public static final int CARD_LINES = 6, CARD_LINE_CHARS = 48, CARD_TITLE_CHARS = 32, CARD_IMG = 256, CARD_BARS = 256,
            CARD_MARKS = 4, CARD_CURVE_POINTS = 512, CARD_RATE_MS = 250, CARD_MAX_W_DP = 480, CARD_MAX_H_DP = 270;
    /** Why a card or a feed call was not taken (with {@link #KEY_REASON}). */
    public static final String WHY_REPLACED = "replaced", WHY_HIDDEN = "hidden", WHY_SECURE = "secure",
            WHY_NO_VIDEO = "no_video", WHY_SIZE = "size", WHY_RATE = "rate", WHY_ROW_OFF = "row_off",
            WHY_NO_SESSION = "no_session";
    /**
     * hud.info / put (level 9): one thin line at the top of the picture. Any module gives it up to {@link #HUD_FIELDS}
     * fields {@link #KEY_FIELDS} "KEY=TEXT" (TEXT at most {@link #HUD_FIELD_CHARS} chars), kept {@link #HUD_TTL_MS}
     * after its last put; {@link #KEY_ON} says whether there is a line now, every change is an event {@link #EV_HUD}.
     */
    public static final String CAP_HUD = "hud";
    public static final String HUD_INFO = "info", HUD_PUT = "put", KEY_FIELDS = "fields", EV_HUD = "hud";
    public static final int HUD_FIELDS = 4, HUD_FIELD_CHARS = 24;
    public static final long HUD_TTL_MS = 2000L;
    /**
     * hud.line {@link #KEY_TEXT} (level 13): the calling module gives the line itself (one row of text, at most
     * {@link #HUD_LINE_CHARS} chars, "" = only the others' fields), Core draws it with the fields of the others behind
     * it. It calls again at least once per {@link #HUD_LINE_TTL_MS}, also under a menu and with the same text; the line
     * goes with its session. Refused: {@link #WHY_ROW_OFF}, {@link #WHY_SIZE}, {@link #WHY_REPLACED} (another module has
     * the line). The answer, and that of hud.info: {@link #KEY_SHOWN}, {@link #KEY_HIDDEN_BY} and, where Core has the
     * light, {@link #KEY_LIGHT} of {@link #KEY_LIGHT_FULL}, what is on screen now (a module's dim too).
     */
    public static final String HUD_LINE = "line", KEY_LIGHT = "light", KEY_LIGHT_FULL = "light_full";
    public static final int HUD_LINE_CHARS = 96;
    public static final long HUD_LINE_TTL_MS = 5000L;
    /** kmod.info: {@link #KEY_PROFILE}, {@link #KEY_NAMES} (the caller's kernel modules for this kernel),
     *  {@link #KEY_STATES} (loaded, off, failed, blocked), {@link #KEY_REASONS} (per module, "" none), {@link #KEY_ON}
     *  (Core loads them after every boot), {@link #KEY_REASON} when this unit loads nothing. */
    public static final String KMOD_INFO = "info";
    /** kmod.load: the caller's kernel modules for this kernel in (the hub first); Core loads them after every boot. */
    public static final String KMOD_LOAD = "load";
    /** kmod.unload: the caller's kernel modules out (the hub too when nothing else needs it); none after a boot. */
    public static final String KMOD_UNLOAD = "unload";
    /** kmod.param {@link #KEY_NAME} {@link #KEY_KEY} {@link #KEY_VALUE}: a parameter the caller's kmod.rows declares, of
     *  a loaded module; Core keeps it and sets it again after each load. Level 15: several at once with {@link #KEY_KEYS} and
     *  {@link #KEY_VALUES} (parallel arrays) in place of the key and the value, set in this order in one request to the
     *  loader. All are checked first: one that is refused, and none is kept. An older Core refuses the arrays
     *  ({@link #KMOD_PARAM_KEY}). */
    public static final String KMOD_PARAM = "param";
    /** The loader's own verb (Core asks what is loaded); not a module's. */
    public static final String KMOD_STATE = "state";
    /** kmod refusals (KEY_REASON): the unit (no loader in the image, no profile row for this kernel, modules disabled,
     *  the loader's lock after crashes, no stock module to compare with, no answer), the caller (not a trusted module,
     *  no build for this kernel, a parameter it does not declare, a module not loaded), the file (missing, sha256, ELF,
     *  arch, struct module, module_layout, vermagic, name, licence, an import of a vendor module or namespace, the hub
     *  API, no hub of that API; "hub_" + a file reason for the image's hub) and the loader's own refusals and failures
     *  (blocked after a crash, taken, busy, oops, bug, unknown_symbol, disagrees, cfi, insmod, ...). */
    public static final String KMOD_NO_LOADER = "no_loader", KMOD_NO_PROFILE = "no_profile",
            KMOD_MODULES_DISABLED = "modules_disabled", KMOD_DISABLED = "disabled", KMOD_REFERENCE = "reference",
            KMOD_LOADER = "loader", KMOD_CALLER = "caller", KMOD_NO_BUILD = "no_build", KMOD_PARAM_KEY = "param",
            KMOD_NOT_LOADED = "not_loaded", KMOD_MISSING = "missing", KMOD_SHA = "sha", KMOD_ELF = "elf",
            KMOD_ARCH = "arch", KMOD_STRUCT_MODULE = "struct_module", KMOD_MODULE_LAYOUT = "module_layout",
            KMOD_VERMAGIC = "vermagic", KMOD_NAME = "name", KMOD_LICENSE = "license",
            KMOD_VENDOR_IMPORT = "vendor_import", KMOD_NAMESPACE = "namespace", KMOD_API = "api",
            KMOD_NO_HUB = "no_hub", KMOD_BLOCKED = "blocked";

    /**
     * cec.VERB (level 8): the projector's HDMI-CEC bus as the Android framework sees it (the projector is the TV of the
     * bus), for the CEC tools module (cec-tools of lumen-modules): {@link #CEC_INFO} ... {@link #CEC_SEND}. Core reads the
     * framework's own message history (the last messages it sent and received) only when a module asks, at most once
     * per the limit history_ms, and sends only what the framework itself can send (a vendor command, standby of a
     * device, selecting a device, a remote key to the active source); any other message is refused with
     * {@link #KEY_REASON} {@link #CEC_UNSUPPORTED}. Present where the framework runs a CEC TV (caps says so).
     */
    public static final String CAP_CEC = "cec";
    /** cec.info: {@link #KEY_ON} (HDMI-CEC on), {@link #KEY_PHYSICAL} (the projector's own physical address, -1
     *  unknown) and {@link #KEY_OPTIONS} (the opcodes cec.send takes, two hex digits each). */
    public static final String CEC_INFO = "info";
    /** cec.devices: the framework's list of the bus, parallel arrays {@link #KEY_LOGICAL}, {@link #KEY_PHYSICALS},
     *  {@link #KEY_PORTS}, {@link #KEY_TYPES}, {@link #KEY_VENDORS}, {@link #KEY_POWERS}, {@link #KEY_NAMES}. */
    public static final String CEC_DEVICES = "devices";
    /** cec.history: {@link #KEY_DIRS} (R received, S sent, H a 5 V change of a port) and {@link #KEY_FRAMES} (the bytes
     *  as "80:9D:10:00", for H "port=1 connected=true"), oldest first; {@link #KEY_TIMES} (a Core that has it: when,
     *  in epoch milliseconds as text, "" unknown); {@link #KEY_LIMITED} when asked again within history_ms (the
     *  answer is then the last read). */
    public static final String CEC_HISTORY = "history";
    /** cec.send {@link #KEY_FRAME} (int[]: header, opcode, operands): {@link #KEY_VALUE} names what the framework sent
     *  (vendor_command, standby, select, key, released); else {@link #KEY_REFUSED} with
     *  {@link #KEY_REASON}. */
    public static final String CEC_SEND = "send";
    /** cec refusals (KEY_REASON): HDMI-CEC off, a message the framework cannot send, not a frame, a broadcast, no such
     *  device on the bus, a key for a device that is not the active source, faster than send_ms, the history not
     *  readable, the framework said no. */
    public static final String CEC_OFF = "cec_off", CEC_UNSUPPORTED = "unsupported", CEC_BAD_FRAME = "frame",
            CEC_BROADCAST = "broadcast", CEC_NO_DEVICE = "no_device", CEC_NOT_ACTIVE = "not_active_source",
            CEC_LIMITED = "limited", CEC_NO_HISTORY = "no_history", CEC_FAILED = "failed";

    /**
     * edid.VERB (level 8): the EDID files the projector's HDMI inputs offer (the vendor's own files, read through the
     * image's EDID bridge), READ ONLY: {@link #EDID_INFO} and {@link #EDID_READ}. No verb writes an EDID: Lumen's only
     * EDID writes are the bound copies of hdmi_audio and hdmi_dv (a few audio bytes, one Dolby byte, and the checksum).
     * Present where the image ships the bridge.
     */
    public static final String CAP_EDID = "edid";
    /** edid.info: {@link #KEY_NAMES} (edid*_PORT.bin), {@link #KEY_PORTS} (the input of each), {@link #KEY_SIZES}. */
    public static final String EDID_INFO = "info";
    /** edid.read: what info says plus {@link #KEY_DATA} (each file's bytes as lower-case hex). */
    public static final String EDID_READ = "read";

    /**
     * hdmi_dv.VERB (level 10): Dolby Vision off per HDMI input. The inputs' EDID copies are hdmi_audio's (one copy set
     * per unit): on an input whose Dolby Vision is off, the stock files that carry the Dolby block (Vendor-Specific
     * Video Data Block, OUI 00-D0-46) are bound with the OUI's first byte 0x00 and the checksum fixed, so the source
     * sends HDR10 there; nothing else changes. Core reloads the input on screen (its stock HPD path), the others when
     * they come on screen; the holder's stop, death or removal gives the stock block back. Present where the image
     * ships the EDID bridge; no verb when no input's stock files carry the block.
     */
    public static final String CAP_HDMI_DV = "hdmi_dv";
    /** hdmi_dv.info: {@link #KEY_PORTS} (inputs with the Dolby block), {@link #KEY_OFF} (inputs off now), {@link
     *  #KEY_PORT} (the input on screen, 0 none), {@link #KEY_HELD}, {@link #KEY_BUSY}. */
    public static final String HDMI_DV_INFO = "info";
    /** hdmi_dv.set {@link #KEY_OFF} (int[]): the whole list of inputs whose Dolby Vision is off (empty: all on); else
     *  {@link #KEY_REFUSED} with {@link #KEY_REASON} (busy, no_dv, ports, edid, bridge). */
    public static final String HDMI_DV_SET = "set";
    /** hdmi_dv.back: the caller's Dolby Vision off goes (every input offers Dolby Vision again). */
    public static final String HDMI_DV_BACK = "back";
    /** hdmi_dv refusal (KEY_REASON): an input whose stock files carry no Dolby block. */
    public static final String HDMI_DV_NO_DV = "no_dv";

    /**
     * dv_black.VERB (level 11): the black floor (Tmin) of the Dolby Vision display target. The projector's DM aims at
     * the target the vendor's DV config parser builds from its factory cfg and the user file it writes itself; Core puts
     * one RAM layer over those user files (the image's EDID bridge, dv verbs) whose Tmin lines say {@link #KEY_TMIN}
     * (corrected) or the stock value, the rest of each file byte for byte as the vendor wrote it (its screen size), has
     * the vendor rebuild (its own DV screen size call with the current size and gain), and gives the inputs' EDID Dolby
     * block the matching Target Min PQ (low latency players). Nothing is written to a vendor partition; the layer lives
     * until the next restart (stock: the stock floor in the layer, gone at the restart). The holder's stop, death or
     * removal gives the stock floor back. Present where the image's bridge has the dv verbs and the unit has the files.
     */
    public static final String CAP_DV_BLACK = "dv_black";
    /** dv_black.info: {@link #KEY_VALUE} (corrected or stock, in effect now), {@link #KEY_TMIN} (the corrected floor,
     *  nit), {@link #KEY_FILES} (the unit's DV user files), {@link #KEY_HELD}, {@link #KEY_BUSY}. */
    public static final String DV_BLACK_INFO = "info";
    /** dv_black.set {@link #KEY_VALUE} = {@link #DV_BLACK_CORRECTED} or {@link #DV_BLACK_STOCK}; else {@link
     *  #KEY_REFUSED} with {@link #KEY_REASON} (busy, value, no_files, bridge, file, hal). */
    public static final String DV_BLACK_SET = "set";
    /** dv_black.back: the caller's corrected floor goes (the stock floor in the layer). */
    public static final String DV_BLACK_BACK = "back";
    /** dv_black values. */
    public static final String DV_BLACK_CORRECTED = "corrected", DV_BLACK_STOCK = "stock";
    /** dv_black refusals (KEY_REASON): the unit holds no DV user file yet (Dolby Vision never played); the vendor did
     *  not rebuild its target (the layer holds the floor for its next rebuild). */
    public static final String DV_BLACK_NO_FILES = "no_files", DV_BLACK_HAL = "hal";

    /**
     * colorspace.VERB (level 12): the colour space of the picture the HDMI input shows, for the Auto colour space
     * module (auto-colorspace of lumen-modules). Core owns the vendor calls: the reads are the signal panel's own (the HDR
     * type, the colour space the source labels in its AVI InfoFrame as the vendor reads it), the write is the menu's
     * colour space row with every stock refusal and its read-back (office mode, Boost, game locks). No call of
     * its own; present only where the unit has both halves on its stock (the row, and the label read on this
     * firmware). Verbs {@link #COLORSPACE_INFO}, {@link #COLORSPACE_LABEL} and {@link #COLORSPACE_SET}.
     */
    public static final String CAP_COLOR_SPACE = "colorspace";
    /**
     * colorspace.info: one fresh read, at most once per the limit min_ms: {@link #KEY_PORT} (the HDMI input on screen,
     * 0 none), {@link #KEY_PRESENT} (the input shows a signal with a size), {@link #KEY_HDR_TYPE} (the vendor's HDR type
     * read now, absent when unread), {@link #KEY_LABEL} (the vendor's colour space code: 1 BT.2020, 2 DCI-P3, 3 BT.709,
     * -1 no label or a colorimetry the vendor does not map; absent when unread), {@link #KEY_GAME} (the game picture is
     * on), {@link #KEY_IN_GAME} (level 19), {@link #KEY_OPTIONS} (the row's tokens); with {@link #KEY_VALUE} asked ({@link #KEY_ON} true): the row's
     * value now (the slot on screen), {@link #KEY_MODE} (the picture mode token) and {@link #KEY_SWITCHABLE} (false when
     * the vendor does not switch the colour space in the lens mode on now: the 5-segment Boost mode, dispcomm.ini
     * LensDispSupportColorSpace; absent when the unit does not tell).
     */
    public static final String COLORSPACE_INFO = "info";
    /**
     * colorspace.label (level 19): {@link #KEY_PORT} and {@link #KEY_LABEL} alone, as colorspace.info has them and at its pace. It costs one call of the vendor, none while an
     * open signal panel or another module keeps the label fresh, and none over the apps: for a look every now and then, since the vendor sends no event when an SDR source
     * changes only its colour space. Not there on a projector that has the label only from a report of its HDMI receiver, which costs too much for that.
     */
    public static final String COLORSPACE_LABEL = "label";
    /** colorspace.set {@link #KEY_VALUE} (a token of the row): written as the menu row writes it; refused with
     *  {@link #KEY_REFUSED} and {@link #KEY_REASON} (the menu's stock refusal, or {@link #COLORSPACE_VENDOR}). */
    public static final String COLORSPACE_SET = "set";
    /**
     * colorspace.auto {@link #KEY_VALUE} (a token of the row, absent or empty = none): the module tells Core what Auto
     * stands for now, so the signal panel names the colour space "BT.2020 (Auto)" (like Auto range); Core keeps it
     * until the module clears it, calls again or goes away, and shows it only when it is a token of the row.
     */
    public static final String COLORSPACE_AUTO = "auto";
    public static final String COLORSPACE_NOT_A_VALUE = "value", COLORSPACE_VENDOR = "vendor";

    /**
     * fan.VERB (level 17): the fans of the projector, for the module Cooling fan. The values are those of the stock's own menu: {@link #FAN_AUTO}, with which the
     * vendor turns the fans by its temperatures, and the fixed steps "1" to "10". The vendor stores the choice and brings it back after a restart, a sleep and a dark
     * screen; when a sensor gets too warm it goes back to Auto by itself, and stays there. So Core sends a step once and never again. The module's end or removal gives Auto
     * back, a sleep does not. Present only where somebody has read this menu and that protection in the stock of the model and firmware.
     */
    public static final String CAP_FAN = "fan";
    /** fan.info: {@link #KEY_OPTIONS}, {@link #KEY_VALUE} (what the fans have now, read from the vendor; absent when it does not say, as behind a dark screen),
     *  {@link #KEY_HELD} (this module has set it), {@link #KEY_BUSY} (another module has). */
    public static final String FAN_INFO = "info";
    /** fan.set {@link #KEY_VALUE}: a step, or Auto, with which the module lets go. Answers as fan.info, else {@link #KEY_REFUSED} with {@link #KEY_REASON}, and in
     *  {@link #KEY_VALUE} what the fans have all the same. Auto changes nothing about a step that no module has set (the menu of the stock, an earlier Lumen): it is in the answer, and the
     *  module that sets this step takes it over. */
    public static final String FAN_SET = "set";
    public static final String FAN_AUTO = "auto";
    /** fan refusals (KEY_REASON) beside busy: not a value of the menu; the light mode Performance, in which the stock closes this menu; the step that the module had before a
     *  sleep or a restart is not there any more (the heat, or the user in the menu of the stock), and to send it again would undo that; the vendor does not say what the fans
     *  have or is still on its step after Auto, so Core or the module asks later; it did not take the step. */
    public static final String FAN_NOT_A_VALUE = "value", FAN_PERFORMANCE = "performance", FAN_CHANGED = "changed", FAN_NOT_NOW = "not_now", FAN_VENDOR = "vendor";

    /**
     * glasses.VERB (level 20): 3D glasses with Bluetooth (the 3D Synchronization Profile, sold as Full HD 3D Glasses), for the module Bluetooth 3D glasses. The projector's own Bluetooth chip
     * broadcasts the beat of the screen, and any number of pairs listens, beside glasses for DLP-Link. For that Core stands between Android's Bluetooth and the service of the vendor and puts a
     * program into the memory of the chip, which the next start of the chip or of the projector takes out. Nothing is written into its flash. To take the glasses and to give them back starts
     * Android's Bluetooth anew, so the remote is gone for some seconds then. The broadcast starts and stops without that.
     * Present only on a model with a calibration of its own. Every answer comes at once: what goes on is the state, and each new state an event {@link #EV_GLASSES}.
     */
    public static final String CAP_GLASSES = "glasses";
    /**
     * glasses.info: {@link #KEY_STATE}, with {@link #GLASSES_FAILED} also {@link #KEY_REASON}; {@link #KEY_HELD} (this module has the glasses), {@link #KEY_BUSY} (another module has them). While a module
     * has them, what it wants: {@link #KEY_VALUE}, {@link #KEY_SWAP_EYES}, {@link #KEY_GUARD_US}, {@link #KEY_TRIM_US}.
     */
    public static final String GLASSES_INFO = "info";
    /**
     * glasses.set {@link #KEY_VALUE}: {@link #GLASSES_READY}, the glasses are taken and nothing is sent, or {@link #GLASSES_ON}, they are told. With it {@link #KEY_SWAP_EYES}, {@link #KEY_GUARD_US} and
     * {@link #KEY_TRIM_US}, each as it was without a word. Answers as glasses.info with the state of that moment, mostly {@link #GLASSES_STARTING}, or {@link #KEY_REFUSED} with {@link #KEY_REASON}:
     * busy, {@link #GLASSES_NOT_A_VALUE}, {@link #GLASSES_NOT_NOW}.
     */
    public static final String GLASSES_SET = "set";
    /** glasses.back: this module lets go. The broadcast ends and the vendor's service gets its place back at once. Answers as glasses.info. */
    public static final String GLASSES_BACK = "back";
    /**
     * glasses states ({@link #KEY_STATE}): nobody has them; on the way, as at the first set and after the chip or Bluetooth has started anew; taken, and nothing is sent; the glasses are told, which
     * says nothing about whether a pair listens; the chip has another firmware than the one that the program was made for, and nothing was written; it did not work.
     */
    public static final String GLASSES_OFF = "off", GLASSES_STARTING = "starting", GLASSES_READY = "ready", GLASSES_ON = "on", GLASSES_OTHER_FIRMWARE = "other_firmware",
            GLASSES_FAILED = "failed";
    /**
     * Why it did not work (KEY_REASON with {@link #GLASSES_FAILED}). The first two heal by themselves: the chip does not answer; Android's Bluetooth is off or did not come back. The others stay until
     * the module has let go and asks again: an earlier program is still in the chip, and a restart of the projector takes it out; the chip did not keep the program or refused a command; no service of the
     * vendor that Core knows, or no certain way back to it.
     */
    public static final String GLASSES_NO_CHIP = "no_chip", GLASSES_BLUETOOTH = "bluetooth", GLASSES_RESTART = "restart", GLASSES_CHIP = "chip", GLASSES_SERVICE = "service";
    /** glasses refusals (KEY_REASON) beside busy: a value or a number outside of the limits; Android sleeps or goes down. */
    public static final String GLASSES_NOT_A_VALUE = "value", GLASSES_NOT_NOW = "not_now";

    // ---- event names (events.poll)
    /** Android went to sleep ("off") or woke ("on"). */
    public static final String EV_SCREEN = "screen";
    /** The input source is about to change (Core already gave the light back). */
    public static final String EV_SOURCE = "source";
    /** A menu feature changed: value = "ID=VALUE". */
    public static final String EV_FEATURE = "feature";
    /** The picture mode changed: value = the mode token. */
    public static final String EV_PICTURE_MODE = "picture_mode";
    /**
     * The vendor reported a signal change (level 12): value = "TYPE:TEXT" of its GmTvManager event, only types 0 (the
     * signal report, "status:N") and 13 (the HDR type, "Hdrtype:N", sent after the vendor's picture reload; the number
     * can be wrong, a module reads the HDR type itself).
     */
    public static final String EV_SIGNAL = "signal";
    /** Core took the light back from its holders (value = why). */
    public static final String EV_LIGHT_BACK = "light_back";
    /** The projector's 3D mode changed (level 6): value = the mode now (CAP_STEREO tokens, or off). */
    public static final String EV_STEREO = "stereo";
    /** The Bluetooth 3D glasses have another state (level 20): value = one of the GLASSES_ states. glasses.info has the reason of a failure. */
    public static final String EV_GLASSES = "glasses";

    /** The service action a module that runs while its served row is on implements; Core binds it while it may run. */
    public static final String ACTION_RUN = "org.lumen.module.action.RUN";

    // ---- keys
    public static final String KEY_OK = "ok";
    public static final String KEY_ERROR = "error";
    /** REFUSED: why, as the menu names it. light.state: why it is paused ({@link #KEY_PAUSED}). */
    public static final String KEY_REASON = "reason";
    public static final String KEY_ID = "id";
    public static final String KEY_VALUE = "value";
    /** dv_black: the corrected black floor of the Dolby Vision target in nit (String, four decimals: "0.0050"). */
    public static final String KEY_TMIN = "tmin";
    /** dv_black: how many Dolby Vision user files the unit holds (Integer). */
    public static final String KEY_FILES = "files";
    /** OP_READ without an id: parallel arrays of ids and values. */
    public static final String KEY_IDS = "ids";
    public static final String KEY_VALUES = "values";
    /** OP_READ without an id (level 15): the ids whose value the projector has and did not say now. No value may stand in for theirs. */
    public static final String KEY_UNREAD = "unread";
    /** OP_FEATURES: parallel arrays (ids, kinds, options joined by '|', min, max). */
    public static final String KEY_KINDS = "kinds";
    public static final String KEY_OPTIONS = "options";
    public static final String KEY_MIN = "min";
    public static final String KEY_MAX = "max";
    /** OP_INFO keys. */
    public static final String KEY_API = "api";
    public static final String KEY_MODEL = "model";
    public static final String KEY_LUMEN = "lumen";
    /** OP_INFO (level 5): the unit's product name (Build.MODEL) and the device name the user gave it. */
    public static final String KEY_NAME = "name";
    public static final String KEY_DEVICE = "device";
    /** OP_INFO: the Lumen version code of the image (ro.lumen.version_code), the catalog's min/max_lumen_code. */
    public static final String KEY_LUMEN_CODE = "lumen_code";
    public static final String KEY_SERIAL_SHA256 = "serial_sha256";
    /**
     * OP_INFO (a Core that has it; absent on older ones): the unit, the one value of the serial a Lumen server may get
     * (lumen-privacy UnitId: 4 hex digits of a slow hash, "" when the unit reports no real serial).
     */
    public static final String KEY_UNIT = "unit";
    /** OP_INFO (a Core that has it): the version of the projector's own firmware the image runs on, "" unknown. */
    public static final String KEY_STOCK = "stock";
    public static final String KEY_CAPABILITIES = "capabilities";
    /** OP_INFO: the oldest Core level still answered. */
    public static final String KEY_API_MIN = "api_min";
    /** Every answer: the sequence number of Core's latest event (a module polls events only when it moved). */
    public static final String KEY_EVENT_SEQ = "event_seq";
    /** OP_CAPS: names, verbs ('|'), limits ("k=v;k=v"). */
    public static final String KEY_NAMES = "names";
    public static final String KEY_VERBS = "verbs";
    public static final String KEY_LIMITS = "limits";
    /** session.open: the module's Binder (an IBinder), the only non-plain value the door takes. */
    public static final String KEY_TOKEN = "token";
    /** settings: the key, and all keys. */
    public static final String KEY_KEY = "key";
    public static final String KEY_KEYS = "keys";
    /** events.poll: since, the latest sequence, the events' sequence numbers (long[] as String "a,b"), names, values. */
    public static final String KEY_SINCE = "since";
    public static final String KEY_SEQ = "seq";
    public static final String KEY_SEQS = "seqs";
    /** light: per mille of the light's full scale (dim asks, Core answers what it wrote). */
    public static final String KEY_PERMILLE = "permille";
    /** light.user: the user's own light on the same scale. */
    public static final String KEY_USER = "user";
    /** light.dim: the ask was outside the limits and Core wrote the nearest allowed value. */
    public static final String KEY_CLAMPED = "clamped";
    /** light / dble: the ask came faster than the limit allows; nothing written this time. */
    public static final String KEY_LIMITED = "limited";
    /** light / dble: another holder has it (priority: off over dim). */
    public static final String KEY_BUSY = "busy";
    /** light.state: the light must stay as it is now. {@link #KEY_REASON} has the reason since level 18, one of the LIGHT_ words, and is not there without a pause. */
    public static final String KEY_PAUSED = "paused";
    /**
     * light.state (level 18): why it is paused. The light is off, the video is HDR, 3D is on, the game mode is on, the Boost is on, the iris is at a stop where the projector
     * drives the light itself (Dynamic, F5, F5.5, F7), the user has turned the vendor's dynamic black on, the vendor does not answer. The first of them that holds, in this
     * order. A word that a module does not know is a pause like the others.
     */
    public static final String LIGHT_OFF = "off", LIGHT_HDR = "hdr", LIGHT_3D = "3d", LIGHT_GAME = "game", LIGHT_BOOST = "boost", LIGHT_IRIS = "iris", LIGHT_DBLE = "dble",
            LIGHT_UNREAD = "unread";
    /** light.state: this module holds the light (dimmed or off). */
    public static final String KEY_HELD = "held";
    /** light.state: the user's own Turn off screen holds the light off. */
    public static final String KEY_USER_OFF = "user_off";
    /** frames.stats: mean luma, the bright end, the picture rows between bars, the luma histogram, scene pixels. */
    public static final String KEY_MEAN = "mean";
    public static final String KEY_HIGH = "high";
    public static final String KEY_TOP = "top";
    public static final String KEY_BOTTOM = "bottom";
    public static final String KEY_HIST = "hist";
    public static final String KEY_PIXELS = "pixels";
    /** frames.stats asks: the bar luma and the subtitle band left out (per mille). */
    public static final String KEY_BAR = "bar";
    public static final String KEY_SUBTITLE = "subtitle";
    /** frames.lit asks: the black level, the noise ceiling and the pixels allowed; answers the lit pixel count. */
    public static final String KEY_BLACK = "black";
    public static final String KEY_NOISE_MAX = "noise_max";
    public static final String KEY_ALLOWANCE = "allowance";
    public static final String KEY_LIT = "lit";
    /** frames.level (level 1): the brightest 0.05 %. */
    public static final String KEY_LEVEL = "level";
    /**
     * frames.stats: the dynamic black's own measures of the picture between the bars, subtitles included: the level of
     * the brightest 0.05 % by each pixel's brightest channel, the near-white pixels that are not warm (code 250 or more)
     * and the pixels counted for both.
     */
    public static final String KEY_PEAK = "peak";
    public static final String KEY_WHITE = "white";
    public static final String KEY_AREA = "area";
    /** frames answers: the frame's number (each call answers the first frame newer than the caller's last). */
    public static final String KEY_FRAME_SEQ = "seq";
    /** frames asks: answer the first frame newer than this number (the caller's own last; none: this session's last). */
    public static final String KEY_AFTER = "after";
    /** dble.off asks: the caller drives the laser itself and owns DBLE while it holds it (1). */
    public static final String KEY_OWNER = "owner";
    /** frames.info and every dble answer: the user's DBLE strength, {@link #DBLE_LOW}, {@link #DBLE_HIGH} or "" unknown. */
    public static final String KEY_DBLE_LEVEL = "dble_level";
    public static final String DBLE_LOW = "low", DBLE_HIGH = "high";
    /** frames.info: the capture size. */
    public static final String KEY_WIDTH = "width";
    public static final String KEY_HEIGHT = "height";
    /** hdmi_audio.pcm asks and every hdmi_audio answer says: LPCM channels the inputs advertise (2 = stock). */
    public static final String KEY_CHANNELS = "channels";
    /** hdmi_audio: the sound output is HDMI eARC with the link up now. */
    public static final String KEY_EARC = "earc";
    /** hdmi_audio: the path received PCM takes on this family ("dsp": the vendor's own sound path). */
    public static final String KEY_ROUTE = "route";
    /** hdmi_audio: the inputs that read the changed EDID since it was bound. */
    public static final String KEY_PORTS = "ports";
    /** hdmi_audio.pcm: not done, {@link #KEY_REASON} says why (no_earc, busy, edid, bridge, channels). */
    public static final String KEY_REFUSED = "refused";
    /** control: a yes/no answer or ask (awake, muted, picture off, lens memory present). */
    public static final String KEY_ON = "on";
    /** control.lens_step, control.corner_step: how many steps. */
    public static final String KEY_STEPS = "steps";
    /** control.lens_memory: the stored positions' ids (int[]); control.lens_recall: the one to move to (an int). */
    public static final String KEY_SLOTS = "slots";
    public static final String KEY_SLOT = "slot";
    /** control.lens_memory: the id the lens stands on (-1: none) and whether a move runs. */
    public static final String KEY_CURRENT = "current";
    public static final String KEY_MOVING = "moving";
    /** control.corners: x and y of the top left, top right, bottom right and bottom left corner in pixels of the panel (int[8]); in the call true: read them. */
    public static final String KEY_POINTS = "points";
    /** stereo.receiver: the HDMI input the receiver reads (the receiver's own port number). */
    public static final String KEY_PORT = "port";
    /**
     * signal.info: the HDMI input's rate in 1/100 Hz, the nominal rate of the timing (2397 for 23.976 Hz, 5994 for 59.94),
     * 0 = no input with a signal; and in mHz (level 14: 23976, 59940), absent when there is none.
     */
    public static final String KEY_RATE_CENTI = "rate_centi";
    public static final String KEY_RATE_MILLI = "rate_milli";
    /**
     * signal.info, level 14, each absent when unknown, none ever stands in for another: the frame rate of the film an app
     * plays in mHz (only over the apps and only while it is proven), the panel's own timing in whole Hz (over the apps),
     * and Android's display mode in 1/100 Hz.
     */
    public static final String KEY_VIDEO_MILLI = "video_milli";
    public static final String KEY_PANEL_HZ = "panel_hz";
    public static final String KEY_ANDROID_CENTI = "android_centi";
    /**
     * signal.info, level 19, for who names it in {@link #KEY_WANT}: HGiG is on in the game menu of the projector (Boolean), so the console maps the tones and the
     * projector's own tone mapping is off. Absent where the model has no HGiG or did not say. The vendor drops it with the game mode and with every change of the input.
     */
    public static final String KEY_HGIG = "hgig";
    /** stereo.receiver: the signal is interlaced. */
    public static final String KEY_INTERLACED = "interlaced";
    /** stereo.receiver: the HDMI 3D_Structure the source announces (0 frame packing, 6 top and bottom, 8 side by side
     *  half, 3 side by side full ...), -1 when it announces none. */
    public static final String KEY_STRUCTURE = "structure";
    /** kmod: the running kernel's profile (kprofiles.tsv), the image's hub API for it, per module states and reasons. */
    public static final String KEY_PROFILE = "profile";
    public static final String KEY_HUB_API = "hub_api";
    public static final String KEY_STATES = "states";
    public static final String KEY_REASONS = "reasons";
    /** cec.send: the message's bytes (int[]); cec.history: the messages ("80:9D:10:00") and their directions. */
    public static final String KEY_FRAME = "frame";
    public static final String KEY_FRAMES = "frames";
    public static final String KEY_DIRS = "dirs";
    /** cec.history: when each message was, epoch milliseconds as text ("" when the history does not say). */
    public static final String KEY_TIMES = "times";
    /** cec.info: the projector's own physical address; cec.devices: each device's logical and physical address, its
     *  primary device type, vendor ID and power status (the framework's values, -1 unknown). */
    public static final String KEY_PHYSICAL = "physical";
    public static final String KEY_LOGICAL = "logical";
    public static final String KEY_PHYSICALS = "physicals";
    public static final String KEY_TYPES = "types";
    public static final String KEY_VENDORS = "vendors";
    public static final String KEY_POWERS = "powers";
    /** edid: each file's size in bytes and its bytes as hex. */
    public static final String KEY_SIZES = "sizes";
    public static final String KEY_DATA = "data";
    /** hdmi_dv: the HDMI inputs whose Dolby Vision is off (int[]). */
    public static final String KEY_OFF = "off";
    /** colorspace.info: the input shows a signal (Boolean), the vendor's HDR type and colour space label (Integer), the
     *  game picture is on (Boolean), the picture mode token (String). */
    public static final String KEY_PRESENT = "present";
    public static final String KEY_HDR_TYPE = "hdr_type";
    public static final String KEY_LABEL = "label";
    public static final String KEY_GAME = "game";
    public static final String KEY_MODE = "mode";
    /** colorspace.info: the vendor switches the colour space in the lens mode now (Boolean), absent = not told. */
    public static final String KEY_SWITCHABLE = "switchable";
    /**
     * colorspace.info (level 19): true where the game menu of the stock has the colour space, so that a write is at home in a game too. It is never false: not there means that the
     * stock keeps it out of a game, or that nobody knows.
     */
    public static final String KEY_IN_GAME = "in_game";
    /** glasses (level 20): what they have now; the other eye comes first (Boolean); so many microseconds both eyes stay shut at each edge of a picture, and so many later than calibrated the eyes
     *  open (Integer, the limits guard_min_us, guard_max_us and trim_max_us, which counts to both sides). */
    public static final String KEY_STATE = "state", KEY_SWAP_EYES = "swap_eyes", KEY_GUARD_US = "guard_us", KEY_TRIM_US = "trim_us";

    // ---- errors (KEY_ERROR)
    /** The caller is not signed by a key the Core trusts for this operation. */
    public static final String ERR_DENIED = "denied";
    public static final String ERR_UNKNOWN_OP = "unknown_op";
    public static final String ERR_BAD_ARGS = "bad_args";
    /** The projector app has not started its menu engine yet. */
    public static final String ERR_NOT_READY = "not_ready";
    public static final String ERR_REFUSED = "refused";
    public static final String ERR_FAILED = "failed";
    public static final String ERR_TIMEOUT = "timeout";
    /** A limit of the Core (settings size, a session without a token). */
    public static final String ERR_LIMIT = "limit";

    // ---- the module side
    /** A module's menu rows, an asset of its APK (ModuleRows grammar). */
    public static final String ROWS_ASSET = "lumen_module/rows.tsv";
    /**
     * Where a module's rows stand (ModuleRows places: {@code beside ID ANCHOR ...}), an asset of its APK next to the rows:
     * a Core that predates it never reads it and keeps the rows at their section's end.
     */
    public static final String PLACES_ASSET = "lumen_module/places.tsv";
    /** A module's kernel modules, an asset of its APK (lumen-core KmodRows grammar), the .ko files next to it. */
    public static final String KMOD_ASSET = "lumen_kmod/kmod.rows";
    /** The key of a row's value in the module's settings store in Core (settings.get "row.ID" reads it too). */
    public static final String ROW_KEY_PREFIX = "row.";

    /** The settings key of row {@code id}'s value. */
    public static String rowKey(String id) {
        return ROW_KEY_PREFIX + id;
    }

    /**
     * Level 5: the key of a running module's live line under its row {@code id} (settings.put NOTE_KEY_PREFIX + ID):
     * while the row is on, the menu shows that text under it instead of the row's summary (the network API app: its
     * pairing code and address); a module removes it when it stops, and Core ignores it while the row is off.
     */
    public static final String NOTE_KEY_PREFIX = "note.";

    public static String noteKey(String id) {
        return NOTE_KEY_PREFIX + id;
    }

    /** True when {@code op} names a family capability ("light.set"): its part before the separator. */
    public static String capabilityOf(String op) {
        if (op == null) return null;
        int i = op.indexOf(CAPABILITY_SEPARATOR);
        return i <= 0 || i == op.length() - 1 ? null : op.substring(0, i);
    }
}
