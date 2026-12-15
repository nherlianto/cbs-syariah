package id.cbs.syariah.audit;

import id.cbs.syariah.shared.Money;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Keeps secrets out of audit records: copies a before or after map, replacing the value of every key
 * that names a secret with {@link AuditableAction#REDACTED}, in nested maps and lists too.
 *
 * <p>Matching key names is a safety net, not a guarantee: publishers must never put a secret into
 * before or after under any name, because an audit record can never be changed once written.
 */
final class Redaction {

    /** Matched anywhere in a key in lower case with everything but letters and digits removed. */
    private static final List<String> SECRET_KEY_PARTS = List.of("password", "passwd", "secret", "token",
            "credential", "apikey", "privatekey", "privkey", "signingkey", "encryptionkey", "authorization",
            "bearer", "cookie", "session",
            // Run-together spellings of the short secret names below, which no word split can separate.
            "pincode", "pinblock", "atmpin", "otpcode", "cvvcode", "cvvnumber", "cvccode", "cvcnumber");

    /**
     * Matched against whole words of a key (split at separators and camelCase), since as substrings
     * they occur in ordinary words such as {@code pinjaman} (and {@code mpin} in {@code sampingan}).
     */
    private static final Set<String> SECRET_KEY_WORDS = Set.of("pin", "mpin", "otp", "cvv", "cvc");

    /**
     * Word boundaries in a key: separators, lower case or digit then upper case ({@code newPin}), and
     * the end of an acronym before a capitalised word ({@code PINCode}).
     */
    private static final String WORD_BOUNDARY = "[^A-Za-z0-9]+|(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])";

    /** How deep maps and lists may nest; deeper values, including a map that contains itself, are refused. */
    static final int MAX_DEPTH = 16;

    private Redaction() {}

    /** An unmodifiable, redacted copy, or {@code null} for {@code null}. */
    static Map<String, Object> redacted(Map<String, ?> values) {
        return redacted(values, 0);
    }

    private static Map<String, Object> redacted(Map<String, ?> values, int depth) {
        if (values == null) {
            return null;
        }
        var copy = new LinkedHashMap<String, Object>();
        values.forEach((key, value) ->
                copy.put(key, isSecret(key) ? AuditableAction.REDACTED : redactedValue(key, value, depth)));
        return Collections.unmodifiableMap(copy);
    }

    static boolean isSecret(String key) {
        var text = String.valueOf(key);
        var normalised = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (SECRET_KEY_PARTS.stream().anyMatch(normalised::contains)) {
            return true;
        }
        for (var word : text.split(WORD_BOUNDARY)) {
            if (SECRET_KEY_WORDS.contains(word.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Maps and lists are copied and redacted; scalars are kept. Anything else, such as an object or
     * array, is refused: it could hold a secret under a field name redaction never sees.
     */
    private static Object redactedValue(String key, Object value, int depth) {
        if ((value instanceof Map<?, ?> || value instanceof Collection<?>) && depth >= MAX_DEPTH) {
            throw new IllegalArgumentException(
                    "Audit value '" + key + "' is nested more than " + MAX_DEPTH + " levels deep");
        }
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            map.forEach((nestedKey, nested) -> copy.put(String.valueOf(nestedKey), nested));
            return redacted(copy, depth + 1);
        }
        if (value instanceof Collection<?> collection) {
            var copy = new ArrayList<Object>(collection.size());
            collection.forEach(element -> copy.add(redactedValue(key, element, depth + 1)));
            return Collections.unmodifiableList(copy);
        }
        if (value instanceof Money money) {
            // The exact amount as text, so no JSON reader can lose a digit to floating point.
            return money.amount().toPlainString();
        }
        if ((value instanceof Double d && !Double.isFinite(d)) || (value instanceof Float f && !Float.isFinite(f))) {
            // NaN and infinity are not valid JSON; refuse them here, where the key can still be named.
            throw new IllegalArgumentException("Audit value '" + key + "' is not a finite number");
        }
        if (value == null || value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?> || value instanceof TemporalAccessor
                || value instanceof UUID) {
            return value instanceof CharSequence text ? text.toString() : value;
        }
        // Only the key and type are named, never the value, which may be the secret.
        throw new IllegalArgumentException("Audit value '" + key + "' is a " + value.getClass().getName()
                + "; put its fields into a map, or use a list or a scalar");
    }
}
