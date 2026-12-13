package es.upm.miw.oneleft.plans.infrastructure.seed;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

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
 * The volume seed of plans against a real PostGIS whose database is {@code plans_volume}: it runs at start-up with the
 * anchor of now, a restart with the same anchor writes nothing, a later anchor writes the same rows relative to it,
 * what was made by hand outside the file survives (except the rows of other people inside a plan of the volume), and
 * a database that is not a volume one is left untouched. Everything the test writes, the seed included, is deleted at
 * the end. Testcontainers: it runs in the CI.
 */
@SpringBootTest(properties = {"oneleft.plans.lifecycle.enabled=false",
        "logging.level.es.upm.miw.oneleft.plans.infrastructure.seed=INFO"})
@ActiveProfiles("seed-volume")
@Import(VolumeContainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VolumePlansSeederIntegrationTest {

    private static final Instant STARTUP = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final PlansVolume VOLUME = committedVolume();
    private static final String GUARDED_DATABASE = "plans_guard";

    /** Each plan of the volume, with its times in seconds from the anchor. */
    private static final String PLANS = """
            SELECT id || ' ' || status || ' ' || spots || ' ' || occupied || ' ' || title || ' '
                || round(ST_Y(location)::numeric, 6) || ' ' || round(ST_X(location)::numeric, 6) || ' '
                || (extract(epoch FROM starts_at)::bigint - ?) || ' ' || (extract(epoch FROM published_at)::bigint - ?)
                || ' ' || coalesce((extract(epoch FROM reminded_at)::bigint - ?)::text, '-') || ' '
                || coalesce((extract(epoch FROM attendance_closed_at)::bigint - ?)::text, '-') || ' '
                || coalesce((extract(epoch FROM confirmed_at)::bigint - ?)::text, '-')
            FROM plan WHERE id = ANY(?::uuid[]) ORDER BY 1""";
    /** Each person in a plan of the volume, with the time they joined, asked, arrived or checked in. */
    private static final String PEOPLE = """
            SELECT 'participant ' || plan_id || ' ' || user_id || ' ' || (extract(epoch FROM joined_at)::bigint - ?)
            FROM plan_participant WHERE plan_id = ANY(?::uuid[])
            UNION ALL SELECT 'waiting ' || plan_id || ' ' || user_id || ' ' || priority || ' '
                || (extract(epoch FROM joined_at)::bigint - ?) FROM plan_waitlist WHERE plan_id = ANY(?::uuid[])
            UNION ALL SELECT 'request ' || plan_id || ' ' || user_id || ' ' || status || ' '
                || (extract(epoch FROM requested_at)::bigint - ?) FROM plan_join_request WHERE plan_id = ANY(?::uuid[])
            UNION ALL SELECT 'check-in ' || plan_id || ' ' || user_id || ' '
                || (extract(epoch FROM checked_in_at)::bigint - ?) FROM plan_check_in WHERE plan_id = ANY(?::uuid[])
            UNION ALL SELECT 'material ' || plan_id || ' ' || id || ' ' || item_order || ' '
                || coalesce(brought_by::text, '-') FROM plan_material WHERE plan_id = ANY(?::uuid[])
            ORDER BY 1""";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private VolumePlansStore store;

    @Autowired
    private TransactionOperations transactions;

    @Autowired
    private PostgreSQLContainer postgis;

    private final UUID outsider = UUID.randomUUID();
    private final UUID handMadePlan = UUID.randomUUID();
    private final UUID volumePlan = VOLUME.plans().getFirst();
    private final UUID organizer = VOLUME.persons().getFirst();
    private final UUID participant = VOLUME.persons().get(1);
    private final UUID personWithoutFreeMode = VOLUME.persons().stream()
            .filter(person -> !VOLUME.availabilityUsers().contains(person)).findFirst().orElseThrow();

    @DynamicPropertySource
    static void anchor(DynamicPropertyRegistry registry) {
        registry.add("oneleft.seed.volume.anchor", STARTUP::toString);
    }

    private static PlansVolume committedVolume() {
        try {
            return VolumePlansFile.read(new ClassPathResource(VolumePlansSeeder.RESOURCE).getContentAsByteArray(),
                    STARTUP);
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
        new VolumePlansSeeder(this.jdbc, this.store, this.transactions, properties(anchor),
                Clock.fixed(anchor, ZoneOffset.UTC)).run(null);
    }

    private Instant appliedAnchor() {
        return this.jdbc.queryForObject("SELECT anchor FROM volume_seed_state WHERE service = 'plans'",
                OffsetDateTime.class).toInstant();
    }

    private OffsetDateTime appliedAt() {
        return this.jdbc.queryForObject("SELECT applied_at FROM volume_seed_state WHERE service = 'plans'",
                OffsetDateTime.class);
    }

    /** The rows of the volume, with their times relative to the anchor. */
    private Map<String, List<String>> volumeRows(Instant anchor) {
        var epoch = anchor.getEpochSecond();
        var plans = array(VOLUME.plans());
        return Map.of(
                "plan", this.jdbc.queryForList(PLANS, String.class, epoch, epoch, epoch, epoch, epoch, plans),
                "people", this.jdbc.queryForList(PEOPLE, String.class, epoch, plans, epoch, plans, epoch, plans,
                        epoch, plans, plans),
                "availability", this.jdbc.queryForList("""
                        SELECT user_id || ' ' || latitude || ' ' || longitude || ' '
                            || (extract(epoch FROM until)::bigint - ?) || ' '
                            || (extract(epoch FROM created_at)::bigint - ?)
                        FROM availability WHERE user_id = ANY(?::uuid[]) ORDER BY 1""", String.class, epoch, epoch,
                        array(VOLUME.availabilityUsers())));
    }

    private int count(String sql, Object... args) {
        return this.jdbc.queryForObject(sql, Integer.class, args);
    }

    private int countOfVolumePlans(String table) {
        return count("SELECT count(*) FROM %s WHERE plan_id = ANY(?::uuid[])".formatted(table),
                array(VOLUME.plans()));
    }

    @AfterEach
    void deleteTheRowsMadeByHand() {
        this.jdbc.update("DELETE FROM plan WHERE id = ?", this.handMadePlan);
        this.jdbc.update("DELETE FROM plan_participant WHERE user_id = ?", this.outsider);
        this.jdbc.update("DELETE FROM availability WHERE user_id = ?", this.personWithoutFreeMode);
    }

    @AfterAll
    void deleteTheVolume() {
        this.jdbc.update("DELETE FROM plan WHERE id = ANY(?::uuid[])", array(VOLUME.plans()));
        this.jdbc.update("DELETE FROM availability WHERE user_id = ANY(?::uuid[])",
                array(VOLUME.availabilityUsers()));
        this.jdbc.execute("DROP TABLE IF EXISTS volume_seed_state");
    }

    @Test
    @Order(1)
    void theStartUpWritesTheFileAndItsAnchor() {
        assertThat(count("SELECT count(*) FROM plan WHERE id = ANY(?::uuid[])", array(VOLUME.plans())))
                .isEqualTo(500);
        assertThat(countOfVolumePlans("plan_participant")).isEqualTo(VolumePlansRows.participants(VOLUME).size());
        assertThat(countOfVolumePlans("plan_waitlist")).isEqualTo(VolumePlansRows.waitlist(VOLUME).size());
        assertThat(countOfVolumePlans("plan_join_request")).isEqualTo(VolumePlansRows.requests(VOLUME).size());
        assertThat(countOfVolumePlans("plan_arrival")).isEqualTo(VolumePlansRows.arrivals(VOLUME).size());
        assertThat(countOfVolumePlans("plan_check_in")).isEqualTo(VolumePlansRows.checkIns(VOLUME).size());
        assertThat(countOfVolumePlans("plan_material")).isEqualTo(VolumePlansRows.material(VOLUME).size());
        assertThat(countOfVolumePlans("plan_accessibility")).isEqualTo(VolumePlansRows.accessibility(VOLUME).size());
        assertThat(count("SELECT count(*) FROM availability_interest WHERE user_id = ANY(?::uuid[])",
                array(VOLUME.availabilityUsers()))).isEqualTo(VolumePlansRows.interests(VOLUME).size());
        assertThat(appliedAnchor()).isEqualTo(STARTUP);
        assertThat(this.jdbc.queryForObject("SELECT world_hash FROM volume_seed_state WHERE service = 'plans'",
                String.class)).isEqualTo(VOLUME.worldHash());
    }

    @Test
    @Order(2)
    void everyHeldPlanHasItsAttendanceClosedAndAValidLocation() {
        var plans = array(VOLUME.plans());

        assertThat(count("""
                SELECT count(*) FROM plan WHERE id = ANY(?::uuid[]) AND status <> 'CANCELLED'
                    AND starts_at + interval '30 minutes' <= ? AND attendance_closed_at IS NULL""", plans,
                OffsetDateTime.ofInstant(STARTUP, ZoneOffset.UTC))).isZero();
        assertThat(count("""
                SELECT count(*) FROM plan WHERE id = ANY(?::uuid[]) AND ST_IsValid(location) AND ST_SRID(location) = 4326
                    AND ST_Y(location) BETWEEN 40 AND 41 AND ST_X(location) BETWEEN -4.5 AND -3""", plans))
                .as("around Madrid, latitude and longitude in their place").isEqualTo(500);
    }

    @Test
    @Order(3)
    void aRestartWithTheSameAnchorWritesNothing() {
        var anchor = appliedAnchor();
        var appliedAt = appliedAt();
        var before = volumeRows(anchor);
        var title = this.jdbc.queryForObject("SELECT title FROM plan WHERE id = ?", String.class, this.volumePlan);
        this.jdbc.update("UPDATE plan SET title = 'Changed after the seed' WHERE id = ?", this.volumePlan);

        seed(anchor);

        assertThat(appliedAt()).isEqualTo(appliedAt);
        assertThat(this.jdbc.queryForObject("SELECT title FROM plan WHERE id = ?", String.class, this.volumePlan))
                .as("a change made after the seed is kept").isEqualTo("Changed after the seed");
        this.jdbc.update("UPDATE plan SET title = ? WHERE id = ?", title, this.volumePlan);
        assertThat(volumeRows(anchor)).isEqualTo(before);
    }

    @Test
    @Order(4)
    void aLaterAnchorWritesTheSameRowsAndKeepsWhatWasMadeByHand() {
        var previous = appliedAnchor();
        var before = volumeRows(previous);
        insertHandMadePlan();
        this.jdbc.update("INSERT INTO plan_participant (plan_id, user_id, name, joined_at) VALUES (?, ?, 'Outsider', "
                + "now())", this.volumePlan, this.outsider);
        this.jdbc.update("INSERT INTO availability (user_id, latitude, longitude, location, until, created_at) "
                + "VALUES (?, 40.4, -3.7, ST_SetSRID(ST_MakePoint(-3.7, 40.4), 4326), now() + interval '1 hour', "
                + "now())", this.personWithoutFreeMode);
        var later = previous.plusSeconds(60);

        seed(later);

        assertThat(appliedAnchor()).isEqualTo(later);
        assertThat(volumeRows(later)).isEqualTo(before);
        assertThat(count("SELECT count(*) FROM plan WHERE id = ?", this.handMadePlan))
                .as("a plan made by hand by a person of the volume").isOne();
        assertThat(count("SELECT count(*) FROM plan_participant WHERE plan_id = ?", this.handMadePlan))
                .as("and a person of the volume who joined it").isOne();
        assertThat(count("SELECT count(*) FROM availability WHERE user_id = ?", this.personWithoutFreeMode))
                .as("a free mode the file does not bring").isOne();
        assertThat(count("SELECT count(*) FROM plan_participant WHERE user_id = ?", this.outsider))
                .as("the rows of other people inside a plan of the volume go with it").isZero();
    }

    @Test
    @Order(5)
    void aDatabaseThatIsNotAVolumeOneIsLeftUntouched() {
        this.jdbc.execute("CREATE DATABASE " + GUARDED_DATABASE);
        try {
            var dataSource = new DriverManagerDataSource(this.postgis.getJdbcUrl()
                    .replace("/" + VolumeContainersConfiguration.DATABASE, "/" + GUARDED_DATABASE),
                    this.postgis.getUsername(), this.postgis.getPassword());
            var guarded = new JdbcTemplate(dataSource);

            new VolumePlansSeeder(guarded, new VolumePlansStore(new NamedParameterJdbcTemplate(guarded)),
                    new TransactionTemplate(new DataSourceTransactionManager(dataSource)), properties(STARTUP),
                    Clock.fixed(STARTUP, ZoneOffset.UTC)).run(null);

            assertThat(guarded.queryForObject("SELECT current_database()", String.class)).isEqualTo(GUARDED_DATABASE);
            assertThat(guarded.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
                    String.class)).as("not even the control table").isEmpty();
        } finally {
            this.jdbc.execute("DROP DATABASE IF EXISTS " + GUARDED_DATABASE);
        }
    }

    private void insertHandMadePlan() {
        this.jdbc.update("""
                INSERT INTO plan (id, organizer_id, organizer_name, activity, title, meeting_point, location, starts_at,
                    spots, occupied, status, published_at)
                VALUES (?, ?, 'Made by hand', 'PADEL', 'Plan made by hand', 'Somewhere',
                    ST_SetSRID(ST_MakePoint(-3.7, 40.4), 4326), now() + interval '2 hours', 2, 1, 'OPEN', now())""",
                this.handMadePlan, this.organizer);
        this.jdbc.update("INSERT INTO plan_participant (plan_id, user_id, name, joined_at) VALUES (?, ?, 'Volume', "
                + "now())", this.handMadePlan, this.participant);
    }
}
