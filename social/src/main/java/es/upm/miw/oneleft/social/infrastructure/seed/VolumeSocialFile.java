package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.ActivityRecord;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.FollowRecord;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.HiddenPlanRecord;
import es.upm.miw.oneleft.social.infrastructure.seed.VolumeSocialData.PersonRecord;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Reads and checks {@code seed-volume/social.jsonl}, written by {@code tools/volume-seed}: the header (format, version,
 * service, hash of the body and counts), the ids of the volume, every record with exactly its fields, in the order of
 * the file, and the rules between records ({@link VolumeSocialRules}). Anything else is an error: the seed must never
 * write half a file.
 */
final class VolumeSocialFile {

    static final String RESOURCE = "seed-volume/social.jsonl";
    static final String FORMAT = "oneleft-volume-seed";
    static final int FORMAT_VERSION = 1;
    static final String SERVICE = "social";
    static final String GENERATOR = "tools/volume-seed";
    static final int PERSONS = 50;
    static final int PLANS = 500;

    private static final Set<String> HEADER_FIELDS =
            Set.of("type", "format", "version", "service", "worldHash", "bodySha256", "counts", "generator");
    private static final Set<String> IDS_FIELDS = Set.of("type", "persons", "plans");
    /** The records after the ids, in the order of the file */
    private static final List<String> RECORD_ORDER = List.of("person", "follow", "hidden_plan", "activity");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final JsonMapper JSON =
            JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    private VolumeSocialFile() {
    }

    static VolumeSocialData load() {
        try (var in = VolumeSocialFile.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(RESOURCE + " is not in the classpath");
            }
            return parse(in.readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + RESOURCE, e);
        }
    }

    static VolumeSocialData parse(byte[] content) {
        var lines = linesOf(content);
        var header = Header.of(line(lines, 0));
        header.checkBody(content);
        var ids = line(lines, 1);
        ids.expectFields(IDS_FIELDS);
        expectType(ids, "ids");
        var persons = expectIds(ids, "persons", PERSONS, VolumeIds::person);
        var plans = expectIds(ids, "plans", PLANS, VolumeIds::plan);
        var records = new Records();
        IntStream.range(2, lines.size()).forEach(index -> records.add(line(lines, index)));
        header.checkCounts(records.counts);
        var data = new VolumeSocialData(header.worldHash(), persons, plans, records.people, records.follows,
                records.hiddenPlans, records.activities);
        VolumeSocialRules.check(data);
        return data;
    }

    private static List<String> linesOf(byte[] content) {
        var text = new String(content, StandardCharsets.UTF_8);
        if (!text.endsWith("\n")) {
            throw new IllegalStateException(RESOURCE + " must end with a new line");
        }
        var lines = Arrays.asList(text.substring(0, text.length() - 1).split("\n", -1));
        if (lines.size() < 2) {
            throw new IllegalStateException(RESOURCE + " needs a header and the ids");
        }
        return lines;
    }

    private static VolumeJsonLine line(List<String> lines, int index) {
        var number = index + 1;
        try {
            var node = JSON.readTree(lines.get(index));
            if (node == null || !node.isObject()) {
                throw new IllegalStateException("%s line %d: not a JSON object".formatted(RESOURCE, number));
            }
            return new VolumeJsonLine(RESOURCE, number, node);
        } catch (JacksonException e) {
            throw new IllegalStateException("%s line %d: not valid JSON".formatted(RESOURCE, number), e);
        }
    }

    private static void expectType(VolumeJsonLine line, String type) {
        if (!type.equals(line.string("type"))) {
            throw line.error("expected a record of type " + type);
        }
    }

    private static List<UUID> expectIds(VolumeJsonLine line, String field, int size, IntFunction<UUID> idOf) {
        var ids = line.uuids(field);
        var expected = IntStream.rangeClosed(1, size).mapToObj(idOf).toList();
        if (!ids.equals(expected)) {
            throw line.error(field + " are not the %d stable ids of the volume, in order".formatted(size));
        }
        return ids;
    }

    private record Header(String worldHash, String bodySha256, Map<String, Long> counts) {

        static Header of(VolumeJsonLine line) {
            line.expectFields(HEADER_FIELDS);
            expectType(line, "header");
            expectValue(line, "format", FORMAT);
            expectValue(line, "service", SERVICE);
            expectValue(line, "generator", GENERATOR);
            if (line.integer("version") != FORMAT_VERSION) {
                throw line.error("version " + line.integer("version") + " is not " + FORMAT_VERSION);
            }
            return new Header(sha256(line, "worldHash"), sha256(line, "bodySha256"), line.integers("counts"));
        }

        void checkBody(byte[] content) {
            var start = IntStream.range(0, content.length).filter(i -> content[i] == '\n').findFirst().orElseThrow();
            var actual = hex(Arrays.copyOfRange(content, start + 1, content.length));
            if (!actual.equals(bodySha256)) {
                throw new IllegalStateException("%s: bodySha256 %s does not match the body (%s)"
                        .formatted(RESOURCE, bodySha256, actual));
            }
        }

        void checkCounts(Map<String, Long> actual) {
            var types = new HashSet<>(counts.keySet());
            types.addAll(actual.keySet());
            for (var type : types) {
                if (!counts.getOrDefault(type, 0L).equals(actual.getOrDefault(type, 0L))) {
                    throw new IllegalStateException("%s: the header counts %d records of type %s and there are %d"
                            .formatted(RESOURCE, counts.getOrDefault(type, 0L), type, actual.getOrDefault(type, 0L)));
                }
            }
        }

        private static void expectValue(VolumeJsonLine line, String field, String expected) {
            if (!expected.equals(line.string(field))) {
                throw line.error(field + " '" + line.string(field) + "' is not '" + expected + "'");
            }
        }

        private static String sha256(VolumeJsonLine line, String field) {
            var value = line.string(field);
            if (!SHA256.matcher(value).matches()) {
                throw line.error(field + " must be 64 lower-case hexadecimal digits");
            }
            return value;
        }

        private static String hex(byte[] bytes) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 is not available", e);
            }
        }
    }

    /** The records after the ids, checked for their type and their order. */
    private static final class Records {

        private final List<PersonRecord> people = new ArrayList<>();
        private final List<FollowRecord> follows = new ArrayList<>();
        private final List<HiddenPlanRecord> hiddenPlans = new ArrayList<>();
        private final List<ActivityRecord> activities = new ArrayList<>();
        private final Map<String, Long> counts = new LinkedHashMap<>(Map.of("ids", 1L));
        private int stage;

        void add(VolumeJsonLine line) {
            var type = line.string("type");
            var rank = RECORD_ORDER.indexOf(type);
            if (rank < 0) {
                throw line.error("unknown record type '" + type + "'");
            }
            if (rank < stage) {
                throw line.error("a " + type + " record after the " + RECORD_ORDER.get(stage) + " records");
            }
            stage = rank;
            switch (type) {
                case "person" -> people.add(PersonRecord.of(line));
                case "follow" -> follows.add(FollowRecord.of(line));
                case "hidden_plan" -> hiddenPlans.add(HiddenPlanRecord.of(line));
                default -> activities.add(ActivityRecord.of(line));
            }
            counts.merge(type, 1L, Long::sum);
        }
    }
}
