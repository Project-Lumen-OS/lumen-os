// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
// Author: HDMI-CEC Inspector 2.1.0a by Avalones
'use strict';

/*
 * HDMI-CEC data tables.
 * Based on:
 *  - HDMI Specification 2.1 (CEC 2.0), section 11 "CEC Consumer Electronics
 *    Control" (Tables 11-13..11-31), which extend the HDMI 1.4b CEC tables
 *  - HDMI 1.4b / CEC 1.4 (CEC Tables 8-32) for messages unchanged in 2.1
 *  - linux/cec.h (CEC_MSG_* / CEC_OP_* defines), cross-checked against the spec
 *  - Message catalog style of CEC-O-MATIC (https://www.cec-o-matic.com/)
 *
 * CEC 2.0 items verified against the 2.1 text: <Give/Report Features> (0xA5/0xA6),
 * <Request/Report Current Latency> (0xA7/0xA8), the [All Device Types] /
 * [Device Features] / [RC Profile] operands, [Primary Device Type], and the
 * CEC 2.0 UI Command names (Table 11-31).
 */

const CEC_LA = [
  'TV', 'Recording Device 1', 'Recording Device 2', 'Tuner 1',
  'Playback Device 1', 'Audio System', 'Tuner 2', 'Tuner 3',
  'Playback Device 2', 'Recording Device 3', 'Tuner 4', 'Playback Device 3',
  'Backup 1', 'Backup 2', 'Specific Use', 'Unregistered / Broadcast'
];

// ISO 639.2 alpha-3 language codes for the [Menu Language] operand (CEC references
// ISO 639.2). Codes not listed here are displayed as-is.
const LANG_NAMES = {
  afr: 'Afrikaans', amh: 'Amharic', ara: 'Arabic', arm: 'Armenian', asm: 'Assamese',
  eus: 'Basque', bel: 'Belarusian', ben: 'Bengali', bos: 'Bosnian', bul: 'Bulgarian',
  bur: 'Burmese', cat: 'Catalan', ces: 'Czech', chi: 'Chinese', nld: 'Dutch',
  dan: 'Danish', deu: 'German', eng: 'English', epo: 'Esperanto', est: 'Estonian',
  fin: 'Finnish', fra: 'French', fre: 'French', kat: 'Georgian', ell: 'Greek',
  heb: 'Hebrew', hin: 'Hindi', hrv: 'Croatian', hun: 'Hungarian', ind: 'Indonesian',
  isl: 'Icelandic', ita: 'Italian', jav: 'Javanese', jpn: 'Japanese', kan: 'Kannada',
  kaz: 'Kazakh', khm: 'Khmer', kor: 'Korean', lao: 'Lao', lav: 'Latvian',
  lit: 'Lithuanian', mkd: 'Macedonian', mal: 'Malayalam', mar: 'Marathi', msa: 'Malay',
  mya: 'Burmese', nep: 'Nepali', nor: 'Norwegian', pan: 'Punjabi', fas: 'Persian',
  per: 'Persian', pol: 'Polish', por: 'Portuguese', pus: 'Pashto', ron: 'Romanian',
  rus: 'Russian', srp: 'Serbian', sin: 'Sinhala', slo: 'Slovak', slv: 'Slovenian',
  spa: 'Spanish', swa: 'Swahili', swe: 'Swedish', tam: 'Tamil', tel: 'Telugu',
  tha: 'Thai', tur: 'Turkish', ukr: 'Ukrainian', urd: 'Urdu', uzb: 'Uzbek',
  vie: 'Vietnamese', zho: 'Chinese', zu: 'Zulu'
};

// HDMI 2.1 Table 11-30 [CEC Version]: 0x04 "Version 1.3a", 0x05 "Version 1.4 /
// 1.4a / 1.4b", 0x06 "Version 2.0". Values 0x05 and below shall not be used by
// CEC 2.0 devices; 0x07-0x3F reserved (backward compatible), 0x40-0xFF reserved.
const CEC_VERSION = { 4: '1.3a', 5: '1.4/1.4a/1.4b', 6: '2.0' };

// HDMI 2.1 Table 11-30 [Primary Device Type] (H14b [Device Type], renamed in
// CEC 2.0) / linux CEC_OP_PRIM_DEVTYPE_*. Value 6 is "Pure CEC Switch" in 2.0.
const PRIM_DEVTYPE = {
  0: 'TV', 1: 'Recording Device', 2: 'Reserved', 3: 'Tuner',
  4: 'Playback Device', 5: 'Audio System', 6: 'Pure CEC Switch', 7: 'Processor'
};

// HDMI 2.1 Table 11-30 [All Device Types] (operand of <Report Features>): one
// bit per device type the device supports (default 0), including its Primary
// Device Type. Bits 1-0 reserved.
const ALL_DEV_TYPES = {
  0x80: 'TV', 0x40: 'Recording Device', 0x20: 'Tuner',
  0x10: 'Playback Device', 0x08: 'Audio System', 0x04: 'CEC Switch'
};

