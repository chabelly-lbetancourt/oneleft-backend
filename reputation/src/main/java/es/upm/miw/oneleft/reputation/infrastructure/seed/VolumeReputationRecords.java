package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.model.KudosKind;
import es.upm.miw.oneleft.reputation.domain.model.SkillLevel;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The facts of the reputation file, read one line at a time (contract, section 5.5): each one with its fields, in
 * order of {@code (atSec, seq)}, not after the anchor, of the people and plans of the volume, and with what the real
 * rules need before it: a kudos or an endorsement only between two people who arrived at an earlier plan (of that
 * activity, for the endorsement), once per key.
 */
final class VolumeReputationRecords {

    private static final Map<String, Set<String>> FIELDS = Map.of(
            "check_in", Set.of("type", "seq", "planId", "title", "userId", "atSec"),
            "attendance", Set.of("type", "seq", "planId", "title", "activity", "organizerId", "attendeeIds",
                    "absenteeIds", "full", "atSec"),
            "cancellation", Set.of("type", "seq", "planId", "title", "organizerId", "startsAtSec", "byOrganizer",
                    "atSec"),
            "kudos", Set.of("type", "seq", "giverId", "giverName", "planId", "receiverId", "kind", "atSec"),
            "endorsement", Set.of("type", "seq", "endorserId", "receiverId", "activity", "level", "atSec"));

    private final Set<UUID> persons;
    private final Set<UUID> plans;
    private final List<VolumeFact> facts = new ArrayList<>();
    private final Map<String, Integer> counts = new TreeMap<>(Map.of("ids", 1));
    private final Map<UUID, VolumeFact.AttendanceRecord> attendances = new HashMap<>();
    private final Map<String, Set<String>> activitiesTogether = new HashMap<>();
    private final Set<String> keys = new HashSet<>();

    VolumeReputationRecords(List<UUID> persons, List<UUID> plans) {
        this.persons = Set.copyOf(persons);
        this.plans = Set.copyOf(plans);
    }

    void add(VolumeSeedLine line) {
        var type = line.type();
        var fields = FIELDS.get(type);
        if (fields == null) {
            throw line.fail("unknown type '%s'".formatted(type));
        }
        line.requireFields(fields);
        var fact = switch (type) {
            case "check_in" -> checkIn(line);
            case "attendance" -> attendance(line);
            case "cancellation" -> cancellation(line);
            case "kudos" -> kudos(line);
            default -> endorsement(line);
        };
        inOrder(line, fact);
        this.facts.add(fact);
        this.counts.merge(type, 1, Integer::sum);
    }

    Map<String, Integer> counts() {
        return Map.copyOf(this.counts);
    }

    List<VolumeFact> facts() {
        return List.copyOf(this.facts);
    }

    private void inOrder(VolumeSeedLine line, VolumeFact fact) {
        if (fact.atSec() > 0) {
            throw line.fail("a fact after the anchor (atSec %d)".formatted(fact.atSec()));
        }
        if (fact.seq() != this.facts.size() + 1) {
            throw line.fail("seq %d is not %d".formatted(fact.seq(), this.facts.size() + 1));
        }
        if (!this.facts.isEmpty() && fact.atSec() < this.facts.getLast().atSec()) {
            throw line.fail("atSec %d goes back in time".formatted(fact.atSec()));
        }
    }

    private VolumeFact checkIn(VolumeSeedLine line) {
        return line.domain(() -> new VolumeFact.CheckInRecord(line.integer("seq"), line.seconds("atSec"),
                plan(line, "planId"), line.text("title"), person(line, line.uuid("userId"))));
    }

    private VolumeFact attendance(VolumeSeedLine line) {
        var attendance = line.domain(() -> new VolumeFact.AttendanceRecord(line.integer("seq"),
                line.seconds("atSec"), plan(line, "planId"), line.text("title"), line.text("activity"),
                person(line, line.uuid("organizerId")), people(line, "attendeeIds"), people(line, "absenteeIds"),
                line.bool("full")));
        if (this.attendances.putIfAbsent(attendance.planId(), attendance) != null) {
            throw line.fail("a second attendance of plan " + attendance.planId());
        }
        for (var one : attendance.attendeeIds()) {
            for (var other : attendance.attendeeIds()) {
                this.activitiesTogether.computeIfAbsent(one + ">" + other, pair -> new HashSet<>())
                        .add(attendance.activity());
            }
        }
        return attendance;
    }

    private VolumeFact cancellation(VolumeSeedLine line) {
        return line.domain(() -> new VolumeFact.CancellationRecord(line.integer("seq"), line.seconds("atSec"),
                plan(line, "planId"), line.text("title"), person(line, line.uuid("organizerId")),
                line.seconds("startsAtSec"), line.bool("byOrganizer")));
    }

    private VolumeFact kudos(VolumeSeedLine line) {
        var kudos = line.domain(() -> new VolumeFact.KudosRecord(line.integer("seq"), line.seconds("atSec"),
                person(line, line.uuid("giverId")), line.text("giverName"), plan(line, "planId"),
                person(line, line.uuid("receiverId")), line.code("kind", KudosKind.class)));
        line.domain(() -> kudos.kudos(Instant.EPOCH));
        var attendance = this.attendances.get(kudos.planId());
        if (attendance == null || !attendance.arrived(kudos.giverId()) || !attendance.arrived(kudos.receiverId())) {
            throw line.fail("a kudos between people who did not both arrive at an earlier attendance of its plan");
        }
        unique(line, "kudos:" + kudos.giverId() + ":" + kudos.receiverId() + ":" + kudos.planId());
        return kudos;
    }

    private VolumeFact endorsement(VolumeSeedLine line) {
        var endorsement = line.domain(() -> new VolumeFact.EndorsementRecord(line.integer("seq"),
                line.seconds("atSec"), person(line, line.uuid("endorserId")), person(line, line.uuid("receiverId")),
                line.text("activity"), line.code("level", SkillLevel.class)));
        line.domain(() -> endorsement.endorsement(Instant.EPOCH));
        var together = this.activitiesTogether.getOrDefault(endorsement.endorserId() + ">"
                + endorsement.receiverId(), Set.of());
        if (!together.contains(endorsement.activity())) {
            throw line.fail("an endorsement without an earlier attendance of %s where both arrived"
                    .formatted(endorsement.activity()));
        }
        unique(line, "endorsement:" + endorsement.endorserId() + ":" + endorsement.receiverId() + ":"
                + endorsement.activity());
        return endorsement;
    }

    private void unique(VolumeSeedLine line, String key) {
        if (!this.keys.add(key)) {
            throw line.fail("a second " + key);
        }
    }

    private UUID plan(VolumeSeedLine line, String field) {
        var plan = line.uuid(field);
        if (!this.plans.contains(plan)) {
            throw line.fail("plan %s is not a plan of the volume".formatted(plan));
        }
        return plan;
    }

    private UUID person(VolumeSeedLine line, UUID person) {
        if (!this.persons.contains(person)) {
            throw line.fail("person %s is not a person of the volume".formatted(person));
        }
        return person;
    }

    private List<UUID> people(VolumeSeedLine line, String field) {
        var people = line.uuids(field);
        people.forEach(person -> person(line, person));
        if (Set.copyOf(people).size() != people.size()) {
            throw line.fail("'%s' repeats someone".formatted(field));
        }
        return people;
    }
}
