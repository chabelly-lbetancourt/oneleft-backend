package es.upm.miw.oneleft.chat.infrastructure.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * Volume seed of the chat (backend#167): the messages of the volume plans, from {@code seed-volume/chat.jsonl}. It
 * only runs against a {@code *_volume} database, and each new anchor deletes the messages of the volume plans and
 * writes the ones of the file again, in one transaction (contract, sections 1 to 3). It publishes no event.
 */
@Component
@Profile(VolumeChatSeeder.PROFILE)
public class VolumeChatSeeder implements ApplicationRunner {

    /** Its own opt-in, and never together with production. */
    public static final String PROFILE = "seed-volume & !pro";
    static final String SERVICE = "chat";
    static final String DATABASE_SUFFIX = "_volume";
    static final String RESOURCE = "seed-volume/chat.jsonl";
    private static final int SHORT_HASH = 8;

    private static final Logger log = LoggerFactory.getLogger(VolumeChatSeeder.class);

    private final JdbcOperations jdbc;
    private final VolumeChatStore store;
    private final TransactionOperations transactions;
    private final VolumeSeedProperties properties;
    private final Clock clock;

    VolumeChatSeeder(JdbcOperations jdbc, VolumeChatStore store, TransactionOperations transactions,
                     VolumeSeedProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.store = store;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!isVolumeDatabase()) {
            return;
        }
        var anchor = anchor();
        var volume = VolumeChatFile.read(load());
        this.transactions.executeWithoutResult(status -> seed(anchor, volume));
    }

    /** The guard, before anything else: a database that is not a volume one is never touched. */
    private boolean isVolumeDatabase() {
        var database = this.jdbc.queryForObject("SELECT current_database()", String.class);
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

    private void seed(Instant anchor, ChatVolume volume) {
        var applied = this.store.lockState();
        var now = this.clock.instant();
        var decision = AnchorDecision.of(anchor, applied.map(VolumeChatStore.AppliedSeed::anchor).orElse(null), now,
                this.properties.maxAnchorAge(), this.properties.maxAnchorLead());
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
    }

    private static void keep(Instant anchor, String appliedHash, ChatVolume volume) {
        log.info("Volume seed {}: anchor {} already applied, keeping the data", SERVICE, anchor);
        if (!volume.worldHash().equals(appliedHash)) {
            log.warn("Volume seed {}: anchor {} applied with another worldHash; run volume/run-volume.sh to "
                    + "regenerate", SERVICE, anchor);
        }
    }

    private void regenerate(Instant anchor, ChatVolume volume) {
        var start = this.clock.millis();
        try {
            var deletion = this.store.delete(volume);
            var inserted = this.store.insert(volume, anchor);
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
}
