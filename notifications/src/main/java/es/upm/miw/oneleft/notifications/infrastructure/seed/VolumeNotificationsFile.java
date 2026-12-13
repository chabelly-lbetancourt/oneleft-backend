package es.upm.miw.oneleft.notifications.infrastructure.seed;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.regex.Pattern;

/**
 * Reads and checks {@code seed-volume/notifications.jsonl} (contract, sections 5.1 and 5.6): the header of this
 * service and version, the SHA-256 of the body, the counts, the stable ids and every record. Any error stops the
 * seed before anything is written.
 */
final class VolumeNotificationsFile {

    static final String FORMAT = "oneleft-volume-seed";
    static final int FORMAT_VERSION = 1;
    static final String GENERATOR = "tools/volume-seed";

    private static final Set<String> HEADER_FIELDS = Set.of("type", "format", "version", "service", "worldHash",
            "bodySha256", "counts", "generator");
    private static final Set<String> IDS_FIELDS = Set.of("type", "persons", "plans");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private VolumeNotificationsFile() {
    }

    static NotificationsVolume read(byte[] content) {
        var lines = lines(content);
        var header = header(VolumeSeedLine.parse(1, lines.getFirst()));
        if (!header.bodySha256().equals(sha256(body(content)))) {
            throw new IllegalStateException(VolumeNotificationsSeeder.RESOURCE + ": bodySha256 does not match");
        }
        var ids = VolumeSeedLine.parse(2, lines.get(1));
        var records = new VolumeNotificationsRecords(persons(ids), plans(ids));
        for (var index = 2; index < lines.size(); index++) {
            records.add(VolumeSeedLine.parse(index + 1, lines.get(index)));
        }
        var counts = records.counts();
        if (!counts.equals(header.counts())) {
            throw new IllegalStateException("%s: the records %s do not match the counts of the header %s"
                    .formatted(VolumeNotificationsSeeder.RESOURCE, counts, header.counts()));
        }
        return records.volume(header.worldHash());
    }

    private static List<String> lines(byte[] content) {
        var text = new String(content, StandardCharsets.UTF_8);
        if (!text.endsWith("\n")) {
            throw new IllegalStateException(VolumeNotificationsSeeder.RESOURCE + ": the last line must end with \\n");
        }
        var lines = List.of(text.substring(0, text.length() - 1).split("\n", -1));
        if (lines.size() < 2) {
            throw new IllegalStateException(VolumeNotificationsSeeder.RESOURCE + ": the header and the ids are missing");
        }
        return lines;
    }

    private static Header header(VolumeSeedLine line) {
        if (!"header".equals(line.type())) {
            throw line.fail("the first line must be the header");
        }
        line.requireFields(HEADER_FIELDS);
        expect(line, "format", line.text("format"), FORMAT);
        expect(line, "service", line.text("service"), VolumeNotificationsSeeder.SERVICE);
        expect(line, "generator", line.text("generator"), GENERATOR);
        if (line.integer("version") != FORMAT_VERSION) {
            throw line.fail("version %d is not %d".formatted(line.integer("version"), FORMAT_VERSION));
        }
        return new Header(hash(line, "worldHash"), hash(line, "bodySha256"), line.integers("counts"));
    }

    private static void expect(VolumeSeedLine line, String field, String value, String expected) {
        if (!expected.equals(value)) {
            throw line.fail("%s '%s' is not '%s'".formatted(field, value, expected));
        }
    }

    private static String hash(VolumeSeedLine line, String field) {
        var value = line.text(field);
        if (!SHA_256.matcher(value).matches()) {
            throw line.fail("'%s' must be 64 lowercase hexadecimal digits".formatted(field));
        }
        return value;
    }

    /** The people of the volume, each one with the id of its number (01, 02...). */
    private static List<UUID> persons(VolumeSeedLine ids) {
        if (!"ids".equals(ids.type())) {
            throw ids.fail("the second line must be the ids");
        }
        ids.requireFields(IDS_FIELDS);
        return stable(ids, "persons", VolumeIds::person);
    }

    /** The plans of the volume, each one with the id of its number (001, 002...). */
    private static List<UUID> plans(VolumeSeedLine ids) {
        return stable(ids, "plans", VolumeIds::plan);
    }

    private static List<UUID> stable(VolumeSeedLine line, String field, IntFunction<UUID> idOfNumber) {
        var ids = line.uuids(field);
        if (ids.isEmpty()) {
            throw line.fail("'%s' is empty".formatted(field));
        }
        for (var index = 0; index < ids.size(); index++) {
            var number = index + 1;
            if (!idOfNumber.apply(number).equals(ids.get(index))) {
                throw line.fail("%s[%d] is not the stable id of number %d".formatted(field, index, number));
            }
        }
        return ids;
    }

    private static byte[] body(byte[] content) {
        var index = 0;
        while (content[index] != '\n') {
            index++;
        }
        return Arrays.copyOfRange(content, index + 1, content.length);
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private record Header(String worldHash, String bodySha256, Map<String, Integer> counts) {

        Header {
            counts = Map.copyOf(counts);
        }
    }
}
