package es.upm.miw.oneleft.users.infrastructure.seed;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** What the volume seed does with the anchor of this run, given the one already applied to the database. */
enum AnchorDecision {

    /** The anchor was already applied (a restart): nothing is touched. */
    KEEP,
    /** The anchor is older than the applied one: nothing is touched. */
    OLDER,
    /** The anchor is too old to start future plans in time and was never applied: nothing is touched. */
    STALE,
    /** The anchor is ahead of the clock: nothing is touched. */
    FUTURE,
    /** A new anchor within its window: the volume data is deleted and generated again. */
    REGENERATE;

    static AnchorDecision of(Instant anchor, Optional<Instant> applied, Instant now, Duration maxAge,
                             Duration maxLead) {
        if (applied.isPresent() && applied.get().equals(anchor)) {
            return KEEP;
        }
        if (applied.isPresent() && applied.get().isAfter(anchor)) {
            return OLDER;
        }
        if (now.isBefore(anchor.minus(maxLead))) {
            return FUTURE;
        }
        return now.isAfter(anchor.plus(maxAge)) ? STALE : REGENERATE;
    }
}
