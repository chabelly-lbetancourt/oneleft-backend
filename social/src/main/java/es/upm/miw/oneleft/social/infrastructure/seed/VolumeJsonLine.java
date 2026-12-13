package es.upm.miw.oneleft.social.infrastructure.seed;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * One line of a volume seed file, read strictly: exactly the expected fields, each one of the expected JSON type.
 * Every error names the file and the line.
 */
record VolumeJsonLine(String file, int number, JsonNode node) {

    void expectFields(Set<String> fields) {
        var actual = new HashSet<>(node.propertyNames());
        if (!actual.equals(fields)) {
            var unknown = new TreeSet<>(actual);
            unknown.removeAll(fields);
            var missing = new TreeSet<>(fields);
            missing.removeAll(actual);
            throw error("unknown fields " + unknown + ", missing fields " + missing);
        }
    }

    String string(String field) {
        var value = node.get(field);
        if (value == null || !value.isString()) {
            throw error(field + " must be a string");
        }
        return value.stringValue();
    }

    UUID uuid(String field) {
        return uuidOf(field, node.get(field));
    }

    long integer(String field) {
        return integerOf(field, node.get(field));
    }

    /** An integer, or {@code null} when the field is present with a JSON null. */
    Long nullableInteger(String field) {
        var value = node.get(field);
        return value != null && value.isNull() ? null : integerOf(field, value);
    }

    <E extends Enum<E>> E code(String field, Class<E> type) {
        var text = string(field);
        try {
            return Enum.valueOf(type, text);
        } catch (IllegalArgumentException e) {
            throw error(field + " has an unknown code '" + text + "'");
        }
    }

    List<UUID> uuids(String field) {
        var value = node.get(field);
        if (value == null || !value.isArray()) {
            throw error(field + " must be an array");
        }
        var ids = new ArrayList<UUID>(value.size());
        value.values().forEach(item -> ids.add(uuidOf(field, item)));
        return List.copyOf(ids);
    }

    Map<String, Long> integers(String field) {
        var value = node.get(field);
        if (value == null || !value.isObject()) {
            throw error(field + " must be an object");
        }
        var integers = new LinkedHashMap<String, Long>();
        value.properties().forEach(entry -> integers.put(entry.getKey(), integerOf(field, entry.getValue())));
        return integers;
    }

    IllegalStateException error(String message) {
        return new IllegalStateException("%s line %d: %s".formatted(file, number, message));
    }

    private UUID uuidOf(String field, JsonNode value) {
        if (value == null || !value.isString()) {
            throw error(field + " must hold UUID strings");
        }
        var text = value.stringValue();
        try {
            var id = UUID.fromString(text);
            if (!id.toString().equals(text)) {
                throw error(field + " must hold canonical lower-case UUIDs: " + text);
            }
            return id;
        } catch (IllegalArgumentException e) {
            throw error(field + " must hold UUIDs: " + text);
        }
    }

    private long integerOf(String field, JsonNode value) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw error(field + " must be an integer");
        }
        return value.longValue();
    }
}
