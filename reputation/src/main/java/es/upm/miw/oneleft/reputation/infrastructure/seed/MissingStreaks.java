package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.model.CheckInFact;
import es.upm.miw.oneleft.reputation.domain.model.Reason;
import es.upm.miw.oneleft.reputation.domain.model.StreakRules;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The weekly streaks the ledger lacks after the replay (contract, section 3.2, step 10): a week with a check-in of
 * someone ({@code ATTENDED}) and no bonus of that week, because its check-ins were made by hand and the bonus went away
 * with the volume. Each one is the first check-in of its week, so recording it again with the real rules only adds
 * the bonus: the check-in is already in the ledger and counts nothing twice.
 */
final class MissingStreaks {

    private static final Comparator<LedgerLine> CHRONOLOGICAL = Comparator.comparing(LedgerLine::occurredAt)
            .thenComparing(LedgerLine::userId).thenComparing(LedgerLine::sourceId);

    private MissingStreaks() {
    }

    /**
     * @param lines the check-ins and the streak bonuses of the people to look at, in any order
     * @return the first check-in of each week without a bonus, the oldest first
     */
    static List<CheckInFact> of(Collection<LedgerLine> lines) {
        var bonuses = lines.stream().filter(line -> line.reason() == Reason.WEEKLY_STREAK)
                .map(LedgerLine::sourceId).collect(Collectors.toSet());
        var firstOfWeek = new LinkedHashMap<UUID, LedgerLine>();
        lines.stream().filter(line -> line.reason() == Reason.ATTENDED).sorted(CHRONOLOGICAL)
                .forEach(line -> firstOfWeek.putIfAbsent(streakSourceOf(line.userId(), line.occurredAt()), line));
        firstOfWeek.keySet().removeAll(bonuses);
        return firstOfWeek.values().stream()
                .map(line -> new CheckInFact(line.sourceId(), line.planTitle(), line.userId(), line.occurredAt()))
                .toList();
    }

    /** The source of the bonus of the week of a check-in, as the real rules give it ("streak:" + user + ":" + week) */
    static UUID streakSourceOf(UUID userId, Instant checkedInAt) {
        return StreakRules.bonus(userId, checkedInAt, Set.of()).sourceId();
    }

    /** An entry of the ledger, as much of it as the streaks need */
    record LedgerLine(UUID userId, Reason reason, UUID sourceId, String planTitle, Instant occurredAt) {
    }
}