// HDMI 2.1 Table 11-30 [Device Features] (operand of <Report Features>): bit 7
// is the [Device Features Extension] flag (operand continues in the next byte);
// bits 6-1 flag feature support (Tables 11-4 / 11-5); bit 0 reserved. CEC 2.0
// uses a single byte; the extension flag allows further bytes in later versions.
const DEVICE_FEATURES = {
  0x80: 'Extension (continues)', 0x40: 'TV supports <Record TV Screen>',
  0x20: 'TV supports <Set OSD String>', 0x10: 'Deck Control',
  0x08: 'Set Audio Rate', 0x04: 'ARC Tx (sink)', 0x02: 'ARC Rx (source)'
};

// HDMI 1.4 CEC Table 29 [Abort Reason] / linux cec.h CEC_OP_ABORT_* (0-5).
const ABORT_REASON = {
  0: 'Unrecognized opcode', 1: 'Not in correct mode to respond',
  2: 'Cannot provide source', 3: 'Invalid operand',
  4: 'Refused', 5: 'Unable to determine'
};

// HDMI 2.1 Table 11-31 [UI Command Codes] (H14b CEC Table 30, extended in CEC
// 2.0). Names updated in CEC 2.0 (spec "(d)"): 0x00 Select / OK, 0x09 Device
// Root Menu, 0x0A Device Setup Menu, 0x0D Back, 0x4B Skip Forward, 0x4C Skip
// Backward. 0x58-0x5A are new in CEC 2.0.
const UI_COMMAND = {
  0x00: 'Select / OK', 0x01: 'Up', 0x02: 'Down', 0x03: 'Left', 0x04: 'Right',
  0x05: 'Right-Up', 0x06: 'Right-Down', 0x07: 'Left-Up', 0x08: 'Left-Down',
  0x09: 'Device Root Menu', 0x0a: 'Device Setup Menu', 0x0b: 'Contents Menu',
  0x0c: 'Favorite Menu', 0x0d: 'Back',
  0x10: 'Media Top Menu', 0x11: 'Media Context-Sensitive Menu',
  0x1d: 'Number Entry Mode', 0x1e: 'Number 11', 0x1f: 'Number 12',
  0x20: 'Number 0 or Number 10', 0x21: 'Number 1', 0x22: 'Number 2',
  0x23: 'Number 3', 0x24: 'Number 4', 0x25: 'Number 5', 0x26: 'Number 6',
  0x27: 'Number 7', 0x28: 'Number 8', 0x29: 'Number 9',
  0x2a: 'Dot', 0x2b: 'Enter', 0x2c: 'Clear', 0x2f: 'Next Favorite',
  0x30: 'Channel Up', 0x31: 'Channel Down', 0x32: 'Previous Channel',
  0x33: 'Sound Select', 0x34: 'Input Select', 0x35: 'Display Information',
  0x36: 'Help', 0x37: 'Page Up', 0x38: 'Page Down',
  0x40: 'Power', 0x41: 'Volume Up', 0x42: 'Volume Down', 0x43: 'Mute',
  0x44: 'Play', 0x45: 'Stop', 0x46: 'Pause', 0x47: 'Record',
  0x48: 'Rewind', 0x49: 'Fast forward', 0x4a: 'Eject',
  0x4b: 'Skip Forward', 0x4c: 'Skip Backward',
  0x4d: 'Stop-Record', 0x4e: 'Pause-Record',
  0x50: 'Angle', 0x51: 'Sub picture', 0x52: 'Video on Demand',
  0x53: 'Electronic Program Guide', 0x54: 'Timer Programming',
  0x55: 'Initial Configuration', 0x56: 'Select Broadcast Type',
  0x57: 'Select Sound Presentation',
  0x58: 'Audio Description (CEC 2.0)',
  0x59: 'Internet (CEC 2.0)', 0x5a: '3D Mode (CEC 2.0)',
  0x60: 'Play Function', 0x61: 'Pause-Play Function',
  0x62: 'Record Function', 0x63: 'Pause-Record Function',
  0x64: 'Stop Function', 0x65: 'Mute Function',
  0x66: 'Restore Volume Function', 0x67: 'Tune Function',
  0x68: 'Select Media Function', 0x69: 'Select A/V Input Function',
  0x6a: 'Select Audio Input Function', 0x6b: 'Power Toggle Function',
  0x6c: 'Power Off Function', 0x6d: 'Power On Function',
  0x71: 'F1 (Blue)', 0x72: 'F2 (Red)', 0x73: 'F3 (Green)',
  0x74: 'F4 (Yellow)', 0x75: 'F5', 0x76: 'Data Control'
};

// HDMI 1.4 CEC Table 29 [Power Status] / linux CEC_OP_POWER_STATUS_*.
const POWER_STATUS = { 0: 'On', 1: 'Standby', 2: 'In transition Standby to On', 3: 'In transition On to Standby' };

// HDMI 1.4 CEC Table 29 [Deck Info].
const DECK_INFO = {
  0x11: 'Play', 0x12: 'Record', 0x13: 'Play Reverse', 0x14: 'Still',
  0x15: 'Slow', 0x16: 'Slow Reverse', 0x17: 'Fast Forward', 0x18: 'Fast Reverse',
  0x19: 'No Media', 0x1a: 'Stop', 0x1b: 'Skip Forward / Wind', 0x1c: 'Skip Reverse / Rewind',
  0x1d: 'Index Search Forward', 0x1e: 'Index Search Reverse', 0x1f: 'Other Status'
};

