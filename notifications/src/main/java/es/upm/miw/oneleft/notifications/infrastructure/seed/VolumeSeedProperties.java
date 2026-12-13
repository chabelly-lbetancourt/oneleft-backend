package es.upm.miw.oneleft.notifications.infrastructure.seed;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings of the volume seed (backend#167), from {@code oneleft.seed.volume.*}. The anchor is bound as text and only
 * converted after the database guard, so a malformed value never stops the service against a database that is not a
 * volume one.
 *
 * @param anchor        instant every service of one run takes as "now" (ISO-8601, set by volume/run-volume.sh)
 * @param maxAnchorAge  an anchor older than this was never applied in time: nothing is regenerated
 * @param maxAnchorLead an anchor further ahead than this means the clocks do not agree: nothing is regenerated
 */
@ConfigurationProperties("oneleft.seed.volume")
public record VolumeSeedProperties(String anchor, Duration maxAnchorAge, Duration maxAnchorLead) {

    static final Duration DEFAULT_MAX_AGE = Duration.ofMinutes(15);
    static final Duration DEFAULT_MAX_LEAD = Duration.ofMinutes(2);

    public VolumeSeedProperties {
        maxAnchorAge = maxAnchorAge == null ? DEFAULT_MAX_AGE : maxAnchorAge;
        maxAnchorLead = maxAnchorLead == null ? DEFAULT_MAX_LEAD : maxAnchorLead;
    }
}
