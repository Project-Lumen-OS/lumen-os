// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmireport;

/**
 * The HDMI report's texts by key (the strings of res/values*: lumen_hdmi_report_strings.xml, every language of the
 * projector): the Android side looks them up by name in the module the source is built into; the page gets them in
 * the projector's language with the preview. {@link #RAW} is no text: its one value is shown as it is (EDID bytes, a
 * CEC message, a device of the bus).
 */
public interface Texts {
    String TITLE = "lumen_hdmi_report_title";
    String INTRO = "lumen_hdmi_report_intro";
    String MODEL = "lumen_hdmi_report_model";
    String LUMEN = "lumen_hdmi_report_lumen";
    String STOCK = "lumen_hdmi_report_stock";
    String UNIT = "lumen_hdmi_report_unit";
    String UNKNOWN = "lumen_hdmi_report_unknown";
    String EDID = "lumen_hdmi_report_edid";
    String NO_EDID = "lumen_hdmi_report_no_edid";
    String SKIPPED = "lumen_hdmi_report_skipped";
    String DEVICES = "lumen_hdmi_report_devices";
    String CEC = "lumen_hdmi_report_cec";
    String CEC_UNTIMED = "lumen_hdmi_report_cec_untimed";
    String NO_CEC = "lumen_hdmi_report_no_cec";
    String NOTE = "lumen_hdmi_report_note";
    String NOTE_HINT = "lumen_hdmi_report_note_hint";
    String NEVER = "lumen_hdmi_report_never";
    String SEND = "lumen_hdmi_report_send";
    String SENDING = "lumen_hdmi_report_sending";
    String NO_CONTACT = "lumen_hdmi_report_no_contact";
    String NOTHING = "lumen_hdmi_report_nothing";
    String SENT = "lumen_hdmi_report_sent";
    String STATUS = "lumen_hdmi_report_status";
    String FAILED = "lumen_hdmi_report_failed";
    String GONE = "lumen_hdmi_report_gone";
    String RAW = "";

    /** Every key a page or a screen shows (the page gets them all with the preview). */
    String[] ALL = {TITLE, INTRO, MODEL, LUMEN, STOCK, UNIT, UNKNOWN, EDID, NO_EDID, SKIPPED, DEVICES, CEC, CEC_UNTIMED,
            NO_CEC, NOTE, NOTE_HINT, NEVER, SEND, SENDING, NO_CONTACT, NOTHING, SENT, STATUS, FAILED, GONE};

    /** The text of {@code key} with {@code args} filled in. */
    String get(String key, Object... args);

    /** One line of the screen as text: RAW as it is, {@link #UNKNOWN} as a value in this language. */
    static String render(Texts t, HdmiReport.Line l) {
        if (RAW.equals(l.key)) return String.valueOf(l.args[0]);
        Object[] a = l.args.clone();
        for (int k = 0; k < a.length; k++) if (UNKNOWN.equals(a[k])) a[k] = t.get(UNKNOWN);
        return t.get(l.key, a);
    }
}
