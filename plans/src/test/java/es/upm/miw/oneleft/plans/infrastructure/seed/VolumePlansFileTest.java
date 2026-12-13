package es.upm.miw.oneleft.plans.infrastructure.seed;

import es.upm.miw.oneleft.plans.domain.model.AccessibilityFeature;
import es.upm.miw.oneleft.plans.domain.model.Activity;
import es.upm.miw.oneleft.plans.domain.model.ArrivalStatus;
import es.upm.miw.oneleft.plans.domain.model.AudienceGender;
import es.upm.miw.oneleft.plans.domain.model.Interest;
import es.upm.miw.oneleft.plans.domain.model.Level;
import es.upm.miw.oneleft.plans.domain.model.MaterialItem;
import es.upm.miw.oneleft.plans.domain.model.PlanStatus;
import es.upm.miw.oneleft.plans.domain.model.RequestStatus;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.ANCHOR;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.FREE;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.ORGANIZER;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.PARTICIPANT;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.WAITING;
import static es.upm.miw.oneleft.plans.infrastructure.seed.VolumePlansTestFile.first;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.tuple;

/** Reading and checking {@code plans.jsonl} (contract, sections 5.1 and 5.3), without Spring nor database. */
@SuppressWarnings("unchecked") // The records of the sample are maps of JSON values
class VolumePlansFileTest {

    private static byte[] committedFile() throws IOException {
        return new ClassPathResource(VolumePlansSeeder.RESOURCE).getContentAsByteArray();
    }

    private static void rejects(Consumer<VolumePlansTestFile> change, String message) {
        var file = VolumePlansTestFile.sample();
        change.accept(file);
        assertThatIllegalStateException().isThrownBy(file::read).withMessageContaining(message);
    }

    private static void rejectsPlan(Consumer<Map<String, Object>> change, String message) {
        rejects(file -> change.accept(file.records.getFirst()), message);
    }

    @Test
    void theCommittedFileIsValidAndMatchesItsHeader() throws IOException {
        var content = committedFile();
        var header = JsonMapper.builder().build().readTree(new String(content, StandardCharsets.UTF_8).lines()
                .findFirst().orElseThrow());

        var volume = VolumePlansFile.read(content, ANCHOR);

        assertThat(volume.worldHash()).isEqualTo(header.get("worldHash").stringValue());
        assertThat(volume.persons()).hasSize(50).startsWith(VolumeIds.person(1)).endsWith(VolumeIds.person(50));
        assertThat(volume.plans()).hasSize(500).startsWith(VolumeIds.plan(1)).endsWith(VolumeIds.plan(500));
        assertThat(volume.volumePlans()).hasSize(header.get("counts").get("plan").intValue());
        assertThat(volume.availabilities()).hasSize(header.get("counts").get("availability").intValue());
        assertThat(volume.volumePlans()).extracting(plan -> plan.plan().id()).isEqualTo(volume.plans());
        assertThat(volume.persons()).containsAll(volume.availabilityUsers());
    }

    @Test
    void readsEveryFieldOfAPlanWithTheRulesOfTheDomain() {
        var volumePlan = VolumePlansTestFile.sample().read().volumePlans().getFirst();
        var plan = volumePlan.plan();

        assertThat(plan.id()).isEqualTo(VolumeIds.plan(1));
        assertThat(plan.organizer().id()).isEqualTo(ORGANIZER);
        assertThat(plan.organizer().name()).isEqualTo("Nerea Vidal");
        assertThat(plan.activity()).isEqualTo(Activity.PADEL);
        assertThat(plan.activityOther()).isNull();
        assertThat(plan.title()).isEqualTo("Partido de pádel, faltan dos");
        assertThat(plan.meetingPoint().latitude()).isEqualTo(40.4305);
        assertThat(plan.meetingPoint().accessibility()).containsExactly(AccessibilityFeature.WHEELCHAIR_ACCESSIBLE,
                AccessibilityFeature.ACCESSIBLE_TOILET);
        assertThat(plan.startsAt()).isEqualTo(ANCHOR.minusSeconds(600));
        assertThat(plan.publishedAt()).isEqualTo(ANCHOR.minusSeconds(7200));
        assertThat(plan.remindedAt()).isEqualTo(ANCHOR.minusSeconds(2400));
        assertThat(plan.spots()).isEqualTo(3);
        assertThat(plan.occupied()).as("the participants").isOne();
        assertThat(plan.level()).isEqualTo(Level.INTERMEDIATE);
        assertThat(plan.status()).isEqualTo(PlanStatus.IN_PROGRESS);
        assertThat(plan.minimum().confirmedAt()).isEqualTo(ANCHOR.minusSeconds(3000));
        assertThat(plan.requiresApproval()).isTrue();
        assertThat(plan.audience().gender()).isEqualTo(AudienceGender.WOMAN);
        assertThat(plan.audience().minAge()).isEqualTo(25);
        assertThat(plan.audience().maxAge()).isNull();
        assertThat(plan.needs().costPerPerson().amountCents()).isEqualTo(600);
        assertThat(volumePlan.attendanceClosedAt()).isNull();
    }

