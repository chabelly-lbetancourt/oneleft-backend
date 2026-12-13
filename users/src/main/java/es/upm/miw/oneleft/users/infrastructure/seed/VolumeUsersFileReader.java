package es.upm.miw.oneleft.users.infrastructure.seed;

import es.upm.miw.oneleft.users.domain.model.Activity;
import es.upm.miw.oneleft.users.domain.model.ApproximateZone;
import es.upm.miw.oneleft.users.domain.model.Gender;
import es.upm.miw.oneleft.users.domain.model.Hobby;
import es.upm.miw.oneleft.users.domain.model.Level;
import es.upm.miw.oneleft.users.domain.model.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.IntFunction;

/**
 * Reads and validates {@code seed-volume/users.jsonl} (contract, sections 5.1 and 5.2). Anything unexpected is rejected
 * with the line where it is: an unknown record type or field, a missing field, a header of another service or version,
 * a body or counts that do not match the header, ids that are not the stable ones, and any person the domain rejects.
 */
@Component
// Fully qualified: the domain has its own Profile
@org.springframework.context.annotation.Profile(VolumeUsersSeeder.PROFILE)
class VolumeUsersFileReader {

    static final String RESOURCE = "seed-volume/users.jsonl";
    static final String FORMAT = "oneleft-volume-seed";
    static final int FORMAT_VERSION = 1;
    static final String SERVICE = "users";
    static final int PERSONS = 50;
    static final int PLANS = 500;

    private static final Set<String> HEADER_FIELDS =
            Set.of("type", "format", "version", "service", "worldHash", "bodySha256", "counts", "generator");
    private static final Set<String> IDS_FIELDS = Set.of("type", "persons", "plans");
    private static final Set<String> PERSON_FIELDS = Set.of("type", "userId", "displayName", "bio", "zone",
            "hobbies", "ageYears", "birthdayOffsetDays", "gender", "createdAtSec");
    private static final Set<String> ZONE_FIELDS = Set.of("name", "lat", "lon");
    private static final Set<String> HOBBY_FIELDS = Set.of("activity", "level");
    private static final int MIN_HOBBIES = 2;
    private static final int MAX_HOBBIES = 6;
    private static final int MIN_AGE = 18;
    private static final int MAX_AGE = 70;
    private static final int MIN_BIRTHDAY_OFFSET = 1;
    private static final int MAX_BIRTHDAY_OFFSET = 360;
    private static final String HEX_64 = "[0-9a-f]{64}";

    private final JsonMapper json = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    /** The file packaged with the service. */
    VolumeUsersFile load() {
        try (var input = new ClassPathResource(RESOURCE).getInputStream()) {
            return read(input.readAllBytes());
        } catch (IOException error) {
            throw new UncheckedIOException("Volume seed users: cannot read " + RESOURCE, error);
        }
    }

    VolumeUsersFile read(byte[] content) {
        var firstNewLine = indexOfNewLine(content);
        if (firstNewLine < 0 || content[content.length - 1] != '\n') {
            throw invalid(1, "the file must have a header line and end with a new line");
        }
        var lines = new String(content, StandardCharsets.UTF_8).split("\n");
        var header = parse(lines[0], 1);
        checkHeader(header, sha256(Arrays.copyOfRange(content, firstNewLine + 1, content.length)));
        var ids = lines.length > 1 ? parse(lines[1], 2) : null;
        if (ids == null || !"ids".equals(textOrNull(ids.get("type")))) {
            throw invalid(2, "the second line must be the ids record");
        }
        var persons = stableIds(ids, "persons", PERSONS, VolumeIds::person);
        var plans = stableIds(ids, "plans", PLANS, VolumeIds::plan);
        var people = people(lines, persons);
        checkCounts(header.get("counts"), people.size());
        return new VolumeUsersFile(header.get("worldHash").stringValue(), persons, plans, people);
    }

    private static int indexOfNewLine(byte[] content) {
        for (var index = 0; index < content.length; index++) {
            if (content[index] == '\n') {
                return index;
            }
        }
        return -1;
    }

