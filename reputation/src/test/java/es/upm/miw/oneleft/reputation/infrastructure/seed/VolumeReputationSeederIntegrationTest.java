package es.upm.miw.oneleft.reputation.infrastructure.seed;

import es.upm.miw.oneleft.reputation.InMemoryReputation;
import es.upm.miw.oneleft.reputation.domain.model.Endorsement;
import es.upm.miw.oneleft.reputation.domain.model.Kudos;
import es.upm.miw.oneleft.reputation.domain.model.KudosKind;
import es.upm.miw.oneleft.reputation.domain.model.Level;
import es.upm.miw.oneleft.reputation.domain.model.Reason;
import es.upm.miw.oneleft.reputation.domain.model.SkillLevel;
import es.upm.miw.oneleft.reputation.domain.port.in.RebuildScoresUseCase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The volume seed of reputation against a real PostgreSQL whose database is {@code reputation_volume}, and a RabbitMQ
 * whose virtual host is {@code volume}: it replays the file at start-up with the anchor of now and rebuilds the scores,
 * a restart with the same anchor writes nothing, a later anchor gives the same rows relative to it, what was made by
 * hand outside the plans and keys of the file survives while the facts of the volume plans go (whoever they belong to,
 * with the streaks of an outsider computed again), and a database that is not a volume one is left untouched.
 * Everything the test writes, the seed included, is deleted at the end. Testcontainers: it runs in the CI.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///reputation_volume",
        "logging.level.es.upm.miw.oneleft.reputation.infrastructure.seed=INFO"})
