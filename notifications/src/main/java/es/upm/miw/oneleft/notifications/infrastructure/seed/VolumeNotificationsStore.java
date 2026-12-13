package es.upm.miw.oneleft.notifications.infrastructure.seed;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes the volume seed with plain JDBC, inside the transaction of the seeder (contract, section 3.2). It deletes
 * only by the stable ids of the file: what hangs from a volume plan goes with it, and of the people of the volume
 * only the preferences, alerts and audience the file brings are replaced.
 */
@Component
@Profile(VolumeNotificationsSeeder.PROFILE)
class VolumeNotificationsStore {

    private static final String SERVICE = VolumeNotificationsSeeder.SERVICE;

    private final NamedParameterJdbcTemplate jdbc;

    VolumeNotificationsStore(NamedParameterJdbcTemplate jdbc) {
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
                new MapSqlParameterSource("service", SERVICE), (rs, row) -> new AppliedSeed(
                        rs.getTimestamp("anchor").toInstant(), rs.getString("world_hash"))).stream().findFirst();
    }

    void saveState(Instant anchor, String worldHash) {
        this.jdbc.update("""
                INSERT INTO volume_seed_state (service, anchor, world_hash, applied_at)
                VALUES (:service, :anchor, :worldHash, now())
                ON CONFLICT (service) DO UPDATE
                SET anchor = EXCLUDED.anchor, world_hash = EXCLUDED.world_hash, applied_at = now()""",
                new MapSqlParameterSource("service", SERVICE).addValue("anchor", Timestamp.from(anchor))
                        .addValue("worldHash", worldHash));
    }

    Deletion delete(NotificationsVolume volume) {
        var outside = outsideRows(volume);
        var rows = deletePlanRows(volume.plans()) + deletePreferences(volume.preferenceUsers())
                + deleteAlerts(volume.alertIds())
                + update("DELETE FROM member_audience WHERE user_id IN (:ids)", volume.persons());
        return new Deletion(rows, outside.rows(), outside.people());
    }

    /** Inserts every row of the file in batches; returns how many rows. */
    int insert(NotificationsVolume volume, Instant anchor) {
        return batch("""
                INSERT INTO notification_preferences (user_id, enabled, latitude, longitude, radius_meters,
                    quiet_start, quiet_end, max_per_day, updated_at)
                VALUES (:userId, :enabled, :latitude, :longitude, :radiusMeters, :quietStart, :quietEnd, :maxPerDay,
                    :updatedAt)""", VolumeNotificationsRows.preferences(volume, anchor))
                + batch("INSERT INTO notification_preference_activity (user_id, activity) VALUES (:userId, :activity)",
                VolumeNotificationsRows.preferenceActivities(volume))
                + batch("""
                INSERT INTO saved_alert (id, user_id, name, level, latitude, longitude, radius_meters, time_from,
                    time_to, created_at)
                VALUES (:id, :userId, :name, :level, :latitude, :longitude, :radiusMeters, :timeFrom, :timeTo,
                    :createdAt)""", VolumeNotificationsRows.alerts(volume, anchor))
                + batch("INSERT INTO saved_alert_activity (alert_id, activity) VALUES (:alertId, :activity)",
                VolumeNotificationsRows.alertActivities(volume))
                + batch("INSERT INTO saved_alert_day (alert_id, day_of_week) VALUES (:alertId, :day)",
                VolumeNotificationsRows.alertDays(volume))
                + batch("""
                INSERT INTO member_audience (user_id, gender, age, updated_at)
                VALUES (:userId, :gender, :age, :updatedAt)""", VolumeNotificationsRows.audiences(volume, anchor));
    }

    /** Notices of the volume plans to people outside the volume, counted before they go with the plans. */
    private Outside outsideRows(NotificationsVolume volume) {
        return this.jdbc.queryForObject("""
                SELECT count(*) AS row_count, count(DISTINCT user_id) AS people
                FROM (SELECT user_id FROM sent_notice WHERE plan_id IN (:plans)
                      UNION ALL
                      SELECT user_id FROM pending_notice WHERE plan_id IN (:plans)) planned
                WHERE user_id NOT IN (:persons)""",
                new MapSqlParameterSource("plans", volume.plans()).addValue("persons", volume.persons()),
                (rs, row) -> new Outside(rs.getInt("row_count"), rs.getInt("people")));
    }

    /** Notices sent and batches pending of the volume plans (the pending notices go in cascade). */
    private int deletePlanRows(List<UUID> plans) {
        return count("SELECT count(*) FROM pending_notice WHERE plan_id IN (:ids)", plans)
                + update("DELETE FROM sent_notice WHERE plan_id IN (:ids)", plans)
                + update("DELETE FROM notice_batch_plan WHERE plan_id IN (:ids)", plans);
    }

    private int deletePreferences(List<UUID> users) {
        return count("SELECT count(*) FROM notification_preference_activity WHERE user_id IN (:ids)", users)
                + update("DELETE FROM notification_preferences WHERE user_id IN (:ids)", users);
    }

    private int deleteAlerts(List<UUID> alertIds) {
        return count("SELECT count(*) FROM saved_alert_activity WHERE alert_id IN (:ids)", alertIds)
                + count("SELECT count(*) FROM saved_alert_day WHERE alert_id IN (:ids)", alertIds)
                + update("DELETE FROM saved_alert WHERE id IN (:ids)", alertIds);
    }

    private int count(String sql, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return 0;
        }
        var count = this.jdbc.queryForObject(sql, new MapSqlParameterSource("ids", ids), Integer.class);
        return count == null ? 0 : count;
    }

    private int update(String sql, Collection<UUID> ids) {
        return ids.isEmpty() ? 0 : this.jdbc.update(sql, new MapSqlParameterSource("ids", ids));
    }

    private int batch(String sql, List<MapSqlParameterSource> rows) {
        if (!rows.isEmpty()) {
            this.jdbc.batchUpdate(sql, rows.toArray(SqlParameterSource[]::new));
        }
        return rows.size();
    }

    /** The anchor and the world applied to this database. */
    record AppliedSeed(Instant anchor, String worldHash) {
    }

    /**
     * @param rows          every row deleted, the ones in cascade included
     * @param outsideRows   of them, notices of the volume plans to people outside the volume
     * @param outsidePeople how many people outside the volume those notices were for
     */
    record Deletion(int rows, int outsideRows, int outsidePeople) {
    }

    private record Outside(int rows, int people) {
    }
}
