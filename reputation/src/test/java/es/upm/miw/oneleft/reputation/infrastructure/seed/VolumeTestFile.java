package es.upm.miw.oneleft.reputation.infrastructure.seed;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TreeMap;

/** The committed reputation file, and small files built from its ids line for the tests of the reader. */
final class VolumeTestFile {

    static final String WORLD_HASH = "a".repeat(64);

    private VolumeTestFile() {
    }

    static byte[] committed() {
        try {
            return new ClassPathResource(VolumeReputationSeeder.RESOURCE).getContentAsByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> committedLines() {
        return List.of(new String(committed(), StandardCharsets.UTF_8).split("\n"));
    }

    /** A file with a right header (body hash and counts) for some records after the ids of the committed file */
    static byte[] withRecords(String... records) {
        return withHeader("reputation", 1, records);
    }

    static byte[] withHeader(String service, int version, String... records) {
        var body = new StringBuilder(committedLines().get(1)).append('\n');
        var counts = new TreeMap<String, Integer>();
        counts.put("ids", 1);
        for (var record : records) {
            body.append(record).append('\n');
            var type = record.replaceAll(".*\"type\":\"([a-z_]+)\".*", "$1");
            counts.merge(type, 1, Integer::sum);
        }
        var countsJson = new StringBuilder("{");
        counts.forEach((type, count) -> countsJson.append(countsJson.length() > 1 ? "," : "")
                .append('"').append(type).append("\":").append(count));
        countsJson.append('}');
        var bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        var header = ("{\"bodySha256\":\"%s\",\"counts\":%s,\"format\":\"oneleft-volume-seed\","
                + "\"generator\":\"tools/volume-seed\",\"service\":\"%s\",\"type\":\"header\",\"version\":%d,"
                + "\"worldHash\":\"%s\"}\n").formatted(VolumeReputationFile.sha256(bytes), countsJson, service,
                version, WORLD_HASH);
        return (header + body).getBytes(StandardCharsets.UTF_8);
    }
}
