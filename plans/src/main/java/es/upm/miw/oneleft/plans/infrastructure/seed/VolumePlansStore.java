package es.upm.miw.oneleft.plans.infrastructure.seed;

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
 * Writes the volume seed of plans with plain JDBC, inside the transaction of the seeder (contract, section 3.2). It
 * deletes only by the stable ids of the file: the 500 plans of the volume, with everything that hangs from them in
 * cascade whoever wrote it, and the free mode of the people the file brings. Plans made by hand, also by people of the
 * volume, and the blocks are never touched.
 */
@Component
@Profile(VolumePlansSeeder.PROFILE)
class VolumePlansStore {

    private static final String SERVICE = VolumePlansSeeder.SERVICE;

    /** Tables that go with a plan in cascade (ON DELETE CASCADE), for the count of the log. */
    private static final List<String> PLAN_CHILDREN = List.of("plan_participant", "plan_waitlist", "plan_arrival",
            "plan_check_in", "plan_join_request", "plan_accessibility", "plan_material", "plan_memory",
            "plan_trusted_link");

    /** Rows of a person that hang from a plan; the material says who brings it instead. */
    private static final String PEOPLE_OF_THE_PLANS = """
            SELECT user_id FROM plan_participant WHERE plan_id IN (:plans)
            UNION ALL SELECT user_id FROM plan_waitlist WHERE plan_id IN (:plans)
            UNION ALL SELECT user_id FROM plan_arrival WHERE plan_id IN (:plans)
            UNION ALL SELECT user_id FROM plan_check_in WHERE plan_id IN (:plans)
            UNION ALL SELECT user_id FROM plan_join_request WHERE plan_id IN (:plans)
            UNION ALL SELECT user_id FROM plan_memory WHERE plan_id IN (:plans)
            UNION ALL SELECT user_id FROM plan_trusted_link WHERE plan_id IN (:plans)
            UNION ALL SELECT brought_by FROM plan_material WHERE plan_id IN (:plans) AND brought_by IS NOT NULL""";

    private final NamedParameterJdbcTemplate jdbc;

    VolumePlansStore(NamedParameterJdbcTemplate jdbc) {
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

    /** Deletes the plans of the volume (and what hangs from them) and the free mode the file brings. */
    Deletion delete(PlansVolume volume) {
        var outside = outsideRows(volume);
        var rows = countChildren(volume.plans()) + update("DELETE FROM plan WHERE id IN (:ids)", volume.plans())
                + count("SELECT count(*) FROM availability_interest WHERE user_id IN (:ids)",
                volume.availabilityUsers())
                + update("DELETE FROM availability WHERE user_id IN (:ids)", volume.availabilityUsers());
        return new Deletion(rows, outside.rows(), outside.people());
    }

    /** Inserts every row of the file in batches, parents first; returns how many rows. */
    int insert(PlansVolume volume) {
        return batch("""
                INSERT INTO plan (id, organizer_id, organizer_name, activity, activity_other, title, description,
                    meeting_point, location, starts_at, spots, occupied, level, status, published_at, version,
                    reminded_at, min_participants, minimum_deadline, confirmed_at, attendance_closed_at,
                    requires_approval, audience_gender, min_age, max_age, cost_per_person_cents, cost_currency)
                VALUES (:id, :organizerId, :organizerName, :activity, :activityOther, :title, :description,
                    :meetingPoint, ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326), :startsAt, :spots,
                    :occupied, :level, :status, :publishedAt, 0, :remindedAt, :minParticipants, :minimumDeadline,
                    :confirmedAt, :attendanceClosedAt, :requiresApproval, :audienceGender, :minAge, :maxAge,
                    :costCents, :costCurrency)""", VolumePlansRows.plans(volume))
                + batch("INSERT INTO plan_accessibility (plan_id, feature) VALUES (:planId, :feature)",
                VolumePlansRows.accessibility(volume))
                + batch("""
                INSERT INTO plan_material (plan_id, id, name, brought_by, item_order)
                VALUES (:planId, :id, :name, :broughtBy, :itemOrder)""", VolumePlansRows.material(volume))
                + batch("""
                INSERT INTO plan_participant (plan_id, user_id, name, joined_at)
                VALUES (:planId, :userId, :name, :joinedAt)""", VolumePlansRows.participants(volume))
                + batch("""
                INSERT INTO plan_waitlist (plan_id, user_id, name, joined_at, priority)
                VALUES (:planId, :userId, :name, :joinedAt, :priority)""", VolumePlansRows.waitlist(volume))
                + batch("""
                INSERT INTO plan_join_request (plan_id, user_id, name, message, status, requested_at, decided_at,
                    age_band, level)
                VALUES (:planId, :userId, :name, :message, :status, :requestedAt, :decidedAt, :ageBand,
                    :level)""", VolumePlansRows.requests(volume))
                + batch("""
                INSERT INTO plan_arrival (plan_id, user_id, name, status, minutes_late, announced_at)
                VALUES (:planId, :userId, :name, :status, :minutesLate, :announcedAt)""",
                VolumePlansRows.arrivals(volume))
                + batch("""
                INSERT INTO plan_check_in (plan_id, user_id, name, checked_in_at)
                VALUES (:planId, :userId, :name, :checkedInAt)""", VolumePlansRows.checkIns(volume))
                + batch("""
                INSERT INTO availability (user_id, latitude, longitude, location, until, created_at)
                VALUES (:userId, :latitude, :longitude, ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326),
                    :until, :createdAt)""", VolumePlansRows.availabilities(volume))
                + batch("""
                INSERT INTO availability_interest (user_id, activity, level)
                VALUES (:userId, :activity, :level)""", VolumePlansRows.interests(volume));
    }

    /** Rows of people outside the volume in the volume plans, counted before they go with the plans. */
    private Outside outsideRows(PlansVolume volume) {
        return this.jdbc.queryForObject("""
                SELECT count(*) AS row_count, count(DISTINCT user_id) AS people
                FROM (%s) planned WHERE user_id NOT IN (:persons)""".formatted(PEOPLE_OF_THE_PLANS),
                new MapSqlParameterSource("plans", volume.plans()).addValue("persons", volume.persons()),
                (rs, row) -> new Outside(rs.getInt("row_count"), rs.getInt("people")));
    }

    private int countChildren(List<UUID> plans) {
        return PLAN_CHILDREN.stream()
                .mapToInt(table -> count("SELECT count(*) FROM %s WHERE plan_id IN (:ids)".formatted(table), plans))
                .sum();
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
     * @param outsideRows   of them, rows of people outside the volume in the volume plans
     * @param outsidePeople how many people outside the volume those rows were of
     */
    record Deletion(int rows, int outsideRows, int outsidePeople) {
    }

    private record Outside(int rows, int people) {
    }
}
