package es.upm.miw.oneleft.chat.infrastructure.seed;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Collects and checks the {@code message} records of {@code chat.jsonl} (contract, sections 4.1 and 5.7): each one of
 * a volume plan and a volume person, in the order {@code (planId, sentAtSec)}, with the stable id of its position in
 * the plan, sent before the anchor and before its plan ends, inside the retention of the chat, and accepted by
 * {@link es.upm.miw.oneleft.chat.domain.model.ChatMessage}.
 */
final class VolumeChatMessages {

    static final String MESSAGE = "message";
    /** The generator keeps the end of the plan after {@code A - 23 h}, an hour of margin over the purge (PT24H). */
    static final Duration RETENTION_MARGIN = Duration.ofHours(23);

    private static final Set<String> FIELDS = Set.of("type", "id", "planId", "authorId", "authorName", "text",
            "sentAtSec", "planEndsAtSec");

    private final Map<UUID, Integer> planNumbers = new HashMap<>();
    private final Set<UUID> persons;
    private final Map<UUID, Integer> sentPerPlan = new HashMap<>();
    private final Map<UUID, Long> endPerPlan = new HashMap<>();
    private final List<VolumeMessage> messages = new ArrayList<>();
    private VolumeMessage previous;

    VolumeChatMessages(List<UUID> persons, List<UUID> plans) {
        this.persons = Set.copyOf(persons);
        for (var index = 0; index < plans.size(); index++) {
            this.planNumbers.put(plans.get(index), index + 1);
        }
    }

    void add(VolumeSeedLine line) {
        if (!MESSAGE.equals(line.type())) {
            throw line.fail("unknown record type '%s'".formatted(line.type()));
        }
        var message = read(line.requireFields(FIELDS));
        checkPlace(line, message);
        checkTimes(line, message);
        line.domain(() -> message.at(Instant.EPOCH));
        this.messages.add(message);
        this.previous = message;
    }

    /** The records of each type, as the header counts them. */
    Map<String, Integer> counts() {
        var counts = new TreeMap<String, Integer>();
        counts.put("ids", 1);
        if (!this.messages.isEmpty()) {
            counts.put(MESSAGE, this.messages.size());
        }
        return counts;
    }

    List<VolumeMessage> messages() {
        return List.copyOf(this.messages);
    }

    private static VolumeMessage read(VolumeSeedLine line) {
        return new VolumeMessage(line.uuid("id"), line.uuid("planId"), line.uuid("authorId"), line.text("authorName"),
                line.text("text"), line.seconds("sentAtSec"), line.seconds("planEndsAtSec"));
    }

    /** Plan and author of the volume, file order and the stable id of the k-th message of the plan. */
    private void checkPlace(VolumeSeedLine line, VolumeMessage message) {
        var planNumber = this.planNumbers.get(message.planId());
        if (planNumber == null) {
            throw line.fail("planId %s is not a plan of the volume".formatted(message.planId()));
        }
        if (!this.persons.contains(message.authorId())) {
            throw line.fail("authorId %s is not a person of the volume".formatted(message.authorId()));
        }
        if (this.previous != null && order(this.previous, message) > 0) {
            throw line.fail("the messages must be ordered by planId and sentAtSec");
        }
        var k = this.sentPerPlan.merge(message.planId(), 1, Integer::sum);
        if (!VolumeIds.message(planNumber, k).equals(message.id())) {
            throw line.fail("id %s is not the stable id of message %d of plan %03d".formatted(message.id(), k,
                    planNumber));
        }
    }

    private void checkTimes(VolumeSeedLine line, VolumeMessage message) {
        if (message.sentAtSec() >= 0) {
            throw line.fail("sentAtSec must be before the anchor");
        }
        if (message.sentAtSec() >= message.planEndsAtSec()) {
            throw line.fail("sentAtSec must be before planEndsAtSec");
        }
        if (message.planEndsAtSec() <= -RETENTION_MARGIN.toSeconds()) {
            throw line.fail("planEndsAtSec %d is outside the retention of the chat".formatted(message
                    .planEndsAtSec()));
        }
        var end = this.endPerPlan.putIfAbsent(message.planId(), message.planEndsAtSec());
        if (end != null && end != message.planEndsAtSec()) {
            throw line.fail("planEndsAtSec differs from the other messages of the plan");
        }
    }

    private static int order(VolumeMessage first, VolumeMessage second) {
        var byPlan = first.planId().toString().compareTo(second.planId().toString());
        return byPlan != 0 ? byPlan : Long.compare(first.sentAtSec(), second.sentAtSec());
    }
}
