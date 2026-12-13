package es.upm.miw.oneleft.reputation.infrastructure.seed;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One line of the volume seed file, read strictly: every field present, no unknown field and the JSON type each field
 * declares. Every error names the line, so a broken file is easy to find.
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

    int integer(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw fail("'%s' must be an integer".formatted(field));
        }
        return value.intValue();
    }

    long seconds(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw fail("'%s' must be an integer of seconds".formatted(field));
        }
        return value.longValue();
    }

    boolean bool(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isBoolean()) {
            throw fail("'%s' must be a boolean".formatted(field));
        }
        return value.booleanValue();
    }

    UUID uuid(String field) {
        return uuidOf(field, text(field));
    }

    List<UUID> uuids(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isArray()) {
            throw fail("'%s' must be an array".formatted(field));
        }
        return value.values().stream().map(element -> {
            if (!element.isString()) {
                throw fail("'%s' must be an array of strings".formatted(field));
            }
            return uuidOf(field, element.stringValue());
        }).toList();
    }

    /** A code of an enum of this service. */
    <E extends Enum<E>> E code(String field, Class<E> type) {
        var text = text(field);
        return domain(() -> Enum.valueOf(type, text));
    }

    /** An object of integers, such as the counts of the header. */
    Map<String, Integer> integers(String field) {
        var value = this.node.get(field);
        if (value == null || !value.isObject()) {
            throw fail("'%s' must be an object".formatted(field));
        }
        var object = new VolumeSeedLine(this.number, value);
        var values = new LinkedHashMap<String, Integer>();
        value.propertyNames().forEach(name -> values.put(name, object.integer(name)));
        return values;
    }

    /** Builds a value with the rules of the domain; a broken rule names the line. */
    <T> T domain(Supplier<T> builder) {
        try {
            return builder.get();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(prefix(this.number) + e.getMessage(), e);
        }
    }

    IllegalStateException fail(String message) {
        return new IllegalStateException(prefix(this.number) + message);
    }

    private UUID uuidOf(String field, String text) {
        try {
            var id = UUID.fromString(text);
            if (id.toString().equals(text)) {
                return id;
            }
        } catch (IllegalArgumentException e) {
            // reported below with the line
        }
        throw fail("'%s' must hold lowercase UUIDs".formatted(field));
    }

    private static String prefix(int number) {
        return "%s line %d: ".formatted(VolumeReputationSeeder.RESOURCE, number);
    }
}