    @Test
    void readsThePeopleOfAPlan() {
        var volumePlan = VolumePlansTestFile.sample().read().volumePlans().getFirst();
        var plan = volumePlan.plan();

        assertThat(plan.participants()).singleElement().satisfies(participant -> {
            assertThat(participant.userId()).isEqualTo(PARTICIPANT);
            assertThat(participant.joinedAt()).isEqualTo(ANCHOR.minusSeconds(3600));
        });
        assertThat(plan.waitlist()).singleElement().satisfies(waiting -> {
            assertThat(waiting.userId()).isEqualTo(WAITING);
            assertThat(waiting.priority()).isEqualTo(2);
        });
        assertThat(plan.requests()).singleElement().satisfies(request -> {
            assertThat(request.status()).isEqualTo(RequestStatus.ACCEPTED);
            assertThat(request.decidedAt()).isEqualTo(ANCHOR.minusSeconds(3600));
            assertThat(request.ageBand()).isEqualTo("25–34");
            assertThat(request.level()).isEqualTo(Level.BEGINNER);
            assertThat(request.message()).isEqualTo("¡Me apunto!");
        });
        assertThat(plan.arrivals()).singleElement().satisfies(arrival -> {
            assertThat(arrival.status()).isEqualTo(ArrivalStatus.LATE);
            assertThat(arrival.minutesLate()).isEqualTo(10);
            assertThat(arrival.at()).isEqualTo(ANCHOR.minusSeconds(900));
        });
        assertThat(volumePlan.checkIns()).singleElement().satisfies(checkIn -> {
            assertThat(checkIn.planId()).isEqualTo(plan.id());
            assertThat(checkIn.userId()).isEqualTo(ORGANIZER);
            assertThat(checkIn.at()).isEqualTo(ANCHOR.minusSeconds(650));
        });
        assertThat(plan.needs().material()).extracting(MaterialItem::id, MaterialItem::broughtBy)
                .containsExactly(tuple(VolumeIds.material(1, 1), PARTICIPANT),
                        tuple(VolumeIds.material(1, 2), null));
    }

    @Test
    void readsTheFreeModeRoundedLikeTheApp() {
        var free = VolumePlansTestFile.sample().read().availabilities().getFirst();

        assertThat(free.availability().userId()).isEqualTo(FREE);
        assertThat(free.availability().latitude()).as("2 decimals, like the domain").isEqualTo(40.43);
        assertThat(free.availability().longitude()).isEqualTo(-3.61);
        assertThat(free.availability().until()).isEqualTo(ANCHOR.plusSeconds(6360));
        assertThat(free.createdAt()).isEqualTo(ANCHOR.minusSeconds(840));
        assertThat(free.availability().interests()).containsExactlyInAnyOrder(
                new Interest(Activity.PADEL, Level.INTERMEDIATE), new Interest(Activity.COFFEE, null));
    }

    @Test
    void theTimesFollowTheAnchorOfTheRun() {
        var file = VolumePlansTestFile.sample();
        var later = ANCHOR.plusSeconds(3600);

        var plan = VolumePlansFile.read(file.bytes(), later).volumePlans().getFirst().plan();

        assertThat(plan.startsAt()).isEqualTo(later.minusSeconds(600));
    }

    @Test
    void rejectsAHeaderOfAnotherServiceOrVersion() {
        rejects(file -> file.header.put("service", "users"), "service 'users' is not 'plans'");
        rejects(file -> file.header.put("version", 2), "version 2 is not 1");
        rejects(file -> file.header.put("format", "other"), "format 'other' is not 'oneleft-volume-seed'");
        rejects(file -> file.header.put("bodySha256", "0".repeat(64)), "bodySha256 does not match");
        rejects(file -> file.header.put("worldHash", "XYZ"), "'worldHash' must be 64 lowercase hexadecimal digits");
        rejects(file -> file.header.put("counts", Map.of("ids", 1, "plan", 2, "availability", 1)),
                "do not match the counts of the header");
        rejects(file -> file.header.put("extra", 1), "unknown fields [extra]");
    }

