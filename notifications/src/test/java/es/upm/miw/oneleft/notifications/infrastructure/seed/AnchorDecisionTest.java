package es.upm.miw.oneleft.notifications.infrastructure.seed;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** The decision table of the anchor (contract, section 1.3). */
class AnchorDecisionTest {

    private static final Instant ANCHOR = Instant.parse("2026-12-13T11:00:00Z");
    private static final Duration AGE = Duration.ofMinutes(15);
    private static final Duration LEAD = Duration.ofMinutes(2);

    private static AnchorDecision decide(Instant applied, Instant now) {
        return AnchorDecision.of(ANCHOR, applied, now, AGE, LEAD);
    }

    @Test
    void theSameAnchorIsKeptEvenWhenStale() {
        assertThat(decide(ANCHOR, ANCHOR.plusSeconds(60))).isEqualTo(AnchorDecision.KEEP);
        assertThat(decide(ANCHOR, ANCHOR.plus(Duration.ofDays(3)))).isEqualTo(AnchorDecision.KEEP);
    }

    @Test
    void anAnchorOlderThanTheAppliedOneChangesNothing() {
        assertThat(decide(ANCHOR.plusSeconds(1), ANCHOR)).isEqualTo(AnchorDecision.OLDER_THAN_APPLIED);
    }

    @Test
    void aNewAnchorWithinItsWindowRegenerates() {
        assertThat(decide(null, ANCHOR)).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(ANCHOR.minusSeconds(3600), ANCHOR.plusSeconds(60))).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(null, ANCHOR.minus(LEAD))).isEqualTo(AnchorDecision.REGENERATE);
        assertThat(decide(null, ANCHOR.plus(AGE))).isEqualTo(AnchorDecision.REGENERATE);
    }

    @Test
    void aStaleAnchorNeverAppliedChangesNothing() {
        assertThat(decide(null, ANCHOR.plus(AGE).plusSeconds(1))).isEqualTo(AnchorDecision.STALE);
        assertThat(decide(ANCHOR.minusSeconds(3600), ANCHOR.plus(AGE).plusSeconds(1)))
                .isEqualTo(AnchorDecision.STALE);
    }

    @Test
    void anAnchorInTheFutureChangesNothing() {
        assertThat(decide(null, ANCHOR.minus(LEAD).minusSeconds(1))).isEqualTo(AnchorDecision.IN_THE_FUTURE);
    }
}
