package es.upm.miw.oneleft.plans.infrastructure.persistence;

import es.upm.miw.oneleft.plans.domain.port.out.PersonalData;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Output adapter: the personal data of this service in PostgreSQL (HU-045). Each table is exported by name with the
 * columns that are theirs; erasing runs in the order of the list, inside the transaction of the use case.
 */
@Repository
public class JdbcPersonalData implements PersonalData {

    private static final Map<String, String> EXPORT = new LinkedHashMap<>();

    static {
        EXPORT.put("plansOrganized",
                "SELECT id, activity, activity_other, title, description, meeting_point, starts_at, spots, occupied, level, status, "
                + "published_at, cost_per_person_cents, cost_currency FROM plan WHERE organizer_id = :userId ORDER BY starts_at");
        EXPORT.put("joinRequests",
                "SELECT plan_id, message, status, requested_at, decided_at FROM plan_join_request "
                + "WHERE user_id = :userId ORDER BY requested_at");
        EXPORT.put("participations",
                "SELECT plan_id, name, joined_at FROM plan_participant WHERE user_id = :userId");
        EXPORT.put("waitingLists",
                "SELECT plan_id, name, joined_at FROM plan_waitlist WHERE user_id = :userId");
        EXPORT.put("arrivals",
                "SELECT plan_id, status, minutes_late, announced_at FROM plan_arrival WHERE user_id = :userId");
        // HU-041: what I asked for in my plans, and what I said I bring to the plans of others or mine
        EXPORT.put("materialRequested",
                "SELECT m.plan_id, m.name FROM plan_material m JOIN plan p ON p.id = m.plan_id "
                + "WHERE p.organizer_id = :userId ORDER BY m.plan_id, m.item_order");
        EXPORT.put("materialBrought",
                "SELECT plan_id, name FROM plan_material WHERE brought_by = :userId ORDER BY plan_id, item_order");
        EXPORT.put("checkIns",
                "SELECT plan_id, checked_in_at FROM plan_check_in WHERE user_id = :userId");
        EXPORT.put("memories",
                "SELECT id, plan_id, object_key, size_bytes, uploaded_at FROM plan_memory WHERE user_id = :userId "
                + "ORDER BY uploaded_at");
        // Without the hash of the secret, which is of no use to them
        EXPORT.put("trustedLinks",
                "SELECT id, plan_id, created_at, expires_at FROM plan_trusted_link WHERE user_id = :userId "
                + "ORDER BY created_at");
        EXPORT.put("freeMode",
                "SELECT latitude, longitude, until, created_at FROM availability WHERE user_id = :userId");
        EXPORT.put("blocks",
                "SELECT blocker_id, blocked_id, blocked_at FROM block WHERE blocker_id = :userId");
    }

    private static final List<String> ERASE = List.of(
            "UPDATE plan SET occupied = occupied - 1, status = CASE WHEN status = 'FULL' THEN 'OPEN' ELSE status "
                + "END WHERE status IN ('OPEN', 'FULL') AND id IN (SELECT plan_id FROM plan_participant WHERE user_id = "
                + ":userId)",
            "DELETE FROM plan_join_request WHERE user_id = :userId",
            "DELETE FROM plan_participant WHERE user_id = :userId AND plan_id IN (SELECT id FROM plan WHERE "
                + "status IN ('OPEN', 'FULL'))",
            "DELETE FROM plan_waitlist WHERE user_id = :userId AND plan_id IN (SELECT id FROM plan WHERE status "
                + "IN ('OPEN', 'FULL'))",
            // The plans not started were already cancelled, with their event, by the use case: this only closes
            // one whose start time has passed and the lifecycle has not moved yet
            "UPDATE plan SET status = 'CANCELLED' WHERE organizer_id = :userId AND status IN ('OPEN', 'FULL')",
            "UPDATE plan SET organizer_name = 'Persona eliminada' WHERE organizer_id = :userId",
            "UPDATE plan_participant SET name = 'Persona eliminada' WHERE user_id = :userId",
            "UPDATE plan_waitlist SET name = 'Persona eliminada' WHERE user_id = :userId",
            "UPDATE plan_arrival SET name = 'Persona eliminada' WHERE user_id = :userId",
            "UPDATE plan_check_in SET name = 'Persona eliminada' WHERE user_id = :userId",
            // Nothing says what they were going to bring: in the plans still to come, someone is missing with it again;
            // the version of those plans goes up first, so a save that read the plan before fails with optimistic
            // locking and is retried with fresh data, instead of writing their id back
            "UPDATE plan SET version = version + 1 WHERE id IN (SELECT plan_id FROM plan_material WHERE brought_by = "
                + ":userId)",
            "UPDATE plan_material SET brought_by = NULL WHERE brought_by = :userId",
            "DELETE FROM plan_memory WHERE user_id = :userId",
            "DELETE FROM plan_trusted_link WHERE user_id = :userId",
            "DELETE FROM availability WHERE user_id = :userId",
            "DELETE FROM block WHERE :userId IN (blocker_id, blocked_id)");

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcPersonalData(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, List<Map<String, Object>>> of(UUID userId) {
        var params = new MapSqlParameterSource("userId", userId);
        var tables = new LinkedHashMap<String, List<Map<String, Object>>>();
        EXPORT.forEach((name, sql) -> tables.put(name, jdbc.queryForList(sql, params)));
        return tables;
    }

    @Override
    public void erase(UUID userId) {
        var params = new MapSqlParameterSource("userId", userId);
        for (var sql : ERASE) {
            if (sql.startsWith("SELECT")) {
                jdbc.queryForList(sql, params);
            } else {
                jdbc.update(sql, params);
            }
        }
    }
}
