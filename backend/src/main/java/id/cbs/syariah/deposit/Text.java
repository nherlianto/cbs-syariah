package id.cbs.syariah.deposit;

import java.util.regex.Pattern;

/** How text that staff type is cleaned before it is validated or stored. */
final class Text {

    static final String NO_CONTROL_CHARACTERS = "\\P{Cntrl}*";
    static final String NO_CONTROL_CHARACTERS_MESSAGE = "must not contain control characters";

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
