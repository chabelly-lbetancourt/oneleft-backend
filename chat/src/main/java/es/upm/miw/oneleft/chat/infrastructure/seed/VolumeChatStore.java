package es.upm.miw.oneleft.chat.infrastructure.seed;

import es.upm.miw.oneleft.chat.domain.model.ChatMessage;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * Writes the volume seed with plain JDBC, inside the transaction of the seeder (contract, section 3.2): it deletes the
 * messages of the volume plans only, whoever wrote them, and inserts the messages of the file in one batch.
 */
@Component
@Profile(VolumeChatSeeder.PROFILE)
class VolumeChatStore {

    private static final String INSERT = """
            INSERT INTO chat_message (id, plan_id, author_id, author_name, text, sent_at, plan_ends_at)
            VALUES (:id, :planId, :authorId, :authorName, :text, :sentAt, :planEndsAt)""";

    private final NamedParameterJdbcTemplate jdbc;

    VolumeChatStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The anchor applied to this database, locked until the end of the transaction. */
    Optional<AppliedSeed> lockState() {
        this.jdbc.getJdbcOperations().execute("""
                CREATE TABLE IF NOT EXISTS volume_seed_state (
                    service    text PRIMARY KEY,
                    anchor     timestamp with time zone NOT NULL,
                    world_hash text NOT NULL,
                    applied_at timestamp with time zone NOT NULL
                )""");
        return this.jdbc.query("SELECT anchor, world_hash FROM volume_seed_state WHERE service = :service FOR UPDATE",
                new MapSqlParameterSource("service", VolumeChatSeeder.SERVICE), (rs, row) -> new AppliedSeed(
                        rs.getObject("anchor", OffsetDateTime.class).toInstant(), rs.getString("world_hash")))
                .stream().findFirst();
    }

    void saveState(Instant anchor, String worldHash) {
        this.jdbc.update("""
                INSERT INTO volume_seed_state (service, anchor, world_hash, applied_at)
                VALUES (:service, :anchor, :worldHash, now())
                ON CONFLICT (service) DO UPDATE
                SET anchor = EXCLUDED.anchor, world_hash = EXCLUDED.world_hash, applied_at = now()""",
                new MapSqlParameterSource("service", VolumeChatSeeder.SERVICE).addValue("anchor", utc(anchor))
                        .addValue("worldHash", worldHash));
    }

    /** The messages of the volume plans; the ones of people outside the volume are counted first, for the log. */
    Deletion delete(ChatVolume volume) {
        var params = new MapSqlParameterSource("plans", volume.plans()).addValue("persons", volume.persons());
        var outside = this.jdbc.queryForObject("""
                SELECT count(*) AS row_count, count(DISTINCT author_id) AS people FROM chat_message
                WHERE plan_id IN (:plans) AND author_id NOT IN (:persons)""", params,
                (rs, row) -> new Deletion(0, rs.getInt("row_count"), rs.getInt("people")));
        var rows = this.jdbc.update("DELETE FROM chat_message WHERE plan_id IN (:plans)", params);
        return new Deletion(rows, outside.outsideRows(), outside.outsidePeople());
    }

    /** Inserts every message of the file at this anchor, in one batch; returns how many. */
    int insert(ChatVolume volume, Instant anchor) {
        var rows = volume.messages().stream().map(message -> row(message.at(anchor)))
                .toArray(SqlParameterSource[]::new);
        if (rows.length > 0) {
            this.jdbc.batchUpdate(INSERT, rows);
        }
        return rows.length;
    }

    /** The row of {@code chat_message} of a message, with its instants in UTC. */
    static MapSqlParameterSource row(ChatMessage message) {
        return new MapSqlParameterSource("id", message.id()).addValue("planId", message.planId())
                .addValue("authorId", message.authorId()).addValue("authorName", message.authorName())
                .addValue("text", message.text()).addValue("sentAt", utc(message.sentAt()))
                .addValue("planEndsAt", utc(message.planEndsAt()));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    /** The anchor and the world applied to this database. */
    record AppliedSeed(Instant anchor, String worldHash) {
    }

    /**
     * @param rows          every message deleted
     * @param outsideRows   of them, messages of people outside the volume
     * @param outsidePeople how many people outside the volume wrote them
     */
    record Deletion(int rows, int outsideRows, int outsidePeople) {
    }
}
