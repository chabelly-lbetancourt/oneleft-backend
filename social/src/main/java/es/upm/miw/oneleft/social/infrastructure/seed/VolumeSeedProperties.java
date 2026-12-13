package es.upm.miw.oneleft.social.infrastructure.seed;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the volume seed (backend#167). The anchor is bound as text and converted after the guard of the
 * database, so that a malformed value never stops the service from starting against a database that is not a volume
 * one.
 *
 * @param anchor         the instant every relative time of the file is counted from (ISO-8601, UTC), set by
 *                       {@code volume/run-volume.sh} on every run
 * @param maxAnchorAge   how long after the anchor it may still be applied
 * @param maxAnchorLead  how far ahead of the clock the anchor may be
 */
@ConfigurationProperties("oneleft.seed.volume")
public record VolumeSeedProperties(String anchor,
                                   @DefaultValue("PT15M") Duration maxAnchorAge,
                                   @DefaultValue("PT2M") Duration maxAnchorLead) {
}
