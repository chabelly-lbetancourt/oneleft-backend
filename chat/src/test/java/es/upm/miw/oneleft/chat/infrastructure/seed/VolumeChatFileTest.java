package es.upm.miw.oneleft.chat.infrastructure.seed;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Reading and checking {@code chat.jsonl} (contract, sections 5.1 and 5.7): the committed file is valid, and every
 * broken rule stops the seed with the line that breaks it.
 */
class VolumeChatFileTest {

    private static void assertRejected(Consumer<VolumeChatTestFile> breaking, String message) {
        var file = VolumeChatTestFile.sample();
        breaking.accept(file);
        assertThatIllegalStateException().isThrownBy(file::read).withMessageContaining(message);
    }

    @Test
    void theCommittedFileIsValid() throws IOException {
        var content = new ClassPathResource(VolumeChatSeeder.RESOURCE).getContentAsByteArray();

        var volume = VolumeChatFile.read(content);

        assertThat(volume.persons()).hasSize(50).startsWith(VolumeIds.person(1));
        assertThat(volume.plans()).hasSize(500).startsWith(VolumeIds.plan(1));
        assertThat(volume.messages()).hasSize(436);
        assertThat(volume.worldHash()).matches("[0-9a-f]{64}");
        assertThat(volume.messages()).allSatisfy(message -> {
            assertThat(volume.plans()).contains(message.planId());
            assertThat(volume.persons()).contains(message.authorId());
            assertThat(message.sentAtSec()).isNegative().isLessThan(message.planEndsAtSec());
        });
    }

    @Test
    void aSmallFileIsReadInOrder() {
        var volume = VolumeChatTestFile.sample().read();

        assertThat(volume.worldHash()).isEqualTo(VolumeChatTestFile.WORLD_HASH);
        assertThat(volume.messages()).extracting(VolumeMessage::id)
                .containsExactly(VolumeIds.message(480, 1), VolumeIds.message(480, 2));
        var first = volume.messages().getFirst();
        assertThat(first.planId()).isEqualTo(VolumeIds.plan(480));
        assertThat(first.authorId()).isEqualTo(VolumeIds.person(7));
        assertThat(first.authorName()).isEqualTo("Nerea Vidal");
        assertThat(first.sentAtSec()).isEqualTo(-1200);
        assertThat(first.planEndsAtSec()).isEqualTo(25_200);
    }

    @Test
    void aFileWithoutMessagesIsValid() {
        assertThat(new VolumeChatTestFile().read().messages()).isEmpty();
    }

    @Test
    void theHeaderMustBeOfThisServiceAndVersion() {
        assertRejected(file -> file.header.put("service", "plans"), "service 'plans' is not 'chat'");
        assertRejected(file -> file.header.put("version", 2), "version 2 is not 1");
        assertRejected(file -> file.header.put("format", "other"), "format 'other' is not");
        assertRejected(file -> file.header.put("generator", "by hand"), "generator 'by hand' is not");
        assertRejected(file -> file.header.put("worldHash", "ABC"), "'worldHash' must be 64 lowercase");
        assertRejected(file -> file.header.put("extra", 1), "unknown fields [extra]");
        assertRejected(file -> file.header.put("type", "ids"), "line 1: the first line must be the header");
    }

    @Test
    void theBodyMustMatchItsHashAndCounts() {
        assertRejected(file -> file.header.put("bodySha256", "0".repeat(64)), "bodySha256 does not match");
        assertRejected(file -> file.header.put("counts", Map.of("ids", 1, "message", 3)), "do not match the counts");
    }

    @Test
    void theIdsMustBeTheStableOnes() {
        assertRejected(file -> file.ids.put("plans", java.util.List.of(VolumeIds.plan(2).toString())),
                "plans[0] is not the stable id of number 1");
        assertRejected(file -> file.ids.put("persons", java.util.List.of()), "'persons' is empty");
        assertRejected(file -> file.ids.put("type", "header"), "line 2: the second line must be the ids");
    }

    @Test
    void aRecordWithAnUnknownTypeOrFieldIsRejected() {
        assertRejected(file -> file.records.getFirst().put("type", "reaction"), "line 3: unknown record type");
        assertRejected(file -> file.records.getFirst().put("mood", "happy"), "unknown fields [mood]");
        assertRejected(file -> file.records.getFirst().remove("text"), "missing fields [text]");
        assertRejected(file -> file.records.getFirst().put("sentAtSec", "-600"), "'sentAtSec' must be an integer");
        assertRejected(file -> file.records.getFirst().put("authorId", VolumeIds.person(7).toString().toUpperCase()),
                "'authorId' must hold lowercase UUIDs");
    }

    @Test
    void theMessageMustBeOfTheVolumeAndInItsPlace() {
        assertRejected(file -> file.records.getFirst().put("planId", UUID.randomUUID().toString()),
                "is not a plan of the volume");
        assertRejected(file -> file.records.getFirst().put("authorId", UUID.randomUUID().toString()),
                "is not a person of the volume");
        assertRejected(file -> file.records.getFirst().put("id", VolumeIds.message(480, 2).toString()),
                "is not the stable id of message 1 of plan 480");
        assertRejected(file -> file.records.get(1).put("sentAtSec", -1300), "ordered by planId and sentAtSec");
    }

    @Test
    void theTimesMustFitTheChat() {
        assertRejected(file -> file.records.get(1).put("sentAtSec", 0), "line 4: sentAtSec must be before the anchor");
        assertRejected(file -> file.records.get(1).put("planEndsAtSec", -700), "before planEndsAtSec");
        assertRejected(file -> file.records.get(1).put("planEndsAtSec", 30_000), "differs from the other messages");
        assertRejected(file -> {
            file.records.getFirst().put("sentAtSec", -90_000);
            file.records.get(1).put("sentAtSec", -89_000);
            file.records.forEach(record -> record.put("planEndsAtSec", -82_800));
        }, "outside the retention of the chat");
    }

    @Test
    void theDomainRulesOfTheMessageApply() {
        assertRejected(file -> file.records.getFirst().put("text", "  "), "line 3: A message has between 1 and 500");
        assertRejected(file -> file.records.getFirst().put("text", "x".repeat(501)), "between 1 and 500");
    }

    @Test
    void aBrokenFileIsRejected() {
        var bytes = VolumeChatTestFile.sample().bytes();
        var text = new String(bytes, StandardCharsets.UTF_8);

        assertThatIllegalStateException().isThrownBy(() -> VolumeChatFile.read(text.strip()
                .getBytes(StandardCharsets.UTF_8))).withMessageContaining("must end with \\n");
        assertThatIllegalStateException().isThrownBy(() -> VolumeChatFile.read("{}\n".getBytes(
                StandardCharsets.UTF_8))).withMessageContaining("the header and the ids are missing");
        assertThatIllegalStateException().isThrownBy(() -> VolumeChatFile.read("[1]\n{}\n".getBytes(
                StandardCharsets.UTF_8))).withMessageContaining("line 1: not a JSON object");
        assertThatIllegalStateException().isThrownBy(() -> VolumeChatFile.read("{\"type\":\n{}\n".getBytes(
                StandardCharsets.UTF_8))).withMessageContaining("line 1: invalid JSON");
    }
}
