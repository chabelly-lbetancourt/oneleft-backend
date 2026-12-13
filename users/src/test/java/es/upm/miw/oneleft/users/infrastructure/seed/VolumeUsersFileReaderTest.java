package es.upm.miw.oneleft.users.infrastructure.seed;

import es.upm.miw.oneleft.users.domain.model.Activity;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The real file is valid, and anything the contract does not allow is rejected (sections 5.1 and 5.2). */
class VolumeUsersFileReaderTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final VolumeUsersFileReader reader = new VolumeUsersFileReader();

    @Test
    void readsTheFileOfTheGenerator() {
        var file = this.reader.load();

        assertThat(file.worldHash()).matches("[0-9a-f]{64}");
        assertThat(file.persons()).hasSize(50).startsWith(VolumeIds.person(1)).endsWith(VolumeIds.person(50));
        assertThat(file.plans()).hasSize(500).startsWith(VolumeIds.plan(1)).endsWith(VolumeIds.plan(500));
        assertThat(file.people()).extracting(VolumePerson::userId).containsExactlyElementsOf(file.persons());
        assertThat(file.people()).allSatisfy(person -> assertThat(person.profile().hobbies()).hasSizeBetween(2, 6)
                .noneMatch(hobby -> hobby.activity() == null));
        assertThat(file.people().getFirst().profile().displayName()).isNotBlank();
    }

    @Test
    void rejectsAHeaderOfAnotherService() {
        assertRejected(lines -> header(lines, header -> header.put("service", "plans")), "service must be 'users'");
    }

    @Test
    void rejectsAnotherVersion() {
        assertRejected(lines -> header(lines, header -> header.put("version", 2)), "version must be 1");
    }

    @Test
    void rejectsABodyThatDoesNotMatchItsHash() {
        var lines = realLines();
        lines.set(2, lines.get(2).replace("\"ageYears\":", "\"ageYears\": "));
        assertThatThrownBy(() -> this.reader.read(join(lines))).hasMessageContaining("bodySha256 does not match");
    }

    @Test
    void rejectsAnUnknownRecordType() {
        assertRejected(lines -> person(lines, person -> person.put("type", "plan")), "unknown record type 'plan'");
    }

    @Test
    void rejectsAnUnknownField() {
        assertRejected(lines -> person(lines, person -> person.put("email", "vol01@oneleft.test")),
                "unknown fields [email]");
    }

    @Test
    void rejectsAMissingField() {
        assertRejected(lines -> person(lines, person -> person.remove("gender")), "missing fields [gender]");
    }

    @Test
    void rejectsCountsThatDoNotMatch() {
        assertRejected(lines -> header(lines, header -> ((ObjectNode) header.get("counts")).put("person", 49)),
                "counts");
    }

    @Test
    void rejectsIdsThatAreNotTheStableOnes() {
        assertRejected(lines -> {
            var ids = (ObjectNode) JSON.readTree(lines.get(1));
            ids.withArray("persons").set(0, VolumeIds.person(51).toString());
            lines.set(1, JSON.writeValueAsString(ids));
            return lines;
        }, "persons[0] is not the stable id");
    }

    @Test
    void rejectsWhatTheDomainRejects() {
        assertRejected(lines -> person(lines, person -> person.put("displayName", "x".repeat(51))),
                "display name");
    }

    @Test
    void rejectsAnActivityThatIsNotAHobby() {
        assertRejected(lines -> person(lines, person -> ((ObjectNode) person.get("hobbies").get(0))
                .put("activity", "OTHER")), "activity 'OTHER' is not a " + Activity.class.getSimpleName());
    }

    @Test
    void rejectsAnAgeOutsideTheContract() {
        assertRejected(lines -> person(lines, person -> person.put("ageYears", 71)), "ageYears must be");
    }

    @Test
    void rejectsAFileWithoutAFinalNewLine() {
        var content = join(realLines());
        var truncated = new byte[content.length - 1];
        System.arraycopy(content, 0, truncated, 0, truncated.length);
        assertThatThrownBy(() -> this.reader.read(truncated)).hasMessageContaining("end with a new line");
    }

    private void assertRejected(UnaryOperator<List<String>> change, String reason) {
        var content = withHeaderHash(change.apply(realLines()));
        assertThatThrownBy(() -> this.reader.read(content))
                .isInstanceOf(VolumeUsersFileReader.InvalidVolumeFileException.class).hasMessageContaining(reason);
    }

    private static List<String> header(List<String> lines, java.util.function.Consumer<ObjectNode> change) {
        var header = (ObjectNode) JSON.readTree(lines.getFirst());
        change.accept(header);
        lines.set(0, JSON.writeValueAsString(header));
        return lines;
    }

    private static List<String> person(List<String> lines, java.util.function.Consumer<ObjectNode> change) {
        var person = (ObjectNode) JSON.readTree(lines.get(2));
        change.accept(person);
        lines.set(2, JSON.writeValueAsString(person));
        return lines;
    }

    /** The header hash is fixed up, so that the change reaches the check it is meant for. */
    private static byte[] withHeaderHash(List<String> lines) {
        var body = join(lines.subList(1, lines.size()));
        var header = (ObjectNode) JSON.readTree(lines.getFirst());
        header.put("bodySha256", sha256(body));
        var fixed = new ArrayList<>(lines);
        fixed.set(0, JSON.writeValueAsString(header));
        return join(fixed);
    }

    private static List<String> realLines() {
        try (var input = new ClassPathResource(VolumeUsersFileReader.RESOURCE).getInputStream()) {
            return new ArrayList<>(List.of(new String(input.readAllBytes(), StandardCharsets.UTF_8).split("\n")));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static byte[] join(List<String> lines) {
        return (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
