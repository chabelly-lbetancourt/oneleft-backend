package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.model.KudosKind;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The reader of {@code seed-volume/reputation.jsonl} (contract, sections 5.1 and 5.5). */
class VolumeReputationFileTest {

    private static final UUID PLAN = VolumeIds.plan(1);
    private static final UUID ORGANIZER = VolumeIds.person(1);
    private static final UUID GUEST = VolumeIds.person(2);
    private static final UUID ABSENT = VolumeIds.person(3);

    private static String checkIn(int seq, long atSec) {
        return ("{\"atSec\":%d,\"planId\":\"%s\",\"seq\":%d,\"title\":\"Pádel\",\"type\":\"check_in\","
                + "\"userId\":\"%s\"}").formatted(atSec, PLAN, seq, GUEST);
    }

    private static String attendance(int seq, long atSec) {
        return ("{\"absenteeIds\":[\"%s\"],\"activity\":\"PADEL\",\"atSec\":%d,\"attendeeIds\":[\"%s\",\"%s\"],"
                + "\"full\":true,\"organizerId\":\"%s\",\"planId\":\"%s\",\"seq\":%d,\"title\":\"Pádel\","
                + "\"type\":\"attendance\"}").formatted(ABSENT, atSec, ORGANIZER, GUEST, ORGANIZER, PLAN, seq);
    }

    private static String kudos(int seq, long atSec, UUID receiver) {
        return ("{\"atSec\":%d,\"giverId\":\"%s\",\"giverName\":\"Rocío Cano\",\"kind\":\"GREAT_ORGANIZER\","
                + "\"planId\":\"%s\",\"receiverId\":\"%s\",\"seq\":%d,\"type\":\"kudos\"}")
                .formatted(atSec, GUEST, PLAN, receiver, seq);
    }

    private static String endorsement(int seq, long atSec, String activity) {
        return ("{\"activity\":\"%s\",\"atSec\":%d,\"endorserId\":\"%s\",\"level\":\"ADVANCED\","
                + "\"receiverId\":\"%s\",\"seq\":%d,\"type\":\"endorsement\"}")
                .formatted(activity, atSec, GUEST, ORGANIZER, seq);
    }

    private static String cancellation(int seq, long atSec) {
        return ("{\"atSec\":%d,\"byOrganizer\":true,\"organizerId\":\"%s\",\"planId\":\"%s\",\"seq\":%d,"
                + "\"startsAtSec\":%d,\"title\":\"Pádel\",\"type\":\"cancellation\"}")
                .formatted(atSec, ORGANIZER, VolumeIds.plan(2), seq, atSec + 1800);
    }

    @Test
    void theCommittedFileIsRead() {
        var volume = VolumeReputationFile.read(VolumeTestFile.committed());

        assertThat(volume.persons()).hasSize(50).startsWith(VolumeIds.person(1)).endsWith(VolumeIds.person(50));
        assertThat(volume.plans()).hasSize(500).startsWith(VolumeIds.plan(1)).endsWith(VolumeIds.plan(500));
        assertThat(volume.worldHash()).hasSize(64);
        assertThat(volume.facts()).hasSize(VolumeTestFile.committedLines().size() - 2);
        assertThat(volume.endorsements()).isNotEmpty();
    }

    @Test
    void everyKindOfFactIsRead() {
        var volume = VolumeReputationFile.read(VolumeTestFile.withRecords(checkIn(1, -7200), attendance(2, -5400),
                kudos(3, -3600, ORGANIZER), endorsement(4, -3000, "PADEL"), cancellation(5, -100)));

        assertThat(volume.worldHash()).isEqualTo(VolumeTestFile.WORLD_HASH);
        assertThat(volume.facts()).extracting(VolumeFact::seq).containsExactly(1, 2, 3, 4, 5);
        assertThat(volume.facts().get(2)).isEqualTo(new VolumeFact.KudosRecord(3, -3600, GUEST, "Rocío Cano", PLAN,
                ORGANIZER, KudosKind.GREAT_ORGANIZER));
        assertThat(volume.endorsements()).singleElement().extracting(VolumeFact.EndorsementRecord::activity)
                .isEqualTo("PADEL");
    }

