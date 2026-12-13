package es.upm.miw.oneleft.users.infrastructure.seed;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionOperations;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The volume seed against a real {@code users_volume} database (a throwaway container): it runs on startup with the
 * anchor of now, a restart changes nothing, a later anchor generates the same rows again, what is not in the file
 * survives and a database that is not a {@code *_volume} one is refused. Rows created by hand are removed.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///users_volume")
@ActiveProfiles("seed-volume")
class VolumeUsersSeederIntegrationTest {

    private static final Instant ANCHOR = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final String GUARD_DATABASE = "users_guard";
    private static final String PEOPLE_ROWS = """
            SELECT p.user_id, p.display_name, p.bio, p.zone_name, p.zone_latitude, p.zone_longitude, d.gender,
                   (SELECT string_agg(h.activity || ':' || h.level, ',' ORDER BY h.activity)
                    FROM profile_hobby h WHERE h.user_id = p.user_id) AS hobbies
            FROM profile p JOIN demographics d ON d.user_id = p.user_id JOIN consent c ON c.user_id = p.user_id
            WHERE p.user_id IN (:persons) ORDER BY p.user_id""";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private NamedParameterJdbcTemplate named;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcVolumeUsersStore store;

    @Autowired
    private TransactionOperations transactions;

    @Autowired
    private VolumeUsersFileReader reader;

    private final UUID outsider = UUID.randomUUID();

    @DynamicPropertySource
    static void anchor(DynamicPropertyRegistry registry) {
        registry.add("oneleft.seed.volume.anchor", ANCHOR::toString);
    }

    @AfterEach
    void removeWhatWasCreatedByHand() {
        for (var table : List.of("profile", "demographics", "consent", "profile_photo")) {
            this.jdbc.update("DELETE FROM " + table + " WHERE user_id = ?", this.outsider);
        }
        this.jdbc.update("DELETE FROM profile_photo WHERE user_id = ?", VolumeIds.person(7));
        this.jdbc.execute("DROP DATABASE IF EXISTS " + GUARD_DATABASE + " WITH (FORCE)");
    }

    @Test
    void theStartupSeedsTheCountsOfTheFileAndRecordsTheAnchor() {
        var file = this.reader.load();
        var persons = new MapSqlParameterSource("persons", file.persons());
        var hobbies = file.people().stream().mapToInt(person -> person.profile().hobbies().size()).sum();

        assertThat(count("profile", persons)).isEqualTo(50);
        assertThat(count("profile_hobby", persons)).isEqualTo(hobbies);
        assertThat(count("demographics", persons)).isEqualTo(50);
        assertThat(count("consent", persons)).isEqualTo(50);
        assertThat(this.store.lockApplied()).get().extracting(AppliedVolume::worldHash).isEqualTo(file.worldHash());
    }

    @Test
    void aRestartWithTheAppliedAnchorWritesNothing() {
        var applied = this.store.lockApplied().orElseThrow();
        var vol07 = VolumeIds.person(7);
        var name = this.jdbc.queryForObject("SELECT display_name FROM profile WHERE user_id = ?", String.class, vol07);
        this.jdbc.update("UPDATE profile SET display_name = 'Changed in the app' WHERE user_id = ?", vol07);
        try {
            seederAt(applied.anchor(), applied.anchor().plus(Duration.ofDays(1)))
                    .run(new DefaultApplicationArguments());

            assertThat(this.jdbc.queryForObject("SELECT display_name FROM profile WHERE user_id = ?", String.class,
                    vol07)).isEqualTo("Changed in the app");
        } finally {
            this.jdbc.update("UPDATE profile SET display_name = ? WHERE user_id = ?", name, vol07);
        }
    }

    @Test
    void aLaterAnchorGeneratesTheSameRowsAgainAndKeepsWhatIsNotInTheFile() {
        var applied = this.store.lockApplied().orElseThrow().anchor();
        var later = applied.plus(Duration.ofMinutes(1));
        var persons = new MapSqlParameterSource("persons",
                this.reader.load().persons());
        var before = this.named.queryForList(PEOPLE_ROWS, persons);
        createByHand();

        seederAt(later, later).run(new DefaultApplicationArguments());

        assertThat(this.named.queryForList(PEOPLE_ROWS, persons)).isEqualTo(before);
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM profile_hobby WHERE user_id = ? AND activity = 'GYM'",
                Integer.class, VolumeIds.person(7))).isZero();
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM profile WHERE user_id = ?", Integer.class,
                this.outsider)).isOne();
        assertThat(this.jdbc.queryForObject("SELECT count(*) FROM profile_photo WHERE user_id = ?", Integer.class,
                VolumeIds.person(7))).isOne();
        assertThat(this.store.lockApplied()).get().extracting(AppliedVolume::anchor).isEqualTo(later);
    }

    @Test
    void refusesADatabaseThatIsNotAVolumeOne() throws SQLException {
        this.jdbc.execute("CREATE DATABASE " + GUARD_DATABASE);
        var guarded = new NamedParameterJdbcTemplate(otherDatabase(GUARD_DATABASE));
        var seeder = new VolumeUsersSeeder(new JdbcVolumeUsersStore(guarded),
                TransactionOperations.withoutTransaction(),
                new VolumeSeedProperties(Instant.now().toString(), Duration.ofMinutes(15), Duration.ofMinutes(2)),
                Clock.systemUTC(), this.reader);

        seeder.run(new DefaultApplicationArguments());

        assertThat(guarded.getJdbcOperations().queryForObject("SELECT to_regclass('volume_seed_state') IS NULL",
                Boolean.class)).isTrue();
    }

    /** A hobby the file does not have, and rows of a person outside the volume and of a photo, which survive. */
    private void createByHand() {
        this.jdbc.update("INSERT INTO profile_hobby (user_id, activity, level) VALUES (?, 'GYM', 'BEGINNER')",
                VolumeIds.person(7));
        this.jdbc.update("INSERT INTO profile (user_id, display_name) VALUES (?, 'Outsider')", this.outsider);
        this.jdbc.update("INSERT INTO demographics (user_id, birth_date, gender, updated_at) "
                + "VALUES (?, DATE '1990-01-01', 'MAN', now())", this.outsider);
        this.jdbc.update("INSERT INTO consent (user_id, version, accepted_at) VALUES (?, 'v', now())", this.outsider);
        this.jdbc.update("INSERT INTO profile_photo (user_id, object_key, updated_at) VALUES (?, 'by-hand', now())",
                VolumeIds.person(7));
    }

    private VolumeUsersSeeder seederAt(Instant anchor, Instant now) {
        return new VolumeUsersSeeder(this.store, this.transactions,
                new VolumeSeedProperties(anchor.toString(), Duration.ofMinutes(15), Duration.ofMinutes(2)),
                Clock.fixed(now, ZoneOffset.UTC), this.reader);
    }

    private int count(String table, MapSqlParameterSource persons) {
        return this.named.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id IN (:persons)", persons,
                Integer.class);
    }

    /** The same server, another database: the URL of the real connection with the name changed. */
    private DataSource otherDatabase(String name) throws SQLException {
        try (var connection = this.dataSource.getConnection()) {
            var url = connection.getMetaData().getURL().replaceFirst("/users_volume", "/" + name);
            return new DriverManagerDataSource(url, connection.getMetaData().getUserName(), "test");
        }
    }
}
