package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.TestcontainersConfiguration;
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
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The volume seed of the social service against a real PostgreSQL whose database is {@code social_volume}: it runs at
 * start-up with the anchor of now, a restart with the same anchor writes nothing, a later anchor writes the same rows
 * relative to it, the rows made by hand outside the file survive (except those hanging from a plan of the volume), and
 * a database that is not a volume one is left untouched. Everything the test writes, the seed included, is deleted at
 * the end.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///social_volume",
        "logging.level.es.upm.miw.oneleft.social.infrastructure.seed=INFO"})
@ActiveProfiles("seed-volume")
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VolumeSocialSeederIntegrationTest {

    private static final Instant STARTUP = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final VolumeSocialData DATA = VolumeSocialFile.load();
    private static final String GUARDED_DATABASE = "social_guard";

    private static final String PEOPLE = """
            SELECT user_id || ' ' || name || ' ' || visibility || ' ' || feed_audience FROM person
            WHERE user_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String FOLLOWS = """
            SELECT f.follower_id || ' ' || f.followee_id || ' ' || f.status || ' '
                || (extract(epoch FROM f.requested_at)::bigint - ?) || ' '
                || coalesce((extract(epoch FROM f.accepted_at)::bigint - ?)::text, '-')
            FROM follow f JOIN unnest(?::uuid[], ?::uuid[]) AS k(follower_id, followee_id)
                ON f.follower_id = k.follower_id AND f.followee_id = k.followee_id ORDER BY 1""";
    private static final String HIDDEN_PLANS = """
            SELECT user_id || ' ' || plan_id || ' ' || (extract(epoch FROM hidden_at)::bigint - ?) FROM hidden_plan
            WHERE plan_id = ANY(?::uuid[]) ORDER BY 1""";
    private static final String ACTIVITIES = """
            SELECT actor_id || ' ' || type || ' ' || plan_id || ' ' || plan_title || ' ' || plan_activity || ' '
                || (extract(epoch FROM starts_at)::bigint - ?) || ' ' || (extract(epoch FROM occurred_at)::bigint - ?)
            FROM activity WHERE plan_id = ANY(?::uuid[]) ORDER BY 1""";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private VolumeSocialStore store;

    @Autowired
    private TransactionOperations transactions;

    private final UUID outsider = UUID.randomUUID();
    private final UUID handMadePlan = UUID.randomUUID();
    private final UUID handMadeFollower = DATA.persons().getFirst();
    private final UUID handMadeFollowee = followeeNotInTheFile(handMadeFollower);

    @DynamicPropertySource
    static void anchor(DynamicPropertyRegistry registry) {
        registry.add("oneleft.seed.volume.anchor", STARTUP::toString);
    }

    private static UUID followeeNotInTheFile(UUID follower) {
        var followed = DATA.follows().stream().filter(follow -> follow.followerId().equals(follower))
                .map(VolumeSocialData.FollowRecord::followeeId).collect(Collectors.toSet());
        return DATA.persons().stream().filter(person -> !person.equals(follower) && !followed.contains(person))
                .findFirst().orElseThrow();
    }

    private static String array(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }

    private void seed(Instant anchor) {
        var properties = new VolumeSeedProperties(anchor.toString(), Duration.ofMinutes(15), Duration.ofMinutes(2));
        new VolumeSocialSeeder(store, transactions, properties, Clock.fixed(anchor, ZoneOffset.UTC)).run(null);
    }

    private Instant appliedAnchor() {
        return jdbc.queryForObject("SELECT anchor FROM volume_seed_state WHERE service = 'social'",
                OffsetDateTime.class).toInstant();
    }

    /** The rows of the file, with their times relative to the anchor. */
    private Map<String, List<String>> volumeRows(Instant anchor) {
        var epoch = anchor.getEpochSecond();
        var followers = DATA.follows().stream().map(VolumeSocialData.FollowRecord::followerId).toList();
        var followees = DATA.follows().stream().map(VolumeSocialData.FollowRecord::followeeId).toList();
        return Map.of(
                "person", jdbc.queryForList(PEOPLE, String.class, array(DATA.persons())),
                "follow", jdbc.queryForList(FOLLOWS, String.class, epoch, epoch, array(followers), array(followees)),
                "hidden_plan", jdbc.queryForList(HIDDEN_PLANS, String.class, epoch, array(DATA.plans())),
                "activity", jdbc.queryForList(ACTIVITIES, String.class, epoch, epoch, array(DATA.plans())));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @AfterEach
    void deleteTheRowsMadeByHand() {
        jdbc.update("DELETE FROM activity WHERE actor_id = ? OR plan_id = ?", outsider, handMadePlan);
        jdbc.update("DELETE FROM hidden_plan WHERE user_id = ?", outsider);
        jdbc.update("DELETE FROM follow WHERE follower_id = ? AND followee_id = ?", handMadeFollower,
                handMadeFollowee);
        jdbc.update("DELETE FROM person WHERE user_id = ?", outsider);
    }

    @AfterAll
    void deleteTheVolume() {
        jdbc.update("DELETE FROM activity WHERE plan_id = ANY(?::uuid[])", array(DATA.plans()));
        jdbc.update("DELETE FROM hidden_plan WHERE plan_id = ANY(?::uuid[])", array(DATA.plans()));
        jdbc.update("DELETE FROM person WHERE user_id = ANY(?::uuid[])", array(DATA.persons()));
        jdbc.execute("DROP TABLE IF EXISTS volume_seed_state");
    }

    @Test
    @Order(1)
    void theStartUpWritesTheFileAndItsAnchor() {
        var rows = volumeRows(STARTUP);

        assertThat(rows.get("person")).hasSize(DATA.people().size());
        assertThat(rows.get("follow")).hasSize(DATA.follows().size());
        assertThat(rows.get("hidden_plan")).hasSize(DATA.hiddenPlans().size());
        assertThat(rows.get("activity")).hasSize(DATA.activities().size());
        assertThat(appliedAnchor()).isEqualTo(STARTUP);
        assertThat(jdbc.queryForObject("SELECT world_hash FROM volume_seed_state WHERE service = 'social'",
                String.class)).isEqualTo(DATA.worldHash());
    }

    @Test
    @Order(2)
    void aRestartWithTheSameAnchorWritesNothing() {
        var anchor = appliedAnchor();
        var activityIds = jdbc.queryForList("SELECT id FROM activity ORDER BY id", Long.class);
        var appliedAt = jdbc.queryForObject("SELECT applied_at FROM volume_seed_state", OffsetDateTime.class);

        seed(anchor);

        assertThat(jdbc.queryForList("SELECT id FROM activity ORDER BY id", Long.class)).isEqualTo(activityIds);
        assertThat(jdbc.queryForObject("SELECT applied_at FROM volume_seed_state", OffsetDateTime.class))
                .isEqualTo(appliedAt);
    }

    @Test
    @Order(3)
    void aLaterAnchorWritesTheSameRowsAndKeepsWhatWasMadeByHand() {
        var previous = appliedAnchor();
        var before = volumeRows(previous);
        var volumePlan = DATA.plans().getFirst();
        var volumePerson = DATA.persons().get(1);
        jdbc.update("INSERT INTO person (user_id, name, visibility) VALUES (?, 'Outsider', 'PUBLIC')", outsider);
        jdbc.update("UPDATE person SET name = 'Renamed by hand' WHERE user_id = ?", volumePerson);
        jdbc.update("INSERT INTO follow (follower_id, followee_id, status, requested_at, accepted_at) "
                + "VALUES (?, ?, 'ACCEPTED', now(), now())", handMadeFollower, handMadeFollowee);
        jdbc.update("INSERT INTO hidden_plan (user_id, plan_id, hidden_at) VALUES (?, ?, now())", outsider,
                volumePlan);
        insertActivity(outsider, volumePlan);
        insertActivity(outsider, handMadePlan);
        insertActivity(volumePerson, handMadePlan);
        var later = previous.plusSeconds(60);

        seed(later);

        assertThat(appliedAnchor()).isEqualTo(later);
        assertThat(volumeRows(later)).isEqualTo(before);
        assertThat(count("SELECT count(*) FROM follow WHERE follower_id = ? AND followee_id = ?", handMadeFollower,
                handMadeFollowee)).as("a follow made by hand between people of the volume").isOne();
        assertThat(count("SELECT count(*) FROM activity WHERE plan_id = ?", handMadePlan))
                .as("the activity of a plan made by hand").isEqualTo(2);
        assertThat(count("SELECT count(*) FROM person WHERE user_id = ?", outsider)).isOne();
        assertThat(count("SELECT count(*) FROM activity WHERE actor_id = ? AND plan_id = ?", outsider, volumePlan))
                .as("what someone outside the volume did in a plan of the volume goes with it").isZero();
        assertThat(count("SELECT count(*) FROM hidden_plan WHERE user_id = ?", outsider)).isZero();
    }

    @Test
    @Order(4)
    void aDatabaseThatIsNotAVolumeOneIsLeftUntouched() {
        var url = jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getURL());
        jdbc.execute("CREATE DATABASE " + GUARDED_DATABASE);
        try {
            var dataSource = new DriverManagerDataSource(url.replace("/social_volume", "/" + GUARDED_DATABASE),
                    "test", "test");
            var guarded = new JdbcTemplate(dataSource);
            var properties = new VolumeSeedProperties(STARTUP.toString(), Duration.ofMinutes(15),
                    Duration.ofMinutes(2));

            new VolumeSocialSeeder(new JdbcVolumeSocialStore(guarded),
                    new TransactionTemplate(new DataSourceTransactionManager(dataSource)), properties,
                    Clock.fixed(STARTUP, ZoneOffset.UTC)).run(null);

            assertThat(guarded.queryForObject("SELECT current_database()", String.class)).isEqualTo(GUARDED_DATABASE);
            assertThat(guarded.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
                    String.class)).as("not even the control table").isEmpty();
        } finally {
            jdbc.execute("DROP DATABASE IF EXISTS " + GUARDED_DATABASE);
        }
    }

    private void insertActivity(UUID actor, UUID plan) {
        jdbc.update("INSERT INTO activity (actor_id, type, plan_id, plan_title, plan_activity, starts_at, occurred_at) "
                + "VALUES (?, 'JOINED', ?, 'Made by hand', 'PADEL', now(), now())", actor, plan);
    }
}
