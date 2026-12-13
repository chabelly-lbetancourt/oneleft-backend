package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.AccessibilityFeature;
import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.Arrival;
import es.upm.miw.oneleft.plans.domain.model.ArrivalStatus;
import es.upm.miw.oneleft.plans.domain.model.Audience;
import es.upm.miw.oneleft.plans.domain.model.AudienceGender;
import es.upm.miw.oneleft.plans.domain.model.Availability;
import es.upm.miw.oneleft.plans.domain.model.CheckIn;
import es.upm.miw.oneleft.plans.domain.model.EstimatedCost;
import es.upm.miw.oneleft.plans.domain.model.Interest;
import es.upm.miw.oneleft.plans.domain.model.JoinRequest;
import es.upm.miw.oneleft.plans.domain.model.Level;
import es.upm.miw.oneleft.plans.domain.model.MaterialItem;
import es.upm.miw.oneleft.plans.domain.model.MeetingPoint;
import es.upm.miw.oneleft.plans.domain.model.Minimum;
import es.upm.miw.oneleft.plans.domain.model.Organizer;
import es.upm.miw.oneleft.plans.domain.model.Participant;
import es.upm.miw.oneleft.plans.domain.model.Plan;
import es.upm.miw.oneleft.plans.domain.model.PlanNeeds;
import es.upm.miw.oneleft.plans.domain.model.PlanStatus;
import es.upm.miw.oneleft.plans.domain.model.RequestStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Turns the records of {@code plans.jsonl} into the domain (contract, section 5.3): each plan is built with the full
 * constructor of {@link Plan} and its parts, so whatever the domain rejects stops the seed. It also checks what the
 * aggregate cannot see from its constructor and the database needs: the stable ids of the plans and their material,
 * and that check-ins, arrivals and material belong to the group of the plan.
 */
final class VolumePlanRecords {

    static final String PLAN = "plan";
    static final String AVAILABILITY = "availability";

    private static final Set<String> PLAN_FIELDS = Set.of("type", "id", "organizerId", "organizerName", "activity",
            "activityOther", "title", "description", "meetingPoint", "startsAtSec", "publishedAtSec", "spots", "level",
            "status", "remindedAtSec", "minimum", "requiresApproval", "audience", "cost", "attendanceClosedAtSec",
            "participants", "waitlist", "requests", "arrivals", "checkIns", "material");
    private static final Set<String> MEETING_POINT_FIELDS = Set.of("name", "lat", "lon", "accessibility");
    private static final Set<String> MINIMUM_FIELDS = Set.of("participants", "deadlineSec", "confirmedAtSec");
    private static final Set<String> AUDIENCE_FIELDS = Set.of("gender", "minAge", "maxAge");
    private static final Set<String> COST_FIELDS = Set.of("amountCents", "currency");
    private static final Set<String> PARTICIPANT_FIELDS = Set.of("userId", "name", "joinedAtSec");
    private static final Set<String> WAITING_FIELDS = Set.of("userId", "name", "joinedAtSec", "priority");
    private static final Set<String> REQUEST_FIELDS = Set.of("userId", "name", "message", "status", "requestedAtSec",
            "decidedAtSec", "ageBand", "level");
    private static final Set<String> ARRIVAL_FIELDS = Set.of("userId", "name", "status", "minutesLate",
            "announcedAtSec");
    private static final Set<String> CHECK_IN_FIELDS = Set.of("userId", "name", "checkedInAtSec");
    private static final Set<String> MATERIAL_FIELDS = Set.of("id", "name", "broughtBy", "order");
    private static final Set<String> AVAILABILITY_FIELDS = Set.of("type", "userId", "lat", "lon", "createdAtSec",
            "untilSec", "interests");
    private static final Set<String> INTEREST_FIELDS = Set.of("activity", "level");

    private final List<UUID> persons;
    private final List<UUID> plans;
    private final Instant anchor;
    private final List<VolumePlan> volumePlans = new ArrayList<>();
    private final List<VolumeAvailability> availabilities = new ArrayList<>();
    private final Map<String, Integer> counts = new TreeMap<>(Map.of("ids", 1));

