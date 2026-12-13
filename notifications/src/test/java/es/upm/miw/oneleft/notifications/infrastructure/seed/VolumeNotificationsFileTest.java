package es.upm.miw.oneleft.notifications.infrastructure.seed;

import es.upm.miw.oneleft.notifications.domain.model.Activity;
import es.upm.miw.oneleft.notifications.domain.model.Level;
import es.upm.miw.oneleft.notifications.domain.model.QuietHours;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** Reading and checking {@code notifications.jsonl} (contract, sections 5.1 and 5.6), without Spring nor database. */
class VolumeNotificationsFileTest {

    private static byte[] committedFile() throws IOException {
        return new ClassPathResource(VolumeNotificationsSeeder.RESOURCE).getContentAsByteArray();
    }

    private static void rejects(Consumer<VolumeTestFile> change, String message) {
        var file = VolumeTestFile.sample();
        change.accept(file);
        assertThatIllegalStateException().isThrownBy(file::read).withMessageContaining(message);
    }

    @Test
    void theCommittedFileIsValidAndMatchesItsHeader() throws IOException {
        var content = committedFile();
        var header = JsonMapper.builder().build().readTree(new String(content, StandardCharsets.UTF_8).lines()
                .findFirst().orElseThrow());

        var volume = VolumeNotificationsFile.read(content);

        assertThat(volume.worldHash()).isEqualTo(header.get("worldHash").stringValue());
        assertThat(volume.persons()).hasSize(50).startsWith(VolumeIds.person(1)).endsWith(VolumeIds.person(50));
        assertThat(volume.plans()).hasSize(500).startsWith(VolumeIds.plan(1)).endsWith(VolumeIds.plan(500));
        assertThat(volume.audiences()).hasSize(header.get("counts").get("audience").intValue());
        assertThat(volume.preferences()).hasSize(header.get("counts").get("preferences").intValue());
        assertThat(volume.alerts()).hasSize(header.get("counts").get("alert").intValue());
        assertThat(volume.persons()).containsAll(volume.preferenceUsers());
    }

    @Test
    void readsEveryFieldWithTheRulesOfTheDomain() {
        var volume = VolumeTestFile.sample().read();

        var audience = volume.audiences().getFirst();
        assertThat(audience.audience().userId()).isEqualTo(VolumeIds.person(7));
        assertThat(audience.audience().gender()).isEqualTo("WOMAN");
        assertThat(audience.audience().age()).isEqualTo(34);
        assertThat(audience.updatedAtSec()).isEqualTo(-6_912_000);
        var preferences = volume.preferences().getFirst().preferences();
        assertThat(preferences.enabled()).isTrue();
        assertThat(preferences.latitude()).isEqualTo(40.43);
        assertThat(preferences.activities()).containsExactlyInAnyOrder(Activity.PADEL, Activity.CYCLING);
        assertThat(preferences.quietHours()).isEqualTo(new QuietHours(LocalTime.of(23, 0), LocalTime.of(8, 0)));
        assertThat(preferences.maxPerDay()).isEqualTo(5);
        var alert = volume.alerts().getFirst().alert();
        assertThat(alert.id()).isEqualTo(VolumeIds.alert(7, 1));
        assertThat(alert.name()).isEqualTo("Pádel entre semana");
        assertThat(alert.level()).isEqualTo(Level.INTERMEDIATE);
        assertThat(alert.days()).containsExactlyInAnyOrder(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY);
        assertThat(alert.from()).isEqualTo(LocalTime.of(18, 0));
        assertThat(volume.alerts().getFirst().createdAtSec()).isEqualTo(-6_000_000);
    }

    @Test
    void acceptsTheNullsTheContractAllows() {
        var file = VolumeTestFile.sample();
        file.records.get(1).put("enabled", false);
        file.records.get(1).put("lat", null);
        file.records.get(1).put("lon", null);
        file.records.get(1).put("quietHours", null);
        file.records.get(1).put("activities", List.of());
        file.records.get(2).put("level", null);
        file.records.get(2).put("timeFrom", null);
        file.records.get(2).put("timeTo", null);

        var volume = file.read();

        var preferences = volume.preferences().getFirst().preferences();
        assertThat(preferences.latitude()).isNull();
        assertThat(preferences.quietHours()).isNull();
        assertThat(preferences.activities()).isEmpty();
        var alert = volume.alerts().getFirst().alert();
        assertThat(alert.level()).isNull();
        assertThat(alert.from()).isNull();
    }

