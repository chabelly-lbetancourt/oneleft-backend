package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.model.CheckInFact;
import es.upm.miw.oneleft.reputation.domain.model.Reason;
import es.upm.miw.oneleft.reputation.infrastructure.seed.MissingStreaks.LedgerLine;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The weeks with a check-in and without a streak bonus (contract, section 3.2, step 10). */
class MissingStreaksTest {

    /** A Wednesday; the weeks go from Monday to Sunday in Madrid */
    private static final Instant WEDNESDAY = Instant.parse("2026-12-09T18:00:00Z");
    private static final Instant NEXT_WEDNESDAY = WEDNESDAY.plusSeconds(7 * 24 * 3600L);

    private final UUID ana = UUID.randomUUID();
    private final UUID lucia = UUID.randomUUID();
    private final UUID plan = UUID.randomUUID();
    private final UUID otherPlan = UUID.randomUUID();

    private static LedgerLine attended(UUID userId, UUID planId, Instant at) {
        return new LedgerLine(userId, Reason.ATTENDED, planId, "Pádel", at);
    }

    private static LedgerLine streak(UUID userId, Instant at) {
        return new LedgerLine(userId, Reason.WEEKLY_STREAK, MissingStreaks.streakSourceOf(userId, at), null, at);
    }

    @Test
    void theSourceOfAStreakIsTheOneOfTheRealRules() {
        var name = "streak:" + this.ana + ":2026-12-07";
        var expected = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));

        assertThat(MissingStreaks.streakSourceOf(this.ana, WEDNESDAY)).isEqualTo(expected);
        assertThat(MissingStreaks.streakSourceOf(this.ana, Instant.parse("2026-12-13T22:59:59Z")))
                .as("Sunday 23:59 in Madrid is still that week").isEqualTo(expected);
        assertThat(MissingStreaks.streakSourceOf(this.ana, Instant.parse("2026-12-13T23:00:00Z")))
                .as("Monday 00:00 in Madrid is the next week").isNotEqualTo(expected);
    }

    @Test
    void aWeekWithItsBonusLacksNothing() {
        var lines = List.of(attended(this.ana, this.plan, WEDNESDAY), streak(this.ana, WEDNESDAY));

        assertThat(MissingStreaks.of(lines)).isEmpty();
    }

    @Test
    void eachWeekWithoutABonusGivesItsFirstCheckInTheOldestFirst() {
        var later = WEDNESDAY.plusSeconds(3600);
        var lines = List.of(attended(this.lucia, this.otherPlan, NEXT_WEDNESDAY),
                attended(this.ana, this.otherPlan, later), attended(this.ana, this.plan, WEDNESDAY),
                streak(this.lucia, NEXT_WEDNESDAY.minusSeconds(60)),
                attended(this.lucia, this.plan, WEDNESDAY.plusSeconds(60)));

        assertThat(MissingStreaks.of(lines)).containsExactly(
                new CheckInFact(this.plan, "Pádel", this.ana, WEDNESDAY),
                new CheckInFact(this.plan, "Pádel", this.lucia, WEDNESDAY.plusSeconds(60)));
    }
}
