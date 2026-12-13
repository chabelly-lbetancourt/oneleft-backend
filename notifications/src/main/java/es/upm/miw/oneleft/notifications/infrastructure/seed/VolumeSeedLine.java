package es.upm.miw.oneleft.notifications.infrastructure.seed;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * One line of the volume seed file, read strictly: every field present, no unknown field and the JSON type each field
 * declares. Every error names the line, so a broken file is easy to find.
 */
final class VolumeSeedLine {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private static final Pattern HOUR = Pattern.compile("\\d{2}:\\d{2}");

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

    String type() {
        return text("type");
    }

    /** Rejects a missing or an unknown field. */
    VolumeSeedLine requireFields(Set<String> fields) {
        var present = new HashSet<>(node.propertyNames());
        if (!present.equals(fields)) {
            var missing = new HashSet<>(fields);
            missing.removeAll(present);
            present.removeAll(fields);
            throw fail("missing fields %s, unknown fields %s".formatted(missing, present));
        }
        return this;
    }

    String text(String field) {
        var value = node.get(field);
        if (value == null || !value.isString()) {
            throw fail("'%s' must be a string".formatted(field));
        }
        return value.stringValue();
    }

    String nullableText(String field) {
        return node.get(field).isNull() ? null : text(field);
    }

    int integer(String field) {
        var value = node.get(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw fail("'%s' must be an integer".formatted(field));
        }
        return value.intValue();
    }

    long seconds(String field) {
        var value = node.get(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw fail("'%s' must be an integer of seconds".formatted(field));
        }
        return value.longValue();
    }

    boolean bool(String field) {
        var value = node.get(field);
        if (!value.isBoolean()) {
            throw fail("'%s' must be a boolean".formatted(field));
        }
        return value.booleanValue();
    }

    double number(String field) {
        var value = node.get(field);
        if (!value.isNumber()) {
            throw fail("'%s' must be a number".formatted(field));
        }
        return value.doubleValue();
    }

    Double nullableNumber(String field) {
        return node.get(field).isNull() ? null : number(field);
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

    LocalTime nullableHour(String field) {
        var text = nullableText(field);
        if (text == null) {
            return null;
        }
        if (!HOUR.matcher(text).matches()) {
            throw fail("'%s' must be a time HH:MM".formatted(field));
        }
        return domain(() -> LocalTime.parse(text));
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

    /** A nested object, read with the same rules and the same line number; {@code null} if the field is null. */
    VolumeSeedLine nullableObject(String field) {
        var value = node.get(field);
        if (value.isNull()) {
            return null;
        }
        if (!value.isObject()) {
            throw fail("'%s' must be an object".formatted(field));
        }
        return new VolumeSeedLine(number, value);
    }

    /** An object of integers, such as the counts of the header. */
    Map<String, Integer> integers(String field) {
        var object = nullableObject(field);
        if (object == null) {
            throw fail("'%s' must be an object".formatted(field));
        }
        var values = new LinkedHashMap<String, Integer>();
        object.node.propertyNames().forEach(name -> values.put(name, object.integer(name)));
        return values;
    }

    /** Builds a value with the rules of the domain; a broken rule names the line. */
    <T> T domain(Supplier<T> builder) {
        try {
            return builder.get();
        } catch (IllegalArgumentException | DateTimeException e) {
            throw new IllegalStateException(prefix(number) + e.getMessage(), e);
        }
    }

    IllegalStateException fail(String message) {
        return new IllegalStateException(prefix(number) + message);
    }

    private List<JsonNode> elements(String field) {
        var value = node.get(field);
        if (!value.isArray()) {
            throw fail("'%s' must be an array".formatted(field));
        }
        return List.copyOf(value.values());
    }

    private static String prefix(int number) {
        return "%s line %d: ".formatted(VolumeNotificationsSeeder.RESOURCE, number);
    }
}
