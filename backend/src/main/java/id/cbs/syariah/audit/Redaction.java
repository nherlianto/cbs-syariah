package id.cbs.syariah.audit;

import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps secrets out of audit records: copies a before or after map, replacing the value of every key
 * that names a secret with {@link AuditableAction#REDACTED}, in nested maps and lists too.
 */
final class Redaction {

    /** Matched against a key in lower case with everything but letters and digits removed. */
    private static final List<String> SECRET_KEY_PARTS =
            List.of("password", "passwd", "secret", "token", "credential", "apikey", "privatekey");

    private Redaction() {}

    /** An unmodifiable, redacted copy, or {@code null} for {@code null}. */
    static Map<String, Object> redacted(Map<String, ?> values) {
        if (values == null) {
            return null;
        }
        var copy = new LinkedHashMap<String, Object>();
        values.forEach((key, value) ->
                copy.put(key, isSecret(key) ? AuditableAction.REDACTED : redactedValue(key, value)));
        return Collections.unmodifiableMap(copy);
    }

    static boolean isSecret(String key) {
        var normalised = String.valueOf(key).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return SECRET_KEY_PARTS.stream().anyMatch(normalised::contains);
    }

    /**
     * Maps and lists are copied and redacted; scalars are kept. Anything else, such as an object or
     * array, is refused: it could hold a secret under a field name redaction never sees.
     */
    private static Object redactedValue(String key, Object value) {
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            map.forEach((nestedKey, nested) -> copy.put(String.valueOf(nestedKey), nested));
            return redacted(copy);
        }
        if (value instanceof Collection<?> collection) {
            var copy = new ArrayList<Object>(collection.size());
            collection.forEach(element -> copy.add(redactedValue(key, element)));
            return Collections.unmodifiableList(copy);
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
