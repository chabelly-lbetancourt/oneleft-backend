package es.upm.miw.oneleft.users.infrastructure.seed;

import java.time.Instant;

/** The anchor and the world (hash of the generated files) that a {@code *_volume} database holds. */
record AppliedVolume(Instant anchor, String worldHash) {
}
