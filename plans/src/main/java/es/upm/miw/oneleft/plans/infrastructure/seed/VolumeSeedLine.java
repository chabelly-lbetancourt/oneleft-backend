package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.JoinRejectedException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One line of the volume seed file, or an object inside it, read strictly: every field present, no unknown field and
 * the JSON type each field declares. Every error names the line, so a broken file is easy to find.
 */
final class VolumeSeedLine {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    private final int number;
    private final JsonNode node;

    private VolumeSeedLine(int number, JsonNode node) {
        this.number = number;
        this.node = node;
    }

    static VolumeSeedLine parse(int number, String text) {
        try {
            var node = JSON.readTree(text);
            if (node == null || !node.isObject()) {
                throw new VolumeSeedLine(number, null).fail("not a JSON object");
            }
            return new VolumeSeedLine(number, node);
        } catch (JacksonException e) {
            throw new IllegalStateException(prefix(number) + "invalid JSON: " + e.getOriginalMessage(), e);
        }
    }

    int number() {
        return this.number;
    }

    String type() {
        return text("type");
    }

    /** Rejects a missing or an unknown field. */
    VolumeSeedLine requireFields(Set<String> fields) {
        var present = new HashSet<>(this.node.propertyNames());
        if (!present.equals(fields)) {
            var missing = new HashSet<>(fields);
            missing.removeAll(present);
            present.removeAll(fields);
            throw fail("missing fields %s, unknown fields %s".formatted(missing, present));
        }
        return this;
    }

    String text(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isString()) {
            throw fail("'%s' must be a string".formatted(field));
        }
        return value.stringValue();
    }

    String nullableText(String field) {
        return isNull(field) ? null : text(field);
    }

    int integer(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw fail("'%s' must be an integer".formatted(field));
        }
        return value.intValue();
    }

    Integer nullableInteger(String field) {
        return isNull(field) ? null : integer(field);
    }

    /** A {@code *Sec} field: whole seconds relative to the anchor, turned into an instant. */
    Instant instant(String field, Instant anchor) {
        var value = this.node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw fail("'%s' must be an integer of seconds".formatted(field));
        }
        return anchor.plusSeconds(value.longValue());
    }

    Instant nullableInstant(String field, Instant anchor) {
        return isNull(field) ? null : instant(field, anchor);
    }

    boolean bool(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isBoolean()) {
            throw fail("'%s' must be a boolean".formatted(field));
        }
        return value.booleanValue();
    }

    double number(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isNumber()) {
            throw fail("'%s' must be a number".formatted(field));
        }
        return value.doubleValue();
    }

    UUID uuid(String field) {
        var text = text(field);
        try {
            var id = UUID.fromString(text);
            if (id.toString().equals(text)) {
                return id;
            }
        } catch (IllegalArgumentException e) {
            // reported below with the line
        }
        throw fail("'%s' must be a lowercase UUID".formatted(field));
    }

    UUID nullableUuid(String field) {
        return isNull(field) ? null : uuid(field);
    }

    /** A code of an enum of this service. */
    <E extends Enum<E>> E code(String field, Class<E> type) {
        var text = text(field);
        try {
            return Enum.valueOf(type, text);
        } catch (IllegalArgumentException e) {
            throw fail("'%s' is not a %s: '%s'".formatted(field, type.getSimpleName(), text));
        }
    }

    <E extends Enum<E>> E nullableCode(String field, Class<E> type) {
        return isNull(field) ? null : code(field, type);
    }

    List<String> texts(String field) {
        return elements(field).stream().map(element -> {
            if (!element.isString()) {
                throw fail("'%s' must be an array of strings".formatted(field));
            }
            return element.stringValue();
        }).toList();
    }

    List<UUID> uuids(String field) {
        return texts(field).stream().map(text -> domain(() -> UUID.fromString(text))).toList();
    }

    /** A nested object, read with the same rules and the same line number. */
    VolumeSeedLine object(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isObject()) {
            throw fail("'%s' must be an object".formatted(field));
        }
        return new VolumeSeedLine(this.number, value);
    }

    /** The same, {@code null} if the field is null. */
    VolumeSeedLine nullableObject(String field) {
        return isNull(field) ? null : object(field);
    }

    /** An array of objects, each one read with the same rules and the same line number. */
    List<VolumeSeedLine> objects(String field) {
        return elements(field).stream().map(element -> {
            if (!element.isObject()) {
                throw fail("'%s' must be an array of objects".formatted(field));
            }
            return new VolumeSeedLine(this.number, element);
        }).toList();
    }

    /** An object of integers, such as the counts of the header. */
    Map<String, Integer> integers(String field) {
        var object = object(field);
        var values = new LinkedHashMap<String, Integer>();
        object.node.propertyNames().forEach(name -> values.put(name, object.integer(name)));
        return values;
    }

    /** Builds a value with the rules of the domain; a broken rule names the line. */
    <T> T domain(Supplier<T> builder) {
        try {
            return builder.get();
        } catch (IllegalArgumentException | JoinRejectedException e) {
            throw new IllegalStateException(prefix(this.number) + e.getMessage(), e);
        }
    }

    IllegalStateException fail(String message) {
        return new IllegalStateException(prefix(this.number) + message);
    }

    private boolean isNull(String field) {
        var value = this.node.get(field);
        if (value == null) {
            throw fail("'%s' is missing".formatted(field));
        }
        return value.isNull();
    }

    private List<JsonNode> elements(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isArray()) {
            throw fail("'%s' must be an array".formatted(field));
        }
        return List.copyOf(value.values());
    }

    private static String prefix(int number) {
        return "%s line %d: ".formatted(VolumePlansSeeder.RESOURCE, number);
    }
}