    @Test
    void rejectsAnUnknownTypeOrFieldAndAMissingField() {
        rejects(file -> file.records.add(Map.of("type", "kudos")), "unknown record type 'kudos'");
        rejectsPlan(plan -> plan.put("colour", "red"), "unknown fields [colour]");
        rejectsPlan(plan -> plan.remove("spots"), "missing fields [spots]");
        rejectsPlan(plan -> ((Map<String, Object>) plan.get("meetingPoint")).remove("lat"), "missing fields [lat]");
        rejectsPlan(plan -> first(plan, "participants").put("priority", 1), "unknown fields [priority]");
        rejectsPlan(plan -> plan.put("spots", "3"), "'spots' must be an integer");
        rejectsPlan(plan -> plan.put("startsAtSec", 1.5), "'startsAtSec' must be an integer of seconds");
        rejectsPlan(plan -> plan.put("organizerId", ORGANIZER.toString().toUpperCase()), "must be a lowercase UUID");
        rejectsPlan(plan -> plan.put("activity", "CHESS"), "'activity' is not a Activity: 'CHESS'");
    }

    @Test
    void rejectsWhatTheDomainRejects() {
        rejectsPlan(plan -> plan.put("spots", 0), "Free spots must be between 1 and 20");
        rejectsPlan(plan -> plan.put("title", "ab"), "The title must be between 3 and 80 characters");
        rejectsPlan(plan -> plan.put("activity", "OTHER"), "«Other» needs a name");
        rejectsPlan(plan -> first(plan, "arrivals").put("minutesLate", 7), "Running late by 5, 10, 15 or 30 minutes");
        rejectsPlan(plan -> ((Map<String, Object>) plan.get("cost")).put("currency", "USD"),
                "The currency of the cost must be EUR");
        rejectsPlan(plan -> ((Map<String, Object>) plan.get("meetingPoint")).put("accessibility", List.of("LIFT")),
                "Unknown accessibility feature");
        rejectsPlan(plan -> ((Map<String, Object>) plan.get("audience")).put("minAge", 16), "Ages go from 18 to 120");
        rejectsPlan(plan -> first(plan, "requests").put("status", "EXPIRED"), "never stored as EXPIRED");
    }

    @Test
    void rejectsIdsThatAreNotTheStableOnes() {
        rejects(file -> file.records.set(0, VolumePlansTestFile.plan(2)), "is not the stable id of number 1");
        rejectsPlan(plan -> plan.put("material", List.of(VolumePlansTestFile.nullable("id",
                        VolumeIds.material(1, 2).toString(), "name", "Pelotas", "broughtBy", null, "order", 0))),
                "is not the stable id of its order 0");
        rejects(file -> {
            var persons = new ArrayList<>((List<String>) file.ids.get("persons"));
            Collections.swap(persons, 0, 1);
            file.ids.put("persons", persons);
        }, "persons[0] is not the stable id of number 1");
    }

    @Test
    void rejectsPeopleOutsideTheGroupOfThePlan() {
        rejectsPlan(plan -> first(plan, "checkIns").put("userId", WAITING.toString()), "You have not joined");
        rejectsPlan(plan -> first(plan, "arrivals").put("userId", WAITING.toString()), "You have not joined");
        rejectsPlan(plan -> first(plan, "material").put("broughtBy", WAITING.toString()), "You have not joined");
        rejectsPlan(plan -> plan.put("status", "CANCELLED"), "a cancelled plan has no check-ins");
        rejects(file -> file.records.set(1, VolumePlansTestFile.availability(VolumeIds.of("someone else"))),
                "who is not a person of the volume");
    }

    @Test
    void rejectsABrokenFile() {
        rejects(file -> file.records.addFirst(VolumePlansTestFile.availability(FREE)),
                "the plans go before the availabilities");
        var bytes = VolumePlansTestFile.sample().bytes();
        assertThatIllegalStateException().isThrownBy(() -> VolumePlansFile.read(Arrays.copyOf(bytes,
                bytes.length - 1), ANCHOR)).withMessageContaining("the last line must end with \\n");
        assertThatIllegalStateException().isThrownBy(() -> VolumePlansFile.read("{\"type\":\"header\"\n"
                .getBytes(StandardCharsets.UTF_8), ANCHOR)).withMessageContaining("the header and the ids are missing");
        assertThatIllegalStateException().isThrownBy(() -> VolumePlansFile.read("[1]\n{}\n"
                .getBytes(StandardCharsets.UTF_8), ANCHOR)).withMessageContaining("line 1: not a JSON object");
    }
}
