package id.cbs.syariah.ledger;

import java.util.Objects;
import java.util.regex.Pattern;

/** The shape of transaction type, product and role codes; the same rule as their columns (V7__ledger.sql). */
final class Codes {

    static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,39}");

    private Codes() {}

    static String requireCode(String value, String name) {
        Objects.requireNonNull(value, name);
        if (!CODE.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    name + " must be upper-case letters, digits and underscores, starting with a letter, at most 40 characters");
        }
        return value;
    }
}
