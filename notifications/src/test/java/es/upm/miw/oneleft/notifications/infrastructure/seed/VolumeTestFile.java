package es.upm.miw.oneleft.notifications.infrastructure.seed;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Builds small {@code notifications.jsonl} files for the tests: the header is computed from the body (SHA-256 and
 * counts), so a test breaks only the one thing it checks.
 */
final class VolumeTestFile {

    static final String WORLD_HASH = "ab".repeat(32);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    final Map<String, Object> header = new LinkedHashMap<>();
    final Map<String, Object> ids = new LinkedHashMap<>();
    final List<Map<String, Object>> records = new ArrayList<>();

    VolumeTestFile() {
        this.ids.put("type", "ids");
        this.ids.put("persons", IntStream.rangeClosed(1, 50).mapToObj(VolumeIds::person).map(UUID::toString).toList());
        this.ids.put("plans", IntStream.rangeClosed(1, 500).mapToObj(VolumeIds::plan).map(UUID::toString).toList());
    }

    static VolumeTestFile sample() {
        var file = new VolumeTestFile();
        file.records.add(audience(7));
        file.records.add(preferences(7));
        file.records.add(alert(7, 1));
        return file;
    }

    static Map<String, Object> audience(int person) {
        var record = new HashMap<String, Object>();
        record.put("type", "audience");
        record.put("userId", VolumeIds.person(person).toString());
        record.put("gender", "WOMAN");
        record.put("age", 34);
        record.put("updatedAtSec", -6_912_000);
        return record;
    }

    static Map<String, Object> preferences(int person) {
        var record = new HashMap<String, Object>();
        record.put("type", "preferences");
        record.put("userId", VolumeIds.person(person).toString());
        record.put("enabled", true);
        record.put("lat", 40.43);
        record.put("lon", -3.7);
        record.put("radiusMeters", 3000);
        record.put("activities", List.of("PADEL", "CYCLING"));
        record.put("quietHours", Map.of("start", "23:00", "end", "08:00"));
        record.put("maxPerDay", 5);
        record.put("updatedAtSec", -6_900_000);
        return record;
    }

    static Map<String, Object> alert(int person, int k) {
        var record = new HashMap<String, Object>();
        record.put("type", "alert");
        record.put("id", VolumeIds.alert(person, k).toString());
        record.put("userId", VolumeIds.person(person).toString());
        record.put("name", "Pádel entre semana");
        record.put("activities", List.of("PADEL"));
        record.put("level", "INTERMEDIATE");
        record.put("lat", 40.43);
        record.put("lon", -3.7);
        record.put("radiusMeters", 2000);
        record.put("days", List.of("TUESDAY", "THURSDAY"));
        record.put("timeFrom", "18:00");
        record.put("timeTo", "22:00");
        record.put("createdAtSec", -6_000_000);
        return record;
    }

    byte[] bytes() {
        var body = new StringBuilder(line(this.ids));
        var counts = new TreeMap<String, Integer>();
        counts.put("ids", 1);
        for (var record : this.records) {
            body.append(line(record));
            counts.merge(String.valueOf(record.get("type")), 1, Integer::sum);
        }
        var header = new LinkedHashMap<String, Object>();
        header.put("type", "header");
        header.put("format", "oneleft-volume-seed");
        header.put("version", 1);
        header.put("service", "notifications");
        header.put("worldHash", WORLD_HASH);
        header.put("bodySha256", VolumeNotificationsFile.sha256(body.toString().getBytes(StandardCharsets.UTF_8)));
        header.put("counts", counts);
        header.put("generator", "tools/volume-seed");
        header.putAll(this.header);
        return (line(header) + body).getBytes(StandardCharsets.UTF_8);
    }

    NotificationsVolume read() {
        return VolumeNotificationsFile.read(bytes());
    }

    private static String line(Map<String, ?> record) {
        return JSON.writeValueAsString(new TreeMap<>(record)) + "\n";
    }
}
