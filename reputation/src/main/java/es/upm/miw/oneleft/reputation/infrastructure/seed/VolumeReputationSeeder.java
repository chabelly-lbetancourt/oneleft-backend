package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.domain.port.in.RebuildScoresUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;

/**
 * Volume seed of reputation (backend#167): the ledger, kudos, endorsements, track record, badges and scores of the 50
 * people and 500 plans of the volume, replayed with the real rules from {@code seed-volume/reputation.jsonl}. It only
 * runs against a {@code *_volume} database, and each new anchor deletes what the previous run generated and replays
 * it again, in one transaction (contract, sections 1 to 3). After the commit, and only on the RabbitMQ virtual host
 * {@code volume}, it rebuilds every score from the ledger and tells the perks to the other services.
 */
@Component
@Profile(VolumeReputationSeeder.PROFILE)
@EnableConfigurationProperties(VolumeSeedProperties.class)
public class VolumeReputationSeeder implements ApplicationRunner {

    /** Its own opt-in, apart from any other behaviour, and never together with production. */
    public static final String PROFILE = "seed-volume & !pro";
    static final String SERVICE = "reputation";
    static final String DATABASE_SUFFIX = "_volume";
    static final String RESOURCE = "seed-volume/reputation.jsonl";
    static final String VOLUME_VIRTUAL_HOST = "volume";
    private static final int SHORT_HASH = 8;

    private static final Logger log = LoggerFactory.getLogger(VolumeReputationSeeder.class);

    private final VolumeReputationStore store;
    private final VolumeReputationReplay replay;
    private final TransactionOperations transactions;
    private final VolumeSeedProperties properties;
    private final RebuildScoresUseCase scores;
    private final String virtualHost;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    VolumeReputationSeeder(VolumeReputationStore store, VolumeReputationReplay replay,
                           TransactionOperations transactions, VolumeSeedProperties properties,
                           RebuildScoresUseCase scores, @Value("${spring.rabbitmq.virtual-host:/}") String virtualHost,
                           Clock clock) {
        this.store = store;
        this.replay = replay;
        this.transactions = transactions;
        this.properties = properties;
        this.scores = scores;
        this.virtualHost = virtualHost;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!isVolumeDatabase()) {
            return;
        }
        var anchor = anchor();
        var volume = VolumeReputationFile.read(load());
        var regenerated = this.transactions.execute(status -> seed(anchor, volume));
        if (Boolean.TRUE.equals(regenerated)) {
            rebuildScores();
        }
    }

    /** The guard, before anything else: a database that is not a volume one is never touched. */
    private boolean isVolumeDatabase() {
        var database = this.store.databaseName();
        if (database == null || !database.endsWith(DATABASE_SUFFIX)) {
            log.error("Volume seed refused: database '{}' is not a *_volume database; nothing was changed", database);
            return false;
        }
        return true;
    }

    private Instant anchor() {
        var text = this.properties.anchor();
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("Volume seed %s: oneleft.seed.volume.anchor (ONELEFT_SEED_VOLUME_ANCHOR) "
                    .formatted(SERVICE) + "is required with the seed-volume profile");
        }
        try {
            return Instant.parse(text.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("Volume seed %s: anchor '%s' is not an ISO-8601 instant"
                    .formatted(SERVICE, text), e);
        }
    }

    private static byte[] load() {
        try {
            return new ClassPathResource(RESOURCE).getContentAsByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Volume seed %s: cannot read %s".formatted(SERVICE, RESOURCE), e);
        }
    }

    /** @return whether it regenerated the volume */
    private boolean seed(Instant anchor, ReputationVolume volume) {
        var applied = this.store.lockState();
        var now = this.clock.instant();
        var decision = AnchorDecision.of(anchor, applied.map(VolumeReputationStore.AppliedSeed::anchor)
                .orElse(null), now, this.properties.maxAnchorAge(), this.properties.maxAnchorLead());
        switch (decision) {
            case KEEP -> keep(anchor, applied.orElseThrow().worldHash(), volume);
            case OLDER_THAN_APPLIED -> log.error("Volume seed {}: anchor {} is older than the applied one {}; "
                    + "nothing was changed", SERVICE, anchor, applied.orElseThrow().anchor());
            case IN_THE_FUTURE -> log.error("Volume seed {}: anchor {} is in the future; nothing was changed",
                    SERVICE, anchor);
            case STALE -> log.error("Volume seed {}: anchor {} is stale ({} old, more than {}) and was never applied "
                    + "here; nothing was changed, run volume/run-volume.sh again", SERVICE, anchor,
                    Duration.between(anchor, now), this.properties.maxAnchorAge());
            case REGENERATE -> regenerate(anchor, volume);
        }
        return decision == AnchorDecision.REGENERATE;
    }

    private static void keep(Instant anchor, String appliedHash, ReputationVolume volume) {
        log.info("Volume seed {}: anchor {} already applied, keeping the data", SERVICE, anchor);
        if (!volume.worldHash().equals(appliedHash)) {
            log.warn("Volume seed {}: anchor {} applied with another worldHash; run volume/run-volume.sh to "
                    + "regenerate", SERVICE, anchor);
        }
    }

    /** Steps 1 to 10 of the contract (section 3.2), in the transaction of the caller */
    private void regenerate(Instant anchor, ReputationVolume volume) {
        var start = this.clock.millis();
        try {
            var deletion = this.store.delete(volume);
            var before = this.store.rows();
            this.replay.replay(volume.facts(), anchor);
            var people = new HashSet<>(volume.persons());
            people.addAll(deletion.outsiders());
            this.replay.addStreaks(MissingStreaks.of(this.store.checkInsAndStreaksOf(people)));
            var inserted = this.store.rows() - before;
            this.store.saveState(anchor, volume.worldHash());
            if (deletion.outsideRows() > 0) {
                log.info("Volume seed {}: {} rows of {} people outside the volume were removed with the volume plans",
                        SERVICE, deletion.outsideRows(), deletion.outsidePeople());
            }
            log.info("Volume seed {}: anchor {}, worldHash {}, {} rows deleted ({} of people outside the volume), "
                    + "{} inserted in {} ms", SERVICE, anchor, volume.worldHash().substring(0, SHORT_HASH),
                    deletion.rows(), deletion.outsideRows(), inserted, this.clock.millis() - start);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Volume seed %s: anchor %s could not be applied; the data of the previous "
                    .formatted(SERVICE, anchor) + "run is kept", e);
        }
    }

    /**
     * Step 11, after the commit: every score again from the ledger (also of people outside the volume who lost entries
     * of its plans), told to the other services. Only on the virtual host of the volume, so a seed run from an IDE
     * against the development broker tells nothing there.
     */
    private void rebuildScores() {
        if (!VOLUME_VIRTUAL_HOST.equals(this.virtualHost)) {
            log.error("Volume seed {}: virtual host '{}' is not '{}'; scores were not rebuilt nor announced", SERVICE,
                    this.virtualHost, VOLUME_VIRTUAL_HOST);
            return;
        }
        try {
            var people = this.scores.rebuildScores();
            log.info("Volume seed {}: scores of {} people rebuilt from the ledger and announced", SERVICE, people);
        } catch (RuntimeException e) {
            log.error("Volume seed {}: scores could not be rebuilt nor announced; the seed is applied", SERVICE, e);
        }
    }
}