// HDMI 1.4 CEC Table 29 [Deck Control Mode].
const DECK_CONTROL_MODE = {
  1: 'Skip Forward / Wind', 2: 'Skip Reverse / Rewind', 3: 'Stop', 4: 'Eject'
};

// HDMI 1.4 CEC Table 29 [Play Mode].
const PLAY_MODE = {
  0x24: 'Play Forward', 0x20: 'Play Reverse', 0x25: 'Play Still',
  0x05: 'Fast Forward (min)', 0x06: 'Fast Forward (med)', 0x07: 'Fast Forward (max)',
  0x09: 'Fast Reverse (min)', 0x0a: 'Fast Reverse (med)', 0x0b: 'Fast Reverse (max)',
  0x15: 'Slow Forward (min)', 0x16: 'Slow Forward (med)', 0x17: 'Slow Forward (max)',
  0x19: 'Slow Reverse (min)', 0x1a: 'Slow Reverse (med)', 0x1b: 'Slow Reverse (max)'
};

// HDMI 1.4 CEC Table 29 [Record Status Info] (used by <Record Status>).
const REC_STATUS = {
  0x01: 'Recording currently selected source', 0x02: 'Recording Digital Service',
  0x03: 'Recording Analogue Service', 0x04: 'Recording External input',
  0x05: 'No recording - unable to record Digital Service',
  0x06: 'No recording - unable to record Analogue Service',
  0x07: 'No recording - unable to select required service',
  0x09: 'No recording - invalid External Plug number',
  0x0a: 'No recording - invalid External Physical Address',
  0x0b: 'No recording - CA system not supported',
  0x0c: 'No recording - No or Insufficient CA Entitlements',
  0x0d: 'No recording - Not allowed to copy source',
  0x0e: 'No recording - No further copies allowed',
  0x10: 'No recording - no media', 0x11: 'No recording - playing',
  0x12: 'No recording - already recording', 0x13: 'No recording - media protected',
  0x14: 'No recording - no source signal', 0x15: 'No recording - media problem',
  0x16: 'No recording - not enough space', 0x17: 'No recording - Parental Lock On',
  0x1a: 'Recording terminated normally', 0x1b: 'Recording has already terminated',
  0x1f: 'No recording - other reason'
};

// HDMI 1.4 CEC Table 29 [Record Source Type] / [External Source Specifier].
const REC_SRC_TYPE = {
  1: 'Own source', 2: 'Digital Service', 3: 'Analogue Service',
  4: 'External Plug', 5: 'External Physical Address'
};

// HDMI 1.4 CEC Table 29 [Digital Broadcast System] / CEC Table 32.
// 0x00-0x02 are legacy generic formats; new devices use the specific formats
// starting at 0x08.
const RECORD_SRC_DIG_BCAST = {
  0x00: 'ARIB generic', 0x01: 'ATSC generic', 0x02: 'DVB generic',
  0x08: 'ARIB-BS', 0x09: 'ARIB-CS', 0x0a: 'ARIB-T',
  0x10: 'ATSC Cable', 0x11: 'ATSC Satellite', 0x12: 'ATSC Terrestrial',
  0x18: 'DVB-C', 0x19: 'DVB-S', 0x1a: 'DVB S2', 0x1b: 'DVB-T'
};

// HDMI 1.4 CEC Table 29 [Analogue Broadcast Type] (for <Record On> / <Select Analogue Service>).
const RECORD_SRC_ANA_BCAST_TYPE = { 0x00: 'Cable', 0x01: 'Satellite', 0x02: 'Terrestrial' };

// HDMI 1.4 CEC Table 31 [Broadcast System] (analogue sound/video carriers).
const BCAST_SYSTEM = {
  0x00: 'PAL B/G', 0x01: "SECAM L'", 0x02: 'PAL M', 0x03: 'NTSC M',
  0x04: 'PAL I', 0x05: 'SECAM DK', 0x06: 'SECAM B/G', 0x07: 'SECAM L',
  0x08: 'PAL DK', 0x1f: 'Other System'
};

// HDMI 1.4 CEC Table 29 [Recording Sequence] (day bitmask used by the timer messages).
const REC_SEQ_BITS = [
  [0x01, 'Sunday'], [0x02, 'Monday'], [0x04, 'Tuesday'], [0x08, 'Wednesday'],
  [0x10, 'Thursday'], [0x20, 'Friday'], [0x40, 'Saturday']
];

// HDMI 1.4 CEC Table 29 [Audio Mute Status] (bit 7 of [Audio Status]).
const AUD_MUTE_STATUS = { 0: 'Audio Mute Off', 1: 'Audio Mute On' };

// HDMI 1.4 CEC Table 29 [Audio Rate] (used by <Set Audio Rate>).
// Values 0x00-0x06 are specified; the "Narrow Range Control (HDMI Transparent)"
// group that follows has no extractable values in the 1.4b text.
const AUD_RATE = {
  0: 'Rate Control Off',
  1: 'Standard Rate: 100%', 2: 'Fast Rate: Max 101%', 3: 'Slow Rate: Min 99%',
  4: 'Wide Range Standard Rate: 100.0%', 5: 'Wide Range Fast Rate: Max 100.1%',
  6: 'Wide Range Slow Rate: Min 99.9%'
};