    private JsonNode parse(String line, int number) {
        try {
            var node = this.json.readTree(line);
            if (node == null || !node.isObject()) {
                throw invalid(number, "not a JSON object");
            }
            return node;
        } catch (tools.jackson.core.JacksonException error) {
            throw invalid(number, "not valid JSON (" + error.getOriginalMessage() + ")");
        }
    }

    private static void checkHeader(JsonNode header, String bodySha256) {
        fields(header, HEADER_FIELDS, 1);
        expect(header, "type", "header");
        expect(header, "format", FORMAT);
        expect(header, "service", SERVICE);
        if (!header.get("version").isIntegralNumber() || header.get("version").intValue() != FORMAT_VERSION) {
            throw invalid(1, "version must be " + FORMAT_VERSION + ", it is " + header.get("version"));
        }
        if (!text(header, "worldHash", 1).matches(HEX_64)) {
            throw invalid(1, "worldHash must be 64 lowercase hex characters");
        }
        if (!text(header, "bodySha256", 1).equals(bodySha256)) {
            throw invalid(1, "bodySha256 does not match the body of the file (" + bodySha256 + ")");
        }
        text(header, "generator", 1);
    }

    private static void expect(JsonNode header, String field, String value) {
        if (!value.equals(text(header, field, 1))) {
            throw invalid(1, field + " must be '" + value + "', it is '" + header.get(field).stringValue() + "'");
        }
    }

    /** The ids must be exactly the stable ones, so that the seed can only ever delete the people of the volume. */
    private static List<UUID> stableIds(JsonNode ids, String field, int size, IntFunction<UUID> stableId) {
        fields(ids, IDS_FIELDS, 2);
        var values = ids.get(field);
        if (!values.isArray() || values.size() != size) {
            throw invalid(2, field + " must be an array of " + size + " ids");
        }
        var result = new ArrayList<UUID>(size);
        for (var index = 0; index < size; index++) {
            var id = uuid(values.get(index), field, 2);
            if (!id.equals(stableId.apply(index + 1))) {
                throw invalid(2, field + "[" + index + "] is not the stable id " + stableId.apply(index + 1));
            }
            result.add(id);
        }
        return result;
    }

    private List<VolumePerson> people(String[] lines, List<UUID> persons) {
        var people = new ArrayList<VolumePerson>();
        for (var index = 2; index < lines.length; index++) {
            var number = index + 1;
            var person = person(parse(lines[index], number), number);
            if (people.size() >= persons.size() || !persons.get(people.size()).equals(person.userId())) {
                throw invalid(number, "the people must follow the order of the ids record");
            }
            people.add(person);
        }
        if (people.size() != persons.size()) {
            throw invalid(lines.length, "there are " + people.size() + " people and " + persons.size() + " ids");
        }
        return people;
    }

    private static VolumePerson person(JsonNode node, int number) {
        var type = textOrNull(node.get("type"));
        if (!"person".equals(type)) {
            throw invalid(number, "unknown record type '" + type + "'");
        }
        fields(node, PERSON_FIELDS, number);
        try {
            var profile = new Profile(uuid(node.get("userId"), "userId", number), text(node, "displayName", number),
                    optionalText(node, "bio", number), zone(node.get("zone"), number), hobbies(node, number));
            return new VolumePerson(profile, enumValue(Gender.class, node, "gender", number),
                    integer(node, "ageYears", MIN_AGE, MAX_AGE, number),
                    integer(node, "birthdayOffsetDays", MIN_BIRTHDAY_OFFSET, MAX_BIRTHDAY_OFFSET, number),
                    longInteger(node, "createdAtSec", number));
        } catch (RuntimeException rejected) {
            throw rejected instanceof InvalidVolumeFileException ? rejected : invalid(number, rejected.getMessage());
        }
    }

    private static ApproximateZone zone(JsonNode zone, int number) {
        if (zone.isNull()) {
            return null;
        }
        if (!zone.isObject()) {
            throw invalid(number, "zone must be an object or null");
        }
        fields(zone, ZONE_FIELDS, number);
        return new ApproximateZone(text(zone, "name", number), decimal(zone, "lat", number),
                decimal(zone, "lon", number));
    }

