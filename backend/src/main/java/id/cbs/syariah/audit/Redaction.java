package id.cbs.syariah.audit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
        values.forEach((key, value) -> copy.put(key, isSecret(key) ? AuditableAction.REDACTED : redactedValue(value)));
        return Collections.unmodifiableMap(copy);
    }

    static boolean isSecret(String key) {
        var normalised = String.valueOf(key).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return SECRET_KEY_PARTS.stream().anyMatch(normalised::contains);
    }

    private static Object redactedValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            map.forEach((key, nested) -> copy.put(String.valueOf(key), nested));
            return redacted(copy);
        }
        if (value instanceof Collection<?> collection) {
            var copy = new ArrayList<Object>(collection.size());
            collection.forEach(element -> copy.add(redactedValue(element)));
            return Collections.unmodifiableList(copy);
        }
        return value;
    }
}
