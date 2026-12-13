package es.upm.miw.oneleft.plans.infrastructure.seed;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Builds small {@code plans.jsonl} files for the tests: the header is computed from the body (SHA-256 and counts), so
 * a test breaks only the one thing it checks. The sample plan fills every list to check the mapping; the rules
 * between its times are checked on the committed file ({@code VolumePlanRecordsTest}).
 */
final class VolumePlansTestFile {

    static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    static final String WORLD_HASH = "ab".repeat(32);
    static final UUID ORGANIZER = VolumeIds.person(7);
    static final UUID PARTICIPANT = VolumeIds.person(12);
    static final UUID WAITING = VolumeIds.person(20);
    static final UUID FREE = VolumeIds.person(31);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    final Map<String, Object> header = new LinkedHashMap<>();
    final Map<String, Object> ids = new LinkedHashMap<>();
    final List<Map<String, Object>> records = new ArrayList<>();

    VolumePlansTestFile() {
        this.ids.put("type", "ids");
        this.ids.put("persons", IntStream.rangeClosed(1, 50).mapToObj(VolumeIds::person).map(UUID::toString).toList());
        this.ids.put("plans", IntStream.rangeClosed(1, 500).mapToObj(VolumeIds::plan).map(UUID::toString).toList());
    }

    static VolumePlansTestFile sample() {
        var file = new VolumePlansTestFile();
        file.records.add(plan(1));
        file.records.add(availability(FREE));
        return file;
    }

    @SuppressWarnings("java:S138") // One field per line: the whole record of the contract (section 5.3)
    static Map<String, Object> plan(int number) {
        var plan = new HashMap<String, Object>();
        plan.put("type", "plan");
        plan.put("id", VolumeIds.plan(number).toString());
        plan.put("organizerId", ORGANIZER.toString());
        plan.put("organizerName", "Nerea Vidal");
        plan.put("activity", "PADEL");
        plan.put("activityOther", null);
        plan.put("title", "Partido de pádel, faltan dos");
        plan.put("description", "Pista cubierta, nivel medio");
        plan.put("meetingPoint", new HashMap<>(Map.of("name", "Polideportivo Vallehermoso", "lat", 40.4305,
                "lon", -3.7041, "accessibility", List.of("WHEELCHAIR_ACCESSIBLE", "ACCESSIBLE_TOILET"))));
        plan.put("startsAtSec", -600);
        plan.put("publishedAtSec", -7200);
        plan.put("spots", 3);
        plan.put("level", "INTERMEDIATE");
        plan.put("status", "IN_PROGRESS");
        plan.put("remindedAtSec", -2400);
        plan.put("minimum", nullable("participants", 1, "deadlineSec", -3000, "confirmedAtSec", -3000));
        plan.put("requiresApproval", true);
        plan.put("audience", nullable("gender", "WOMAN", "minAge", 25, "maxAge", null));
        plan.put("cost", new HashMap<>(Map.of("amountCents", 600, "currency", "EUR")));
        plan.put("attendanceClosedAtSec", null);
        plan.put("participants", List.of(person(PARTICIPANT, "Iván Soler", "joinedAtSec", -3600)));
        plan.put("waitlist", List.of(waiting()));
        plan.put("requests", List.of(request()));
        plan.put("arrivals", List.of(nullable("userId", PARTICIPANT.toString(), "name", "Iván Soler", "status",
                "LATE", "minutesLate", 10, "announcedAtSec", -900)));
        plan.put("checkIns", List.of(person(ORGANIZER, "Nerea Vidal", "checkedInAtSec", -650)));
        plan.put("material", List.of(nullable("id", VolumeIds.material(number, 1).toString(), "name",
                "Bote de pelotas", "broughtBy", PARTICIPANT.toString(), "order", 0), nullable("id",
                VolumeIds.material(number, 2).toString(), "name", "Pala de pádel", "broughtBy", null, "order", 1)));
        return plan;
    }

    static Map<String, Object> availability(UUID userId) {
        var availability = new HashMap<String, Object>();
        availability.put("type", "availability");
        availability.put("userId", userId.toString());
        availability.put("lat", 40.431884);
        availability.put("lon", -3.610572);
        availability.put("createdAtSec", -840);
        availability.put("untilSec", 6360);
        availability.put("interests", List.of(nullable("activity", "PADEL", "level", "INTERMEDIATE"),
                nullable("activity", "COFFEE", "level", null)));
        return availability;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> first(Map<String, Object> plan, String list) {
        return (Map<String, Object>) ((List<Object>) plan.get(list)).getFirst();
    }

    /** A map that admits null values, from pairs of name and value. */
    static Map<String, Object> nullable(Object... pairs) {
        var map = new HashMap<String, Object>();
        for (var index = 0; index < pairs.length; index += 2) {
            map.put((String) pairs[index], pairs[index + 1]);
        }
        return map;
    }

    private static Map<String, Object> person(UUID userId, String name, String timeField, int seconds) {
        return nullable("userId", userId.toString(), "name", name, timeField, seconds);
    }

    private static Map<String, Object> waiting() {
        var waiting = person(WAITING, "Laura Gil", "joinedAtSec", -3000);
        waiting.put("priority", 2);
        return waiting;
    }

    private static Map<String, Object> request() {
        return nullable("userId", PARTICIPANT.toString(), "name", "Iván Soler", "message", "¡Me apunto!",
                "status", "ACCEPTED", "requestedAtSec", -4000, "decidedAtSec", -3600, "ageBand", "25–34",
                "level", "BEGINNER");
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
        head.put("service", "plans");
        head.put("worldHash", WORLD_HASH);
        head.put("bodySha256", VolumePlansFile.sha256(body.toString().getBytes(StandardCharsets.UTF_8)));
        head.put("counts", counts);
        head.put("generator", "tools/volume-seed");
        head.putAll(this.header);
        return (line(head) + body).getBytes(StandardCharsets.UTF_8);
    }

    PlansVolume read() {
        return VolumePlansFile.read(bytes(), ANCHOR);
    }

    private static String line(Map<String, ?> record) {
        return JSON.writeValueAsString(sorted(record)) + "\n";
    }

    /** Keys sorted at every level, like the generator. */
    @SuppressWarnings("unchecked")
    private static Object sorted(Object value) {
        if (value instanceof Map<?, ?> map) {
            var sortedMap = new TreeMap<String, Object>();
            map.forEach((key, item) -> sortedMap.put((String) key, sorted(item)));
            return sortedMap;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(VolumePlansTestFile::sorted).toList();
        }
        return value;
    }
}