    @Test
    void aHeaderOfAnotherServiceOrVersionIsRejected() {
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withHeader("plans", 1)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("service 'plans'");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withHeader("reputation", 2)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("version 2");
    }

    @Test
    void aBodyThatIsNotTheOneOfItsHashIsRejected() {
        var content = VolumeTestFile.withRecords(checkIn(1, -10));
        var text = new String(content, StandardCharsets.UTF_8).replace("Pádel", "Tenis");

        assertThatThrownBy(() -> VolumeReputationFile.read(text.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bodySha256");
    }

    @Test
    void countsThatDoNotMatchTheRecordsAreRejected() {
        var content = new String(VolumeTestFile.withRecords(checkIn(1, -10)), StandardCharsets.UTF_8)
                .replace("\"check_in\":1", "\"check_in\":2");

        assertThatThrownBy(() -> VolumeReputationFile.read(content.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("do not match the counts");
    }

    @Test
    void anUnknownTypeOrAnUnknownOrMissingFieldIsRejected() {
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(
                "{\"atSec\":-1,\"seq\":1,\"type\":\"report\"}")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("line 3: unknown type 'report'");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(
                checkIn(1, -10).replace("{", "{\"extra\":1,"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unknown fields [extra]");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(
                checkIn(1, -10).replace("\"title\":\"Pádel\",", ""))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("missing fields [title]");
    }

    @Test
    void factsOutOfOrderOrAfterTheAnchorAreRejected() {
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(checkIn(2, -10))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("seq 2 is not 1");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(checkIn(1, -10),
                cancellation(2, -20))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("goes back in time");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(checkIn(1, 5))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("after the anchor");
    }

    @Test
    void aKudosOrAnEndorsementWithoutAnEarlierAttendanceOfBothIsRejected() {
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(kudos(1, -10, ORGANIZER))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("did not both arrive");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(attendance(1, -100),
                kudos(2, -10, ABSENT))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("did not both arrive");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(attendance(1, -100),
                endorsement(2, -10, "TENNIS"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("earlier attendance of TENNIS");
    }

    @Test
    void aSecondKudosWithTheSameKeyIsRejected() {
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(attendance(1, -100),
                kudos(2, -20, ORGANIZER), kudos(3, -10, ORGANIZER))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("line 5: a second kudos:");
    }

    @Test
    void aPlanOrAPersonOutsideTheVolumeIsRejected() {
        var stranger = UUID.randomUUID().toString();

        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(
                checkIn(1, -10).replace(PLAN.toString(), stranger))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("is not a plan of the volume");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(
                checkIn(1, -10).replace(GUEST.toString(), stranger))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("is not a person of the volume");
    }

    @Test
    void aRuleOfTheDomainNamesTheLine() {
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(
                checkIn(1, -10).replace("Pádel", "x".repeat(81)))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("line 3: a title must have");
        assertThatThrownBy(() -> VolumeReputationFile.read(VolumeTestFile.withRecords(attendance(1, -100),
                kudos(2, -10, ORGANIZER).replace("GREAT_ORGANIZER", "GREAT"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("line 4:");
    }

    @Test
    void theIdsMustBeTheStableOnes() {
        var lines = VolumeTestFile.committedLines();
        var ids = lines.get(1).replace(VolumeIds.person(2).toString(), UUID.randomUUID().toString());
        var body = (ids + "\n").getBytes(StandardCharsets.UTF_8);
        var header = lines.getFirst().replaceAll("\"bodySha256\":\"[0-9a-f]+\"",
                "\"bodySha256\":\"" + VolumeReputationFile.sha256(body) + "\"");
        var content = (header + "\n" + ids + "\n").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> VolumeReputationFile.read(content))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("persons[1] is not the stable id");
    }
}
