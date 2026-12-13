package es.upm.miw.oneleft.users.infrastructure.seed;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the volume seed (backend#167). Not validated on binding on purpose: the anchor is bound as text and
 * converted by the seeder after the database guard, so a malformed value never stops the service against a database
 * that is not a {@code *_volume} one.
 *
 * @param anchor         the instant A of the run ({@code ONELEFT_SEED_VOLUME_ANCHOR}), ISO-8601 in UTC
 * @param maxAnchorAge   an anchor older than this was never applied here and is stale
 * @param maxAnchorLead  an anchor further ahead than this means the clocks do not match
 */
@ConfigurationProperties("oneleft.seed.volume")
public record VolumeSeedProperties(String anchor, @DefaultValue("PT15M") Duration maxAnchorAge,
                                   @DefaultValue("PT2M") Duration maxAnchorLead) {
}