    VolumePlanRecords(List<UUID> persons, List<UUID> plans, Instant anchor) {
        this.persons = List.copyOf(persons);
        this.plans = List.copyOf(plans);
        this.anchor = anchor;
    }

    /** Plans first, by number, and then the free modes. */
    void add(VolumeSeedLine line) {
        var type = line.type();
        switch (type) {
            case PLAN -> {
                if (!this.availabilities.isEmpty()) {
                    throw line.fail("the plans go before the availabilities");
                }
                this.volumePlans.add(plan(line.requireFields(PLAN_FIELDS)));
            }
            case AVAILABILITY -> this.availabilities.add(availability(line.requireFields(AVAILABILITY_FIELDS)));
            default -> throw line.fail("unknown record type '%s'".formatted(type));
        }
        this.counts.merge(type, 1, Integer::sum);
    }

    Map<String, Integer> counts() {
        return Map.copyOf(this.counts);
    }

    PlansVolume volume(String worldHash) {
        return new PlansVolume(worldHash, this.persons, this.plans, this.volumePlans, this.availabilities);
    }

    private VolumePlan plan(VolumeSeedLine line) {
        var number = this.volumePlans.size() + 1;
        var id = line.uuid("id");
        if (number > this.plans.size() || !this.plans.get(number - 1).equals(id)) {
            throw line.fail("plan %s is not the stable id of number %d".formatted(id, number));
        }
        var plan = line.domain(() -> aggregate(line, id, number));
        checkGroup(line, plan);
        return new VolumePlan(plan, line.nullableInstant("attendanceClosedAtSec", this.anchor), checkIns(line, plan));
    }

    @SuppressWarnings("java:S107")
    private Plan aggregate(VolumeSeedLine line, UUID id, int number) {
        var participants = participants(line.objects("participants"));
        return new Plan(id, new Organizer(line.uuid("organizerId"), line.text("organizerName")),
                line.code("activity", Activity.class), line.nullableText("activityOther"), line.text("title"),
                line.nullableText("description"), meetingPoint(line.object("meetingPoint")),
                line.instant("startsAtSec", this.anchor), line.integer("spots"), participants.size(),
                line.nullableCode("level", Level.class), line.code("status", PlanStatus.class),
                line.instant("publishedAtSec", this.anchor), participants, waitlist(line.objects("waitlist")),
                line.nullableInstant("remindedAtSec", this.anchor), minimum(line.nullableObject("minimum")),
                arrivals(line.objects("arrivals")), line.bool("requiresApproval"),
                requests(line.objects("requests")), audience(line.object("audience")), needs(line, number), 0);
    }

    private static MeetingPoint meetingPoint(VolumeSeedLine point) {
        point.requireFields(MEETING_POINT_FIELDS);
        return new MeetingPoint(point.text("name"), point.number("lat"), point.number("lon"),
                AccessibilityFeature.of(point.texts("accessibility")));
    }

    private Minimum minimum(VolumeSeedLine minimum) {
        if (minimum == null) {
            return null;
        }
        minimum.requireFields(MINIMUM_FIELDS);
        return new Minimum(minimum.integer("participants"), minimum.instant("deadlineSec", this.anchor),
                minimum.nullableInstant("confirmedAtSec", this.anchor));
    }

    private static Audience audience(VolumeSeedLine audience) {
        audience.requireFields(AUDIENCE_FIELDS);
        return new Audience(audience.code("gender", AudienceGender.class), audience.nullableInteger("minAge"),
                audience.nullableInteger("maxAge"));
    }

    private List<Participant> participants(List<VolumeSeedLine> participants) {
        return participants.stream().map(participant -> participant.requireFields(PARTICIPANT_FIELDS))
                .map(participant -> new Participant(participant.uuid("userId"), participant.text("name"),
                        participant.instant("joinedAtSec", this.anchor))).toList();
    }

    private List<Participant> waitlist(List<VolumeSeedLine> waiting) {
        return waiting.stream().map(person -> person.requireFields(WAITING_FIELDS))
                .map(person -> new Participant(person.uuid("userId"), person.text("name"),
                        person.instant("joinedAtSec", this.anchor), person.integer("priority"))).toList();
    }

    private List<JoinRequest> requests(List<VolumeSeedLine> requests) {
        return requests.stream().map(request -> request.requireFields(REQUEST_FIELDS)).map(this::request).toList();
    }

