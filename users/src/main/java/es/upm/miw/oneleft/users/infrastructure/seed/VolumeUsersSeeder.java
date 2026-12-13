package es.upm.miw.oneleft.users.infrastructure.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Volume seed of the users service (backend#167): the profiles, hobbies, demographics and consents of the 50 people
 * of {@code seed-volume/users.jsonl}, only in a {@code *_volume} database. Each new anchor deletes what the previous
 * run generated (only by the ids of the file) and generates it again, in one transaction with its control row; a
 * restart with the same anchor touches nothing. It publishes no event: notifications seeds its audience from its own
 * file.
 */
@Component
@Profile(VolumeUsersSeeder.PROFILE)
public class VolumeUsersSeeder implements ApplicationRunner {

    /** Explicit opt-in, and never together with production. */
    public static final String PROFILE = "seed-volume & !pro";

    static final String DATABASE_SUFFIX = "_volume";
    private static final String SERVICE = VolumeUsersFileReader.SERVICE;
    private static final int SHORT_HASH = 8;

    private static final Logger log = LoggerFactory.getLogger(VolumeUsersSeeder.class);

    private final VolumeUsersStore store;
    private final TransactionOperations transactions;
    private final VolumeSeedProperties properties;
    private final Clock clock;
    private final VolumeUsersFileReader reader;

    public VolumeUsersSeeder(VolumeUsersStore store, TransactionOperations transactions,
                             VolumeSeedProperties properties, Clock clock, VolumeUsersFileReader reader) {
        this.store = store;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
        this.reader = reader;
    }

    @Override
    public void run(ApplicationArguments args) {
        var database = this.store.currentDatabase();
        if (database == null || !database.endsWith(DATABASE_SUFFIX)) {
            log.error("Volume seed refused: database '{}' is not a *_volume database; nothing was changed", database);
            return;
        }
        var anchor = anchor();
        try {
            this.transactions.executeWithoutResult(status -> seed(anchor));
        } catch (RuntimeException error) {
            throw new IllegalStateException("Volume seed " + SERVICE + ": anchor " + anchor
                    + " was not applied and the data of the previous run is kept: " + error.getMessage(), error);
        }
    }

    private Instant anchor() {
        var text = this.properties.anchor();
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("Volume seed " + SERVICE + ": oneleft.seed.volume.anchor "
                    + "(ONELEFT_SEED_VOLUME_ANCHOR) is required with the seed-volume profile");
        }
        try {
            return Instant.parse(text.strip());
        } catch (DateTimeParseException malformed) {
            throw new IllegalStateException("Volume seed " + SERVICE + ": anchor '" + text
                    + "' is not an ISO-8601 instant such as 2026-12-13T11:00:00Z", malformed);
        }
    }

    private void seed(Instant anchor) {
        var applied = this.store.lockApplied();
        var now = this.clock.instant();
        switch (AnchorDecision.of(anchor, applied.map(AppliedVolume::anchor), now, this.properties.maxAnchorAge(),
                this.properties.maxAnchorLead())) {
            case KEEP -> keep(anchor, applied.orElseThrow());
            case OLDER -> log.error("Volume seed {}: anchor {} is older than the applied one {}; nothing was changed",
                    SERVICE, anchor, applied.orElseThrow().anchor());
            case STALE -> log.error("Volume seed {}: anchor {} is stale ({} old, more than {}) and was never applied "
                            + "here; nothing was changed, run volume/run-volume.sh again", SERVICE, anchor,
                    Duration.between(anchor, now), this.properties.maxAnchorAge());
            case FUTURE -> log.error("Volume seed {}: anchor {} is in the future; nothing was changed", SERVICE,
                    anchor);
            case REGENERATE -> regenerate(anchor);
        }
    }

    private void keep(Instant anchor, AppliedVolume applied) {
        log.info("Volume seed {}: anchor {} already applied, keeping the data", SERVICE, anchor);
        if (!applied.worldHash().equals(this.reader.load().worldHash())) {
            log.warn("Volume seed {}: anchor {} applied with another worldHash; "
                    + "run volume/run-volume.sh to regenerate", SERVICE, anchor);
        }
    }

    private void regenerate(Instant anchor) {
        var start = System.nanoTime();
        var file = this.reader.load();
        var deleted = this.store.deletePeople(file.persons());
        var inserted = this.store.insertPeople(file.people(), anchor);
        this.store.saveApplied(new AppliedVolume(anchor, file.worldHash()));
        // Nothing of this service hangs from a plan, so no row of people outside the volume is ever removed
        log.info("Volume seed {}: anchor {}, worldHash {}, {} rows deleted ({} of people outside the volume), "
                        + "{} inserted in {} ms", SERVICE, anchor, file.worldHash().substring(0, SHORT_HASH), deleted, 0,
                inserted, Duration.ofNanos(System.nanoTime() - start).toMillis());
    }
}
