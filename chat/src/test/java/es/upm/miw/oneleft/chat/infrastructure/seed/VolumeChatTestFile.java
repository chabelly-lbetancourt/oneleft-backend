package es.upm.miw.oneleft.chat.infrastructure.seed;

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
 * Builds small {@code chat.jsonl} files for the tests: the header is computed from the body (SHA-256 and counts), so
 * a test breaks only the one thing it checks.
 */
final class VolumeChatTestFile {

    static final String WORLD_HASH = "ab".repeat(32);
    static final int PLAN = 480;
    static final int AUTHOR = 7;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    final Map<String, Object> header = new LinkedHashMap<>();
    final Map<String, Object> ids = new LinkedHashMap<>();
    final List<Map<String, Object>> records = new ArrayList<>();

    VolumeChatTestFile() {
        this.ids.put("type", "ids");
        this.ids.put("persons", IntStream.rangeClosed(1, 50).mapToObj(VolumeIds::person).map(UUID::toString).toList());
        this.ids.put("plans", IntStream.rangeClosed(1, 500).mapToObj(VolumeIds::plan).map(UUID::toString).toList());
    }

    /** Two messages of the chat of plan 480, by person 07. */
    static VolumeChatTestFile sample() {
        var file = new VolumeChatTestFile();
        file.records.add(message(1, -1200));
        file.records.add(message(2, -600));
        return file;
    }

    static Map<String, Object> message(int k, long sentAtSec) {
        var record = new HashMap<String, Object>();
        record.put("type", "message");
        record.put("id", VolumeIds.message(PLAN, k).toString());
        record.put("planId", VolumeIds.plan(PLAN).toString());
        record.put("authorId", VolumeIds.person(AUTHOR).toString());
        record.put("authorName", "Nerea Vidal");
        record.put("text", "Llego cinco minutos antes, os espero en la puerta");
        record.put("sentAtSec", sentAtSec);
        record.put("planEndsAtSec", 25_200);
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
        var head = new LinkedHashMap<String, Object>();
        head.put("type", "header");
        head.put("format", "oneleft-volume-seed");
        head.put("version", 1);
        head.put("service", "chat");
        head.put("worldHash", WORLD_HASH);
        head.put("bodySha256", VolumeChatFile.sha256(body.toString().getBytes(StandardCharsets.UTF_8)));
        head.put("counts", counts);
        head.put("generator", "tools/volume-seed");
        head.putAll(this.header);
        return (line(head) + body).getBytes(StandardCharsets.UTF_8);
    }

    ChatVolume read() {
        return VolumeChatFile.read(bytes());
    }

    private static String line(Map<String, ?> record) {
        return JSON.writeValueAsString(new TreeMap<>(record)) + "\n";
    }
}