    private JoinRequest request(VolumeSeedLine request) {
        var status = request.code("status", RequestStatus.class);
        if (status == RequestStatus.EXPIRED) {
            throw request.fail("a request is never stored as EXPIRED: it is PENDING once the plan has started");
        }
        return new JoinRequest(request.uuid("userId"), request.text("name"), request.nullableText("message"), status,
                request.instant("requestedAtSec", this.anchor), request.nullableInstant("decidedAtSec", this.anchor),
                request.nullableText("ageBand"), request.nullableCode("level", Level.class));
    }

    private List<Arrival> arrivals(List<VolumeSeedLine> arrivals) {
        return arrivals.stream().map(arrival -> arrival.requireFields(ARRIVAL_FIELDS))
                .map(arrival -> new Arrival(arrival.uuid("userId"), arrival.text("name"),
                        arrival.code("status", ArrivalStatus.class), arrival.nullableInteger("minutesLate"),
                        arrival.instant("announcedAtSec", this.anchor))).toList();
    }

    /** The cost and the material, each thing with the stable id of its place in the list. */
    private static PlanNeeds needs(VolumeSeedLine line, int number) {
        var cost = line.nullableObject("cost");
        if (cost != null) {
            cost.requireFields(COST_FIELDS);
        }
        var material = line.objects("material");
        var items = new ArrayList<MaterialItem>();
        for (var index = 0; index < material.size(); index++) {
            items.add(materialItem(material.get(index).requireFields(MATERIAL_FIELDS), number, index));
        }
        return new PlanNeeds(cost == null ? null : new EstimatedCost(cost.integer("amountCents"),
                cost.text("currency")), items);
    }

    private static MaterialItem materialItem(VolumeSeedLine item, int number, int index) {
        var id = item.uuid("id");
        if (item.integer("order") != index || !VolumeIds.material(number, index + 1).equals(id)) {
            throw item.fail("material %s of plan %d is not the stable id of its order %d".formatted(id, number,
                    index));
        }
        return new MaterialItem(id, item.text("name"), item.nullableUuid("broughtBy"));
    }

    /** Only someone of the group announces their arrival or brings something (HU-040, HU-041). */
    private static void checkGroup(VolumeSeedLine line, Plan plan) {
        line.domain(() -> {
            plan.arrivals().forEach(arrival -> plan.checkIsMember(arrival.userId()));
            plan.needs().material().stream().filter(MaterialItem::covered)
                    .forEach(item -> plan.checkIsMember(item.broughtBy()));
            return plan;
        });
    }

    /** Check-ins of the group of a plan that was not cancelled (HU-025, {@link Plan#checkIn}). */
    private List<CheckIn> checkIns(VolumeSeedLine line, Plan plan) {
        var checkIns = line.objects("checkIns").stream().map(checkIn -> checkIn.requireFields(CHECK_IN_FIELDS))
                .map(checkIn -> line.domain(() -> new CheckIn(plan.id(), checkIn.uuid("userId"),
                        checkIn.text("name"), checkIn.instant("checkedInAtSec", this.anchor)))).toList();
        if (!checkIns.isEmpty() && plan.status() == PlanStatus.CANCELLED) {
            throw line.fail("a cancelled plan has no check-ins");
        }
        checkIns.forEach(checkIn -> line.domain(() -> {
            plan.checkIsMember(checkIn.userId());
            return checkIn;
        }));
        return checkIns;
    }

    private VolumeAvailability availability(VolumeSeedLine line) {
        var userId = line.uuid("userId");
        if (!this.persons.contains(userId)) {
            throw line.fail("the free mode of %s, who is not a person of the volume".formatted(userId));
        }
        var interests = line.objects("interests").stream().map(interest -> interest.requireFields(INTEREST_FIELDS))
                .map(interest -> line.domain(() -> new Interest(interest.code("activity", Activity.class),
                        interest.nullableCode("level", Level.class)))).toList();
        var availability = line.domain(() -> new Availability(userId, line.number("lat"), line.number("lon"),
                line.instant("untilSec", this.anchor), Set.copyOf(interests)));
        return new VolumeAvailability(availability, line.instant("createdAtSec", this.anchor));
    }
}
