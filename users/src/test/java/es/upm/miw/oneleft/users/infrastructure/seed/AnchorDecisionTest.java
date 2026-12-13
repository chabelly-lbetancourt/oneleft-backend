package es.upm.miw.oneleft.users.infrastructure.seed;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The decision table of the contract (section 1.3). */
class AnchorDecisionTest {

    private static final Instant A = Instant.parse("2026-12-13T11:00:00Z");
    private static final Duration MAX_AGE = Duration.ofMinutes(15);
    private static final Duration MAX_LEAD = Duration.ofMinutes(2);

    private static AnchorDecision decide(Optional<Instant> applied, Instant now) {
        return AnchorDecision.of(A, applied, now, MAX_AGE, MAX_LEAD);
    }

    @Test
    void keepsTheDataWhenTheAnchorWasAlreadyApplied() {
        assertThat(decide(Optional.of(A), A.plus(Duration.ofDays(3)))).isEqualTo(AnchorDecision.KEEP);
    }

    @Test
    void refusesAnAnchorOlderThanTheAppliedOne() {
        assertThat(decide(Optional.of(A.plusSeconds(1)), A)).isEqualTo(AnchorDecision.OLDER);
    }

    @Test
    void regeneratesANewAnchorWithinItsWindow() {
        assertThat(decide(Optional.empty(), A)).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(Optional.of(A.minusSeconds(3600)), A.plus(MAX_AGE))).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(Optional.empty(), A.minus(MAX_LEAD))).isEqualTo(AnchorDecision.REGENERATE);
    }

    @Test
    void refusesAStaleAnchorThatWasNeverApplied() {
        assertThat(decide(Optional.empty(), A.plus(MAX_AGE).plusSeconds(1))).isEqualTo(AnchorDecision.STALE);
        assertThat(decide(Optional.of(A.minusSeconds(60)), A.plus(Duration.ofHours(1))))
                .isEqualTo(AnchorDecision.STALE);
    }

    @Test
    void refusesAnAnchorAheadOfTheClock() {
        assertThat(decide(Optional.empty(), A.minus(MAX_LEAD).minusSeconds(1))).isEqualTo(AnchorDecision.FUTURE);
    }
}
