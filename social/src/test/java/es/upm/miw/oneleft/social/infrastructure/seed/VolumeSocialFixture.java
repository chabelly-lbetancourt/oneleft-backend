package es.upm.miw.oneleft.social.infrastructure.seed;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * A small, valid {@code social.jsonl} built in the test: the 50 people (person 2 private, person 3 sharing with
 * nobody), two follows, a hidden plan and two activities. The records can be changed before {@link #bytes()}, which
 * computes the hash of the body and the counts unless the header is overridden.
 */
final class VolumeSocialFixture {

    static final String WORLD_HASH = "ab".repeat(32);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    final Map<String, Object> header = new LinkedHashMap<>();
    final List<Map<String, Object>> records = new ArrayList<>();

    VolumeSocialFixture() {
        header.put("type", "header");
        header.put("format", "oneleft-volume-seed");
        header.put("version", 1);
        header.put("service", "social");
        header.put("worldHash", WORLD_HASH);
        header.put("generator", "tools/volume-seed");
        records.add(record("type", "ids",
                "persons", IntStream.rangeClosed(1, 50).mapToObj(n -> VolumeIds.person(n).toString()).toList(),
                "plans", IntStream.rangeClosed(1, 500).mapToObj(n -> VolumeIds.plan(n).toString()).toList()));
        IntStream.rangeClosed(1, 50).forEach(n -> records.add(record("type", "person",
                "userId", person(n), "name", "Person " + n, "visibility", n == 2 ? "PRIVATE" : "PUBLIC",
                "feedAudience", n == 3 ? "NOBODY" : "FOLLOWERS")));
        records.add(record("type", "follow", "followerId", person(1), "followeeId", person(2),
                "status", "PENDING", "requestedAtSec", -500, "acceptedAtSec", null));
        records.add(record("type", "follow", "followerId", person(1), "followeeId", person(4),
                "status", "ACCEPTED", "requestedAtSec", -100, "acceptedAtSec", -100));
        records.add(record("type", "hidden_plan", "userId", person(5), "planId", plan(1), "hiddenAtSec", -50));
        records.add(record("type", "activity", "actorId", person(4), "kind", "PUBLISHED", "planId", plan(1),
                "planTitle", "Pádel al salir", "planActivity", "PADEL", "startsAtSec", 3600, "occurredAtSec", -7200));
        records.add(record("type", "activity", "actorId", person(5), "kind", "JOINED", "planId", plan(1),
                "planTitle", "Pádel al salir", "planActivity", "PADEL", "startsAtSec", 3600, "occurredAtSec", -60));
    }

    static String person(int number) {
        return VolumeIds.person(number).toString();
    }

    static String plan(int number) {
        return VolumeIds.plan(number).toString();
    }

    static Map<String, Object> record(Object... keysAndValues) {
        var record = new LinkedHashMap<String, Object>();
        for (var index = 0; index < keysAndValues.length; index += 2) {
            record.put((String) keysAndValues[index], keysAndValues[index + 1]);
        }
        return record;
    }

    /** The first record of a type, to change it. */
    Map<String, Object> first(String type) {
        return records.stream().filter(record -> type.equals(record.get("type"))).findFirst().orElseThrow();
    }

    byte[] bytes() {
        var body = new StringBuilder();
        var counts = new HashMap<String, Integer>();
        for (var record : records) {
            body.append(JSON.writeValueAsString(record)).append('\n');
            counts.merge(String.valueOf(record.get("type")), 1, Integer::sum);
        }
        var fullHeader = new LinkedHashMap<String, Object>();
        fullHeader.put("bodySha256", sha256(body.toString().getBytes(StandardCharsets.UTF_8)));
        fullHeader.put("counts", counts);
        fullHeader.putAll(header);
        return (JSON.writeValueAsString(fullHeader) + "\n" + body).getBytes(StandardCharsets.UTF_8);
    }

    VolumeSocialData parse() {
        return VolumeSocialFile.parse(bytes());
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