@ActiveProfiles("seed-volume")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VolumeReputationSeederIntegrationTest {

    private static final String VIRTUAL_HOST = "volume";
    private static final RabbitMQContainer RABBITMQ = new RabbitMQContainer(
            DockerImageName.parse("rabbitmq:4-management-alpine")).withEnv("RABBITMQ_DEFAULT_VHOST", VIRTUAL_HOST);
    private static final Instant STARTUP = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final ReputationVolume VOLUME = VolumeReputationFile.read(VolumeTestFile.committed());
    private static final String GUARDED_DATABASE = "reputation_guard";
    private static final String HAND_MADE_ACTIVITY = "SEED_TEST_ACTIVITY";

    private static final String LEDGER = """
            SELECT user_id || ' ' || reason || ' '
                || CASE WHEN reason = 'WEEKLY_STREAK' THEN '-' ELSE source_id::text END || ' '
                || (extract(epoch FROM occurred_at)::bigint - ?)
            FROM reputation_entry WHERE user_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String KUDOS = """
            SELECT giver_id || ' ' || receiver_id || ' ' || plan_id || ' ' || kind || ' '
                || (extract(epoch FROM given_at)::bigint - ?)
            FROM kudos WHERE plan_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String ENDORSEMENTS = """
            SELECT endorser_id || ' ' || receiver_id || ' ' || activity || ' ' || level || ' '
                || (extract(epoch FROM given_at)::bigint - ?)
            FROM endorsement WHERE receiver_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String TRACK_RECORD = """
            SELECT user_id || ' ' || plan_id || ' ' || activity || ' ' || organizer || ' ' || arrived || ' ' || held
                || ' ' || (extract(epoch FROM closed_at)::bigint - ?)
            FROM track_record WHERE plan_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String BADGES = """
            SELECT user_id || ' ' || badge || ' ' || ? FROM badge WHERE user_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String INSERT_ENTRY = """
            INSERT INTO reputation_entry (user_id, reason, points, source_id, plan_title, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?)""";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private VolumeReputationStore store;

    @Autowired
    private VolumeReputationReplay replay;

    @Autowired
    private TransactionOperations transactions;

    @Autowired
    private RebuildScoresUseCase scores;

    private final UUID outsider = UUID.randomUUID();
    private final UUID handMadePlan = UUID.randomUUID();
    private final UUID volumePlan = VOLUME.plans().getFirst();
    private final UUID giver = VOLUME.persons().getFirst();
    private final UUID receiver = VOLUME.persons().get(1);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RABBITMQ.start();
        registry.add("spring.rabbitmq.host", RABBITMQ::getHost);
        registry.add("spring.rabbitmq.port", RABBITMQ::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBITMQ::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBITMQ::getAdminPassword);
        registry.add("spring.rabbitmq.virtual-host", () -> VIRTUAL_HOST);
        registry.add("oneleft.seed.volume.anchor", STARTUP::toString);
    }

    private static String array(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }

    private VolumeReputationSeeder seeder(Instant anchor) {
        return new VolumeReputationSeeder(this.store, this.replay, this.transactions,
                new VolumeSeedProperties(anchor.toString(), Duration.ofMinutes(15), Duration.ofMinutes(2)),
                this.scores, VIRTUAL_HOST, Clock.fixed(anchor, ZoneOffset.UTC));
    }

    private Instant appliedAnchor() {
        return this.jdbc.queryForObject("SELECT anchor FROM volume_seed_state WHERE service = 'reputation'",
                OffsetDateTime.class).toInstant();
    }

    private OffsetDateTime appliedAt() {
        return this.jdbc.queryForObject("SELECT applied_at FROM volume_seed_state WHERE service = 'reputation'",
                OffsetDateTime.class);
    }

    /** The rows of the volume with their times relative to the anchor: the same file gives the same rows */
    private Map<String, List<String>> volumeRows(Instant anchor) {
        var epoch = anchor.getEpochSecond();
        var persons = array(VOLUME.persons());
        var plans = array(VOLUME.plans());
        return Map.of(
                "reputation_entry", this.jdbc.queryForList(LEDGER, String.class, epoch, persons),
                "kudos", this.jdbc.queryForList(KUDOS, String.class, epoch, plans),
                "endorsement", this.jdbc.queryForList(ENDORSEMENTS, String.class, epoch, persons),
                "track_record", this.jdbc.queryForList(TRACK_RECORD, String.class, epoch, plans),
                "badge", this.jdbc.queryForList(BADGES, String.class, "-", persons));
    }

    private int count(String sql, Object... args) {
        return this.jdbc.queryForObject(sql, Integer.class, args);
    }

    private void entry(UUID userId, Reason reason, UUID sourceId, Instant at) {
        this.jdbc.update(INSERT_ENTRY, userId, reason.name(), reason.points(), sourceId, "A mano",
                at.atOffset(ZoneOffset.UTC));
    }

    /** The ledger only lets rows go with the erasure setting on, inside a transaction */
    private void erase(String... deletions) {
        this.transactions.executeWithoutResult(status -> {
            this.jdbc.queryForObject("SELECT set_config('oneleft.ledger_erasure', 'on', true)", String.class);
            for (var deletion : deletions) {
                this.jdbc.update(deletion);
            }
        });
    }

    @AfterEach
    void deleteTheRowsMadeByHand() {
        erase("DELETE FROM reputation_entry WHERE user_id = '%s' OR plan_title = 'A mano'".formatted(this.outsider),
                "DELETE FROM kudos WHERE plan_id = '%s' OR giver_id = '%s'".formatted(this.handMadePlan, this.outsider),
                "DELETE FROM endorsement WHERE activity = '%s'".formatted(HAND_MADE_ACTIVITY),
                "DELETE FROM track_record WHERE user_id = '%s'".formatted(this.outsider),
                "DELETE FROM reputation_score WHERE user_id = '%s'".formatted(this.outsider));
    }

    @AfterAll
    void deleteTheVolume() {
        var persons = array(VOLUME.persons());
        var plans = array(VOLUME.plans());
        erase("DELETE FROM reputation_entry WHERE user_id = ANY('%s'::uuid[])".formatted(persons),
                "DELETE FROM kudos WHERE plan_id = ANY('%s'::uuid[])".formatted(plans),
                "DELETE FROM endorsement WHERE receiver_id = ANY('%s'::uuid[])".formatted(persons),
                "DELETE FROM track_record WHERE plan_id = ANY('%s'::uuid[])".formatted(plans),
                "DELETE FROM badge WHERE user_id = ANY('%s'::uuid[])".formatted(persons),
                "DELETE FROM reputation_score WHERE user_id = ANY('%s'::uuid[])".formatted(persons),
                "DROP TABLE IF EXISTS volume_seed_state");
    }

    @Test
    @Order(1)
    void theStartUpReplaysTheFileAndRebuildsTheScores() {
        var plans = array(VOLUME.plans());
        var persons = array(VOLUME.persons());
        var counts = VOLUME.facts().stream().collect(Collectors.groupingBy(fact -> fact.getClass().getSimpleName(),
                Collectors.counting()));

        assertThat(appliedAnchor()).isEqualTo(STARTUP);
        assertThat(this.jdbc.queryForObject("SELECT world_hash FROM volume_seed_state WHERE service = 'reputation'",
                String.class)).isEqualTo(VOLUME.worldHash());
        assertThat(count("SELECT count(*) FROM kudos WHERE plan_id = ANY(?::uuid[])", plans))
                .isEqualTo(counts.get("KudosRecord").intValue());
        assertThat(count("SELECT count(*) FROM endorsement WHERE receiver_id = ANY(?::uuid[])", persons))
                .isEqualTo(VOLUME.endorsements().size());
        assertThat(count("SELECT count(DISTINCT plan_id) FROM track_record WHERE plan_id = ANY(?::uuid[])", plans))
                .isEqualTo(counts.get("AttendanceRecord").intValue());
        var memory = new InMemoryReputation();
        new VolumeReputationReplay(memory, memory, memory, memory, memory, memory).replay(VOLUME.facts(), STARTUP);
        assertThat(count("SELECT count(*) FROM reputation_entry WHERE user_id = ANY(?::uuid[])", persons))
                .as("the same ledger as the replay in memory").isEqualTo(memory.entries.size());
        assertThat(count("SELECT count(*) FROM reputation_entry WHERE limited_by IS NOT NULL"))
                .isEqualTo((int) memory.entries.stream().filter(entry -> entry.limitedBy() != null).count());
        assertThat(count("SELECT count(*) FROM badge WHERE user_id = ANY(?::uuid[])", persons)).isPositive();
        assertThat(count("""
                SELECT count(*) FROM reputation_score s
                WHERE s.score <> (SELECT sum(e.points) FROM reputation_entry e WHERE e.user_id = s.user_id)"""))
                .as("every score rebuilt from the ledger").isZero();
        assertThat(this.jdbc.queryForList("SELECT score FROM reputation_score WHERE user_id = ANY(?::uuid[])",
                Integer.class, persons).stream().map(Level::of).distinct()).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    @Order(2)
    void aRestartWithTheSameAnchorWritesNothing() {
        var anchor = appliedAnchor();
        var appliedAt = appliedAt();
        var before = volumeRows(anchor);

        seeder(anchor).run(null);

        assertThat(appliedAt()).isEqualTo(appliedAt);
        assertThat(volumeRows(anchor)).isEqualTo(before);
    }

    @Test
    @Order(3)
    void aLaterAnchorGivesTheSameRowsRelativeToIt() {
        var anchor = appliedAnchor();
        var later = anchor.plus(Duration.ofMinutes(1));
        var before = volumeRows(anchor);

        seeder(later).run(null);

        assertThat(appliedAnchor()).isEqualTo(later);
        assertThat(volumeRows(later)).isEqualTo(before);
    }

    @Test
    @Order(4)
    void whatHangsFromAVolumePlanGoesAndWhatWasMadeByHandOutsideTheFileStays() {
        var anchor = appliedAnchor();
        var longAgo = anchor.minus(Duration.ofDays(400)).atZone(ZoneOffset.UTC)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.WEDNESDAY)).truncatedTo(ChronoUnit.DAYS)
                .withHour(12).toInstant();
        var handMadeKudos = new Kudos(this.giver, this.receiver, this.handMadePlan, KudosKind.PUNCTUAL, longAgo);
        var handMadeEndorsement = new Endorsement(this.giver, this.receiver, HAND_MADE_ACTIVITY, SkillLevel.BEGINNER,
                longAgo);
        this.jdbc.update("INSERT INTO kudos (giver_id, receiver_id, plan_id, kind, given_at) VALUES (?, ?, ?, ?, ?)",
                this.giver, this.receiver, this.handMadePlan, "PUNCTUAL", longAgo.atOffset(ZoneOffset.UTC));
        entry(this.receiver, Reason.KUDOS, handMadeKudos.id(), longAgo);
        this.jdbc.update("INSERT INTO endorsement (endorser_id, receiver_id, activity, level, given_at) "
                + "VALUES (?, ?, ?, ?, ?)", this.giver, this.receiver, HAND_MADE_ACTIVITY, "BEGINNER",
                longAgo.atOffset(ZoneOffset.UTC));
        entry(this.receiver, Reason.ENDORSEMENT, handMadeEndorsement.id(), longAgo);
        var outsiderWeek = MissingStreaks.streakSourceOf(this.outsider, longAgo);
        entry(this.outsider, Reason.ATTENDED, this.volumePlan, longAgo);
        entry(this.outsider, Reason.WEEKLY_STREAK, outsiderWeek, longAgo);
        entry(this.outsider, Reason.ATTENDED, this.handMadePlan, longAgo.plusSeconds(3600));
        this.jdbc.update("INSERT INTO track_record (user_id, plan_id, activity, organizer, arrived, held, closed_at) "
                + "VALUES (?, ?, 'PADEL', false, true, true, ?)", this.outsider, this.volumePlan,
                longAgo.atOffset(ZoneOffset.UTC));
        this.jdbc.update("INSERT INTO kudos (giver_id, receiver_id, plan_id, kind, given_at) VALUES (?, ?, ?, ?, ?)",
                this.outsider, this.giver, this.volumePlan, "GOOD_VIBES", longAgo.atOffset(ZoneOffset.UTC));

        seeder(anchor.plus(Duration.ofMinutes(1))).run(null);

        assertThat(count("SELECT count(*) FROM kudos WHERE plan_id = ?", this.handMadePlan)).isOne();
        assertThat(count("SELECT count(*) FROM reputation_entry WHERE source_id IN (?, ?)", handMadeKudos.id(),
                handMadeEndorsement.id())).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM endorsement WHERE activity = ?", HAND_MADE_ACTIVITY)).isOne();
        assertThat(count("SELECT count(*) FROM track_record WHERE user_id = ?", this.outsider)).isZero();
        assertThat(count("SELECT count(*) FROM kudos WHERE giver_id = ?", this.outsider)).isZero();
        assertThat(this.jdbc.queryForList("SELECT reason || ' ' || source_id || ' ' || "
                        + "(extract(epoch FROM occurred_at)::bigint - ?) FROM reputation_entry WHERE user_id = ? "
                        + "ORDER BY 1", String.class, longAgo.getEpochSecond(), this.outsider))
                .as("the check-in of the volume plan goes; the streak of that week comes back with the one by hand")
                .containsExactly("ATTENDED " + this.handMadePlan + " 3600", "WEEKLY_STREAK " + outsiderWeek + " 3600");
        assertThat(count("SELECT score FROM reputation_score WHERE user_id = ?", this.outsider))
                .isEqualTo(Reason.ATTENDED.points() + Reason.WEEKLY_STREAK.points());
    }

    @Test
    @Order(5)
    void aDatabaseThatIsNotAVolumeOneIsLeftUntouched() {
        var applied = appliedAnchor();
        var url = this.jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getURL());
        this.jdbc.execute("CREATE DATABASE " + GUARDED_DATABASE);
        try {
            var dataSource = new DriverManagerDataSource(url.replace("/reputation_volume", "/" + GUARDED_DATABASE),
                    "test", "test");
            var guarded = new JdbcTemplate(dataSource);
            var seeder = new VolumeReputationSeeder(new VolumeReputationStore(guarded), this.replay,
                    new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                    new VolumeSeedProperties("not an instant", null, null), this.scores, VIRTUAL_HOST,
                    Clock.systemUTC());

            seeder.run(null);

            assertThat(guarded.queryForObject("SELECT current_database()", String.class)).isEqualTo(GUARDED_DATABASE);
            assertThat(guarded.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
                    String.class)).as("not even the control table").isEmpty();
            assertThat(appliedAnchor()).isEqualTo(applied);
        } finally {
            this.jdbc.execute("DROP DATABASE IF EXISTS " + GUARDED_DATABASE);
        }
    }
}
