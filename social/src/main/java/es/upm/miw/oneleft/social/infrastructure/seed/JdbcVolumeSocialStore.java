package es.upm.miw.oneleft.social.infrastructure.seed;

import es.upm.miw.oneleft.social.domain.model.Activity;
import es.upm.miw.oneleft.social.domain.model.Follow;
import es.upm.miw.oneleft.social.domain.model.Person;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The volume seed in PostgreSQL with plain JDBC: arrays of ids for the deletions and batches for the insertions, so
 * that the cost does not grow with one query per row. It runs inside the transaction of the seed.
 */
@Component
@Profile(VolumeSocialSeeder.PROFILE)
class JdbcVolumeSocialStore implements VolumeSocialStore {

    private static final int BATCH_SIZE = 500;

    private static final String CREATE_STATE = """
            CREATE TABLE IF NOT EXISTS volume_seed_state (
                service    text PRIMARY KEY,
                anchor     timestamp with time zone NOT NULL,
                world_hash text NOT NULL,
                applied_at timestamp with time zone NOT NULL
            )""";
    private static final String LOCK_STATE =
            "SELECT anchor, world_hash FROM volume_seed_state WHERE service = ? FOR UPDATE";
    private static final String SAVE_STATE = """
            INSERT INTO volume_seed_state (service, anchor, world_hash, applied_at) VALUES (?, ?, ?, now())
            ON CONFLICT (service) DO UPDATE SET anchor = EXCLUDED.anchor, world_hash = EXCLUDED.world_hash,
                applied_at = now()""";
    private static final String COUNT_OUTSIDERS = """
            SELECT count(*), count(DISTINCT person_id) FROM (
                SELECT actor_id AS person_id FROM activity WHERE plan_id = ANY(?) AND actor_id <> ALL(?)
                UNION ALL
                SELECT user_id FROM hidden_plan WHERE plan_id = ANY(?) AND user_id <> ALL(?)) AS outside""";
    private static final String DELETE_ACTIVITY = "DELETE FROM activity WHERE plan_id = ANY(?)";
    private static final String DELETE_HIDDEN_PLANS = "DELETE FROM hidden_plan WHERE plan_id = ANY(?)";
    private static final String DELETE_FOLLOWS = """
            DELETE FROM follow AS f USING unnest(?, ?) AS k(follower_id, followee_id)
            WHERE f.follower_id = k.follower_id AND f.followee_id = k.followee_id""";
    private static final String UPSERT_PERSON = """
            INSERT INTO person (user_id, name, visibility, feed_audience) VALUES (?, ?, ?, ?)
            ON CONFLICT (user_id) DO UPDATE SET name = EXCLUDED.name, visibility = EXCLUDED.visibility,
                feed_audience = EXCLUDED.feed_audience""";
    private static final String INSERT_FOLLOW = """
            INSERT INTO follow (follower_id, followee_id, status, requested_at, accepted_at)
            VALUES (?, ?, ?, ?, ?)""";
    private static final String INSERT_HIDDEN_PLAN =
            "INSERT INTO hidden_plan (user_id, plan_id, hidden_at) VALUES (?, ?, ?)";
    private static final String INSERT_ACTIVITY = """
            INSERT INTO activity (actor_id, type, plan_id, plan_title, plan_activity, starts_at, occurred_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)""";

    private final JdbcOperations jdbc;

    JdbcVolumeSocialStore(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String currentDatabase() {
        return jdbc.queryForObject("SELECT current_database()", String.class);
    }

    @Override
    public Optional<AppliedAnchor> lockAppliedAnchor() {
        jdbc.execute(CREATE_STATE);
        var applied = jdbc.query(LOCK_STATE, (rs, row) -> new AppliedAnchor(
                rs.getObject(1, OffsetDateTime.class).toInstant(), rs.getString(2)), VolumeSocialFile.SERVICE);
        return applied.stream().findFirst();
    }

    @Override
    public Deletion deleteVolumeRows(VolumeSocialData data) {
        var outsiders = jdbc.query(COUNT_OUTSIDERS,
                uuidArrays(data.plans(), data.persons(), data.plans(), data.persons()),
                rs -> rs.next() ? new int[]{rs.getInt(1), rs.getInt(2)} : new int[]{0, 0});
        var rows = jdbc.update(DELETE_ACTIVITY, uuidArrays(data.plans()))
                + jdbc.update(DELETE_HIDDEN_PLANS, uuidArrays(data.plans()))
                + jdbc.update(DELETE_FOLLOWS, uuidArrays(
                data.follows().stream().map(VolumeSocialData.FollowRecord::followerId).toList(),
                data.follows().stream().map(VolumeSocialData.FollowRecord::followeeId).toList()));
        return new Deletion(rows, outsiders[0], outsiders[1]);
    }

    @Override
    public int insert(VolumeSocialWorld world) {
        jdbc.batchUpdate(UPSERT_PERSON, world.people(), BATCH_SIZE, JdbcVolumeSocialStore::setPerson);
        jdbc.batchUpdate(INSERT_FOLLOW, world.follows(), BATCH_SIZE, JdbcVolumeSocialStore::setFollow);
        jdbc.batchUpdate(INSERT_HIDDEN_PLAN, world.hiddenPlans(), BATCH_SIZE, JdbcVolumeSocialStore::setHiddenPlan);
        jdbc.batchUpdate(INSERT_ACTIVITY, world.activities(), BATCH_SIZE, JdbcVolumeSocialStore::setActivity);
        return world.size();
    }

    @Override
    public void saveAppliedAnchor(Instant anchor, String worldHash) {
        jdbc.update(SAVE_STATE, VolumeSocialFile.SERVICE, timestamp(anchor), worldHash);
    }

    @SafeVarargs
    private static PreparedStatementSetter uuidArrays(List<UUID>... arrays) {
        return statement -> {
            for (var index = 0; index < arrays.length; index++) {
                statement.setArray(index + 1,
                        statement.getConnection().createArrayOf("uuid", arrays[index].toArray()));
            }
        };
    }

    private static void setPerson(PreparedStatement statement, Person person) throws SQLException {
        statement.setObject(1, person.userId());
        statement.setString(2, person.name());
        statement.setString(3, person.visibility().name());
        statement.setString(4, person.feedAudience().name());
    }

    private static void setFollow(PreparedStatement statement, Follow follow) throws SQLException {
        statement.setObject(1, follow.followerId());
        statement.setObject(2, follow.followeeId());
        statement.setString(3, follow.status().name());
        statement.setObject(4, timestamp(follow.requestedAt()));
        if (follow.acceptedAt() == null) {
            statement.setNull(5, Types.TIMESTAMP_WITH_TIMEZONE);
        } else {
            statement.setObject(5, timestamp(follow.acceptedAt()));
        }
    }

    private static void setHiddenPlan(PreparedStatement statement, VolumeSocialWorld.HiddenPlan hidden)
            throws SQLException {
        statement.setObject(1, hidden.userId());
        statement.setObject(2, hidden.planId());
        statement.setObject(3, timestamp(hidden.hiddenAt()));
    }

    private static void setActivity(PreparedStatement statement, Activity activity) throws SQLException {
        statement.setObject(1, activity.actorId());
        statement.setString(2, activity.type().name());
        statement.setObject(3, activity.planId());
        statement.setString(4, activity.planTitle());
        statement.setString(5, activity.planActivity());
        statement.setObject(6, timestamp(activity.startsAt()));
        statement.setObject(7, timestamp(activity.occurredAt()));
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
