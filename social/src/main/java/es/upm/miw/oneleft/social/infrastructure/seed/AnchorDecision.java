package es.upm.miw.oneleft.social.infrastructure.seed;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** What the volume seed does with the anchor it starts with, given the one the database already applied. */
enum AnchorDecision {
    /** The same anchor: a restart of the container, the data are kept */
    KEEP,
    /** The database applied a later anchor */
    OLDER,
    /** A new anchor within its window: delete and generate again */
    REGENERATE,
    /** A new anchor too old to be applied */
    STALE,
    /** An anchor ahead of the clock */
    FUTURE;

    static AnchorDecision of(Instant anchor, Optional<Instant> applied, Instant now, Duration maxAge,
                             Duration maxLead) {
        if (applied.isPresent() && !applied.get().isBefore(anchor)) {
            return applied.get().equals(anchor) ? KEEP : OLDER;
        }
        if (now.isBefore(anchor.minus(maxLead))) {
            return FUTURE;
        }
        return now.isAfter(anchor.plus(maxAge)) ? STALE : REGENERATE;
    }
}
