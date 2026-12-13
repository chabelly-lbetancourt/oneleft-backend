package es.upm.miw.oneleft.reputation.infrastructure.seed;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * The clock of the services that replay the volume: it says the instant of the fact being replayed, so a kudos or an
 * endorsement is given when the file says and its window is checked against that moment.
 */
final class SeedClock extends Clock {

    private volatile Instant now = Instant.EPOCH;

    void set(Instant instant) {
        this.now = instant;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(this.now, zone);
    }

    @Override
    public Instant instant() {
        return this.now;
    }
}
