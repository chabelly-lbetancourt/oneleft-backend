package es.upm.miw.oneleft.social.infrastructure.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * The volume seed of the social service (backend#167): the 50 people of the volume, their follows, their hidden plans
 * and the activity of the 500 plans, from {@code seed-volume/social.jsonl}. Only in a {@code *_volume} database, and
 * once per anchor: a new anchor deletes what the previous one wrote and writes it again, in one transaction; a restart
 * with the same anchor keeps the data. Nothing is published: the activity is already computed.
 */
@Component
@Profile(VolumeSocialSeeder.PROFILE)
@EnableConfigurationProperties(VolumeSeedProperties.class)
public class VolumeSocialSeeder implements ApplicationRunner {

    /** Explicit opt-in, and never together with production. */
    public static final String PROFILE = "seed-volume & !pro";
    static final String DATABASE_SUFFIX = "_volume";
    private static final String PREFIX = "Volume seed " + VolumeSocialFile.SERVICE + ": ";
    private static final int WORLD_HASH_SHOWN = 8;

    private static final Logger log = LoggerFactory.getLogger(VolumeSocialSeeder.class);

    private final VolumeSocialStore store;
    private final TransactionOperations transactions;
    private final VolumeSeedProperties properties;
    private final Clock clock;

    public VolumeSocialSeeder(VolumeSocialStore store, TransactionOperations transactions,
                              VolumeSeedProperties properties, Clock clock) {
        this.store = store;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        var database = store.currentDatabase();
        if (database == null || !database.endsWith(DATABASE_SUFFIX)) {
            log.error("Volume seed refused: database '{}' is not a *_volume database; nothing was changed", database);
            return;
        }
        var anchor = anchor();
        var data = VolumeSocialFile.load();
        var world = worldAt(data, anchor);
        try {
            transactions.executeWithoutResult(status -> apply(anchor, data, world));
        } catch (RuntimeException e) {
            throw new IllegalStateException(PREFIX + "anchor " + anchor
                    + " could not be applied; the data of the previous run were kept", e);
        }
    }

    private Instant anchor() {
        var text = properties.anchor();
        if (text == null || text.isBlank()) {
            throw new IllegalStateException(PREFIX + "oneleft.seed.volume.anchor is required with the profile");
        }
        try {
            return Instant.parse(text.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalStateException(PREFIX + "oneleft.seed.volume.anchor '" + text
                    + "' is not an ISO-8601 instant", e);
        }
    }

    private static VolumeSocialWorld worldAt(VolumeSocialData data, Instant anchor) {
        try {
            return data.at(anchor);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(PREFIX + VolumeSocialFile.RESOURCE + " breaks a rule of the domain", e);
        }
    }

    private void apply(Instant anchor, VolumeSocialData data, VolumeSocialWorld world) {
        var applied = store.lockAppliedAnchor();
        var now = clock.instant();
        var decision = AnchorDecision.of(anchor, applied.map(VolumeSocialStore.AppliedAnchor::anchor), now,
                properties.maxAnchorAge(), properties.maxAnchorLead());
        switch (decision) {
            case KEEP -> keep(anchor, applied.orElseThrow(), data);
            case OLDER -> log.error(PREFIX + "anchor {} is older than the applied one {}; nothing was changed",
                    anchor, applied.orElseThrow().anchor());
            case STALE -> log.error(PREFIX + "anchor {} is stale ({} old, more than {}) and was never applied here; "
                    + "nothing was changed, run volume/run-volume.sh again", anchor,
                    Duration.between(anchor, now), properties.maxAnchorAge());
            case FUTURE -> log.error(PREFIX + "anchor {} is in the future; nothing was changed", anchor);
            case REGENERATE -> regenerate(anchor, data, world);
        }
    }

    private void keep(Instant anchor, VolumeSocialStore.AppliedAnchor applied, VolumeSocialData data) {
        log.info(PREFIX + "anchor {} already applied, keeping the data", anchor);
        if (!applied.worldHash().equals(data.worldHash())) {
            log.warn(PREFIX + "anchor {} applied with another worldHash; run volume/run-volume.sh to regenerate",
                    anchor);
        }
    }

    private void regenerate(Instant anchor, VolumeSocialData data, VolumeSocialWorld world) {
        var start = System.nanoTime();
        var deletion = store.deleteVolumeRows(data);
        var inserted = store.insert(world);
        store.saveAppliedAnchor(anchor, data.worldHash());
        if (deletion.outsiderRows() > 0) {
            log.info(PREFIX + "{} rows of {} people outside the volume were removed with the volume plans",
                    deletion.outsiderRows(), deletion.outsiderPeople());
        }
        log.info(PREFIX + "anchor {}, worldHash {}, {} rows deleted ({} of people outside the volume), {} inserted "
                        + "in {} ms", anchor, data.worldHash().substring(0, WORLD_HASH_SHOWN), deletion.rows(),
                deletion.outsiderRows(), inserted, Duration.ofNanos(System.nanoTime() - start).toMillis());
    }
}