// HDMI 1.4 CEC Table 29 [Audio Format ID] / [Audio Format Code] (CEC 2.0 <Report/Request Short Audio Descriptor>).
const AUDIO_FORMAT_ID = { 0: 'CEA-861', 1: 'CEA-861 with CXT' };

// HDMI 1.4 CEC Table 29 [System Audio Status] (used by <Set System Audio Mode> etc.).
const SYS_AUD_STATUS = { 0: 'Off', 1: 'On' };

// HDMI 1.4 CEC Table 29 [Display Control] (used by <Set OSD String>).
// 2-bit value: 0b00 default time, 0b01 until cleared, 0b10 clear previous.
const DISP_CONTROL = {
  0: 'Display for default time', 1: 'Display until cleared',
  2: 'Clear previous message', 3: 'Reserved for future use'
};

// HDMI 2.1 Table 10-29 [Latency Flags] (operand of <Report Current Latency>):
// bit 2 [Low-Latency Mode] (0 normal, 1 low-latency); bits 1-0 [Audio Output
// Compensated] (0 N/A, 1 compensated, 2 not compensated, 3 partially delayed);
// bits 7-3 reserved.
const LATENCY_FLAGS = { 0x04: 'Low-Latency Mode' };

/*
 * Opcode definitions.
 * Field types: byte | enum | u16 | pa | vendor | lang | text | bits | hex |
 *              bcd_time | bcd_hm | aud_status
 * Field props: n=name, t=type, e=enum/map, cond={field,v} conditional include,
 *              opcodeRef=resolve byte as opcode name, min/max/len for text/hex,
 *              id=capture key for cond.
 * Operand order and membership follow HDMI 1.4 CEC Tables 8-26 (message
 * descriptions) and CEC Table 29 (operand descriptions). Where the spec packs
 * several bit-fields into one byte without extractable bit positions (timer
 * status data, tuner device info flag byte, digital service identification),
 * the bytes are shown as hex rather than guessed.
 */
