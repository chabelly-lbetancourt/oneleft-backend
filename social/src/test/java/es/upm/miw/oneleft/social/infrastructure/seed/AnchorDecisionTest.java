package es.upm.miw.oneleft.social.infrastructure.seed;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The decision table of section 1.3 of the contract, with its edges. */
class AnchorDecisionTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final Duration MAX_AGE = Duration.ofMinutes(15);
    private static final Duration MAX_LEAD = Duration.ofMinutes(2);

    private static AnchorDecision decide(Optional<Instant> applied, Instant now) {
        return AnchorDecision.of(ANCHOR, applied, now, MAX_AGE, MAX_LEAD);
    }

    @Test
    void theSameAnchorKeepsTheDataWhateverTheClock() {
        assertThat(decide(Optional.of(ANCHOR), ANCHOR.plus(Duration.ofDays(3)))).isEqualTo(AnchorDecision.KEEP);
        assertThat(decide(Optional.of(ANCHOR), ANCHOR.minus(Duration.ofHours(1)))).isEqualTo(AnchorDecision.KEEP);
    }

    @Test
    void aLaterAppliedAnchorIsNeverReplacedByAnOlderOne() {
        assertThat(decide(Optional.of(ANCHOR.plusSeconds(1)), ANCHOR)).isEqualTo(AnchorDecision.OLDER);
    }

    @Test
    void aNewAnchorWithinItsWindowRegenerates() {
        assertThat(decide(Optional.empty(), ANCHOR)).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(Optional.of(ANCHOR.minusSeconds(3600)), ANCHOR.plusSeconds(60)))
                .isEqualTo(AnchorDecision.REGENERATE);
    }

    @Test
    void theWindowIncludesItsEdges() {
        assertThat(decide(Optional.empty(), ANCHOR.plus(MAX_AGE))).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(Optional.empty(), ANCHOR.minus(MAX_LEAD))).isEqualTo(AnchorDecision.REGENERATE);
    }

    @Test
    void aNewAnchorPastItsWindowIsStale() {
        assertThat(decide(Optional.empty(), ANCHOR.plus(MAX_AGE).plusSeconds(1))).isEqualTo(AnchorDecision.STALE);
        assertThat(decide(Optional.of(ANCHOR.minusSeconds(60)), ANCHOR.plus(Duration.ofHours(1))))
                .isEqualTo(AnchorDecision.STALE);
    }

    @Test
    void anAnchorAheadOfTheClockIsInTheFuture() {
        assertThat(decide(Optional.empty(), ANCHOR.minus(MAX_LEAD).minusSeconds(1)))
                .isEqualTo(AnchorDecision.FUTURE);
    }
}
