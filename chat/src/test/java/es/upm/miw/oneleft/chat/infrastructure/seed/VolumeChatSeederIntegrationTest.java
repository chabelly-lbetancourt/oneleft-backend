package es.upm.miw.oneleft.chat.infrastructure.seed;

import es.upm.miw.oneleft.chat.TestcontainersConfiguration;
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
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The volume seed of the chat against a real PostgreSQL whose database is {@code chat_volume}: it runs at start-up
 * with the anchor of now, a restart with the same anchor writes nothing, a later anchor writes the same messages
 * relative to it, a message in a plan that is not of the volume survives while one of a person outside the volume in
 * a volume plan goes with the plan, and a database that is not a volume one is left untouched. Everything the test
 * writes, the seed included, is deleted at the end. Testcontainers: it runs in the CI.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///chat_volume",
        "logging.level.es.upm.miw.oneleft.chat.infrastructure.seed=INFO"})
@ActiveProfiles("seed-volume")
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class VolumeChatSeederIntegrationTest {

    private static final Instant STARTUP = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final ChatVolume VOLUME = committedVolume();
    private static final String GUARDED_DATABASE = "chat_guard";

    private static final String MESSAGES = """
            SELECT id || ' ' || plan_id || ' ' || author_id || ' ' || author_name || ' ' || text || ' '
                || (extract(epoch FROM sent_at)::bigint - ?) || ' ' || (extract(epoch FROM plan_ends_at)::bigint - ?)
            FROM chat_message WHERE plan_id = ANY(?::uuid[]) ORDER BY 1""";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private VolumeChatStore store;

    @Autowired
    private TransactionOperations transactions;

    private final UUID outsider = UUID.randomUUID();
    private final UUID handMadePlan = UUID.randomUUID();
    private final UUID volumePlan = VOLUME.plans().getFirst();
    private final UUID handMadeInVolumePlan = UUID.randomUUID();
    private final UUID handMadeInOwnPlan = UUID.randomUUID();

    @DynamicPropertySource
    static void anchor(DynamicPropertyRegistry registry) {
        registry.add("oneleft.seed.volume.anchor", STARTUP::toString);
    }

    private static ChatVolume committedVolume() {
        try {
            return VolumeChatFile.read(new ClassPathResource(VolumeChatSeeder.RESOURCE).getContentAsByteArray());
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
        new VolumeChatSeeder(this.jdbc, this.store, this.transactions, properties(anchor),
                Clock.fixed(anchor, ZoneOffset.UTC)).run(null);
    }

    private Instant appliedAnchor() {
        return this.jdbc.queryForObject("SELECT anchor FROM volume_seed_state WHERE service = 'chat'",
                OffsetDateTime.class).toInstant();
    }

    private OffsetDateTime appliedAt() {
        return this.jdbc.queryForObject("SELECT applied_at FROM volume_seed_state WHERE service = 'chat'",
                OffsetDateTime.class);
    }

    /** The messages of the volume plans, with their times relative to the anchor. */
    private List<String> volumeMessages(Instant anchor) {
        var epoch = anchor.getEpochSecond();
        return this.jdbc.queryForList(MESSAGES, String.class, epoch, epoch, array(VOLUME.plans()));
    }

    private int count(String sql, Object... args) {
        return this.jdbc.queryForObject(sql, Integer.class, args);
    }

    private void insertMessage(UUID id, UUID planId, UUID authorId) {
        this.jdbc.update("INSERT INTO chat_message (id, plan_id, author_id, author_name, text, sent_at, plan_ends_at) "
                + "VALUES (?, ?, ?, 'Made by hand', 'hola', now(), now() + interval '3 hours')", id, planId, authorId);
    }

    @AfterEach
    void deleteTheRowsMadeByHand() {
        this.jdbc.update("DELETE FROM chat_message WHERE id IN (?, ?)", this.handMadeInVolumePlan,
                this.handMadeInOwnPlan);
    }

    @AfterAll
    void deleteTheVolume() {
        this.jdbc.update("DELETE FROM chat_message WHERE plan_id = ANY(?::uuid[])", array(VOLUME.plans()));
        this.jdbc.execute("DROP TABLE IF EXISTS volume_seed_state");
    }

    @Test
    @Order(1)
    void theStartUpWritesTheFileAndItsAnchor() {
        assertThat(volumeMessages(STARTUP)).hasSize(VOLUME.messages().size());
        assertThat(appliedAnchor()).isEqualTo(STARTUP);
        assertThat(this.jdbc.queryForObject("SELECT world_hash FROM volume_seed_state WHERE service = 'chat'",
                String.class)).isEqualTo(VOLUME.worldHash());
        var first = VOLUME.messages().getFirst();
        assertThat(this.jdbc.queryForObject("SELECT sent_at FROM chat_message WHERE id = ?", OffsetDateTime.class,
                first.id()).toInstant()).isEqualTo(STARTUP.plusSeconds(first.sentAtSec()));
    }

    @Test
    @Order(2)
    void aRestartWithTheSameAnchorWritesNothing() {
        var anchor = appliedAnchor();
        var appliedAt = appliedAt();
        var before = volumeMessages(anchor);
        var first = VOLUME.messages().getFirst();
        this.jdbc.update("UPDATE chat_message SET text = 'edited' WHERE id = ?", first.id());

        seed(anchor);

        assertThat(appliedAt()).isEqualTo(appliedAt);
        assertThat(this.jdbc.queryForObject("SELECT text FROM chat_message WHERE id = ?", String.class, first.id()))
                .as("a change made after the seed is kept").isEqualTo("edited");
        this.jdbc.update("UPDATE chat_message SET text = ? WHERE id = ?", first.text(), first.id());
        assertThat(volumeMessages(anchor)).isEqualTo(before);
    }

    @Test
    @Order(3)
    void aLaterAnchorWritesTheSameMessagesAndKeepsTheOnesOfOtherPlans() {
        var previous = appliedAnchor();
        var before = volumeMessages(previous);
        insertMessage(this.handMadeInVolumePlan, this.volumePlan, this.outsider);
        insertMessage(this.handMadeInOwnPlan, this.handMadePlan, VOLUME.persons().getFirst());
        var later = previous.plusSeconds(60);

        seed(later);

        assertThat(appliedAnchor()).isEqualTo(later);
        assertThat(volumeMessages(later)).isEqualTo(before);
        assertThat(count("SELECT count(*) FROM chat_message WHERE id = ?", this.handMadeInOwnPlan))
                .as("a message of a person of the volume in a plan made by hand").isOne();
        assertThat(count("SELECT count(*) FROM chat_message WHERE id = ?", this.handMadeInVolumePlan))
                .as("a message of a person outside the volume goes with the volume plan").isZero();
    }

    @Test
    @Order(4)
    void aDatabaseThatIsNotAVolumeOneIsLeftUntouched() {
        var url = this.jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getURL());
        this.jdbc.execute("CREATE DATABASE " + GUARDED_DATABASE);
        try {
            var dataSource = new DriverManagerDataSource(url.replace("/chat_volume", "/" + GUARDED_DATABASE),
                    "test", "test");
            var guarded = new JdbcTemplate(dataSource);

            new VolumeChatSeeder(guarded, new VolumeChatStore(new NamedParameterJdbcTemplate(guarded)),
                    new TransactionTemplate(new DataSourceTransactionManager(dataSource)), properties(STARTUP),
                    Clock.fixed(STARTUP, ZoneOffset.UTC)).run(null);

            assertThat(guarded.queryForObject("SELECT current_database()", String.class)).isEqualTo(GUARDED_DATABASE);
            assertThat(guarded.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'",
                    String.class)).as("not even the control table").isEmpty();
        } finally {
            this.jdbc.execute("DROP DATABASE IF EXISTS " + GUARDED_DATABASE);
        }
    }
}
