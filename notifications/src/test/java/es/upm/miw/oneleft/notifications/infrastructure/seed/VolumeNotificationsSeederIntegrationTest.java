package es.upm.miw.oneleft.notifications.infrastructure.seed;

import es.upm.miw.oneleft.notifications.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The volume seed of notifications against a real PostgreSQL whose database is {@code notifications_volume}: it runs
 * at start-up with the anchor of now, a restart with the same anchor writes nothing, a later anchor writes the same
 * rows relative to it, the rows made by hand outside the file survive (except the notices of a plan of the volume),
 * and a database that is not a volume one is left untouched. Everything the test writes, the seed included, is
 * deleted at the end. Testcontainers: it runs in the CI.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///notifications_volume",
        "logging.level.es.upm.miw.oneleft.notifications.infrastructure.seed=INFO"})
@ActiveProfiles("seed-volume")
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VolumeNotificationsSeederIntegrationTest {

    private static final Instant STARTUP = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final NotificationsVolume VOLUME = committedVolume();
    private static final String GUARDED_DATABASE = "notifications_guard";

    private static final String AUDIENCES = """
            SELECT user_id || ' ' || gender || ' ' || age || ' ' || (extract(epoch FROM updated_at)::bigint - ?)
            FROM member_audience WHERE user_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String PREFERENCES = """
            SELECT p.user_id || ' ' || p.enabled || ' ' || coalesce(p.latitude::text, '-') || ' '
                || coalesce(p.longitude::text, '-') || ' ' || p.radius_meters || ' '
                || coalesce(p.quiet_start::text, '-') || ' ' || coalesce(p.quiet_end::text, '-') || ' '
                || p.max_per_day || ' ' || (extract(epoch FROM p.updated_at)::bigint - ?) || ' '
                || coalesce((SELECT string_agg(a.activity, ',' ORDER BY a.activity)
                             FROM notification_preference_activity a WHERE a.user_id = p.user_id), '-')
            FROM notification_preferences p WHERE p.user_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String ALERTS = """
            SELECT s.id || ' ' || s.user_id || ' ' || s.name || ' ' || coalesce(s.level, '-') || ' ' || s.latitude
                || ' ' || s.longitude || ' ' || s.radius_meters || ' ' || coalesce(s.time_from::text, '-') || ' '
                || coalesce(s.time_to::text, '-') || ' ' || (extract(epoch FROM s.created_at)::bigint - ?) || ' '
                || (SELECT string_agg(a.activity, ',' ORDER BY a.activity) FROM saved_alert_activity a
                    WHERE a.alert_id = s.id) || ' '
                || (SELECT string_agg(d.day_of_week, ',' ORDER BY d.day_of_week) FROM saved_alert_day d
                    WHERE d.alert_id = s.id)
            FROM saved_alert s WHERE s.id = ANY(?::uuid[]) ORDER BY 1""";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private VolumeNotificationsStore store;

    @Autowired
    private TransactionOperations transactions;

    private final UUID outsider = UUID.randomUUID();
    private final UUID handMadeAlert = UUID.randomUUID();
    private final UUID handMadePlan = UUID.randomUUID();
    private final UUID volumePlan = VOLUME.plans().getFirst();
    private final UUID volumePerson = VOLUME.persons().getFirst();
    private final UUID personWithoutPreferences = VOLUME.persons().stream()
            .filter(person -> !VOLUME.preferenceUsers().contains(person)).findFirst().orElseThrow();

    @DynamicPropertySource
    static void anchor(DynamicPropertyRegistry registry) {
        registry.add("oneleft.seed.volume.anchor", STARTUP::toString);
    }

    private static NotificationsVolume committedVolume() {
        try {
            return VolumeNotificationsFile.read(new ClassPathResource(VolumeNotificationsSeeder.RESOURCE)
                    .getContentAsByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String array(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }

    private static VolumeSeedProperties properties(Instant anchor) {
        return new VolumeSeedProperties(anchor.toString(), Duration.ofMinutes(15), Duration.ofMinutes(2));
    }

    private void seed(Instant anchor) {
        new VolumeNotificationsSeeder(this.jdbc, this.store, this.transactions, properties(anchor),
                Clock.fixed(anchor, ZoneOffset.UTC)).run(null);
    }

    private Instant appliedAnchor() {
        return this.jdbc.queryForObject("SELECT anchor FROM volume_seed_state WHERE service = 'notifications'",
                OffsetDateTime.class).toInstant();
    }

    private OffsetDateTime appliedAt() {
        return this.jdbc.queryForObject("SELECT applied_at FROM volume_seed_state WHERE service = 'notifications'",
                OffsetDateTime.class);
    }

    /** The rows of the file, with their times relative to the anchor. */
    private Map<String, List<String>> volumeRows(Instant anchor) {
        var epoch = anchor.getEpochSecond();
        return Map.of(
                "member_audience", this.jdbc.queryForList(AUDIENCES, String.class, epoch, array(VOLUME.persons())),
                "notification_preferences", this.jdbc.queryForList(PREFERENCES, String.class, epoch,
                        array(VOLUME.preferenceUsers())),
                "saved_alert", this.jdbc.queryForList(ALERTS, String.class, epoch, array(VOLUME.alertIds())));
    }

    private int count(String sql, Object... args) {
        return this.jdbc.queryForObject(sql, Integer.class, args);
    }

    @AfterEach
    void deleteTheRowsMadeByHand() {
        this.jdbc.update("DELETE FROM saved_alert WHERE id = ?", this.handMadeAlert);
        this.jdbc.update("DELETE FROM sent_notice WHERE plan_id IN (?, ?)", this.volumePlan, this.handMadePlan);
        this.jdbc.update("DELETE FROM notice_batch_plan WHERE plan_id IN (?, ?)", this.volumePlan, this.handMadePlan);
        this.jdbc.update("DELETE FROM notification_preferences WHERE user_id = ?", this.personWithoutPreferences);
        this.jdbc.update("DELETE FROM member_audience WHERE user_id = ?", this.outsider);
        this.jdbc.update("DELETE FROM member_perks WHERE user_id = ?", this.volumePerson);
    }

    @AfterAll
    void deleteTheVolume() {
        this.jdbc.update("DELETE FROM saved_alert WHERE id = ANY(?::uuid[])", array(VOLUME.alertIds()));
        this.jdbc.update("DELETE FROM notification_preferences WHERE user_id = ANY(?::uuid[])",
                array(VOLUME.preferenceUsers()));
        this.jdbc.update("DELETE FROM member_audience WHERE user_id = ANY(?::uuid[])", array(VOLUME.persons()));
        this.jdbc.execute("DROP TABLE IF EXISTS volume_seed_state");
    }

    @Test
    @Order(1)
    void theStartUpWritesTheFileAndItsAnchor() {
        var rows = volumeRows(STARTUP);

        assertThat(rows.get("member_audience")).hasSize(VOLUME.audiences().size());
        assertThat(rows.get("notification_preferences")).hasSize(VOLUME.preferences().size());
        assertThat(rows.get("saved_alert")).hasSize(VOLUME.alerts().size());
        assertThat(count("SELECT count(*) FROM notification_preference_activity WHERE user_id = ANY(?::uuid[])",
                array(VOLUME.preferenceUsers()))).isEqualTo(VolumeNotificationsRows.preferenceActivities(VOLUME)
                .size());
        assertThat(appliedAnchor()).isEqualTo(STARTUP);
        assertThat(this.jdbc.queryForObject("SELECT world_hash FROM volume_seed_state WHERE service = "
                + "'notifications'", String.class)).isEqualTo(VOLUME.worldHash());
    }

    @Test
    @Order(2)
    void aRestartWithTheSameAnchorWritesNothing() {
        var anchor = appliedAnchor();
        var appliedAt = appliedAt();
        var before = volumeRows(anchor);
        this.jdbc.update("UPDATE notification_preferences SET max_per_day = 1 WHERE user_id = ?",
                VOLUME.preferenceUsers().getFirst());

        seed(anchor);

        assertThat(appliedAt()).isEqualTo(appliedAt);
        assertThat(count("SELECT max_per_day FROM notification_preferences WHERE user_id = ?",
                VOLUME.preferenceUsers().getFirst())).as("a change made after the seed is kept").isOne();
        this.jdbc.update("UPDATE notification_preferences SET max_per_day = ? WHERE user_id = ?",
                VOLUME.preferences().getFirst().preferences().maxPerDay(), VOLUME.preferenceUsers().getFirst());
        assertThat(volumeRows(anchor)).isEqualTo(before);
    }

    @Test
    @Order(3)
    void aLaterAnchorWritesTheSameRowsAndKeepsWhatWasMadeByHand() {
        var previous = appliedAnchor();
        var before = volumeRows(previous);
        insertAlert(this.handMadeAlert, this.volumePerson);
        this.jdbc.update("INSERT INTO notification_preferences (user_id, enabled, radius_meters, max_per_day, "
                + "updated_at) VALUES (?, false, 5000, 5, now())", this.personWithoutPreferences);
        this.jdbc.update("INSERT INTO member_audience (user_id, gender, age, updated_at) VALUES (?, 'MAN', 40, now())",
                this.outsider);
        this.jdbc.update("INSERT INTO member_perks (user_id, level, notice_weight, max_saved_alerts, occurred_at) "
                + "VALUES (?, 'REGULAR', 1.1, 6, now())", this.volumePerson);
        insertSentNotice(this.outsider, this.volumePlan);
        insertSentNotice(this.outsider, this.handMadePlan);
        insertBatch(this.volumePlan);
        insertBatch(this.handMadePlan);
        var later = previous.plusSeconds(60);

        seed(later);

        assertThat(appliedAnchor()).isEqualTo(later);
        assertThat(volumeRows(later)).isEqualTo(before);
        assertThat(count("SELECT count(*) FROM saved_alert WHERE id = ?", this.handMadeAlert))
                .as("an alert made by hand by a person of the volume").isOne();
        assertThat(count("SELECT count(*) FROM notification_preferences WHERE user_id = ?",
                this.personWithoutPreferences)).as("preferences the file does not bring").isOne();
        assertThat(count("SELECT count(*) FROM member_audience WHERE user_id = ?", this.outsider)).isOne();
        assertThat(count("SELECT count(*) FROM member_perks WHERE user_id = ?", this.volumePerson)).isOne();
        assertThat(count("SELECT count(*) FROM sent_notice WHERE plan_id = ?", this.handMadePlan)).isOne();
        assertThat(count("SELECT count(*) FROM pending_notice WHERE plan_id = ?", this.handMadePlan)).isOne();
        assertThat(count("SELECT count(*) FROM sent_notice WHERE plan_id = ?", this.volumePlan))
                .as("the notices of a plan of the volume go with it").isZero();
        assertThat(count("SELECT count(*) FROM notice_batch_plan WHERE plan_id = ?", this.volumePlan)).isZero();
        assertThat(count("SELECT count(*) FROM pending_notice WHERE plan_id = ?", this.volumePlan)).isZero();
    }

    @Test
    @Order(4)
    void aDatabaseThatIsNotAVolumeOneIsLeftUntouched() {
        var url = this.jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getURL());
        this.jdbc.execute("CREATE DATABASE " + GUARDED_DATABASE);
        try {
            var dataSource = new DriverManagerDataSource(url.replace("/notifications_volume", "/" + GUARDED_DATABASE),
                    "test", "test");
            var guarded = new JdbcTemplate(dataSource);

            new VolumeNotificationsSeeder(guarded, new VolumeNotificationsStore(new NamedParameterJdbcTemplate(
                    guarded)), new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                    properties(STARTUP), Clock.fixed(STARTUP, ZoneOffset.UTC)).run(null);

            assertThat(guarded.queryForObject("SELECT current_database()", String.class)).isEqualTo(GUARDED_DATABASE);
            assertThat(guarded.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
                    String.class)).as("not even the control table").isEmpty();
        } finally {
            this.jdbc.execute("DROP DATABASE IF EXISTS " + GUARDED_DATABASE);
        }
    }

    private void insertAlert(UUID id, UUID userId) {
        this.jdbc.update("INSERT INTO saved_alert (id, user_id, name, latitude, longitude, radius_meters, created_at) "
                + "VALUES (?, ?, 'Made by hand', 40.4, -3.7, 2000, now())", id, userId);
        this.jdbc.update("INSERT INTO saved_alert_day (alert_id, day_of_week) VALUES (?, 'MONDAY')", id);
    }

    private void insertSentNotice(UUID userId, UUID planId) {
        this.jdbc.update("INSERT INTO sent_notice (user_id, plan_id, sent_at) VALUES (?, ?, now())", userId, planId);
    }

    private void insertBatch(UUID planId) {
        this.jdbc.update("INSERT INTO notice_batch_plan (plan_id, organizer_id, activity, title, place_name, latitude, "
                + "longitude, starts_at, free_spots, ranking, next_batch, next_batch_at) VALUES (?, ?, 'PADEL', "
                + "'Made by hand', 'Somewhere', 40.4, -3.7, now(), 2, 'distance', 1, now())", planId, this.outsider);
        this.jdbc.update("INSERT INTO pending_notice (plan_id, user_id, position, score) VALUES (?, ?, 0, 1.0)",
                planId, this.outsider);
    }
}
