package id.cbs.syariah.customer;

import java.util.regex.Pattern;

/** How customer text is cleaned before it is validated, compared or stored. */
final class Text {

    static final String NO_CONTROL_CHARACTERS = "\\P{Cntrl}*";
    static final String NO_CONTROL_CHARACTERS_MESSAGE = "must not contain control characters";
    static final String PHONE = "[+]?[0-9]{8,15}";
    static final String PHONE_MESSAGE = "must be 8 to 15 digits, optionally after a +";

    private static final Pattern SPACES = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    private Text() {}

    /** Without spaces around it, and with one space for each run of them; {@code null} when nothing is left. */
    static String clean(String value) {
        if (value == null) {
            return null;
        }
        var cleaned = SPACES.matcher(value).replaceAll(" ").strip();
        return cleaned.isEmpty() ? null : cleaned;
    }
}
