package es.upm.miw.oneleft.notifications.infrastructure.seed;

import java.time.Duration;
import java.time.Instant;

/**
 * What the volume seed does with the anchor of this run, given the one already applied to the database (contract,
 * section 1.3). Only a new anchor, still fresh, regenerates: a restart with the same anchor keeps the data.
 */
enum AnchorDecision {

    /** The anchor was already applied: a restart of the container, the data stays. */
    KEEP,
    /** The database has a later anchor than this one. */
    OLDER_THAN_APPLIED,
    /** The anchor is further ahead of the clock than allowed. */
    IN_THE_FUTURE,
    /** The anchor is too old and was never applied here. */
    STALE,
    /** A new anchor within its window: delete what the previous run generated and generate it again. */
    REGENERATE;

    /**
     * @param applied the anchor stored in the database, or {@code null} if the seed never ran there
     */
    static AnchorDecision of(Instant anchor, Instant applied, Instant now, Duration maxAge, Duration maxLead) {
        if (anchor.equals(applied)) {
            return KEEP;
        }
        if (applied != null && applied.isAfter(anchor)) {
            return OLDER_THAN_APPLIED;
        }
        if (now.isBefore(anchor.minus(maxLead))) {
            return IN_THE_FUTURE;
        }
        return now.isAfter(anchor.plus(maxAge)) ? STALE : REGENERATE;
    }
}