    @Test
    void rejectsAHeaderOfAnotherServiceOrVersion() {
        rejects(file -> file.header.put("service", "plans"), "service 'plans' is not 'notifications'");
        rejects(file -> file.header.put("version", 2), "version 2 is not 1");
        rejects(file -> file.header.put("format", "other"), "format 'other'");
        rejects(file -> file.header.put("worldHash", "ABC"), "'worldHash' must be 64");
        rejects(file -> file.header.put("extra", 1), "unknown fields [extra]");
    }

    @Test
    void rejectsABodyThatDoesNotMatchItsHash() {
        rejects(file -> file.header.put("bodySha256", "0".repeat(64)), "bodySha256 does not match");
    }

    @Test
    void rejectsCountsThatDoNotMatch() {
        rejects(file -> file.header.put("counts", Map.of("ids", 1, "audience", 1, "preferences", 1, "alert", 2)),
                "do not match the counts");
    }

    @Test
    void rejectsUnknownTypesAndFieldsAndMissingFields() {
        rejects(file -> file.records.getFirst().put("type", "notice"), "unknown record type 'notice'");
        rejects(file -> file.records.getFirst().put("extra", 1), "unknown fields [extra]");
        rejects(file -> file.records.get(2).remove("days"), "missing fields [days]");
        rejects(file -> file.records.get(1).put("maxPerDay", "5"), "'maxPerDay' must be an integer");
        rejects(file -> file.records.getFirst().put("userId", VolumeIds.person(7).toString().toUpperCase()),
                "must be a lowercase UUID");
    }

    @Test
    void rejectsRecordsOutOfOrderOrRepeated() {
        rejects(file -> Collections.swap(file.records, 0, 2), "after 'alert'");
        rejects(file -> file.records.add(1, VolumeTestFile.audience(7)), "repeated audience");
    }

    @Test
    void rejectsPeopleAndIdsOutsideTheVolume() {
        rejects(file -> file.records.getFirst().put("userId", UUID.randomUUID().toString()),
                "is not a person of the volume");
        rejects(file -> file.records.get(2).put("id", UUID.randomUUID().toString()), "is not a stable id of person 07");
        rejects(file -> file.ids.put("persons", List.of(VolumeIds.person(2).toString())),
                "persons[0] is not the stable id of number 1");
    }

    @Test
    void rejectsWhatTheDomainRejects() {
        rejects(file -> file.records.get(1).put("activities", List.of("OTHER")), "«Other» cannot be an interest");
        rejects(file -> {
            file.records.get(1).put("lat", null);
            file.records.get(1).put("lon", null);
        }, "Notices need a zone");
        rejects(file -> file.records.get(1).put("radiusMeters", 100), "Radius between 500 and 20000");
        rejects(file -> file.records.get(2).put("timeFrom", "22:00"), "The hours of an alert");
        rejects(file -> file.records.get(2).put("timeTo", null), "The hours of an alert");
        rejects(file -> file.records.get(2).put("timeTo", "9:00"), "'timeTo' must be a time HH:MM");
        rejects(file -> file.records.get(2).put("days", List.of("MONDAYS")), "line 5");
        rejects(file -> file.records.get(2).put("level", "EXPERT"), "line 5");
        rejects(file -> file.records.get(1).put("quietHours", Map.of("start", "23:00", "end", "23:00")),
                "Quiet hours need a start and a different end");
        rejects(file -> file.records.getFirst().put("gender", "OTHER"), "unknown gender 'OTHER'");
        rejects(file -> file.records.getFirst().put("age", 17), "age 17 is under 18");
    }

    @Test
    void rejectsMoreAlertsThanAPersonMayKeep() {
        rejects(file -> {
            for (var k = 2; k <= 6; k++) {
                file.records.add(VolumeTestFile.alert(7, k));
            }
        }, "more than 5 alerts");
    }

    @Test
    void rejectsAFileWithoutItsLastNewLineOrWithBrokenJson() {
        var content = VolumeTestFile.sample().bytes();
        var cut = Arrays.copyOf(content, content.length - 1);
        assertThatIllegalStateException().isThrownBy(() -> VolumeNotificationsFile.read(cut))
                .withMessageContaining("must end with");
        assertThatIllegalStateException()
                .isThrownBy(() -> VolumeNotificationsFile.read("{\"type\":\"header\"\n{}\n".getBytes(StandardCharsets.UTF_8)))
                .withMessageContaining("line 1: invalid JSON");
        assertThatIllegalStateException()
                .isThrownBy(() -> VolumeNotificationsFile.read("[1]\n{}\n".getBytes(StandardCharsets.UTF_8)))
                .withMessageContaining("line 1: not a JSON object");
    }

    @Test
    void theSecondLineMustBeTheIds() {
        rejects(file -> file.ids.put("type", "audience"), "the second line must be the ids");
    }
}
