package id.cbs.syariah.customer;

import java.time.DateTimeException;
import java.time.LocalDate;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.std.StdDeserializer;

/**
 * JSON readers that refuse a value of another type. Jackson by default reads the number 0 as an enum's
 * first constant, 1 as {@code true} and 5000 as a date, which would put a fact in the CIF that nobody
 * stated. Their messages never repeat the value.
 */
final class Strict {

    private Strict() {}

    /** An enum constant, by its exact name only. */
    static class Constant extends StdDeserializer<Enum<?>> {

        private final Class<?> type;

        Constant() {
            this(Enum.class);
        }

        private Constant(Class<?> type) {
            super(type);
            this.type = type;
        }

        @Override
        public ValueDeserializer<?> createContextual(DeserializationContext context, BeanProperty property) {
            return new Constant(property.getType().getRawClass());
        }

        @Override
        public Enum<?> deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() == JsonToken.VALUE_STRING) {
                var name = parser.getString();
                for (var constant : type.getEnumConstants()) {
                    if (((Enum<?>) constant).name().equals(name)) {
                        return (Enum<?>) constant;
                    }
                }
            }
            return context.reportInputMismatch(this, "not one of the known values");
        }
    }

    /** A date without a time, as {@code yyyy-MM-dd} text. */
    static class Date extends StdDeserializer<LocalDate> {

        Date() {
            super(LocalDate.class);
        }

        @Override
        public LocalDate deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() == JsonToken.VALUE_STRING) {
                try {
                    return LocalDate.parse(parser.getString());
                } catch (DateTimeException e) {
                    // Reported below: its message quotes the value.
                }
            }
            return context.reportInputMismatch(this, "not a date");
        }
    }

    /** {@code true} or {@code false}, and nothing that stands for them. */
    static class YesOrNo extends StdDeserializer<Boolean> {

        YesOrNo() {
            super(Boolean.class);
        }

        @Override
        public Boolean deserialize(JsonParser parser, DeserializationContext context) {
            return switch (parser.currentToken()) {
                case VALUE_TRUE -> true;
                case VALUE_FALSE -> false;
                default -> context.reportInputMismatch(this, "not true or false");
            };
        }
    }
}