const OPCODES = {
  // --- General protocol ---
  // HDMI 1.4 CEC Table 22: <Feature Abort> 0x00, operands [Feature Opcode][Abort Reason].
  0x00: {
    name: 'Feature Abort', feature: 'General Protocol',
    fields: [
      { n: 'Feature Opcode', t: 'byte', opcodeRef: true },
      { n: 'Abort Reason', t: 'enum', e: ABORT_REASON }
    ]
  },
  // HDMI 1.4 CEC Table 22: <Abort> 0xFF, "reserved for testing purposes", parameters: None.
  0xff: { name: 'Abort (test)', feature: 'General Protocol', fields: [] },

  // --- System information ---
  0x83: { name: 'Give Physical Address', feature: 'System Information', fields: [] },
  0x84: {
    name: 'Report Physical Address', feature: 'System Information',
    fields: [
      { n: 'Physical Address', t: 'pa' },
      { n: 'Primary Device Type', t: 'enum', e: PRIM_DEVTYPE }
    ]
  },
  // HDMI 1.4 CEC Table 13: <CEC Version> 0x9E [CEC Version]; <Get CEC Version> 0x9F (no operands).
  0x9e: { name: 'CEC Version', feature: 'System Information', fields: [{ n: 'CEC Version', t: 'enum', e: CEC_VERSION }] },
  0x9f: { name: 'Get CEC Version', feature: 'System Information', fields: [] },
  // HDMI 1.4: <Get Menu Language> = 0x91, <Set Menu Language> = 0x32, operand [Language] (ISO 639-2, 3 bytes).
  0x91: { name: 'Get Menu Language', feature: 'System Information', fields: [] },
  0x32: { name: 'Set Menu Language', feature: 'System Information', fields: [{ n: 'Menu Language', t: 'lang' }] },
  // HDMI 2.1 Table 11-16: <Give Features> 0xA5 (no operands) elicits <Report Features>.
  0xa5: { name: 'Give Features', feature: 'System Information', fields: [] },
  // HDMI 2.1 Table 11-16: <Report Features> 0xA6 announces the device's CEC version,
  // device types and feature support. [RC Profile] and [Device Features] are variable
  // length (bit 7 of each first byte is the extension flag); CEC 2.0 uses 1 byte each.
  0xa6: {
    name: 'Report Features', feature: 'System Information',
    fields: [
      { n: 'CEC Version', t: 'enum', e: CEC_VERSION },
      { n: 'All Device Types', t: 'bits', e: ALL_DEV_TYPES },
      { n: 'RC Profile', t: 'hex', len: 1 },
      { n: 'Device Features', t: 'bits', e: DEVICE_FEATURES }
    ]
  },

  // --- One Touch Play / record / view-on ---
  // HDMI 1.4: <Active Source> 0x82 [Physical Address].
  0x82: { name: 'Active Source', feature: 'One Touch Play', fields: [{ n: 'Physical Address', t: 'pa' }] },
  0x04: { name: 'Image View On', feature: 'One Touch Play', fields: [] },
  0x0d: { name: 'Text View On', feature: 'One Touch Play', fields: [] },

  // --- Standby ---
  0x36: { name: 'Standby', feature: 'System Standby', fields: [] },
  // HDMI 1.4: <Inactive Source> 0x9d carries the [Physical Address] of the source going inactive.
  0x9d: { name: 'Inactive Source', feature: 'System Standby', fields: [{ n: 'Physical Address', t: 'pa' }] },

  // --- Routing control ---
  0x85: { name: 'Request Active Source', feature: 'Routing Control', fields: [] },
  // HDMI 1.4: <Routing Change> 0x80 operands are [Original Address] then [New Address].
  0x80: {
    name: 'Routing Change', feature: 'Routing Control',
    fields: [
      { n: 'Original Address', t: 'pa' },
      { n: 'New Address', t: 'pa' }
    ]
  },
  // HDMI 1.4: <Routing Information> 0x81 has a single operand [Physical Address].
  0x81: { name: 'Routing Information', feature: 'Routing Control', fields: [{ n: 'Physical Address', t: 'pa' }] },
  // HDMI 1.4: <Set Stream Path> 0x86 has a single operand [Physical Address].
  0x86: { name: 'Set Stream Path', feature: 'Routing Control', fields: [{ n: 'Physical Address', t: 'pa' }] },

  // --- Recording ---
  // HDMI 1.4 [Record Source] = {[Record Source Type]} | {[Record Source Type][Digital Service
  // Identification]} | {[Record Source Type][Analogue Broadcast Type][Analogue Frequency]
  // [Broadcast System]} | {[Record Source Type][External Plug]} | {[Record Source Type]
  // [External Physical Address]}. The digital branch packs [Service Identification Method]
  // (1 bit) with [Digital Broadcast System] (7 bits) in one byte, so it is shown as hex.
  0x09: {
    name: 'Record On', feature: 'One Touch Record',
    fields: [
      { n: 'Record Source Type', t: 'enum', e: REC_SRC_TYPE, id: 'recSrc' },
      { n: 'Digital Service Identification (method + broadcast system + service ID)', t: 'hex', len: 7, cond: { field: 'recSrc', v: 2 } },
      { n: 'Analogue Broadcast Type', t: 'enum', e: RECORD_SRC_ANA_BCAST_TYPE, cond: { field: 'recSrc', v: 3 } },
      { n: 'Analogue Frequency (62.5n kHz)', t: 'u16', cond: { field: 'recSrc', v: 3 } },
      { n: 'Broadcast System (analogue)', t: 'enum', e: BCAST_SYSTEM, cond: { field: 'recSrc', v: 3 } },
      { n: 'External Plug', t: 'byte', cond: { field: 'recSrc', v: 4 } },
      { n: 'External Physical Address', t: 'pa', cond: { field: 'recSrc', v: 5 } }
    ]
  },
  0x0a: { name: 'Record Status', feature: 'One Touch Record', fields: [{ n: 'Record Status Info', t: 'enum', e: REC_STATUS }] },
  0x0b: { name: 'Record Off', feature: 'One Touch Record', fields: [] },
  0x0f: { name: 'Record TV Screen', feature: 'One Touch Record', fields: [] },

  // --- Timer programming ---
  // HDMI 1.4 timer messages carry no [Timer ID] operand (the string "Timer ID"
  // does not occur in the 1.4b spec); timer blocks are identified by content.
  // <Clear ... Timer>: parameters "See <Set ... Timer> message" -> shown as hex.
  0x33: {
    name: 'Clear Analogue Timer', feature: 'Timer Programming',
    fields: [{ n: 'Timer block (operands per <Set Analogue Timer>)', t: 'hex', len: -1 }]
  },
  // HDMI 1.4: [Day of Month][Month of Year][Start Time][Duration][Recording Sequence]
  // [Analogue Broadcast Type][Analogue Frequency][Broadcast System]. [Start Time] and
  // [Duration] are 2-byte BCD (hour+minute).
  0x34: {
    name: 'Set Analogue Timer', feature: 'Timer Programming',
    fields: [
      { n: 'Day of Month', t: 'byte' },
      { n: 'Month of Year', t: 'byte' },
      { n: 'Start Time', t: 'bcd_hm' },
      { n: 'Duration (hours:minutes)', t: 'bcd_hm' },
      { n: 'Recording Sequence', t: 'bits', e: Object.fromEntries(REC_SEQ_BITS) },
      { n: 'Analogue Broadcast Type', t: 'enum', e: RECORD_SRC_ANA_BCAST_TYPE },
      { n: 'Analogue Frequency (62.5n kHz)', t: 'u16' },
      { n: 'Broadcast System (analogue)', t: 'enum', e: BCAST_SYSTEM }
    ]
  },
  // HDMI 1.4 [Timer Status Data] = [Timer overlap warning] (1 bit) + [Media Info] (2 bits)
  // + [Timer Programmed Info] (5 or 21 bits, incl. optional [Duration Available]).
  // Bit positions are not extractable from the 1.4b text, so the packed bytes are
  // shown as hex. Documented values: overlap 0 "No overlap" / 1 "Timer blocks overlap";
  // media 0b00 present+unprotected / 0b01 present+protected / 0b10 not present / 0b11 future;
  // programmed indicator 0 "Not programmed" / 1 "Programmed"; programmed info 0b1000 enough
  // space / 0b1001 not enough / 0b1011 might not be enough / 0b1010 no media info;
  // not-programmed error 0b0001 no free timer / 0b0010 date out of range / 0b0011 recording
  // sequence error / 0b0100 invalid external plug / 0b0101 invalid external physical address /
  // 0b0110 CA system not supported / 0b0111 no or insufficient CA entitlements / 0b1000 does
  // not support resolution / 0b1001 parental lock on / 0b1010 clock failure / 0b1110 duplicate.
  0x35: {
    name: 'Timer Status', feature: 'Timer Programming',
    fields: [{ n: 'Timer Status Data (overlap / media / programmed-info bits)', t: 'hex', len: -1 }]
  },
  // HDMI 1.4: [Timer Cleared Status Data] only: 0x00 not cleared-recording, 0x01 not
  // cleared-no matching, 0x02 not cleared-no info, 0x80 cleared.
  0x43: {
    name: 'Timer Cleared Status', feature: 'Timer Programming',
    fields: [{
      n: 'Timer Cleared Status Data', t: 'enum',
      e: { 0x00: 'Timer not cleared - recording', 0x01: 'Timer not cleared - no matching', 0x02: 'Timer not cleared - no info available', 0x80: 'Timer cleared' }
    }]
  },
  0x99: {
    name: 'Clear Digital Timer', feature: 'Timer Programming',
    fields: [{ n: 'Timer block (operands per <Set Digital Timer>)', t: 'hex', len: -1 }]
  },
  0xa1: {
    name: 'Clear External Timer', feature: 'Timer Programming',
    fields: [{ n: 'Timer block (operands per <Set External Timer>)', t: 'hex', len: -1 }]
  },
  // HDMI 1.4: [Day of Month][Month of Year][Start Time][Duration][Recording Sequence]
  // [Digital Service Identification] (7 bytes, see <Record On> note).
  0x97: {
    name: 'Set Digital Timer', feature: 'Timer Programming',
    fields: [
      { n: 'Day of Month', t: 'byte' },
      { n: 'Month of Year', t: 'byte' },
      { n: 'Start Time', t: 'bcd_hm' },
      { n: 'Duration (hours:minutes)', t: 'bcd_hm' },
      { n: 'Recording Sequence', t: 'bits', e: Object.fromEntries(REC_SEQ_BITS) },
      { n: 'Digital Service Identification (method + broadcast system + service ID)', t: 'hex', len: 7 }
    ]
  },
  // HDMI 1.4: [Day of Month][Month of Year][Start Time][Duration][Recording Sequence]
  // [External Source Specifier] ([External Plug] | [External Physical Address]).
  0xa2: {
    name: 'Set External Timer', feature: 'Timer Programming',
    fields: [
      { n: 'Day of Month', t: 'byte' },
      { n: 'Month of Year', t: 'byte' },
      { n: 'Start Time', t: 'bcd_hm' },
      { n: 'Duration (hours:minutes)', t: 'bcd_hm' },
      { n: 'Recording Sequence', t: 'bits', e: Object.fromEntries(REC_SEQ_BITS) },
      { n: 'External Source Specifier', t: 'enum', e: { 4: 'External Plug', 5: 'External Physical Address' }, id: 'extSrc' },
      { n: 'External Plug', t: 'byte', cond: { field: 'extSrc', v: 4 } },
      { n: 'External Physical Address', t: 'pa', cond: { field: 'extSrc', v: 5 } }
    ]
  },
  // HDMI 1.4: <Set Timer Program Title> 0x67 has only [Program Title String] (1-14 bytes);
  // it is associated with the timer block by position (immediately after a Set Timer message).
  0x67: {
    name: 'Set Timer Program Title', feature: 'Timer Programming',
    fields: [{ n: 'Program Title', t: 'text', max: 14 }]
  },

  // --- Deck control ---
  // HDMI 1.4: <Give Deck Status> 0x1A [Status Request] (1 On / 2 Off / 3 Once).
  0x1a: {
    name: 'Give Deck Status', feature: 'Deck Control',
    fields: [{ n: 'Status Request', t: 'enum', e: { 1: 'On', 2: 'Off', 3: 'Once' } }]
  },
  // HDMI 1.4: <Deck Status> 0x1B has only [Deck Info].
  0x1b: { name: 'Deck Status', feature: 'Deck Control', fields: [{ n: 'Deck Info', t: 'enum', e: DECK_INFO }] },
  // HDMI 1.4: <Play> 0x41 [Play Mode]; <Deck Control> 0x42 [Deck Control Mode].
  0x41: { name: 'Play', feature: 'Deck Control', fields: [{ n: 'Play Mode', t: 'enum', e: PLAY_MODE }] },
  0x42: { name: 'Deck Control', feature: 'Deck Control', fields: [{ n: 'Deck Control Mode', t: 'enum', e: DECK_CONTROL_MODE }] },

  // --- Tuner control ---
  // HDMI 1.4: <Give Tuner Device Status> 0x08 [Status Request].
  0x08: {
    name: 'Give Tuner Device Status', feature: 'Tuner Control',
    fields: [{ n: 'Status Request', t: 'enum', e: { 1: 'On', 2: 'Off', 3: 'Once' } }]
  },
  // HDMI 1.4: <Select Analogue Service> 0x92 [Analogue Broadcast Type][Analogue Frequency][Broadcast System].
  0x92: {
    name: 'Select Analogue Service', feature: 'Tuner Control',
    fields: [
      { n: 'Analogue Broadcast Type', t: 'enum', e: RECORD_SRC_ANA_BCAST_TYPE },
      { n: 'Analogue Frequency (62.5n kHz)', t: 'u16' },
      { n: 'Broadcast System (analogue)', t: 'enum', e: BCAST_SYSTEM }
    ]
  },
  // HDMI 1.4: <Select Digital Service> 0x93 [Digital Service Identification] (7 bytes).
  0x93: {
    name: 'Select Digital Service', feature: 'Tuner Control',
    fields: [{ n: 'Digital Service Identification (method + broadcast system + service ID)', t: 'hex', len: 7 }]
  },
  // HDMI 1.4 [Tuner Device Info] = [Recording Flag] (1 bit) + [Tuner Display Info] +
  // {[Analogue Broadcast Type][Analogue Frequency][Broadcast System]} | [Digital Service
  // Identification]; 5 bytes (analogue) or 8 bytes (digital). The flag byte's bit positions
  // are not extractable from the 1.4b text, so the operand is shown as hex.
  // Tuner Display Info: 0 "Displaying Digital Tuner", 1 "Not displaying Tuner", 2 "Displaying Analogue tuner".
  0x07: {
    name: 'Tuner Device Status', feature: 'Tuner Control',
    fields: [{ n: 'Tuner Device Info (recording flag + display info + service)', t: 'hex', len: -1 }]
  },
  0x06: { name: 'Tuner Step Decrement', feature: 'Tuner Control', fields: [] },
  0x05: { name: 'Tuner Step Increment', feature: 'Tuner Control', fields: [] },

  // --- Vendor ---
  0x87: { name: 'Device Vendor ID', feature: 'Vendor', fields: [{ n: 'Vendor ID (24-bit)', t: 'vendor' }] },
  // HDMI 1.4: <Vendor Command> 0x89 [Vendor Specific Data].
  0x89: { name: 'Vendor Command', feature: 'Vendor', fields: [{ n: 'Vendor Specific Data', t: 'hex', len: -1 }] },
  // HDMI 1.4: <Vendor Remote Button Down/Up> 0x8A/0x8B [Vendor Specific RC Code].
  0x8a: { name: 'Vendor Remote Button Down', feature: 'Vendor', fields: [{ n: 'Vendor Specific RC Code', t: 'hex', len: -1 }] },
  0x8b: { name: 'Vendor Remote Button Up', feature: 'Vendor', fields: [{ n: 'Vendor Specific RC Code', t: 'hex', len: -1 }] },
  0x8c: { name: 'Give Device Vendor ID', feature: 'Vendor', fields: [] },
  // HDMI 1.4: <Vendor Command With ID> 0xA0 [Vendor ID][Vendor Specific data].
  0xa0: {
    name: 'Vendor Command With ID', feature: 'Vendor',
    fields: [
      { n: 'Vendor ID (24-bit)', t: 'vendor' },
      { n: 'Vendor Specific Data', t: 'hex', len: -1 }
    ]
  },

  // --- Menu control ---
  0x8d: { name: 'Menu Request', feature: 'Menu Call', fields: [{ n: 'Menu Request Type', t: 'enum', e: { 0: 'Activate', 1: 'Deactivate', 2: 'Query current state' } }] },
  0x8e: { name: 'Menu Status', feature: 'Menu Call', fields: [{ n: 'Menu State', t: 'enum', e: { 0: 'Activated', 1: 'Deactivated' } }] },

  // --- User control passthrough ---
  // HDMI 1.4 CEC Table 30: <User Control Pressed> 0x44 [UI Command] (plus optional operands
  // for some codes); <User Control Released> 0x45 has no operands.
  0x44: { name: 'User Control Pressed', feature: 'User Control Passthrough', fields: [{ n: 'UI Command', t: 'enum', e: UI_COMMAND }] },
  0x45: { name: 'User Control Released', feature: 'User Control Passthrough', fields: [] },

  // --- Power status ---
  0x8f: { name: 'Give Device Power Status', feature: 'Power Status', fields: [] },
  0x90: { name: 'Report Power Status', feature: 'Power Status', fields: [{ n: 'Power Status', t: 'enum', e: POWER_STATUS }] },

  // --- Audio / system audio control ---
  0x71: { name: 'Give Audio Status', feature: 'System Audio Control', fields: [] },
  0x7d: { name: 'Give System Audio Mode Status', feature: 'System Audio Control', fields: [] },
  // HDMI 1.4: <Report Audio Status> 0x7A has a single operand [Audio Status] =
  // {[Audio Mute Status] (bit 7)}{[Audio Volume Status] (bits 6-0, 0-100%, 0x7F unknown)}.
  0x7a: {
    name: 'Report Audio Status', feature: 'System Audio Control',
    fields: [{ n: 'Audio Status', t: 'aud_status' }]
  },
  // HDMI 1.4: <Report Short Audio Descriptor> 0xA3 [Short Audio Descriptor] (up to 4).
  0xa3: {
    name: 'Report Short Audio Descriptor', feature: 'System Audio Control',
    fields: [{ n: 'Short Audio Descriptor(s) (up to 4)', t: 'hex', len: -1 }]
  },
  // HDMI 1.4: <Request Short Audio Descriptor> 0xA4 [Audio Format ID][Audio Format Code] (up to 4).
  0xa4: {
    name: 'Request Short Audio Descriptor', feature: 'System Audio Control',
    fields: [{ n: 'Audio Format ID / Code pairs (up to 4)', t: 'hex', len: -1 }]
  },
  0x72: { name: 'Set System Audio Mode', feature: 'System Audio Control', fields: [{ n: 'System Audio Status', t: 'enum', e: SYS_AUD_STATUS }] },
  // HDMI 1.4: <System Audio Mode Request> 0x70 carries [Physical Address] (the source to use);
  // sent without a [Physical Address] it requests termination of the feature.
  0x70: { name: 'System Audio Mode Request', feature: 'System Audio Control', fields: [{ n: 'Physical Address', t: 'pa' }] },
  0x7e: { name: 'System Audio Mode Status', feature: 'System Audio Control', fields: [{ n: 'System Audio Status', t: 'enum', e: SYS_AUD_STATUS }] },
  // HDMI 1.4: <Set Audio Rate> 0x9A [Audio Rate].
  0x9a: { name: 'Set Audio Rate', feature: 'Audio Rate Control', fields: [{ n: 'Audio Rate', t: 'enum', e: AUD_RATE }] },

  // --- ARC (HDMI 1.4) ---
  0xc0: { name: 'Initiate ARC', feature: 'ARC', fields: [] },
  0xc1: { name: 'Report ARC Initiated', feature: 'ARC', fields: [] },
  0xc2: { name: 'Report ARC Terminated', feature: 'ARC', fields: [] },
  0xc3: { name: 'Request ARC Initiation', feature: 'ARC', fields: [] },
  0xc4: { name: 'Request ARC Termination', feature: 'ARC', fields: [] },
  0xc5: { name: 'Terminate ARC', feature: 'ARC', fields: [] },

  // --- OSD ---
  // HDMI 1.4: <Set OSD String> 0x64 [Display Control][OSD String] (1-13 chars).
  0x64: {
    name: 'Set OSD String', feature: 'Device OSD Transfer',
    fields: [
      { n: 'Display Control', t: 'enum', e: DISP_CONTROL },
      { n: 'OSD String', t: 'text', max: 13 }
    ]
  },
  0x46: { name: 'Give OSD Name', feature: 'Device OSD Transfer', fields: [] },
  0x47: { name: 'Set OSD Name', feature: 'Device OSD Transfer', fields: [{ n: 'OSD Name', t: 'text', max: 14 }] },

  // --- Dynamic Auto Lipsync (HDMI 2.1 section 10.7; Tables 11-27 and 10-29) ---
  // <Request Current Latency> 0xA7 [Physical Address]: an Amplifier (or other
  // device) asks the device at that Physical Address to report its current latency.
  0xa7: {
    name: 'Request Current Latency', feature: 'Dynamic Auto Lipsync',
    fields: [{ n: 'Physical Address', t: 'pa' }]
  },
  // <Report Current Latency> 0xA8 [Physical Address][Video Latency][Latency Flags]
  // ([Audio Output Delay]*). [Video Latency] / [Audio Output Delay] are coded
  // (ms / 2) + 1, range 1..251 (0..500 ms). [Latency Flags]: bit 2 [Low-Latency
  // Mode], bits 1-0 [Audio Output Compensated] (0 N/A, 1 compensated, 2 not
  // compensated, 3 partially delayed). [Audio Output Delay] is only present when
  // [Audio Output Compensated] = 3; it then appears as a trailing hex byte.
  0xa8: {
    name: 'Report Current Latency', feature: 'Dynamic Auto Lipsync',
    fields: [
      { n: 'Physical Address', t: 'pa' },
      { n: 'Video Latency ((ms/2)+1)', t: 'byte' },
      { n: 'Latency Flags', t: 'bits', e: LATENCY_FLAGS }
    ]
  },
  // HDMI 1.4 does include <CDC Message> 0xF8 (CEC switch / capability discovery).
  0xf8: {
    name: 'CDC Message', feature: 'Capability Discovery and Control',
    fields: [
      { n: 'CDC Data', t: 'byte' },
      { n: 'Payload', t: 'hex', len: -1 }
    ]
  }
};

/* Grouping for the composer dropdown */
const OPCODE_GROUPS = {};
for (const [op, def] of Object.entries(OPCODES)) {
  const g = def.feature;
  (OPCODE_GROUPS[g] = OPCODE_GROUPS[g] || []).push([Number(op), def.name]);
}
for (const g of Object.keys(OPCODE_GROUPS)) {
  OPCODE_GROUPS[g].sort((a, b) => a[0] - b[0]);
}