    private static List<Hobby> hobbies(JsonNode node, int number) {
        var hobbies = node.get("hobbies");
        if (!hobbies.isArray() || hobbies.size() < MIN_HOBBIES || hobbies.size() > MAX_HOBBIES) {
            throw invalid(number, "hobbies must be an array of " + MIN_HOBBIES + " to " + MAX_HOBBIES);
        }
        var result = new ArrayList<Hobby>();
        for (var hobby : hobbies.values()) {
            if (!hobby.isObject()) {
                throw invalid(number, "each hobby must be an object");
            }
            fields(hobby, HOBBY_FIELDS, number);
            result.add(new Hobby(enumValue(Activity.class, hobby, "activity", number),
                    enumValue(Level.class, hobby, "level", number)));
        }
        return result;
    }

    private static void checkCounts(JsonNode counts, int people) {
        if (!counts.isObject()) {
            throw invalid(1, "counts must be an object");
        }
        var declared = new LinkedHashMap<String, Integer>();
        counts.properties().forEach(entry -> declared.put(entry.getKey(),
                entry.getValue().isIntegralNumber() ? entry.getValue().intValue() : null));
        var actual = Map.of("ids", 1, "person", people);
        if (!actual.equals(declared)) {
            throw invalid(1, "counts " + declared + " do not match the records " + actual);
        }
    }

    /** Exactly the expected fields: an unknown one may be data this seed would silently ignore. */
    private static void fields(JsonNode node, Set<String> expected, int number) {
        var present = new HashSet<>(node.propertyNames());
        if (!present.equals(expected)) {
            var unknown = new TreeSet<>(present);
            unknown.removeAll(expected);
            var missing = new TreeSet<>(expected);
            missing.removeAll(present);
            throw invalid(number, "unknown fields " + unknown + ", missing fields " + missing);
        }
    }

    private static String text(JsonNode node, String field, int number) {
        var value = node.get(field);
        if (value == null || !value.isString()) {
            throw invalid(number, field + " must be a string");
        }
        return value.stringValue();
    }

    private static String optionalText(JsonNode node, String field, int number) {
        return node.get(field).isNull() ? null : text(node, field, number);
    }

    private static String textOrNull(JsonNode value) {
        return value != null && value.isString() ? value.stringValue() : null;
    }

    private static UUID uuid(JsonNode value, String field, int number) {
        var text = textOrNull(value);
        try {
            var id = UUID.fromString(String.valueOf(text));
            if (id.toString().equals(text)) {
                return id;
            }
        } catch (IllegalArgumentException malformed) {
            // reported below with the line
        }
        throw invalid(number, field + " must be a lowercase UUID, it is " + value);
    }

    private static int integer(JsonNode node, String field, int min, int max, int number) {
        var value = node.get(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < min || value.intValue() > max) {
            throw invalid(number, field + " must be an integer from " + min + " to " + max + ", it is " + value);
        }
        return value.intValue();
    }

    private static long longInteger(JsonNode node, String field, int number) {
        var value = node.get(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw invalid(number, field + " must be an integer, it is " + value);
        }
        return value.longValue();
    }

    private static double decimal(JsonNode node, String field, int number) {
        var value = node.get(field);
        if (!value.isNumber()) {
            throw invalid(number, field + " must be a number, it is " + value);
        }
        return value.doubleValue();
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, JsonNode node, String field, int number) {
        var code = text(node, field, number);
        try {
            return Enum.valueOf(type, code);
        } catch (IllegalArgumentException unknown) {
            throw invalid(number, field + " '" + code + "' is not a " + type.getSimpleName());
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    private static InvalidVolumeFileException invalid(int line, String reason) {
        return new InvalidVolumeFileException("Volume seed users: line " + line + " of " + RESOURCE + ": " + reason);
    }

    /** The file of the volume seed is not what the contract says: nothing is written. */
    static final class InvalidVolumeFileException extends IllegalStateException {

        InvalidVolumeFileException(String message) {
            super(message);
        }
    }
}
